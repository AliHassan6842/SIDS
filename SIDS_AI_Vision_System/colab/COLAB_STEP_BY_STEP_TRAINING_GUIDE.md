# SIDS 2026: Step-by-Step Google Colab Guide — Unified 3-Dataset (`IP102` + `Pest24` + `PlantVillage/PlantDoc`) & Direct `YOLOv8n-Seg` Fine-Tuning

This guide explains how to run the **Unified 3-Dataset (`IP102` + `Pest24` + `PlantVillage/PlantDoc`) Direct `YOLOv8n-Seg` Fine-Tuning Pipeline** on Google Colab (Tesla T4 / A100 GPU) or locally.

---

## 1. Why This Unified Architecture Works (Zero Toy Data & Zero Custom Distillation Bottleneck)

1. **Combines 3 Real, Pre-Labeled Public Agricultural Datasets via Direct HuggingFace Parquet Shards (`100+ MB/s`):**
   - **Dataset 1 — `IP102` (`EnmmmmOvO/insect-pest-dataset`, 75,222 total images across 102 pest classes):**
     Downloads the stratified Parquet shard (`data/validation-00000-of-00001.parquet`, `7,508` images across all 102 insect species) and maps all 102 classes into SIDS insect pest classes (`0..17`).
   - **Dataset 2 — `Pest24` Multi-Instance Agricultural Pests (`Francesco/pests-2xlvx`, 717 multi-pest images across 29 categories):**
     Downloads the train and validation Parquet shards containing **5 to 25 COCO bounding boxes per image**, teaching the model small-object detection and dense cluster (*'gucha'*) separation.
   - **Dataset 3 — `PlantVillage` ("DoctorVillage" — `geraldmc/plantvillage-tiny` & `plantvillage-full`, 38 crop leaf classes) + `PlantDoc` (`agyaatcoder/PlantDoc`):**
     Extracts **Healthy Crop Leaves (`Class 20`)**, **Two-Spotted Spider Mite Leaves (`Class 17`)**, and **Foliar Fungal/Bacterial/Viral Disease Lesions (`Class 21`)** so the model never confuses leaf spots/blight/rust with insects.
   - **Dataset 4 — `iNaturalist / GBIF` Beneficial Predators (`Classes 18 & 19`):**
     Adds research-grade specimens for *Coccinella septempunctata* (Ladybird) and *Chrysoperla carnea* (Green Lacewing).

2. **Multi-Instance Box-to-Polygon Auto-Labeler (`FastSAM-s.pt` + Non-Inverting Leaf-Aware CIE-Lab $\Delta E$ Salience):**
   - Converts every ground-truth bounding box in **Pest24** and **PlantDoc** (writing multiple polygon lines per `.txt` file!) and every specimen in **IP102 / PlantVillage** into Ultralytics YOLO-Seg polygon format (`<class_id> x1 y1 x2 y2 ... xn yn`).
   - Strictly prevents image inversion: green leaf canopy and outer borders are always `0` (Black), and the insect body is always `1` (White).

3. **Direct Fine-Tuning of Official Ultralytics `yolov8n-seg.pt` (`~6.7 MB` FP32 / `~3.2 MB` INT8):**
   - Instead of distilling into a custom single-box student bottleneck, **Cell 7** directly fine-tunes `yolov8n-seg.pt` with its native $160 \times 160$ `ProtoNet` instance segmentation head, `PANet` multi-scale feature pyramid, `mosaic=1.0`, and `copy_paste=0.3` cluster augmentation.

---

## 2. Step-by-Step Instructions for Google Colab

1. Open [Google Colab](https://colab.research.google.com/).
2. Click **File $\rightarrow$ Upload notebook** and upload:
   - `colab/01_SIDS_YOLO_FineTuning_and_Distillation_Colab.ipynb`
3. Enable the free GPU:
   - Click **Runtime $\rightarrow$ Change runtime type $\rightarrow$ T4 GPU $\rightarrow$ Save**.
4. Run all 9 cells in order (**Runtime $\rightarrow$ Run all**):
   - **Cell 1:** Verify GPU hardware and initialize workspace folders.
   - **Cell 2:** Install `ultralytics`, `pyarrow`, `huggingface_hub`, and `opencv-python-headless`.
   - **Cell 3:** Download official pre-trained `yolov8n-seg.pt` and `FastSAM-s.pt`.
   - **Cell 4:** Load the 22-class Unified SIDS Taxonomy and exact mapping tables for **IP102 (102 classes)**, **Pest24 (29 categories)**, and **PlantVillage/PlantDoc (38 classes)**.
   - **Cell 5:** **Download & Extract Real Parquet Shards (`IP102` + `Pest24` + `PlantVillage` + `PlantDoc` + `Beneficials`)** (`~1,200+` real images and `3,500+` labeled instances by default; increase `IMAGES_PER_CLASS_FROM_IP102 = 60` or `100` for an even larger dataset).
   - **Cell 6:** **Multi-Instance Box-to-Polygon Auto-Labeler** — generates `sids_unified_seg.yaml` and displays the **3x3 Visual Mask Proof (`mask_verification_audit.png`)** across IP102, Pest24 (multi-box), and PlantVillage.
   - **Cell 7:** **Direct Fine-Tuning of `yolov8n-seg.pt`** (`mosaic=1.0`, `copy_paste=0.3`, `AdamW`).
   - **Cell 8:** Visual validation predictions from the fine-tuned `best.pt`.
   - **Cell 9:** Export & auto-download:
     - `sids_yolov8n_seg_finetuned.pt`
     - `sids_distilled_yolo_nano_seg.pt`
     - `.sha256` checksum files
     - `sids_yolov8n_seg.onnx` (ONNX Opset-17)

---

## 3. Running Standalone via Command Line (Local or Cloud VM)

```bash
python colab/colab_distillation_runner.py \
  --dataset-dir ./data/harvested_images \
  --models-dir ./models \
  --output-dir ./colab \
  --epochs 20 \
  --batch-size 16 \
  --max-per-class 30 \
  --download-public-parquet \
  --direct-yolov8n-seg-finetune
```

---

## 4. Importing the Colab `.pt` Model into the SIDS Web App

Once `sids_yolov8n_seg_finetuned.pt` finishes downloading from Colab:

1. Copy it to `models/artifacts/sids-pest-detector-v2.0.0.pt`.
2. Run the manifest bridge from the repository root to map all 22 taxonomy classes and affected crops into `models/manifests/sids-pest-detector.json`:

```powershell
python ml/scripts/import_colab_model.py --weights models/artifacts/sids-pest-detector-v2.0.0.pt --input-size 640
```

3. Restart `core-api` and `ai-service` (via `run-sids.bat`) so the web app picks up the new model.
