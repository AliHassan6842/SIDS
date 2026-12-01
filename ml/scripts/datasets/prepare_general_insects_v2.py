"""Prepare leakage-safe General Insect v2.0 open-set splits with crop-category metadata."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import shutil
from collections import Counter, defaultdict
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from PIL import Image, UnidentifiedImageError


DATASET_VERSION = "sids-general-insect-classification-v2.0"
SEED = 20260826
DHASH_DISTANCE = 2
KNOWN_CLASSES = ("beetle", "grasshopper", "mosquito")
SPLIT_RATIOS = {"train": 0.65, "val": 0.15, "test": 0.20}
DEFAULT_OOD_PARTITION = {
    "odonata": "train",
    "mantodea": "calibration",
    "hemiptera": "test",
}


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def difference_hash(path: Path) -> int:
    with Image.open(path) as image:
        gray = image.convert("L").resize((9, 8))
        getter = getattr(gray, "get_flattened_data", gray.getdata)
        pixels = list(getter())
    value = 0
    for row in range(8):
        for column in range(8):
            offset = row * 9 + column
            value = (value << 1) | int(pixels[offset] > pixels[offset + 1])
    return value


def link_or_copy(source: Path, destination: Path) -> None:
    destination.parent.mkdir(parents=True, exist_ok=True)
    try:
        os.link(source, destination)
    except OSError:
        shutil.copy2(source, destination)


def _union_find_components(records: list[dict[str, Any]], group_by_photographer: bool) -> list[list[dict[str, Any]]]:
    parents = list(range(len(records)))

    def find(index: int) -> int:
        while parents[index] != index:
            parents[index] = parents[parents[index]]
            index = parents[index]
        return index

    def union(left: int, right: int) -> None:
        left_root, right_root = find(left), find(right)
        if left_root != right_root:
            parents[right_root] = left_root

    by_sha: dict[str, int] = {}
    by_photographer: dict[Any, int] = {}
    for idx, rec in enumerate(records):
        sha = rec["sha256"]
        if sha in by_sha:
            union(idx, by_sha[sha])
        else:
            by_sha[sha] = idx
        if group_by_photographer:
            photographer_id = rec.get("photographer_id")
            if photographer_id is not None:
                if photographer_id in by_photographer:
                    union(idx, by_photographer[photographer_id])
                else:
                    by_photographer[photographer_id] = idx

    for left in range(len(records)):
        for right in range(left + 1, len(records)):
            if (records[left]["dhash"] ^ records[right]["dhash"]).bit_count() <= DHASH_DISTANCE:
                union(left, right)

    components: dict[int, list[dict[str, Any]]] = defaultdict(list)
    for idx, rec in enumerate(records):
        components[find(idx)].append(rec)
    return list(components.values())


def group_known_components(records: list[dict[str, Any]]) -> tuple[list[list[dict[str, Any]]], list[list[dict[str, Any]]]]:
    """Remove cross-class SHA/dHash duplicates, then group split units by photographer + SHA + dHash."""
    perceptual_components = _union_find_components(records, group_by_photographer=False)
    clean_records: list[dict[str, Any]] = []
    ambiguous: list[list[dict[str, Any]]] = []
    for component in perceptual_components:
        if len({item["class_slug"] for item in component}) == 1:
            clean_records.extend(component)
        else:
            ambiguous.append(component)

    split_units = _union_find_components(clean_records, group_by_photographer=True)
    return split_units, ambiguous


def assign_known_splits(groups: list[list[dict[str, Any]]]) -> dict[str, list[dict[str, Any]]]:
    """Assign indivisible photographer/perceptual units across train, val, and test."""
    ordered = sorted(
        groups,
        key=lambda g: hashlib.sha256(f"{SEED}:{min(item['sha256'] for item in g)}".encode()).hexdigest(),
    )
    totals = Counter(item["class_slug"] for g in ordered for item in g)
    targets = {
        cls: {
            "test": max(1, round(count * SPLIT_RATIOS["test"])),
            "val": max(1, round(count * SPLIT_RATIOS["val"])),
            "train": max(1, count - max(1, round(count * SPLIT_RATIOS["test"])) - max(1, round(count * SPLIT_RATIOS["val"]))),
        }
        for cls, count in totals.items()
    }
    assigned: dict[str, Counter[str]] = {"train": Counter(), "val": Counter(), "test": Counter()}
    splits: dict[str, list[dict[str, Any]]] = {"train": [], "val": [], "test": []}

    for group in ordered:
        group_counts = Counter(item["class_slug"] for item in group)
        # Prefer splits that still need samples for the classes present in this unit
        best_split = "train"
        best_score = -1e9
        for split_name in ("test", "val", "train"):
            deficits = [
                (targets[cls][split_name] - assigned[split_name][cls]) / max(1, targets[cls][split_name])
                for cls in group_counts
            ]
            # Never starve train if a class would be missing from train
            starves_train = any(
                split_name != "train"
                and assigned["train"][cls] == 0
                and totals[cls] - assigned["val"][cls] - assigned["test"][cls] - group_counts[cls] <= 0
                for cls in group_counts
            )
            score = -1e6 if starves_train else sum(deficits)
            if score > best_score:
                best_score = score
                best_split = split_name
        splits[best_split].extend(group)
        for cls, cnt in group_counts.items():
            assigned[best_split][cls] += cnt

    for cls in KNOWN_CLASSES:
        if assigned["train"][cls] == 0 or assigned["val"][cls] == 0 or assigned["test"][cls] == 0:
            raise RuntimeError(f"Insufficient split coverage for {cls}: { {sp: assigned[sp][cls] for sp in splits} }")
    return splits


def load_crop_metadata(scope_path: Path, manifest: dict[str, Any]) -> dict[str, Any]:
    if scope_path.is_file():
        scope = json.loads(scope_path.read_text(encoding="utf-8"))
        if "crop_category_metadata" in scope:
            return scope["crop_category_metadata"]
    return manifest.get("crop_category_metadata", {})


def resolve_local_image(record: dict[str, Any], fetch_dir: Path) -> Path:
    relative = record.get("relative_path")
    if relative:
        candidate = fetch_dir / "images" / relative
        if candidate.is_file():
            return candidate
    return Path(record["local_path"])


def main() -> None:
    parser = argparse.ArgumentParser(description="Prepare General Insect v2.0 open-set dataset")
    parser.add_argument("--workspace", type=Path, default=Path(__file__).resolve().parents[3])
    parser.add_argument("--fetch-dir", type=Path, default=None)
    parser.add_argument("--output", type=Path, default=None)
    parser.add_argument("--scope", type=Path, default=None)
    parser.add_argument("--report", type=Path, default=None)
    parser.add_argument("--registry-output", type=Path, default=None)
    args = parser.parse_args()

    workspace = args.workspace.resolve()
    fetch_dir = (args.fetch_dir or (workspace / "ml/data/fetched/inaturalist-general-v2")).resolve()
    output = (args.output or (workspace / "ml/data/prepared" / DATASET_VERSION)).resolve()
    scope_path = (args.scope or (workspace / "ml/dataset-registry/versions/sids-general-insect-classification-v2.0-scope.json")).resolve()
    report_path = (args.report or (workspace / "ml/reports" / f"{DATASET_VERSION}-preparation.json")).resolve()
    registry_path = (args.registry_output or (workspace / "ml/dataset-registry/versions" / f"{DATASET_VERSION}.json")).resolve()

    if output.exists():
        raise FileExistsError(f"Refusing to overwrite {output}")
    manifest = json.loads((fetch_dir / "FETCH_MANIFEST.json").read_text(encoding="utf-8"))
    crop_metadata = load_crop_metadata(scope_path, manifest)

    known_records: list[dict[str, Any]] = []
    ood_records: list[dict[str, Any]] = []
    invalid: Counter[str] = Counter()

    for row in manifest.get("records", []):
        image_path = resolve_local_image(row, fetch_dir)
        try:
            with Image.open(image_path) as image:
                image.verify()
            digest = sha256_file(image_path)
            perceptual_hash = difference_hash(image_path)
        except (OSError, UnidentifiedImageError, Image.DecompressionBombError) as exc:
            invalid[type(exc).__name__] += 1
            continue
        enriched = {
            **row,
            "path": image_path,
            "sha256": digest,
            "dhash": perceptual_hash,
        }
        if row["role"] == "known" and row["class_slug"] in KNOWN_CLASSES:
            known_records.append(enriched)
        elif row["role"] == "unsupported-insect" and row["class_slug"] in DEFAULT_OOD_PARTITION:
            ood_records.append(enriched)

    clean_groups, ambiguous_groups = group_known_components(known_records)
    splits = assign_known_splits(clean_groups)

    known_shas = {r["sha256"] for rows in splits.values() for r in rows}
    known_photographers = {r.get("photographer_id") for rows in splits.values() for r in rows if r.get("photographer_id") is not None}
    known_dhashes = [r["dhash"] for rows in splits.values() for r in rows]

    source_index: list[dict[str, Any]] = []
    known_counts: dict[str, dict[str, int]] = {label: {"train": 0, "val": 0, "test": 0} for label in KNOWN_CLASSES}
    for split, rows in splits.items():
        for label in KNOWN_CLASSES:
            (output / split / label).mkdir(parents=True, exist_ok=True)
        for row in rows:
            dest_name = f"INAT_{row['class_slug']}_{row['observation_id']}_{row['sha256'][:12]}{row['path'].suffix.lower()}"
            link_or_copy(row["path"], output / split / row["class_slug"] / dest_name)
            known_counts[row["class_slug"]][split] += 1
            source_index.append(
                {
                    "prepared_split": split,
                    "file_name": dest_name,
                    "class_slug": row["class_slug"],
                    "expected_outcome": "KNOWN",
                    "dataset": row.get("dataset"),
                    "observation_id": row.get("observation_id"),
                    "photographer_id": row.get("photographer_id"),
                    "likely_affected_crop_categories": crop_metadata.get(row["class_slug"], {}).get(
                        "likely_affected_crop_categories", row.get("likely_affected_crop_categories", [])
                    ),
                    "crop_relevance": crop_metadata.get(row["class_slug"], {}).get(
                        "crop_relevance", row.get("crop_relevance")
                    ),
                    "sha256": row["sha256"],
                    "dhash": f"{row['dhash']:016x}",
                }
            )

    ood_counts: dict[str, Counter[str]] = {"train": Counter(), "calibration": Counter(), "test": Counter()}
    ood_leakage_removed = 0
    for row in ood_records:
        if (
            row["sha256"] in known_shas
            or row.get("photographer_id") in known_photographers
            or any((row["dhash"] ^ kh).bit_count() <= DHASH_DISTANCE for kh in known_dhashes)
        ):
            ood_leakage_removed += 1
            continue
        partition = DEFAULT_OOD_PARTITION[row["class_slug"]]
        dest_name = f"INAT_OOD_{row['class_slug']}_{row['observation_id']}_{row['sha256'][:12]}{row['path'].suffix.lower()}"
        link_or_copy(row["path"], output / "unknown" / partition / row["class_slug"] / dest_name)
        ood_counts[partition][row["class_slug"]] += 1
        source_index.append(
            {
                "prepared_split": f"unknown/{partition}",
                "file_name": dest_name,
                "class_slug": None,
                "source_taxon_slug": row["class_slug"],
                "expected_outcome": "UNKNOWN",
                "dataset": row.get("dataset"),
                "observation_id": row.get("observation_id"),
                "photographer_id": row.get("photographer_id"),
                "sha256": row["sha256"],
                "dhash": f"{row['dhash']:016x}",
            }
        )

    (output / "source-index.json").write_text(json.dumps(source_index, indent=2) + "\n", encoding="utf-8")
    crop_metadata_doc = {
        "schema_version": 1,
        "dataset_version": DATASET_VERSION,
        "classes": crop_metadata,
    }
    (output / "crop-metadata.json").write_text(json.dumps(crop_metadata_doc, indent=2) + "\n", encoding="utf-8")

    report = {
        "schema_version": 1,
        "generated_at": datetime.now(timezone.utc).date().isoformat(),
        "dataset_version": DATASET_VERSION,
        "status": "PREPARED_OPEN_SET_CANDIDATE_NOT_TRAINED_NOT_PROMOTED",
        "supported_coarse_labels": list(KNOWN_CLASSES),
        "internal_training_only_label": "unknown-insect",
        "crop_category_metadata": crop_metadata,
        "known_counts": known_counts,
        "unknown_partition_by_disjoint_taxon": {
            part: sorted(slug for slug, target in DEFAULT_OOD_PARTITION.items() if target == part)
            for part in ("train", "calibration", "test")
        },
        "unknown_counts": {part: dict(sorted(counts.items())) for part, counts in ood_counts.items()},
        "ambiguous_known_components_removed": len(ambiguous_groups),
        "ood_known_leakage_removed": ood_leakage_removed,
        "invalid_images": dict(sorted(invalid.items())),
        "split_controls": [
            "one photo per observation",
            "photographer_id component cannot cross split",
            "exact sha256 cannot cross split",
            "dHash<=2 component cannot cross split",
        ],
    }
    report_path.parent.mkdir(parents=True, exist_ok=True)
    report_path.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")

    registry_doc = {
        "schema_version": 1,
        "dataset_id": DATASET_VERSION,
        "task": "coarse-general-insect-open-set-classification",
        "status": "PREPARED_OPEN_SET_CANDIDATE_NOT_TRAINED_NOT_PROMOTED",
        "source": "inaturalist-research-grade-v1-api",
        "crop_category_metadata": crop_metadata,
        "prepared_relative_path": f"ml/data/prepared/{DATASET_VERSION}",
        "prepared_counts": {
            "known": known_counts,
            "unknown": report["unknown_counts"],
        },
        "preparation_report": f"ml/reports/{report_path.name}",
        "preparation_report_sha256": sha256_file(report_path),
        "promotion": {"allowed": False, "reason": "Training and sealed evaluation not yet executed"},
    }
    registry_path.parent.mkdir(parents=True, exist_ok=True)
    registry_path.write_text(json.dumps(registry_doc, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
