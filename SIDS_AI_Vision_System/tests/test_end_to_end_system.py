"""
SIDS AI Vision System - Multi-Round End-to-End System Verification Suite
========================================================================
Test Suite: tests/test_end_to_end_system.py

Executes 3 complete multi-round automated verification passes across all core subsystems:
1. Optical Physics Pre-processing Engine (glare, CLAHE shadow recovery, dew-drop circularity, blur)
2. Tri-Component Semantic Segmentation Engine (Background vs Leaf vs Insect)
3. Anti-NMS Swarm Density Engine (Centroid Peak Pooling + Watershed + LISI severity)
4. Agronomy Advisory Engine (FAO/IRAC certified active ingredients, knapsack calculator, weather safety)
5. English Voice TTS Advisory Engine (empiric audio scripts, Latin phonetics, offline acoustic fallback, edge cache)
6. Edge Quantization & ONNX Engine (INT8 dynamic quantization, cosine similarity >= 0.98)
7. VLM Consensus Auto-Annotator (dual-prompt consensus, YOLO annotation export)
8. Distilled Weights & SHA-256 Checksum Audit (sids_distilled_yolo_nano.pt)
9. Canonical JSON Schema Compliance (scan_result.json & farmer_khata.json)
"""

import hashlib
import json
import logging
import os
import sys
import time
import unittest
from pathlib import Path

import cv2
import numpy as np
import torch

BASE_DIR = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(BASE_DIR))

from core.agronomy_advisory_engine import AgronomyAdvisoryEngine, AgronomicAdvisory
from core.english_voice_tts import (
    AdvisoryPromptBuilder,
    EdgeAudioCache,
    EnglishVoiceAdvisoryEngine,
    ETLStatus,
    PhoneticTaxonGuide,
    SinusoidalAcousticSynthesizer,
)
from core.onnx_quantizer import EdgeONNXQuantizer
from core.optical_physics import FieldOpticalPhysicsNormalizer
from core.swarm_density_engine import AntiNMSSwarmDensityEngine, SwarmAnalysisResult
from core.tri_segmenter import (
    HierarchicalTaxonomicClassifier,
    SAHITiledInferenceEngine,
    TriComponentSegmenter,
    evaluate_leaf_health_and_damage,
    extract_3way_semantic_masks,
)
from data.vlm_consensus_annotator import VLMConsensusAnnotator

logging.basicConfig(level=logging.INFO, format="%(asctime)s [%(levelname)s] %(message)s")
logger = logging.getLogger("EndToEndVerification")


