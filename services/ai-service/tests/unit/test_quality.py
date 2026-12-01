import numpy as np

from sids_ai.core.config import Settings
from sids_ai.image.quality import assess_quality
from sids_ai.schemas import ValidationReason


def test_dark_frame_is_rejected() -> None:
    result = assess_quality(np.zeros((320, 320, 3), dtype=np.uint8), Settings())
    assert result.reason is ValidationReason.TOO_DARK


def test_flat_frame_is_not_an_insect_candidate() -> None:
    result = assess_quality(np.full((320, 320, 3), 120, dtype=np.uint8), Settings(blur_variance_min=0))
    assert result.reason is ValidationReason.SUBJECT_TOO_SMALL
    assert not result.insect_candidate


def test_smooth_mid_exposure_frame_is_rejected_as_blurry() -> None:
    import cv2

    y, x = np.indices((320, 320))
    checkerboard = (((y // 32 + x // 32) % 2) * 255).astype(np.uint8)
    blurred = cv2.GaussianBlur(checkerboard, (0, 0), 3)
    rgb = np.repeat(blurred[:, :, np.newaxis], 3, axis=2)

    result = assess_quality(rgb, Settings())

    assert result.reason is ValidationReason.TOO_BLURRY
    assert not result.valid


def test_white_mesh_background_with_subject_is_accepted() -> None:
    import cv2

    mesh = np.full((480, 640, 3), 240, dtype=np.uint8)
    mesh[::14, :, :] = 185
    mesh[:, ::14, :] = 185
    cv2.ellipse(mesh, (320, 240), (36, 20), 20, 0, 360, (45, 55, 65), -1)

    result = assess_quality(mesh, Settings())

    assert result.valid
    assert result.reason is None


def test_washed_out_glare_roi_is_rejected_as_too_bright() -> None:
    import cv2

    frame = np.full((400, 400, 3), 150, dtype=np.uint8)
    cv2.rectangle(frame, (100, 120), (300, 280), (252, 252, 252), -1)
    cv2.circle(frame, (95, 200), 18, (40, 40, 40), -1)

    result = assess_quality(frame, Settings())

    assert result.reason is ValidationReason.TOO_BRIGHT
    assert not result.valid


def test_pitch_black_frame_with_center_spot_rejected_by_global_guard() -> None:
    frame = np.full((400, 400, 3), 5, dtype=np.uint8)
    frame[170:230, 170:230] = 240

    result = assess_quality(frame, Settings())

    assert result.reason is ValidationReason.TOO_DARK
    assert not result.valid


def test_sharp_center_subject_with_bokeh_border_is_accepted() -> None:
    import cv2

    y, x = np.indices((480, 640))
    bokeh = (((y // 40 + x // 40) % 2) * 80 + 80).astype(np.uint8)
    frame = cv2.GaussianBlur(np.repeat(bokeh[:, :, np.newaxis], 3, axis=2), (0, 0), 6)
    cv2.ellipse(frame, (320, 240), (65, 34), 0, 0, 360, (35, 35, 35), -1)
    for dx in range(-45, 46, 12):
        cv2.line(frame, (320 + dx, 210), (320 + dx, 270), (220, 220, 220), 2)
    for side in (-1, 1):
        for lx in (-35, 0, 35):
            cv2.line(frame, (320 + lx, 240 + side * 30), (320 + lx - 12, 240 + side * 62), (20, 20, 20), 2)

    result = assess_quality(frame, Settings())

    assert result.valid
    assert result.reason is None


def test_small_subject_inside_center_roi_passes_edge_density_check() -> None:
    import cv2

    frame = np.full((480, 640, 3), 145, dtype=np.uint8)
    for dx in range(-50, 51, 8):
        cv2.line(frame, (320 + dx, 210), (320 + dx, 270), (25, 25, 25), 2)
    for dy in range(-25, 26, 10):
        cv2.line(frame, (265, 240 + dy), (375, 240 + dy), (25, 25, 25), 2)

    result = assess_quality(frame, Settings())

    assert result.valid
    assert result.insect_candidate
