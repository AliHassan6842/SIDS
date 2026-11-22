"""
Unit Tests & Audit Verification for SIDS SwarmDensityEngine
============================================================
Tests:
  1. Direct ingestion of YOLO-Seg outputs (Tensor [N, H, W], numpy arrays, polygon contours).
  2. Watershed ridge segmentation & Euclidean distance transform on touching clusters ("Gucha").
  3. LISI (% leaf coverage) mathematical precision and dynamic ETL trigger evaluation.
"""

import sys
from pathlib import Path
import numpy as np
import pytest
import torch
import cv2

# Ensure repo root is on sys.path
repo_root = Path(__file__).resolve().parent.parent
if str(repo_root) not in sys.path:
    sys.path.insert(0, str(repo_root))

from core.swarm_density_engine import SwarmDensityEngine, SwarmAnalysisResult, PestInstanceMask


def create_synthetic_test_canopy(h: int = 400, w: int = 400):
    """Generates an elliptical leaf mask."""
    leaf_mask = np.zeros((h, w), dtype=np.uint8)
    cv2.ellipse(leaf_mask, (w // 2, h // 2), (w // 3, h // 4), 0, 0, 360, 255, -1)
    return leaf_mask


def test_input_format_poly_contours():
    """Test 1: Verification of polygon contours (YOLO-Seg masks.xy format)."""
    engine = SwarmDensityEngine()
    leaf = create_synthetic_test_canopy(300, 300)

    # 3 distinct triangular/quad polygon contours
    poly1 = np.array([[120, 130], [130, 130], [125, 140]], dtype=np.int32)
    poly2 = np.array([[150, 150], [160, 150], [160, 160], [150, 160]], dtype=np.int32)
    poly3 = np.array([[180, 170], [190, 170], [185, 180]], dtype=np.int32)

    res = engine.process_yolo_seg_masks(
        pest_masks=[poly1, poly2, poly3],
        leaf_mask=leaf,
        scientific_name="Bemisia tabaci"
    )

    assert isinstance(res, SwarmAnalysisResult)
    assert res.total_pest_count == 3
    assert res.lisi_colony_percent > 0.0
    # 3 pests is 60% of ETL 5.0 -> MONITOR_SCOUTING_ALERT
    assert res.etl_status == "MONITOR_SCOUTING_ALERT"


def test_input_format_torch_tensor_n_h_w():
    """Test 2: Verification of PyTorch Tensor [N, H, W] from YOLO-Seg masks.data."""
    engine = SwarmDensityEngine()
    leaf = create_synthetic_test_canopy(256, 256)

    # 4 individual pest masks stacked in tensor
    masks_tensor = torch.zeros((4, 256, 256), dtype=torch.float32)
    # Pest 1
    masks_tensor[0, 100:110, 100:110] = 1.0
    # Pest 2
    masks_tensor[1, 120:130, 120:130] = 1.0
    # Pest 3
    masks_tensor[2, 140:150, 140:150] = 1.0
    # Pest 4
    masks_tensor[3, 160:170, 160:170] = 1.0

    res = engine.process_yolo_seg_masks(
        pest_masks=masks_tensor,
        leaf_mask=leaf,
        scientific_name="Bemisia tabaci"
    )

    assert res.total_pest_count == 4
    assert res.discrete_instance_count == 4
    assert res.watershed_separated_count == 0


def test_watershed_isolates_touching_cluster_gucha():
    """Test 3: Verification of Watershed separating touching micro-pests in a cluster."""
    engine = SwarmDensityEngine(watershed_distance_ratio=0.20, watershed_kernel_size=3)
    leaf = create_synthetic_test_canopy(300, 300)

    # Create a dense cluster ('Gucha') where 5 circular pests touch each other
    # forming a single connected component
    fused_cluster = np.zeros((300, 300), dtype=np.uint8)
    centers = [(130, 140), (144, 140), (158, 140), (137, 152), (151, 152)]
    radius = 7

    for cx, cy in centers:
        cv2.circle(fused_cluster, (cx, cy), radius, 255, -1)

    # Verify that before watershed, connectedComponents sees ONLY 1 blob
    num_blobs, _ = cv2.connectedComponents(fused_cluster)
    assert num_blobs == 2  # Background + 1 unified cluster blob

    # Now process with SwarmDensityEngine
    res = engine.process_yolo_seg_masks(
        pest_masks=fused_cluster,
        leaf_mask=leaf,
        scientific_name="Aphis gossypii"
    )

    # Watershed should successfully separate the 5 touching circular peaks
    assert res.watershed_separated_count >= 4
    assert res.total_pest_count >= 4
    assert len(res.instances) >= 4
    # Check that ridge lines were generated
    assert np.sum(res.ridge_lines_mask > 0) > 0


def test_lisi_precision_and_dynamic_etl_predator_bonus():
    """Test 4: Verification of LISI calculation and dynamic predator adjustment."""
    engine = SwarmDensityEngine()
    leaf = np.zeros((200, 200), dtype=np.uint8)
    leaf[50:150, 50:150] = 255  # 10,000 pixels leaf area

    # 1,000 pixels pest colony (exactly 10.0% of leaf area)
    colony = np.zeros((200, 200), dtype=np.uint8)
    colony[50:150, 50:60] = 255

    # With 0 predators: Whitefly base ETL is 5.0 count or 12.0% LISI
    # If 12 insects are simulated:
    stacked_masks = np.zeros((12, 200, 200), dtype=np.uint8)
    for i in range(12):
        y = 60 + (i * 7)
        stacked_masks[i, y:y+5, 52:57] = 255

    res_no_predator = engine.process_yolo_seg_masks(
        pest_masks=stacked_masks,
        leaf_mask=leaf,
        scientific_name="Bemisia tabaci",
        beneficial_predator_count=0
    )

    assert abs(res_no_predator.lisi_colony_percent - 3.0) < 0.5  # 300 / 10000 = 3%
    assert res_no_predator.total_pest_count == 12
    # 12 >= 5.0 -> EMERGENCY_SPRAY_TRIGGERED
    assert res_no_predator.etl_status == "EMERGENCY_SPRAY_TRIGGERED"

    # Now add 3 beneficial Ladybird beetles preying on the cluster:
    res_with_predator = engine.process_yolo_seg_masks(
        pest_masks=stacked_masks,
        leaf_mask=leaf,
        scientific_name="Bemisia tabaci",
        beneficial_predator_count=3
    )

    # Adjusted ETL should scale up: 5.0 * (1 + 2.0 * (3 / 13)) = 5.0 * 1.46 = ~7.3
    assert res_with_predator.adjusted_etl_threshold > 5.0
    print(f"\nAdjusted ETL with 3 predators: {res_with_predator.adjusted_etl_threshold}")


if __name__ == "__main__":
    pytest.main([__file__, "-v"])
