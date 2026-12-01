from types import SimpleNamespace

import numpy as np

from sids_ai.insect.model import GeneralInsectClassifier, MultiCropClassifier, PestDetector


class CapturingModel:
    def __init__(self) -> None:
        self.sources: list[np.ndarray] = []

    def predict(self, *, source, **kwargs):
        del kwargs
        self.sources = source
        return [SimpleNamespace(boxes=[]) for _ in source]


class FixedBoxModel(CapturingModel):
    def predict(self, *, source, **kwargs):
        del kwargs
        self.sources = source
        box = SimpleNamespace(
            cls=SimpleNamespace(item=lambda: 0),
            conf=SimpleNamespace(item=lambda: 0.9),
            xyxy=[SimpleNamespace(tolist=lambda: [20.0, 10.0, 80.0, 40.0])],
        )
        return [SimpleNamespace(boxes=[box]), *[SimpleNamespace(boxes=[]) for _ in source[1:]]]


def test_detector_converts_decoder_rgb_to_ultralytics_bgr() -> None:
    runtime = PestDetector.__new__(PestDetector)
    runtime.manifest = SimpleNamespace(
        crop_classes={"rice": ["rice-leaf-roller"]},
        input_size=320,
        acceptance_threshold=0.66,
        classes={0: "rice-leaf-roller"},
        evaluation_summary={},
    )
    runtime._model = CapturingModel()
    rgb = np.array([[[10, 20, 30]]], dtype=np.uint8)

    assert runtime.identify(rgb, "rice") is None
    assert runtime._model.sources[0].tolist() == [[[30, 20, 10]]]
    assert runtime._model.sources[0].flags.c_contiguous


def test_detector_normalizes_portrait_orientation_and_maps_bbox_back() -> None:
    runtime = PestDetector.__new__(PestDetector)
    runtime.manifest = SimpleNamespace(
        crop_classes={"rice": ["rice-leaf-roller"]},
        input_size=320,
        acceptance_threshold=0.66,
        classes={0: "rice-leaf-roller"},
        evaluation_summary={"inference_views": "FULL_PLUS_CENTER_80_PERCENT"},
    )
    runtime._model = FixedBoxModel()
    rgb = np.zeros((100, 50, 3), dtype=np.uint8)
    rgb[0, 0] = [10, 20, 30]

    detection = runtime.identify(rgb, "rice")

    assert detection is not None
    assert runtime._model.sources[0].shape == (50, 100, 3)
    assert len(runtime._model.sources) == 2
    assert runtime._model.sources[0].flags.c_contiguous
    assert np.isclose(detection.prediction.bbox.x, 0.2)
    assert np.isclose(detection.prediction.bbox.y, 0.2)
    assert np.isclose(detection.prediction.bbox.width, 0.6)
    assert np.isclose(detection.prediction.bbox.height, 0.6)


def test_general_insect_classifier_preprocesses_without_torchvision() -> None:
    import torch

    runtime = GeneralInsectClassifier.__new__(GeneralInsectClassifier)
    runtime.manifest = SimpleNamespace(
        input_size=224,
        acceptance_threshold=0.96,
        classes={0: "beetle", 1: "grasshopper", 2: "mosquito", 3: "unknown-insect"},
    )
    runtime._device = torch.device("cpu")
    runtime._model = lambda tensor: torch.tensor([[0.0, 10.0, 0.0, 0.0]], dtype=torch.float32)

    rgb = np.full((300, 200, 3), 128, dtype=np.uint8)
    detection = runtime.identify(rgb)

    assert detection is not None
    assert detection.prediction.pestId == "grasshopper"
    assert detection.prediction.confidence > 0.99