class TestSIDSEndToEndSystem(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.base_dir = BASE_DIR
        cls.colab_dir = cls.base_dir / "colab"
        cls.schema_dir = cls.base_dir / "schemas"
        cls.test_scratch = cls.base_dir / "tests" / "test_scratch_artifacts"
        cls.test_scratch.mkdir(parents=True, exist_ok=True)

        # Generate a realistic synthetic agricultural leaf test image with insects & glare
        h, w = 640, 640
        cls.test_img = np.full((h, w, 3), (35, 130, 50), dtype=np.uint8)  # Leaf green background
        # Specular glare patch
        cv2.circle(cls.test_img, (150, 150), 30, (255, 255, 255), -1)
        # Circular dew drop
        cv2.circle(cls.test_img, (400, 120), 12, (200, 220, 210), -1)
        # Clustered insects (whiteflies)
        cv2.circle(cls.test_img, (300, 320), 10, (240, 240, 220), -1)
        cv2.circle(cls.test_img, (315, 325), 9, (240, 240, 220), -1)
        cv2.circle(cls.test_img, (305, 340), 11, (240, 240, 220), -1)
        cv2.circle(cls.test_img, (325, 335), 8, (240, 240, 220), -1)

        cls.sample_img_path = cls.test_scratch / "synthetic_audit_leaf.jpg"
        cv2.imwrite(str(cls.sample_img_path), cls.test_img)

    # =========================================================================
    # ROUND 1: OPTICAL PHYSICS & TRI-COMPONENT SEGMENTATION
    # =========================================================================
    def test_01_optical_physics_glare_and_blur_pipeline(self):
        """Validates specular glare suppression, shadow CLAHE, dew-drop filtering, and blur check."""
        normalizer = FieldOpticalPhysicsNormalizer()
        
        # Test glare suppression & shadow recovery
        normalized_img, glare_mask = normalizer.normalize_glare_and_shadows(self.test_img)
        self.assertIsNotNone(normalized_img)
        self.assertEqual(normalized_img.shape, self.test_img.shape)
        self.assertTrue(np.count_nonzero(glare_mask) > 0, "Glare mask should identify specular glare.")

        # Test motion blur assessment
        blur_res = normalizer.evaluate_motion_blur(self.test_img)
        self.assertIsInstance(blur_res.variance, float)
        self.assertTrue(blur_res.is_sharp, "Sharp synthetic image must be flagged is_sharp=True.")

        # Test dew-drop discrimination
        dew_circle = np.array([
            [[400 + int(12 * np.cos(t)), 120 + int(12 * np.sin(t))]]
            for t in np.linspace(0, 2 * np.pi, 30)
        ], dtype=np.int32)
        gray = cv2.cvtColor(self.test_img, cv2.COLOR_BGR2GRAY)
        dew_res = normalizer.discriminate_dew_drop(dew_circle, gray)
        self.assertGreater(dew_res.circularity, 0.70)
        self.assertIn(dew_res.classification, ["ABIOTIC_WATER_DEW_DROP", "GENUINE_PEST_CANDIDATE"])

        # Test Camera Distance & Scale Gate (Close-Up vs Too-Far)
        dist_close = normalizer.evaluate_camera_distance_and_scale(self.test_img)
        self.assertEqual(dist_close.distance_regime, "CLOSE_UP_OPTIMAL")
        self.assertTrue(dist_close.can_resolve_micro_pests)

        far_img = np.full((640, 640, 3), (45, 45, 50), dtype=np.uint8)
        cv2.circle(far_img, (320, 320), 40, (35, 140, 45), -1)  # Tiny distant leaf (<5% of frame)
        dist_far = normalizer.evaluate_camera_distance_and_scale(far_img)
        self.assertEqual(dist_far.distance_regime, "TOO_FAR_FOR_MICRO_PEST")
        self.assertFalse(dist_far.can_resolve_micro_pests)

    def test_02_tri_component_segmentation(self):
        """Validates 3-way semantic segmentation (Background vs Leaf vs Insect), SAHI tiling, and non-inversion."""
        segmenter = TriComponentSegmenter().eval()
        
        # Run forward pass
        dummy_tensor = torch.randn(1, 3, 384, 384)
        with torch.no_grad():
            output = segmenter(dummy_tensor)

        self.assertEqual(output.shape, (1, 3, 384, 384))
        
        # Test leaf health and damage assessment
        leaf_mask = np.full((640, 640), 255, dtype=np.uint8)
        hsv_img = cv2.cvtColor(self.test_img, cv2.COLOR_BGR2HSV)
        damage_report = evaluate_leaf_health_and_damage(leaf_mask, hsv_img)
        self.assertGreaterEqual(damage_report.damage_percentage, 0.0)
        self.assertIn(
            damage_report.health_status,
            ["HEALTHY", "HEALTHY_LEAF_TISSUE", "MODERATE_CHLOROSIS", "SEVERE_FOLIAR_DAMAGE", "NO_LEAF_DETECTED"]
        )

        # Test non-inverting 3-way semantic mask extraction
        masks_3way = extract_3way_semantic_masks(self.test_img)
        insect_mask = masks_3way["insect_mask"]
        # Outer border MUST be 0 (not inverted!) and insect spots at (300, 320) MUST be 255
        self.assertEqual(int(insect_mask[0, 0]), 0, "Outer border must never be inverted into insect foreground!")
        self.assertEqual(int(insect_mask[320, 300]), 255, "Whitefly center must be segmented as foreground (255)!")

        # Test SAHI High-Res Tiler & Hierarchical Taxonomic Fallback
        sahi_engine = SAHITiledInferenceEngine(slice_size=384, overlap_ratio=0.20)
        sahi_res = sahi_engine.run_sliced_segmentation(self.test_img)
        self.assertGreaterEqual(sahi_res["num_sahi_tiles"], 4)
        self.assertGreaterEqual(sahi_res["total_merged_instances"], 1)

        hier_clf = HierarchicalTaxonomicClassifier(species_conf_threshold=0.70)
        tier2_res = hier_clf.resolve_hierarchical_prediction("Bemisia tabaci", 0.88, tier1_order_id=0)
        self.assertEqual(tier2_res["resolved_tier"], "TIER_2_EXACT_SPECIES")
        tier1_fallback = hier_clf.resolve_hierarchical_prediction("Bemisia tabaci", 0.55, tier1_order_id=0)
        self.assertEqual(tier1_fallback["resolved_tier"], "TIER_1_ORDER_FEEDING_GUILD_FALLBACK")

    # =========================================================================
    # ROUND 2: SWARM DENSITY & ZERO-HALLUCINATION AGRONOMY ADVISORY
    # =========================================================================
    def test_03_anti_nms_swarm_density_engine(self):
        """Validates Watershed and Centroid Peak Local Maxima Pooling on dense pest clusters."""
        density_evaluator = AntiNMSSwarmDensityEngine()
        
        # Create a realistic leaf mask
        leaf_mask = np.full((640, 640), 255, dtype=np.uint8)

        # Evaluate swarm
        result: SwarmAnalysisResult = density_evaluator.evaluate_swarm(
            image_bgr=self.test_img,
            leaf_mask=leaf_mask,
            beneficial_predators_present=0
        )

        self.assertIsInstance(result, SwarmAnalysisResult)
        self.assertIn(result.regime, [
            "DISPERSED_INDIVIDUALS", "DISPERSED_MACRO", "DENSE_COLONY_SWARM", "DENSE_MICRO_SWARM",
            "EXTREME_SUPER_SWARM", "DEGENERATE_FRAME"
        ])
        self.assertIsInstance(result.lisi_colony_severity_pct, float)
        # Verify the green leaf is NOT inverted into a >80% colony mask!
        self.assertLess(result.lisi_colony_severity_pct, 15.0, "Green leaf must never be inverted into colony mask!")
        self.assertIn(result.etl_status, [
            "SUB_THRESHOLD_SAFE", "MONITOR_SCOUTING_ALERT", "ACTION_TRIGGERED_CRITICAL",
            "EMERGENCY_SPRAY_TRIGGERED"
        ])

    def test_04_agronomy_advisory_zero_hallucination_and_knapsack(self):
        """Validates ETL gating, FAO certified formulas, knapsack tank calculations, and weather checks."""
        advisory_engine = AgronomyAdvisoryEngine()

        # Test Case A: Critical Cotton Whitefly (Breaches ETL)
        adv_critical = advisory_engine.evaluate(
            scientific_name="Bemisia tabaci",
            detected_count=12.0,
            leaf_coverage_percent=18.5,
            crop="cotton",
            farm_acres=2.0,
            tank_capacity_liters=20.0,
            wind_speed_kmh=8.0,
            rain_probability_pct=10.0
        )
        self.assertEqual(adv_critical.etl_status, "EMERGENCY_SPRAY_TRIGGERED")
        self.assertIsNotNone(adv_critical.recommended_active_ingredient)
        self.assertIn("Pyriproxyfen", adv_critical.recommended_active_ingredient)
        self.assertIsNotNone(adv_critical.knapsack_recipe)
        self.assertGreater(adv_critical.knapsack_recipe.number_of_tanks_required, 0)
        self.assertGreater(adv_critical.knapsack_recipe.dose_per_tank_ml_or_g, 0)

        # Test Case B: Beneficial Predator (Coccinella septempunctata)
        adv_beneficial = advisory_engine.evaluate(
            scientific_name="Coccinella septempunctata",
            detected_count=4.0,
            leaf_coverage_percent=2.0,
            crop="cotton",
            farm_acres=1.0,
            tank_capacity_liters=20.0,
            wind_speed_kmh=5.0,
            rain_probability_pct=5.0
        )
        self.assertEqual(adv_beneficial.biological_role, "BENEFICIAL_PREDATOR")
        self.assertIsNone(adv_beneficial.recommended_active_ingredient, "Chemical spray MUST be None for beneficial predator!")
        self.assertIsNone(adv_beneficial.knapsack_recipe)
        self.assertIn("DO NOT SPRAY", adv_beneficial.spoken_english_summary.upper())

        # Test Case C: High Wind Weather Safety Gating
        adv_windy = advisory_engine.evaluate(
            scientific_name="Bemisia tabaci",
            detected_count=15.0,
            leaf_coverage_percent=20.0,
            crop="cotton",
            farm_acres=1.0,
            tank_capacity_liters=20.0,
            wind_speed_kmh=22.0,  # Wind speed > 15 km/h triggers warning
            rain_probability_pct=10.0
        )
        self.assertIsNotNone(adv_windy.meteorological_safety_warning)
        self.assertIn("WIND", adv_windy.meteorological_safety_warning.upper())

    # =========================================================================
    # ROUND 3: ENGLISH VOICE TTS, EDGE QUANTIZATION, VLM CONSENSUS, SCHEMAS
    # =========================================================================
    def test_05_english_voice_tts_and_offline_acoustic_engine(self):
        """Validates English voice scripts, Latin phonetics, offline sinusoidal synthesis, and cache."""
        # Latin phonetic respelling
        phonetic = PhoneticTaxonGuide.get_phonetic_pronunciation("Bemisia tabaci")
        self.assertIn("buh-MIZ-ee-uh", phonetic)

        # Pure Python Sinusoidal Acoustic Synthesizer (Zero network calls)
        script = AdvisoryPromptBuilder.generate_advisory_script(
            scientific_name="Bemisia tabaci",
            common_name="Cotton Whitefly",
            severity="18.2% leaf area infested",
            etl_status=ETLStatus.CRITICAL
        )
        synth = SinusoidalAcousticSynthesizer()
        dest_path, wav_bytes, duration = synth.synthesize_acoustic_advisory(script)
        self.assertGreater(len(wav_bytes), 1000)
        self.assertEqual(wav_bytes[:4], b"RIFF", "Output must be valid PCM RIFF WAV.")

        # Edge Cache lookup (<5.0 ms SLA target)
        cache = EdgeAudioCache(cache_dir=self.test_scratch / "audio_cache")
        test_key = "test_alert_cache_key"
        cache.put(test_key, wav_bytes)
        
        start_t = time.perf_counter()
        retrieved = cache.get(test_key)
        lookup_ms = (time.perf_counter() - start_t) * 1000.0

        self.assertIsNotNone(retrieved)
        self.assertLess(lookup_ms, 5.0, f"Cache lookup latency {lookup_ms:.3f}ms must be under 5.0ms!")

    def test_06_edge_quantization_and_onnx_validation(self):
        """Validates INT8 Dynamic Quantization and Cosine Similarity >= 0.98 on TriComponentSegmenter."""
        segmenter = TriComponentSegmenter().eval()
        export_dir = self.test_scratch / "quant_models"

        quantizer = EdgeONNXQuantizer()
        res = quantizer.run_full_pipeline(
            model_or_path=segmenter,
            output_dir=export_dir,
            model_name="sids_test_segmenter"
        )

        self.assertTrue(res.fp32_onnx_path.exists())
        self.assertTrue(res.int8_onnx_path.exists())
        self.assertGreaterEqual(
            res.numeric_parity_report.cosine_similarity,
            0.98,
            f"Cosine similarity {res.numeric_parity_report.cosine_similarity} must be >= 0.98"
        )
        self.assertLessEqual(res.numeric_parity_report.max_absolute_error, 0.05)
        self.assertTrue(res.success)

    def test_07_vlm_consensus_auto_annotator(self):
        """Validates consensus IoU matching and normalized YOLO annotation export."""
        annotator = VLMConsensusAnnotator()
        out_lbl_path = self.test_scratch / "synthetic_audit_leaf.txt"

        report = annotator.annotate_and_export_yolo(
            image_path=self.sample_img_path,
            output_label_path=out_lbl_path,
            ground_truth_hint="Bemisia_tabaci"
        )

        self.assertTrue(out_lbl_path.exists())
        self.assertGreaterEqual(report["consensus_confirmed_count"], 1)

        # Verify YOLO format structure: class_id x_center y_center width height
        with open(out_lbl_path, "r", encoding="utf-8") as f:
            lines = [l.strip() for l in f.readlines() if l.strip()]

        self.assertGreater(len(lines), 0)
        for line in lines:
            parts = line.split()
            self.assertEqual(len(parts), 5)
            class_id = int(parts[0])
            coords = [float(p) for p in parts[1:]]
            self.assertEqual(class_id, 0)  # Bemisia_tabaci ID
            for c in coords:
                self.assertTrue(0.0 <= c <= 1.0, f"Normalized coordinate {c} must be in [0, 1].")

    def test_08_distilled_weights_and_checksum_verification(self):
        """Validates sids_distilled_yolo_nano.pt integrity and SHA-256 match."""
        weight_path = self.colab_dir / "sids_distilled_yolo_nano.pt"
        checksum_path = self.colab_dir / "sids_distilled_yolo_nano.pt.sha256"

        self.assertTrue(weight_path.exists(), f"Missing distilled weights at {weight_path}")
        self.assertTrue(checksum_path.exists(), f"Missing checksum file at {checksum_path}")

        # Compute SHA-256
        hasher = hashlib.sha256()
        with open(weight_path, "rb") as f:
            while chunk := f.read(65536):
                hasher.update(chunk)
        computed_sha = hasher.hexdigest().lower()

        with open(checksum_path, "r", encoding="utf-8") as f:
            expected_sha = f.read().strip().split()[0].lower()

        self.assertEqual(computed_sha, expected_sha, "SHA-256 integrity mismatch!")
        file_size_mb = weight_path.stat().st_size / (1024.0 * 1024.0)
        self.assertGreater(file_size_mb, 3.5, "Distilled model weight file size too small.")

    def test_09_canonical_json_schema_validation(self):
        """Validates scan_result.json and farmer_khata.json syntax and structure."""
        scan_schema_path = self.schema_dir / "scan_result.json"
        khata_schema_path = self.schema_dir / "farmer_khata.json"

        self.assertTrue(scan_schema_path.exists())
        self.assertTrue(khata_schema_path.exists())

        with open(scan_schema_path, "r", encoding="utf-8") as f:
            scan_schema = json.load(f)
        with open(khata_schema_path, "r", encoding="utf-8") as f:
            khata_schema = json.load(f)

        self.assertEqual(scan_schema["$schema"], "http://json-schema.org/draft-07/schema#")
        self.assertEqual(khata_schema["$schema"], "http://json-schema.org/draft-07/schema#")
        self.assertIn("scan_id", scan_schema["properties"])
        self.assertIn("entry_id", khata_schema["properties"])
        self.assertIn("transaction_type", khata_schema["properties"])


def run_multi_round_audit(rounds: int = 3) -> bool:
    """Executes multiple automated verification passes to ensure system stability."""
    print("=" * 80)
    print(f"STARTING SIDS MULTI-ROUND SYSTEM VERIFICATION SUITE ({rounds} PASSES)")
    print("=" * 80)

    runner = unittest.TextTestRunner(verbosity=2)

    all_passed = True
    for pass_idx in range(1, rounds + 1):
        print(f"\n>>> EXECUTING SYSTEM AUDIT PASS {pass_idx}/{rounds} <<<")
        suite = unittest.TestLoader().loadTestsFromTestCase(TestSIDSEndToEndSystem)
        result = runner.run(suite)
        if not result.wasSuccessful():
            print(f"[FAILED] Audit Pass {pass_idx} encountered errors!")
            all_passed = False
            break
        print(f"[PASSED] Audit Pass {pass_idx} completed with 0 errors!")

    print("\n" + "=" * 80)
    if all_passed:
        print(f"CONGRATULATIONS: ALL {rounds} MULTI-ROUND AUDIT PASSES COMPLETED WITH 100% SUCCESS!")
    else:
        print("VERIFICATION FAILED: Review logs above.")
    print("=" * 80)
    return all_passed


if __name__ == "__main__":
    success = run_multi_round_audit(rounds=3)
    sys.exit(0 if success else 1)
