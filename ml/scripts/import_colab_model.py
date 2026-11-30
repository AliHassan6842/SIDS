"""Bridge a Colab-trained YOLO detect or classify .pt model into SIDS web manifest format."""

from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path

from ultralytics import YOLO

# Maps 22-class scientific/taxonomy names from SIDS_AI_Vision_System/data/sids_taxonomy_22.json
# to canonical web DB pest slugs under services/core-api Flyway migrations.
TAXONOMY_TO_WEB_SLUG: dict[str, str] = {
    "Bemisia tabaci": "cotton-whitefly",
    "Amrasca biguttula": "cotton-jassid",
    "Thrips tabaci": "cotton-thrips",
    "Phenacoccus solenopsis": "cotton-mealybug",
    "Pectinophora gossypiella": "pink-bollworm",
    "Helicoverpa armigera": "american-bollworm",
    "Earias insulana": "spotted-bollworm",
    "Spodoptera litura": "tobacco-cutworm",
    "Nilaparvata lugens": "brown-planthopper",
    "Cnaphalocrocis medinalis": "rice-leaf-roller",
    "Lissorhoptrus oryzophilus": "rice-water-weevil",
    "Scirpophaga incertulas": "yellow-stem-borer",
    "Spodoptera frugiperda": "fall-armyworm",
    "Chilo partellus": "maize-stem-borer",
    "Aphis gossypii": "cotton-aphid",
    "Diaphorina citri": "citrus-psylla",
    "Bactrocera dorsalis": "oriental-fruit-fly",
    "Tuta absoluta": "tomato-leafminer",
    "Schistocerca gregaria": "desert-locust",
    "Tetranychus urticae": "two-spotted-spider-mite",
    "Coccinella septempunctata": "ladybird-beetle",
    "Chrysoperla carnea": "green-lacewing",
}

SLUG_TO_CROPS: dict[str, list[str]] = {
    "rice-leaf-roller": ["rice"],
    "rice-water-weevil": ["rice"],
    "brown-planthopper": ["rice"],
    "yellow-stem-borer": ["rice"],
    "cotton-whitefly": ["cotton", "tomato"],
    "cotton-jassid": ["cotton"],
    "cotton-thrips": ["cotton"],
    "cotton-mealybug": ["cotton"],
    "pink-bollworm": ["cotton"],
    "spotted-bollworm": ["cotton"],
    "american-bollworm": ["cotton", "tomato", "corn"],
    "cotton-leaf-curl": ["cotton"],
    "tobacco-cutworm": ["cotton", "tomato"],
    "cotton-aphid": ["cotton", "citrus", "wheat"],
    "two-spotted-spider-mite": ["cotton", "tomato"],
    "tomato-early-blight": ["tomato"],
    "tomato-late-blight": ["tomato"],
    "tomato-bacterial-spot": ["tomato"],
    "tomato-yellow-leaf-curl-virus": ["tomato"],
    "tomato-leafminer": ["tomato"],
    "fall-armyworm": ["corn"],
    "maize-stem-borer": ["corn"],
    "citrus-psylla": ["citrus"],
    "oriental-fruit-fly": ["citrus"],
    "desert-locust": ["rice", "cotton", "tomato", "corn", "wheat", "citrus"],
    "ladybird-beetle": ["rice", "cotton", "tomato", "corn", "wheat", "citrus"],
    "green-lacewing": ["rice", "cotton", "tomato", "corn", "wheat", "citrus"],
}


def build_manifest(
    weights_path: Path,
    taxonomy_path: Path,
    manifest_path: Path | None,
    version: str,
    dataset_version: str,
    input_size: int | None,
    acceptance_threshold: float | None,
) -> tuple[Path, dict]:
    model = YOLO(str(weights_path))
    is_cls = getattr(model, "task", "detect") == "classify"
    resolved_manifest = manifest_path or (
        Path("models/manifests/sids-multicrop-classifier.json")
        if is_cls
        else Path("models/manifests/sids-pest-detector.json")
    )

    taxonomy = json.loads(taxonomy_path.read_text(encoding="utf-8"))
    by_scientific = {entry["scientific_name"]: entry for entry in taxonomy["classes"]}

    classes: dict[str, str] = {}
    crop_classes: dict[str, list[str]] = {}
    for index, raw_name in sorted(model.names.items()):
        slug = TAXONOMY_TO_WEB_SLUG.get(raw_name, raw_name)
        classes[str(index)] = slug
        crops = list(SLUG_TO_CROPS.get(slug, []))
        if not crops:
            tax_entry = by_scientific.get(raw_name, {})
            crops = ["corn" if c == "maize" else c for c in tax_entry.get("affected_crops", []) if c != "all"]
        for crop_key in crops:
            crop_classes.setdefault(crop_key, [])
            if slug not in crop_classes[crop_key]:
                crop_classes[crop_key].append(slug)

    sha256 = hashlib.sha256(weights_path.read_bytes()).hexdigest()
    artifact_rel = Path("..") / "artifacts" / weights_path.name
    default_imgsz = 224 if is_cls else 640
    default_thresh = 0.60 if is_cls else 0.55
    manifest = {
        "model_id": "sids-multicrop-classifier" if is_cls else "sids-pest-detector",
        "version": version,
        "task": "classification" if is_cls else "pest-detection",
        "classes": classes,
        "crop_classes": dict(sorted(crop_classes.items())),
        "artifact_path": artifact_rel.as_posix(),
        "sha256": sha256,
        "input_size": input_size or default_imgsz,
        "acceptance_threshold": acceptance_threshold or default_thresh,
        "dataset_version": dataset_version,
        "evaluation_summary": {
            "status": "COLAB_GPU_IMPORTED",
            "inference_views": "FULL_PLUS_CENTER_80_PERCENT",
            "source_weights": weights_path.name,
        },
    }
    resolved_manifest.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    return resolved_manifest, manifest


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--weights", type=Path, required=True, help="Path to Colab-trained .pt inside models/artifacts/")
    parser.add_argument("--taxonomy", type=Path, default=Path("SIDS_AI_Vision_System/data/sids_taxonomy_22.json"))
    parser.add_argument("--manifest", type=Path, default=None)
    parser.add_argument("--version", default="2.0.0")
    parser.add_argument("--dataset-version", default="sids-unified-colab-v2.0")
    parser.add_argument("--input-size", type=int, default=None)
    parser.add_argument("--acceptance-threshold", type=float, default=None)
    args = parser.parse_args()

    out_path, manifest = build_manifest(
        weights_path=args.weights,
        taxonomy_path=args.taxonomy,
        manifest_path=args.manifest,
        version=args.version,
        dataset_version=args.dataset_version,
        input_size=args.input_size,
        acceptance_threshold=args.acceptance_threshold,
    )
    print(
        json.dumps(
            {
                "manifest": str(out_path),
                "task": manifest["task"],
                "classes": len(manifest["classes"]),
                "crops": list(manifest["crop_classes"]),
            },
            indent=2,
        )
    )


if __name__ == "__main__":
    main()
