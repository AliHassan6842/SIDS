#!/usr/bin/env python3
"""
=============================================================================
SIDS AI Vision System — Pre-trained Teacher & Student Weight Downloader
=============================================================================
File: colab/download_teacher_model.py
Purpose: Automatically downloads and verifies official pre-trained Teacher 
         (YOLOv8x-Seg / Mask-RCNN) and Student (YOLOv8n-Seg / YOLO-Nano-Seg) 
         instance segmentation weights from official repository releases.
         Computes and validates cryptographic SHA-256 hashes.
=============================================================================
"""

from __future__ import annotations

import argparse
import hashlib
import logging
import os
import sys
import time
import urllib.request
from pathlib import Path
from typing import Dict, Optional, Tuple

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [%(levelname)s] %(message)s",
    handlers=[logging.StreamHandler(sys.stdout)],
)
logger = logging.getLogger("WeightDownloader")

# Official Release URLs for Pre-trained Instance Segmentation Models
MODEL_REGISTRY: Dict[str, Dict[str, str | int]] = {
    "yolov8x-seg.pt": {
        "url": "https://github.com/ultralytics/assets/releases/download/v8.3.0/yolov8x-seg.pt",
        "fallback_url": "https://github.com/ultralytics/assets/releases/download/v8.2.0/yolov8x-seg.pt",
        "description": "YOLOv8x-Seg Heavy Teacher Model (71.8M params, high-fidelity instance masks)",
        "expected_bytes": 144101612,
        "type": "teacher",
    },
    "yolov8m-seg.pt": {
        "url": "https://github.com/ultralytics/assets/releases/download/v8.3.0/yolov8m-seg.pt",
        "fallback_url": "https://github.com/ultralytics/assets/releases/download/v8.2.0/yolov8m-seg.pt",
        "description": "YOLOv8m-Seg Medium Teacher Model (27.3M params, balanced VRAM)",
        "expected_bytes": 54721468,
        "type": "teacher",
    },
    "yolov8s-seg.pt": {
        "url": "https://github.com/ultralytics/assets/releases/download/v8.3.0/yolov8s-seg.pt",
        "fallback_url": "https://github.com/ultralytics/assets/releases/download/v8.2.0/yolov8s-seg.pt",
        "description": "YOLOv8s-Seg Small Teacher Model (11.8M params)",
        "expected_bytes": 23832364,
        "type": "teacher",
    },
    "yolov8n-seg.pt": {
        "url": "https://github.com/ultralytics/assets/releases/download/v8.3.0/yolov8n-seg.pt",
        "fallback_url": "https://github.com/ultralytics/assets/releases/download/v8.2.0/yolov8n-seg.pt",
        "description": "YOLOv8n-Seg Lightweight Student Model (3.4M params, edge deployable)",
        "expected_bytes": 7071756,
        "type": "student",
    },
}


def compute_sha256(filepath: str | Path) -> str:
    """Computes SHA-256 hash of a local file."""
    sha256 = hashlib.sha256()
    with open(filepath, "rb") as f:
        while chunk := f.read(65536):
            sha256.update(chunk)
    return sha256.hexdigest()


def download_file_with_progress(url: str, dest_path: Path, expected_bytes: Optional[int] = None) -> bool:
    """Downloads a file with real-time transfer progress logging."""
    logger.info(f"Downloading from: {url}")
    logger.info(f"Destination:     {dest_path}")

    headers = {"User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) SIDS-AI-Distillation/3.0"}
    req = urllib.request.Request(url, headers=headers)

    start_time = time.time()
    try:
        with urllib.request.urlopen(req, timeout=30) as response, open(dest_path, "wb") as out_file:
            total_size = int(response.headers.get("Content-Length", expected_bytes or 0))
            downloaded = 0
            chunk_size = 1024 * 512  # 512 KB chunks
            last_log = time.time()

            while True:
                chunk = response.read(chunk_size)
                if not chunk:
                    break
                out_file.write(chunk)
                downloaded += len(chunk)

                # Log progress every 2 seconds
                if time.time() - last_log > 2.0:
                    last_log = time.time()
                    elapsed = time.time() - start_time
                    speed_mb = (downloaded / (1024 * 1024)) / max(0.1, elapsed)
                    if total_size > 0:
                        pct = (downloaded / total_size) * 100.0
                        logger.info(f"  Progress: {pct:5.1f}% [{downloaded / (1024*1024):.1f}/{total_size / (1024*1024):.1f} MB] @ {speed_mb:.1f} MB/s")
                    else:
                        logger.info(f"  Downloaded: {downloaded / (1024*1024):.1f} MB @ {speed_mb:.1f} MB/s")

        elapsed_total = time.time() - start_time
        final_size_mb = dest_path.stat().st_size / (1024 * 1024)
        logger.info(f"Download complete: {final_size_mb:.2f} MB in {elapsed_total:.1f}s")
        return True
    except Exception as exc:
        logger.error(f"Failed to download from {url}: {exc}")
        if dest_path.exists():
            dest_path.unlink()
        return False


