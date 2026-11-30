from dataclasses import dataclass
from typing import Any

cv2: Any
try:
    import cv2
except ImportError:
    cv2 = None
import numpy as np

from sids_ai.core.config import Settings
from sids_ai.schemas import QualityBand, QualitySummary, ValidationReason


@dataclass(frozen=True)
class QualityMetrics:
    roi_brightness: float
    global_brightness: float
    roi_glare_ratio: float
    global_glare_ratio: float
    roi_blur_variance: float
    roi_edge_density: float


@dataclass(frozen=True)
class QualityAssessment:
    valid: bool
    reason: ValidationReason | None
    insect_candidate: bool
    summary: QualitySummary


def _extract_center_roi(gray: np.ndarray, width_ratio: float, height_ratio: float) -> np.ndarray:
    """Return the centered ROI slice used to focus quality checks on the subject area."""
    height, width = gray.shape[:2]
    roi_width = max(1, min(width, round(width * width_ratio)))
    roi_height = max(1, min(height, round(height * height_ratio)))
    roi_x = (width - roi_width) // 2
    roi_y = (height - roi_height) // 2
    return gray[roi_y : roi_y + roi_height, roi_x : roi_x + roi_width]


def compute_quality_metrics(rgb: np.ndarray, settings: Settings) -> QualityMetrics:
    """Compute center-ROI quality metrics along with lighter global exposure sanity guards."""
    if cv2 is not None:
        gray = cv2.cvtColor(rgb, cv2.COLOR_RGB2GRAY)
        roi_gray = _extract_center_roi(gray, settings.roi_width_ratio, settings.roi_height_ratio)
        roi_blur_variance = float(cv2.Laplacian(roi_gray, cv2.CV_64F).var())
        edges = cv2.Canny(roi_gray, 70, 160)
        roi_edge_density = float(np.count_nonzero(edges) / edges.size)
    else:
        gray = np.dot(rgb[..., :3], [0.2989, 0.5870, 0.1140]).astype(np.float64)
        roi_gray = _extract_center_roi(gray, settings.roi_width_ratio, settings.roi_height_ratio)
        from scipy.ndimage import laplace  # type: ignore[import-untyped]

        roi_blur_variance = float(laplace(roi_gray).var())
        if min(roi_gray.shape[:2]) < 2:
            roi_edge_density = 0.0
        else:
            gy, gx = np.gradient(roi_gray)
            grad = np.hypot(gx, gy)
            roi_edge_density = float(np.count_nonzero(grad > 30) / grad.size)

    return QualityMetrics(
        roi_brightness=float(roi_gray.mean()),
        global_brightness=float(gray.mean()),
        roi_glare_ratio=float(np.count_nonzero(roi_gray >= settings.glare_pixel_threshold) / roi_gray.size),
        global_glare_ratio=float(np.count_nonzero(gray >= settings.glare_pixel_threshold) / gray.size),
        roi_blur_variance=roi_blur_variance,
        roi_edge_density=roi_edge_density,
    )


def assess_quality(rgb: np.ndarray, settings: Settings) -> QualityAssessment:
    """Assess exposure, clipped glare, sharpness, and edge density inside the center 70%x55% ROI."""
    metrics = compute_quality_metrics(rgb, settings)
    insect_candidate = (
        settings.candidate_edge_density_min
        <= metrics.roi_edge_density
        <= settings.candidate_edge_density_max
    )

    dark_guard = min(settings.global_dark_mean, settings.dark_mean)
    bright_guard = max(settings.global_bright_mean, settings.bright_mean)
    too_dark = metrics.roi_brightness < settings.dark_mean or metrics.global_brightness < dark_guard
    too_bright = (
        metrics.roi_brightness > settings.bright_mean
        or metrics.global_brightness > bright_guard
        or metrics.roi_glare_ratio > settings.max_glare_ratio
        or metrics.global_glare_ratio > settings.global_max_glare_ratio
    )

    brightness_band = QualityBand.OK
    blur_band = QualityBand.OK
    reason: ValidationReason | None = None
    if too_dark:
        brightness_band = QualityBand.LOW
        reason = ValidationReason.TOO_DARK
    elif too_bright:
        brightness_band = QualityBand.HIGH
        reason = ValidationReason.TOO_BRIGHT
    elif metrics.roi_edge_density < settings.candidate_edge_density_min:
        reason = ValidationReason.SUBJECT_TOO_SMALL
    elif metrics.roi_edge_density > settings.candidate_edge_density_max:
        reason = ValidationReason.NO_INSECT_CANDIDATE
    elif metrics.roi_blur_variance < settings.blur_variance_min:
        blur_band = QualityBand.LOW
        reason = ValidationReason.TOO_BLURRY

    return QualityAssessment(
        valid=reason is None,
        reason=reason,
        insect_candidate=insect_candidate,
        summary=QualitySummary(
            brightness=brightness_band,
            blur=blur_band,
            subjectSize=(
                QualityBand.OK
                if insect_candidate
                else QualityBand.LOW
                if metrics.roi_edge_density < settings.candidate_edge_density_min
                else QualityBand.UNKNOWN
            ),
        ),
    )