def test_detector_enables_center_80_multiview_by_default_and_maps_crop_bbox() -> None:
    class SecondViewBoxModel:
        def __init__(self) -> None:
            self.sources: list[np.ndarray] = []

        def predict(self, *, source, **kwargs):
            del kwargs
            self.sources = source
            box = SimpleNamespace(
                cls=SimpleNamespace(item=lambda: 0),
                conf=SimpleNamespace(item=lambda: 0.88),
                xyxy=[SimpleNamespace(tolist=lambda: [10.0, 10.0, 50.0, 30.0])],
            )
            return [SimpleNamespace(boxes=[]), SimpleNamespace(boxes=[box])]

    runtime = PestDetector.__new__(PestDetector)
    runtime.manifest = SimpleNamespace(
        crop_classes={"rice": ["rice-leaf-roller"]},
        input_size=320,
        acceptance_threshold=0.66,
        classes={0: "rice-leaf-roller"},
        evaluation_summary={},
    )
    runtime._model = SecondViewBoxModel()
    rgb = np.zeros((100, 200, 3), dtype=np.uint8)

    detection = runtime.identify(rgb, "rice")

    assert detection is not None
    assert len(runtime._model.sources) == 2
    assert runtime._model.sources[1].shape == (80, 160, 3)
    # Center 80% crop offset is (20, 10); box [10, 10, 50, 30] -> [30, 20, 70, 40] on 200x100
    assert np.isclose(detection.prediction.bbox.x, 0.15)
    assert np.isclose(detection.prediction.bbox.y, 0.20)
    assert np.isclose(detection.prediction.bbox.width, 0.20)
    assert np.isclose(detection.prediction.bbox.height, 0.20)


def test_detector_respects_explicit_full_only_inference_views() -> None:
    runtime = PestDetector.__new__(PestDetector)
    runtime.manifest = SimpleNamespace(
        crop_classes={"rice": ["rice-leaf-roller"]},
        input_size=320,
        acceptance_threshold=0.66,
        classes={0: "rice-leaf-roller"},
        evaluation_summary={"inference_views": "FULL_ONLY"},
    )
    runtime._model = CapturingModel()
    rgb = np.zeros((100, 200, 3), dtype=np.uint8)

    assert runtime.identify(rgb, "rice") is None
    assert len(runtime._model.sources) == 1


def test_detector_matches_across_all_crops_when_crop_id_is_none() -> None:
    runtime = PestDetector.__new__(PestDetector)
    runtime.manifest = SimpleNamespace(
        crop_classes={"rice": ["rice-leaf-roller"], "cotton": ["cotton-whitefly"]},
        input_size=320,
        acceptance_threshold=0.66,
        classes={0: "rice-leaf-roller", 1: "cotton-whitefly"},
        evaluation_summary={},
    )
    runtime._model = FixedBoxModel()
    rgb = np.zeros((100, 100, 3), dtype=np.uint8)

    detection = runtime.identify(rgb, None, min_confidence=0.72)

    assert detection is not None
    assert detection.prediction.pestId == "rice-leaf-roller"
    assert runtime.identify(rgb, None, min_confidence=0.95) is None


def test_multicrop_classifier_filters_by_crop_and_blocks_healthy_foliage() -> None:
    class ProbsModel:
        def __init__(self, probs_vec: list[float]) -> None:
            self.probs_vec = probs_vec

        def predict(self, *, source, **kwargs):
            del source, kwargs
            return [SimpleNamespace(probs=SimpleNamespace(data=np.array(self.probs_vec, dtype=np.float32)))]

    runtime = MultiCropClassifier.__new__(MultiCropClassifier)
    runtime.manifest = SimpleNamespace(
        crop_classes={
            "cotton": ["cotton-whitefly", "pink-bollworm"],
            "tomato": ["tomato-early-blight"],
        },
        input_size=224,
        acceptance_threshold=0.60,
        classes={
            0: "cotton-whitefly",
            1: "pink-bollworm",
            2: "tomato-early-blight",
            3: "healthy-foliage",
        },
    )
    rgb = np.zeros((224, 224, 3), dtype=np.uint8)

    runtime._model = ProbsModel([0.85, 0.05, 0.05, 0.05])
    cotton_hit = runtime.identify(rgb, "cotton")
    assert cotton_hit is not None
    assert cotton_hit.prediction.pestId == "cotton-whitefly"
    assert runtime.identify(rgb, "tomato") is None

    general_hit = runtime.identify(rgb, None, min_confidence=0.72)
    assert general_hit is not None
    assert general_hit.prediction.pestId == "cotton-whitefly"

    runtime._model = ProbsModel([0.10, 0.05, 0.05, 0.80])
    assert runtime.identify(rgb, "cotton") is None
    assert runtime.identify(rgb, None) is None
