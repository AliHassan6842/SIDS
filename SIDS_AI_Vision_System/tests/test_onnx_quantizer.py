"""
Unit Tests for SIDS AI Vision System - Edge Quantization & ONNX Pipeline
========================================================================
Validates:
  1. PyTorch dynamic quantization (torch.ao.quantization.quantize_dynamic).
  2. ONNX export with dynamic batch axes ('batch_size', 3, 384, 384) at opset 17.
  3. Dynamic INT8 quantization via ONNX Runtime.
  4. Model binary size reduction factor computation.
  5. High-precision numeric parity (Cosine Similarity > 0.99, Max Error, RMSE).
  6. Per-channel quantization error and SNR (dB) decomposition.
  7. Peak RSS RAM profiling and strict <45MB mobile RAM limit validation.
  8. End-to-end pipeline execution on TriComponentSegmenter and Distilled Student.

Language: English
Author: SIDS Edge Quantization & ONNX Specialist
"""

from __future__ import annotations

import shutil
import sys
import tempfile
import unittest
from pathlib import Path

import numpy as np
import onnx
import onnxruntime as ort
import torch
import torch.nn as nn

# Ensure project root is in sys.path
PROJECT_ROOT = Path(__file__).resolve().parent.parent
if str(PROJECT_ROOT) not in sys.path:
    sys.path.insert(0, str(PROJECT_ROOT))

from core.onnx_quantizer import (
    COSINE_SIMILARITY_TARGET,
    DEFAULT_INPUT_SHAPE,
    DEFAULT_OPSET_VERSION,
    MAX_MOBILE_RAM_MB,
    EdgeONNXQuantizer,
    MemoryProfileReport,
    NumericParityReport,
    PerChannelErrorReport,
    QuantizationPipelineResult,
    QuantizationSizeReport,
    check_numeric_parity,
    export_to_onnx,
    profile_rss_ram,
    quantize_dynamic_onnx,
    quantize_dynamic_pytorch,
    YOLOSegmentationEdgeModel,
)
from core.tri_segmenter import TriComponentSegmenter


class ToyMobileNetBackbone(nn.Module):
    """Simple dual-layer module for rapid unit testing of Conv and Linear quantization."""

    def __init__(self, num_classes: int = 5) -> None:
        super().__init__()
        self.conv = nn.Conv2d(3, 8, kernel_size=3, stride=2, padding=1)
        self.pool = nn.AdaptiveAvgPool2d((1, 1))
        self.fc = nn.Linear(8, num_classes)

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        feat = self.conv(x)
        feat = self.pool(feat)
        feat = torch.flatten(feat, 1)
        return self.fc(feat)


