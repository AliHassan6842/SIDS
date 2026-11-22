import cv2
import json
import numpy as np
import onnxruntime as ort
from pathlib import Path

base_dir = Path(r"D:\vs code\uniSIDS\SIDS_AI_Vision_System")
harvested_dir = base_dir / "data" / "harvested_images"
model_path = base_dir / "models" / "sids_yolov8n_seg_int8.onnx"
taxonomy_path = base_dir / "data" / "sids_taxonomy_22.json"
out_dir = base_dir / "data" / "android_assets" / "sample_scans"
out_dir.mkdir(parents=True, exist_ok=True)

with open(taxonomy_path, "r", encoding="utf-8") as f:
    taxonomy = json.load(f)

classes_by_name = {c["scientific_name"]: c for c in taxonomy["classes"]}

samples = [
    ("sample_01_whitefly.jpg", "Bemisia_tabaci", "cotton"),
    ("sample_02_ladybird.jpg", "Coccinella_septempunctata", "wheat"),
    ("sample_03_fall_armyworm.jpg", "Spodoptera_frugiperda", "maize"),
    ("sample_04_healthy_leaf.jpg", "PLANT_FOLIAGE_HEALTHY_CANOPY", "cotton"),
]

sess = ort.InferenceSession(str(model_path))
in_name = sess.get_inputs()[0].name

benchmark_results = []

for out_name, folder_name, crop in samples:
    folder = harvested_dir / folder_name
    img_files = list(folder.glob("*.jpg")) + list(folder.glob("*.png"))
    if not img_files:
        continue
    src_img_path = img_files[0]
    img = cv2.imread(str(src_img_path))
    if img is None:
        continue

    # Resize to 384x384 for model input
    img_384 = cv2.resize(img, (384, 384))
    dest_path = out_dir / out_name
    cv2.imwrite(str(dest_path), img_384)

    # Prepare tensor
    rgb = cv2.cvtColor(img_384, cv2.COLOR_BGR2RGB).astype(np.float32) / 255.0
    tensor = np.transpose(rgb, (2, 0, 1))[np.newaxis, ...]

    # Run INT8 ONNX inference
    outs = sess.run(None, {in_name: tensor})
    logits = outs[0][0]
    box = outs[1][0].tolist()
    protos = outs[2][0]
    coeffs = outs[3][0]

    # Softmax probabilities
    exp_logits = np.exp(logits - np.max(logits))
    probs = exp_logits / np.sum(exp_logits)
    top_class_id = int(np.argmax(probs))
    conf = float(probs[top_class_id])

    # Reconstruct mask
    lin_comb = np.tensordot(coeffs, protos, axes=(0, 0))
    mask_96 = 1.0 / (1.0 + np.exp(-lin_comb))
    mask_384 = cv2.resize(mask_96, (384, 384))
    coverage_pct = float(np.mean(mask_384 > 0.5) * 100.0)

    # Class details
    class_meta = taxonomy["classes"][top_class_id]

    remedy = class_meta.get("chemical_remedy")
    rec_action = remedy.get("active_ingredient") if remedy else class_meta.get("special_farmer_notice")

    res_item = {
        "image_file": out_name,
        "crop": crop,
        "predicted_class_id": top_class_id,
        "scientific_name": class_meta["scientific_name"],
        "common_name": class_meta["common_name"],
        "vernacular_name": class_meta["vernacular_name"],
        "order": class_meta["order"],
        "biological_role": class_meta["biological_role"],
        "confidence": round(conf, 4),
        "normalized_bounding_box": [round(x, 4) for x in box],
        "foliar_coverage_percentage": round(coverage_pct, 2),
        "etl_status": "EMERGENCY_SPRAY_TRIGGERED" if class_meta["biological_role"] == "HARMFUL_PEST" else "SUB_THRESHOLD_SAFE",
        "recommended_action": rec_action,
        "knapsack_tanks_per_acre": remedy.get("tanks_per_acre_20L") if remedy else 0,
        "dose_per_20L_tank": remedy.get("dose_per_tank_ml") if remedy else 0.0,
    }
    benchmark_results.append(res_item)
    print(f"Processed {out_name}: {class_meta['common_name']} (Conf: {conf:.3f})")

with open(out_dir / "test_inference_results.json", "w", encoding="utf-8") as f:
    json.dump(benchmark_results, f, indent=2)

print("Generated sample_scans and test_inference_results.json successfully!")
