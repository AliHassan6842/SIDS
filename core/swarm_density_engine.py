"""
SIDS Core Module: Swarm Density & Instance Masking Engine
===========================================================
Module: core/swarm_density_engine.py
Author: SIDS AI Research & Engineering Team (Subagent: pest_cluster_specialist)

Target:
  Strictly operates on MASKING (Instance Segmentation) instead of standard bounding boxes.
  Solves the "Gucha" (dense cluster) problem where bounding boxes collapse under NMS.

Key Capabilities:
  1. Direct ingestion of YOLO-Seg instance masks (torch.Tensor, np.ndarray [N, H, W],
     binary [H, W], or list of polygon contours).
  2. Euclidean Distance Transform + Watershed Ridge Segmentation to isolate touching
     and fused micro-pests within multi-pest connected components.
  3. Extraction of separated instance masks, centroid coordinates, and separating ridge lines.
  4. Leaf Infestation Severity Index (LISI %) calculation on foliage mask.
  5. Economic Threshold Level (ETL) dynamic evaluation with beneficial insect gating.
"""

from __future__ import annotations

import math
from dataclasses import dataclass, field
from typing import Any, Dict, List, Optional, Sequence, Tuple, Union

import cv2
import numpy as np
import torch
import torch.nn.functional as F


@dataclass(frozen=True)
class PestInstanceMask:
    """Isolated single insect instance derived from instance segmentation or watershed."""
    instance_id: int
    centroid: Tuple[int, int]  # (x, y) pixel coordinates
    area_pixels: int
    contour: np.ndarray        # Polygon points [K, 1, 2]
    binary_mask: np.ndarray    # [H, W] uint8 (0 or 255)
    is_fused_cluster_component: bool = False


@dataclass(frozen=True)
class SwarmAnalysisResult:
    """Comprehensive analysis report from instance masking & swarm density evaluation."""
    total_pest_count: int
    discrete_instance_count: int
    watershed_separated_count: int
    leaf_area_pixels: int
    colony_area_pixels: int
    lisi_colony_percent: float
    composite_lisi_percent: float
    instances: List[PestInstanceMask]
    ridge_lines_mask: np.ndarray   # Separating boundary lines between touching pests
    aggregate_colony_mask: np.ndarray
    etl_status: str                # 'EMERGENCY_SPRAY_TRIGGERED' | 'MONITOR_SCOUTING_ALERT' | 'SUB_THRESHOLD_SAFE'
    adjusted_etl_threshold: float
    farmer_advice_urdu: str