class TestEdgeONNXQuantizer(unittest.TestCase):
    """Comprehensive test harness for Edge Quantization & ONNX Engine."""

    def setUp(self) -> None:
        self.temp_dir = Path(tempfile.mkdtemp(prefix="sids_quant_test_"))
        self.quantizer = EdgeONNXQuantizer(
            opset_version=17,
            default_input_shape=(1, 3, 384, 384),
            max_mobile_ram_mb=45.0,
            cosine_threshold=0.99,
        )

    def tearDown(self) -> None:
        if self.temp_dir.exists():
            shutil.rmtree(self.temp_dir, ignore_errors=True)

    # -------------------------------------------------------------------------
    # Test 1: PyTorch Dynamic Quantization
    # -------------------------------------------------------------------------
    def test_pytorch_dynamic_quantization(self) -> None:
        model = ToyMobileNetBackbone().eval()
        quantized = self.quantizer.quantize_pytorch_dynamic(model)
        self.assertIsNotNone(quantized)

        x = torch.randn(1, 3, 384, 384)
        with torch.no_grad():
            out_fp32 = model(x)
            out_int8 = quantized(x)

        self.assertEqual(out_fp32.shape, out_int8.shape)
        cos_sim = torch.nn.functional.cosine_similarity(
            out_fp32.flatten(), out_int8.flatten(), dim=0
        ).item()
        self.assertGreaterEqual(cos_sim, 0.99, f"PyTorch quantization cosine similarity {cos_sim} < 0.99")

    # -------------------------------------------------------------------------
    # Test 2: ONNX Export with Dynamic Batch Axes at Opset 17
    # -------------------------------------------------------------------------
    def test_onnx_export_dynamic_batch_opset17(self) -> None:
        model = ToyMobileNetBackbone().eval()
        onnx_file = self.temp_dir / "toy_model.onnx"

        exported_path = self.quantizer.export_onnx(
            model=model,
            output_path=onnx_file,
            input_shape=(1, 3, 384, 384),
            input_name="image",
            output_name="logits",
            dynamic_batch=True,
            opset_version=17,
        )
        self.assertTrue(exported_path.is_file())

        # Verify ONNX structure and opset version
        onnx_model = onnx.load(str(exported_path))
        onnx.checker.check_model(onnx_model)
        self.assertEqual(onnx_model.opset_import[0].version, 17)

        # Verify ONNX Runtime can execute with dynamic batch sizes (batch=1 and batch=3)
        sess = ort.InferenceSession(str(exported_path), providers=["CPUExecutionProvider"])
        in_name = sess.get_inputs()[0].name
        self.assertEqual(in_name, "image")

        out_b1 = sess.run(None, {in_name: np.random.randn(1, 3, 384, 384).astype(np.float32)})[0]
        self.assertEqual(out_b1.shape, (1, 5))

        out_b3 = sess.run(None, {in_name: np.random.randn(3, 384, 384, 384).astype(np.float32)[:, :3]})[0]
        self.assertEqual(out_b3.shape, (3, 5))

    # -------------------------------------------------------------------------
    # Test 3: ONNX Runtime Dynamic INT8 Quantization
    # -------------------------------------------------------------------------
    def test_onnx_runtime_dynamic_quantization(self) -> None:
        model = ToyMobileNetBackbone().eval()
        fp32_path = self.temp_dir / "toy_fp32.onnx"
        int8_path = self.temp_dir / "toy_int8.onnx"

        self.quantizer.export_onnx(model, fp32_path, input_shape=(1, 3, 384, 384))
        self.quantizer.quantize_onnx_dynamic(fp32_path, int8_path)

        self.assertTrue(int8_path.is_file())
        int8_model = onnx.load(str(int8_path))
        onnx.checker.check_model(int8_model)

        # Run inference on quantized ONNX
        sess = ort.InferenceSession(str(int8_path), providers=["CPUExecutionProvider"])
        in_name = sess.get_inputs()[0].name
        out = sess.run(None, {in_name: np.random.randn(1, 3, 384, 384).astype(np.float32)})[0]
        self.assertEqual(out.shape, (1, 5))

    # -------------------------------------------------------------------------
    # Test 4: Size Reduction Metric Calculations
    # -------------------------------------------------------------------------
    def test_size_reduction_computation(self) -> None:
        report = self.quantizer.compute_size_reduction(
            fp32_target=4_000_000,
            int8_target=1_000_000,
        )
        self.assertAlmostEqual(report.reduction_factor, 4.0, places=2)
        self.assertAlmostEqual(report.reduction_percentage, 75.0, places=1)
        self.assertIn("Reduction: 4.00x", report.summary())

    # -------------------------------------------------------------------------
    # Test 5: Numerical Parity Validation (>0.99 Cosine Sim Target)
    # -------------------------------------------------------------------------
    def test_numeric_parity_evaluation(self) -> None:
        model = ToyMobileNetBackbone().eval()
        fp32_path = self.temp_dir / "parity_fp32.onnx"
        int8_path = self.temp_dir / "parity_int8.onnx"

        self.quantizer.export_onnx(model, fp32_path)
        self.quantizer.quantize_onnx_dynamic(fp32_path, int8_path)

        parity = self.quantizer.evaluate_numeric_parity(
            fp32_model=fp32_path,
            int8_model=int8_path,
            test_input=torch.randn(1, 3, 384, 384),
            cosine_threshold=0.99,
        )

        self.assertTrue(parity.passed_parity)
        self.assertGreaterEqual(parity.cosine_similarity, 0.99)
        self.assertLess(parity.max_absolute_error, 0.5)
        self.assertIn("PASSED", parity.summary())

    # -------------------------------------------------------------------------
    # Test 6: Per-Channel Quantization Error Decomposition
    # -------------------------------------------------------------------------
    def test_per_channel_error_decomposition(self) -> None:
        ref = np.array([[1.0, 2.0, 3.0], [4.0, 5.0, 6.0]], dtype=np.float32)
        quant = np.array([[1.01, 1.99, 3.05], [3.98, 5.02, 5.90]], dtype=np.float32)

        report = self.quantizer.evaluate_per_channel_error(ref, quant)
        self.assertEqual(report.num_channels, 3)
        self.assertEqual(len(report.per_channel_mse), 3)
        self.assertEqual(len(report.per_channel_snr_db), 3)
        self.assertGreater(report.mean_snr_db, 20.0)
        self.assertEqual(report.worst_channel_index, 2)  # Diff is 0.10 on channel 2

    # -------------------------------------------------------------------------
    # Test 7: Mobile Memory Profiling (<45MB SLA)
    # -------------------------------------------------------------------------
    def test_memory_profiling_mobile_compliance(self) -> None:
        model = ToyMobileNetBackbone().eval()
        report = self.quantizer.profile_memory_footprint(
            model=model,
            input_tensor=torch.randn(1, 3, 384, 384),
            num_iterations=3,
            limit_mb=45.0,
        )
        self.assertIsInstance(report, MemoryProfileReport)
        self.assertTrue(report.is_compliant, f"Working set memory {report.delta_rss_mb}MB exceeded 45MB")
        self.assertLessEqual(report.delta_rss_mb, 45.0)
        self.assertIn("COMPLIANT", report.summary())

    # -------------------------------------------------------------------------
    # Test 8: Full Pipeline on TriComponentSegmenter
    # -------------------------------------------------------------------------
    def test_tri_segmenter_full_pipeline(self) -> None:
        segmenter = TriComponentSegmenter().eval()
        out_sub_dir = self.temp_dir / "tri_segmenter_run"

        result = self.quantizer.run_full_pipeline(
            model_or_path=segmenter,
            output_dir=out_sub_dir,
            model_name="sids_tri_segmenter",
            input_shape=(1, 3, 384, 384),
        )

        self.assertIsInstance(result, QuantizationPipelineResult)
        self.assertTrue(result.success)
        self.assertTrue(result.fp32_onnx_path.is_file())
        self.assertTrue(result.int8_onnx_path.is_file())
        self.assertTrue(result.numeric_parity_report.passed_parity)
        self.assertGreaterEqual(result.numeric_parity_report.cosine_similarity, 0.99)
        self.assertTrue(result.memory_report.is_compliant)
        self.assertEqual(result.per_channel_error_report.num_channels, 3)

    # -------------------------------------------------------------------------
    # Test 9: Distilled Student YOLO-Nano / MobileNetV3 Checkpoint
    # -------------------------------------------------------------------------
    def test_distilled_student_checkpoint(self) -> None:
        checkpoint_path = PROJECT_ROOT / "colab" / "sids_distilled_yolo_nano.pt"
        if not checkpoint_path.is_file():
            self.skipTest(f"Distilled checkpoint not present at {checkpoint_path}")

        out_sub_dir = self.temp_dir / "student_distilled_run"
        result = self.quantizer.run_full_pipeline(
            model_or_path=checkpoint_path,
            output_dir=out_sub_dir,
            model_name="sids_distilled_student",
            input_shape=(1, 3, 384, 384),
        )

        self.assertTrue(result.success)
        self.assertGreaterEqual(result.numeric_parity_report.cosine_similarity, 0.99)
        self.assertGreater(result.size_report_onnx.reduction_factor, 2.5)  # Expected ~3.44x
        self.assertTrue(result.memory_report.is_compliant)
        self.assertIn(result.per_channel_error_report.num_channels, (21, 22))

    # -------------------------------------------------------------------------
    # Test 10: YOLO Instance Segmentation Multi-Output ONNX Export (Opset 17)
    # -------------------------------------------------------------------------
    def test_yolo_instance_segmentation_onnx_export_opset17(self) -> None:
        """Validates multi-output export (detection boxes/coeffs + proto-masks) at opset 17 with dynamic batch."""
        model = YOLOSegmentationEdgeModel(num_classes=21, num_masks=32).eval()
        onnx_file = self.temp_dir / "yolo_seg_test.onnx"

        exported_path = self.quantizer.export_onnx(
            model=model,
            output_path=onnx_file,
            input_shape=(1, 3, 384, 384),
            input_name="images",
            output_names=["output0", "output1"],
            dynamic_batch=True,
            opset_version=17,
        )
        self.assertTrue(exported_path.is_file())

        # Verify ONNX structure and opset version
        onnx_model = onnx.load(str(exported_path))
        onnx.checker.check_model(onnx_model)
        self.assertEqual(onnx_model.opset_import[0].version, 17)
        self.assertEqual(len(onnx_model.graph.output), 2)
        out_names = [o.name for o in onnx_model.graph.output]
        self.assertIn("output0", out_names)
        self.assertIn("output1", out_names)

        # Execute dynamic batch 1 and batch 3
        sess = ort.InferenceSession(str(exported_path), providers=["CPUExecutionProvider"])
        in_name = sess.get_inputs()[0].name
        self.assertEqual(in_name, "images")

        res_b1 = sess.run(None, {in_name: np.random.randn(1, 3, 384, 384).astype(np.float32)})
        self.assertEqual(len(res_b1), 2)
        self.assertEqual(res_b1[0].shape, (1, 144, 57))  # 4 bbox + 21 class + 32 mask coeffs
        self.assertEqual(res_b1[1].shape, (1, 32, 96, 96)) # 32 prototype masks

        res_b3 = sess.run(None, {in_name: np.random.randn(3, 3, 384, 384).astype(np.float32)})
        self.assertEqual(res_b3[0].shape, (3, 144, 57))
        self.assertEqual(res_b3[1].shape, (3, 32, 96, 96))

    # -------------------------------------------------------------------------
    # Test 11: YOLO Instance Segmentation INT8 Numerical Parity (>0.99 Target)
    # -------------------------------------------------------------------------
    def test_yolo_instance_segmentation_int8_quantization_and_parity(self) -> None:
        """Verifies INT8 dynamic quantization preserves Cosine Similarity > 0.99 on BOTH box logits and proto-masks."""
        model = YOLOSegmentationEdgeModel(num_classes=21, num_masks=32).eval()
        fp32_path = self.temp_dir / "yolo_seg_fp32.onnx"
        int8_path = self.temp_dir / "yolo_seg_int8.onnx"

        self.quantizer.export_onnx(model, fp32_path, output_names=["output0", "output1"])
        self.quantizer.quantize_onnx_dynamic(fp32_path, int8_path)

        parity = self.quantizer.evaluate_numeric_parity(
            fp32_model=fp32_path,
            int8_model=int8_path,
            test_input=torch.randn(1, 3, 384, 384),
            cosine_threshold=0.99,
        )

        self.assertTrue(parity.passed_parity)
        self.assertGreaterEqual(parity.cosine_similarity, 0.99)
        self.assertGreaterEqual(parity.boxes_cosine_similarity, 0.99)
        self.assertGreaterEqual(parity.proto_cosine_similarity, 0.99)
        self.assertTrue(any("output0" in k for k in parity.head_reports), f"Missing output0 in {parity.head_reports.keys()}")
        self.assertTrue(any("output1" in k for k in parity.head_reports), f"Missing output1 in {parity.head_reports.keys()}")
        self.assertIn("PASSED", parity.summary())

    # -------------------------------------------------------------------------
    # Test 12: YOLO Instance Segmentation Mobile RAM Footprint (<45MB SLA)
    # -------------------------------------------------------------------------
    def test_yolo_instance_segmentation_mobile_ram_budget(self) -> None:
        """Validates that multi-head segmentation working memory strictly obeys <45.0MB mobile limit."""
        model = YOLOSegmentationEdgeModel(num_classes=21, num_masks=32).eval()
        report = self.quantizer.profile_memory_footprint(
            model=model,
            input_tensor=torch.randn(1, 3, 384, 384),
            num_iterations=5,
            limit_mb=45.0,
        )
        self.assertIsInstance(report, MemoryProfileReport)
        self.assertTrue(report.is_compliant, f"Working memory {report.delta_rss_mb:.2f}MB exceeded 45.0MB")
        self.assertLessEqual(report.delta_rss_mb, 45.0)

    # -------------------------------------------------------------------------
    # Test 13: Instance Mask Postprocessing Formulation
    # -------------------------------------------------------------------------
    def test_yolo_instance_segmentation_mask_postprocessing(self) -> None:
        """Verifies matrix multiplication linear combination between mask coeffs and prototype masks."""
        model = YOLOSegmentationEdgeModel(num_classes=21, num_masks=32).eval()
        x = torch.randn(2, 3, 384, 384)
        det, proto = model(x)

        # Force high confidence on one prediction to test mask generation
        det[:, 0, 4] = 10.0  # Class 0 high logit
        results = model.postprocess_instance_masks(det, proto, conf_threshold=0.25)
        self.assertEqual(len(results), 2)
        for res in results:
            self.assertIn("boxes", res)
            self.assertIn("masks", res)
            self.assertIn("scores", res)
            self.assertIn("classes", res)
            self.assertEqual(res["masks"].shape[1:], (96, 96))
            # Binary mask probability range [0, 1]
            self.assertTrue((res["masks"] >= 0.0).all())
            self.assertTrue((res["masks"] <= 1.0).all())


if __name__ == "__main__":
    unittest.main(verbosity=2)