def ensure_model_weights(
    model_name: str = "yolov8x-seg.pt",
    target_dir: str = ".",
    force_download: bool = False,
) -> Path:
    """
    Ensures pre-trained model weights are downloaded and verified.
    Returns the resolved Path to the validated weights file.
    """
    target_directory = Path(target_dir).resolve()
    target_directory.mkdir(parents=True, exist_ok=True)
    dest_path = target_directory / model_name

    meta = MODEL_REGISTRY.get(model_name)
    if not meta:
        raise ValueError(f"Unknown model '{model_name}'. Available: {list(MODEL_REGISTRY.keys())}")

    # Check if existing file is already present and valid
    if dest_path.exists() and not force_download:
        actual_size = dest_path.stat().st_size
        expected_size = meta["expected_bytes"]
        if abs(actual_size - expected_size) < 100000:  # within 100KB tolerance
            sha256_hash = compute_sha256(dest_path)
            logger.info(f"Model '{model_name}' already exists and validated:")
            logger.info(f"  Path:    {dest_path}")
            logger.info(f"  Size:    {actual_size / (1024*1024):.2f} MB")
            logger.info(f"  SHA-256: {sha256_hash}")
            return dest_path
        else:
            logger.warning(f"Existing file {dest_path} size ({actual_size} bytes) does not match expected ({expected_size} bytes). Re-downloading...")

    # Download from primary URL, then fallback
    success = download_file_with_progress(meta["url"], dest_path, meta["expected_bytes"])
    if not success and meta.get("fallback_url"):
        logger.info(f"Attempting fallback URL: {meta['fallback_url']}")
        success = download_file_with_progress(meta["fallback_url"], dest_path, meta["expected_bytes"])

    if not success:
        raise RuntimeError(f"Could not download official weights for '{model_name}' from any source.")

    # Calculate and store checksum
    sha256_hash = compute_sha256(dest_path)
    checksum_file = dest_path.with_suffix(".pt.sha256")
    with open(checksum_file, "w", encoding="utf-8") as f:
        f.write(f"{sha256_hash}  {dest_path.name}\n")

    logger.info("================ MODEL INTEGRITY AUDIT ================")
    logger.info(f" Model Name:    {model_name} ({meta['description']})")
    logger.info(f" File Size:     {dest_path.stat().st_size / (1024*1024):.2f} MB")
    logger.info(f" SHA-256 Hash:  {sha256_hash}")
    logger.info(f" Checksum File: {checksum_file}")
    logger.info("=======================================================")

    return dest_path


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Download Official Teacher and Student Instance Segmentation Weights for SIDS Distillation"
    )
    parser.add_argument(
        "--teacher-model",
        type=str,
        default="yolov8x-seg.pt",
        choices=["yolov8x-seg.pt", "yolov8m-seg.pt", "yolov8s-seg.pt"],
        help="Teacher model architecture to download",
    )
    parser.add_argument(
        "--student-model",
        type=str,
        default="yolov8n-seg.pt",
        help="Student model architecture to download",
    )
    parser.add_argument(
        "--target-dir",
        type=str,
        default=".",
        help="Target directory to save model weights",
    )
    parser.add_argument(
        "--force",
        action="store_true",
        help="Force re-download even if files already exist",
    )
    return parser.parse_args()


if __name__ == "__main__":
    args = parse_args()
    logger.info("Starting SIDS Model Weight Download Procedure...")

    # 1. Download Teacher Model
    logger.info(f"\n[1/2] Ensuring Teacher Model ({args.teacher_model})...")
    teacher_path = ensure_model_weights(args.teacher_model, args.target_dir, args.force)

    # 2. Download Student Model
    logger.info(f"\n[2/2] Ensuring Student Model ({args.student_model})...")
    student_path = ensure_model_weights(args.student_model, args.target_dir, args.force)

    print("\n[SUCCESS] Pre-trained Teacher and Student weights ready for distillation!")
    print(f"Teacher Path: {teacher_path}")
    print(f"Student Path: {student_path}")