class SwarmDensityEngine:
    """
    Core production engine for instance-mask-based pest analysis in dense swarms ('Gucha').
    Eliminates reliance on bounding boxes, preventing NMS collapse.
    """

    def __init__(
        self,
        min_pest_area: int = 6,
        watershed_distance_ratio: float = 0.20,
        watershed_kernel_size: int = 3,
    ) -> None:
        """
        Args:
            min_pest_area: Minimum pixel area to be considered a genuine insect (filters noise).
            watershed_distance_ratio: Peak threshold ratio on Euclidean distance transform.
            watershed_kernel_size: Window size for local peak extraction.
        """
        self.min_pest_area = min_pest_area
        self.watershed_distance_ratio = watershed_distance_ratio
        self.watershed_kernel_size = watershed_kernel_size

    def normalize_mask_input(
        self,
        masks: Union[np.ndarray, torch.Tensor, Sequence[np.ndarray]],
        target_shape: Optional[Tuple[int, int]] = None,
    ) -> np.ndarray:
        """
        Converts diverse YOLO-Seg mask formats into a canonical uint8 binary mask [H, W]:
          - YOLO-Seg masks.data: Tensor [N, H, W]
          - Numpy array [N, H, W] or [H, W]
          - List of polygon contours (masks.xy)
        """
        # Case A: Torch Tensor
        if isinstance(masks, torch.Tensor):
            arr = masks.detach().cpu().numpy()
            if arr.ndim == 3:  # [N, H, W]
                # Logical OR across all instances
                binary_mask = (np.sum(arr > 0.5, axis=0) > 0).astype(np.uint8) * 255
            elif arr.ndim == 2:  # [H, W]
                binary_mask = (arr > 0.5).astype(np.uint8) * 255
            else:
                raise ValueError(f"Unsupported torch mask dimensions: {arr.shape}")
            return binary_mask

        # Case B: Numpy Array
        if isinstance(masks, np.ndarray):
            if masks.ndim == 3:  # [N, H, W]
                binary_mask = (np.sum(masks > 0, axis=0) > 0).astype(np.uint8) * 255
            elif masks.ndim == 2:  # [H, W]
                binary_mask = (masks > 0).astype(np.uint8) * 255
            else:
                raise ValueError(f"Unsupported numpy mask dimensions: {masks.shape}")
            return binary_mask

        # Case C: List of Polygon Contours (e.g. YOLO-Seg masks.xy)
        if isinstance(masks, (list, tuple)):
            if target_shape is None:
                raise ValueError("target_shape (H, W) must be provided when passing polygon contours.")
            canvas = np.zeros(target_shape, dtype=np.uint8)
            for poly in masks:
                if len(poly) > 0:
                    pts = np.asarray(poly, dtype=np.int32).reshape((-1, 1, 2))
                    cv2.fillPoly(canvas, [pts], 255)
            return canvas

        raise TypeError(f"Unrecognized mask format: {type(masks)}")

    def separate_cluster_watershed(
        self,
        cluster_mask: np.ndarray,
        base_instance_id: int = 1,
    ) -> Tuple[List[PestInstanceMask], np.ndarray]:
        """
        Isolates individual insect instances from a multi-pest connected component ('Gucha')
        using Euclidean Distance Transform + Marker-Controlled Watershed on inverted relief.

        Returns:
            separated_instances: List of isolated PestInstanceMask objects.
            ridge_mask: Boundary lines separating touching insects inside the cluster.
        """
        h, w = cluster_mask.shape[:2]
        if np.sum(cluster_mask) == 0:
            return [], np.zeros((h, w), dtype=np.uint8)

        # 1. 2D Euclidean Distance Transform
        dist_transform = cv2.distanceTransform(cluster_mask, cv2.DIST_L2, 5)
        max_dist = float(dist_transform.max())

        if max_dist < 1.0:
            return [], np.zeros((h, w), dtype=np.uint8)

        # 2. Centroid Peak Extraction (Local Extrema via MaxPool2D)
        dist_tensor = torch.from_numpy(dist_transform).unsqueeze(0).unsqueeze(0)
        padding = self.watershed_kernel_size // 2
        pooled = F.max_pool2d(
            dist_tensor,
            kernel_size=self.watershed_kernel_size,
            stride=1,
            padding=padding,
        )

        threshold = max(0.5, float(self.watershed_distance_ratio * max_dist))
        peaks_tensor = (dist_tensor == pooled) & (dist_tensor >= threshold)
        peaks = peaks_tensor.squeeze().numpy()

        # 3. Connected Components on Centroid Peaks as Markers
        num_markers, markers = cv2.connectedComponents(peaks.astype(np.uint8))

        # If only 1 peak or 0 peaks found, treat the component as a single instance
        if num_markers <= 2:
            contours, _ = cv2.findContours(cluster_mask, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
            if not contours:
                return [], np.zeros((h, w), dtype=np.uint8)
            cnt = max(contours, key=cv2.contourArea)
            m = cv2.moments(cnt)
            cx = int(m["m10"] / (m["m00"] + 1e-5))
            cy = int(m["m01"] / (m["m00"] + 1e-5))
            instance = PestInstanceMask(
                instance_id=base_instance_id,
                centroid=(cx, cy),
                area_pixels=int(cv2.contourArea(cnt)),
                contour=cnt,
                binary_mask=cluster_mask.copy(),
                is_fused_cluster_component=False,
            )
            return [instance], np.zeros((h, w), dtype=np.uint8)

        # 4. Marker Configuration for OpenCV Watershed:
        # Markers definition:
        #   - Definite Background outside cluster: 1
        #   - Unknown region inside cluster (to be flooded): 0
        #   - Seed peaks: 2, 3, 4, ...
        markers = markers + 1
        markers[(cluster_mask == 255) & (peaks == False)] = 0
        markers[cluster_mask == 0] = 1

        # 5. Topographic Relief: Inverted Normalized Distance Transform
        inv_dist = 255 - cv2.normalize(dist_transform, None, 0, 255, cv2.NORM_MINMAX).astype(np.uint8)
        relief_bgr = cv2.cvtColor(inv_dist, cv2.COLOR_GRAY2BGR)
        cv2.watershed(relief_bgr, markers)

        # 6. Extract Internal Watershed Separating Ridges (marked as -1 inside cluster)
        ridge_mask = np.zeros((h, w), dtype=np.uint8)
        ridge_mask[(markers == -1) & (cluster_mask == 255)] = 255

        # 7. Build Individual Instance Masks & Contours
        instances: List[PestInstanceMask] = []
        unique_labels = np.unique(markers)

        current_id = base_instance_id
        for lbl in unique_labels:
            if lbl <= 1:  # -1 is boundary ridge, 0 is unflooded, 1 is background
                continue
            instance_binary = np.zeros((h, w), dtype=np.uint8)
            instance_binary[markers == lbl] = 255

            area = int(np.sum(instance_binary > 0))
            if area < self.min_pest_area:
                continue

            cnts, _ = cv2.findContours(instance_binary, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
            if not cnts:
                continue
            cnt = max(cnts, key=cv2.contourArea)
            m = cv2.moments(cnt)
            cx = int(m["m10"] / (m["m00"] + 1e-5))
            cy = int(m["m01"] / (m["m00"] + 1e-5))

            instances.append(
                PestInstanceMask(
                    instance_id=current_id,
                    centroid=(cx, cy),
                    area_pixels=area,
                    contour=cnt,
                    binary_mask=instance_binary,
                    is_fused_cluster_component=True,
                )
            )
            current_id += 1

        return instances, ridge_mask

    def process_yolo_seg_masks(
        self,
        pest_masks: Union[np.ndarray, torch.Tensor, Sequence[np.ndarray]],
        leaf_mask: np.ndarray,
        target_shape: Optional[Tuple[int, int]] = None,
        scientific_name: str = "Bemisia tabaci",
        beneficial_predator_count: int = 0,
        damage_mask: Optional[np.ndarray] = None,
    ) -> SwarmAnalysisResult:
        """
        Primary execution entrypoint:
          1. Ingests YOLO-Seg instance masks / contours.
          2. Runs connected components to identify which masks are fused clusters.
          3. Applies Watershed Ridge Segmentation to isolate touching organisms.
          4. Computes rigorous Leaf Infestation Severity Index (LISI %).
          5. Synthesizes Dynamic Economic Threshold Level (ETL) advisory.
        """
        # 1. Standardize mask to [H, W] canonical binary format
        canonical_pest_mask = self.normalize_mask_input(pest_masks, target_shape=leaf_mask.shape)
        h, w = leaf_mask.shape[:2]

        # Ensure leaf mask is uint8 binary
        canonical_leaf = (leaf_mask > 0).astype(np.uint8) * 255
        leaf_area = int(np.sum(canonical_leaf > 0))

        if leaf_area == 0:
            return SwarmAnalysisResult(
                total_pest_count=0,
                discrete_instance_count=0,
                watershed_separated_count=0,
                leaf_area_pixels=0,
                colony_area_pixels=0,
                lisi_colony_percent=0.0,
                composite_lisi_percent=0.0,
                instances=[],
                ridge_lines_mask=np.zeros((h, w), dtype=np.uint8),
                aggregate_colony_mask=canonical_pest_mask,
                etl_status="INVALID_LEAF",
                adjusted_etl_threshold=0.0,
                farmer_advice_urdu="Patta detect nahi hua.",
            )

        # 2. Infestation Coverage on Leaf Canopy
        colony_on_leaf = cv2.bitwise_and(canonical_pest_mask, canonical_pest_mask, mask=canonical_leaf)
        colony_area = int(np.sum(colony_on_leaf > 0))
        lisi_colony = float((colony_area / leaf_area) * 100.0)

        # Tissue damage index (chlorosis/necrosis)
        if damage_mask is not None:
            damage_on_leaf = cv2.bitwise_and(damage_mask, damage_mask, mask=canonical_leaf)
            damage_area = int(np.sum(damage_on_leaf > 0))
            lisi_damage = float((damage_area / leaf_area) * 100.0)
        else:
            lisi_damage = 0.0

        composite_lisi = float(0.65 * lisi_colony + 0.35 * lisi_damage)

        # 3. Identify Connected Components in Pest Mask (Separate isolated pests vs fused clusters)
        num_labels, labels, stats, centroids = cv2.connectedComponentsWithStats(canonical_pest_mask)

        all_instances: List[PestInstanceMask] = []
        global_ridge_mask = np.zeros((h, w), dtype=np.uint8)
        discrete_count = 0
        watershed_count = 0

        current_instance_id = 1
        for i in range(1, num_labels):
            comp_area = stats[i, cv2.CC_STAT_AREA]
            if comp_area < self.min_pest_area:
                continue

            comp_mask = np.zeros((h, w), dtype=np.uint8)
            comp_mask[labels == i] = 255

            # Decision: Is this a single solitary pest or a multi-pest cluster?
            # A typical aphid/whitefly is roughly 30 to 120 pixels at standard resolution.
            # If area is larger, or morphology indicates multiple maxima, route to watershed.
            dist = cv2.distanceTransform(comp_mask, cv2.DIST_L2, 5)
            # Count local peaks in this component
            t_dist = torch.from_numpy(dist).unsqueeze(0).unsqueeze(0)
            p_dist = F.max_pool2d(t_dist, kernel_size=self.watershed_kernel_size, stride=1, padding=self.watershed_kernel_size // 2)
            local_peaks = ((t_dist == p_dist) & (t_dist >= self.watershed_distance_ratio * dist.max())).squeeze().numpy()
            n_peaks = int(np.sum(local_peaks))

            if n_peaks > 1 or comp_area > 200:
                # Multi-pest cluster ('Gucha'): Execute Watershed Ridge Separation
                sep_instances, ridges = self.separate_cluster_watershed(comp_mask, base_instance_id=current_instance_id)
                all_instances.extend(sep_instances)
                global_ridge_mask = cv2.bitwise_or(global_ridge_mask, ridges)
                if len(sep_instances) > 1:
                    watershed_count += len(sep_instances)
                else:
                    discrete_count += len(sep_instances)
                current_instance_id += len(sep_instances)
            else:
                # Single isolated pest
                cnts, _ = cv2.findContours(comp_mask, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
                if cnts:
                    cnt = max(cnts, key=cv2.contourArea)
                    m = cv2.moments(cnt)
                    cx = int(m["m10"] / (m["m00"] + 1e-5))
                    cy = int(m["m01"] / (m["m00"] + 1e-5))
                    all_instances.append(
                        PestInstanceMask(
                            instance_id=current_instance_id,
                            centroid=(cx, cy),
                            area_pixels=comp_area,
                            contour=cnt,
                            binary_mask=comp_mask,
                            is_fused_cluster_component=False,
                        )
                    )
                    discrete_count += 1
                    current_instance_id += 1

        total_count = len(all_instances)

        # 4. Dynamic Agronomic ETL Evaluation (FAO / IRAC Standards)
        base_etls = {
            "Bemisia tabaci": {"count_etl": 5.0, "lisi_etl": 12.0},      # Cotton Whitefly
            "Aphis gossypii": {"count_etl": 15.0, "lisi_etl": 15.0},     # Cotton Aphid
            "Tetranychus urticae": {"count_etl": 8.0, "lisi_etl": 8.0},  # Spider Mite
            "Thrips tabaci": {"count_etl": 6.0, "lisi_etl": 10.0},       # Cotton Thrips
        }
        spec_rules = base_etls.get(scientific_name, {"count_etl": 10.0, "lisi_etl": 15.0})

        # Predator Bonus: Predatory Ladybird Beetles raise the threshold dynamically
        predator_bonus = 2.0 * (beneficial_predator_count / (total_count + 1.0))
        adjusted_etl = spec_rules["count_etl"] * (1.0 + min(predator_bonus, 2.5))

        if total_count >= adjusted_etl or lisi_colony >= spec_rules["lisi_etl"]:
            etl_status = "EMERGENCY_SPRAY_TRIGGERED"
            urdu_advice = (
                f"Khatra! Shaded insect gucha detect hua hai ({total_count} keeray, "
                f"{round(lisi_colony, 1)}% patta mutasir). Fauri certified spray karein!"
            )
        elif total_count >= 0.5 * adjusted_etl or lisi_colony >= 0.5 * spec_rules["lisi_etl"]:
            etl_status = "MONITOR_SCOUTING_ALERT"
            urdu_advice = (
                f"Nigrani karein! Tadad nuqsan ki had ke qareeb hai ({total_count} keeray). "
                f"Agley 48 ghanton mein dobara check karein, abhi spray na karein."
            )
        else:
            etl_status = "SUB_THRESHOLD_SAFE"
            urdu_advice = (
                f"Tadad mehfooz hai ({total_count} keeray, {round(lisi_colony, 1)}% coverage). "
                f"Spray ki zaroorat nahi, paise bachayein."
            )

        return SwarmAnalysisResult(
            total_pest_count=total_count,
            discrete_instance_count=discrete_count,
            watershed_separated_count=watershed_count,
            leaf_area_pixels=leaf_area,
            colony_area_pixels=colony_area,
            lisi_colony_percent=round(lisi_colony, 2),
            composite_lisi_percent=round(composite_lisi, 2),
            instances=all_instances,
            ridge_lines_mask=global_ridge_mask,
            aggregate_colony_mask=canonical_pest_mask,
            etl_status=etl_status,
            adjusted_etl_threshold=round(adjusted_etl, 2),
            farmer_advice_urdu=urdu_advice,
        )
