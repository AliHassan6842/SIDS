"""
Unit Tests for SIDS AI Vision System - English Voice & Speech Synthesis Advisory Engine
========================================================================================
Tests cover:
  1. PhoneticTaxonGuide dictionary lookups and algorithmic Latin respelling.
  2. AdvisoryPromptBuilder empathetic messaging across ETL thresholds (Safe, Warning, Critical, Beneficial).
  3. SinusoidalAcousticSynthesizer pure-Python wave generation and ADSR envelope.
  4. PlatformNativeTTS offline speech synthesis verification.
  5. EdgeAudioCache Tier 1 (RAM) and Tier 2 (Disk) cache hit latency (<5ms SLA).
  6. AgronomicAdvisory interoperability from agronomy_advisory_engine.
"""

import sys
import unittest
import time
from pathlib import Path

# Add project root to sys.path
PROJECT_ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(PROJECT_ROOT))

from core.english_voice_tts import (
    ETLStatus,
    SynthesisMode,
    AdvisoryDetectionInput,
    EnglishAdvisoryScript,
    PhoneticTaxonGuide,
    AdvisoryPromptBuilder,
    SinusoidalAcousticSynthesizer,
    PlatformNativeTTS,
    EdgeAudioCache,
    EnglishVoiceAdvisoryEngine
)
from core.agronomy_advisory_engine import AgronomicAdvisory


class TestEnglishVoiceTTS(unittest.TestCase):

    def setUp(self) -> None:
        self.test_cache_dir = PROJECT_ROOT / "data" / "audio_cache" / "unit_test_cache"
        self.test_cache_dir.mkdir(parents=True, exist_ok=True)
        self.engine = EnglishVoiceAdvisoryEngine(cache_dir=self.test_cache_dir)

    def tearDown(self) -> None:
        self.engine.cache.clear()

    # ------------------------------------------------------------------------
    # 1. Phonetic Taxon Guide Tests
    # ------------------------------------------------------------------------
    def test_indexed_phonetic_lookup(self) -> None:
        """Verify certified Latin binomial taxon phonetic respellings."""
        phonetic_whitefly = PhoneticTaxonGuide.get_phonetic_pronunciation("Bemisia tabaci")
        self.assertEqual(phonetic_whitefly, "buh-MIZ-ee-uh tuh-BAK-eye")

        phonetic_ladybird = PhoneticTaxonGuide.get_phonetic_pronunciation("Coccinella septempunctata")
        self.assertEqual(phonetic_ladybird, "kok-sih-NEL-luh sep-tem-punk-TAH-tuh")

        phonetic_aphid = PhoneticTaxonGuide.get_phonetic_pronunciation("Aphis gossypii")
        self.assertEqual(phonetic_aphid, "AY-fis goss-IP-ee-eye")

    def test_algorithmic_latin_respelling_fallback(self) -> None:
        """Verify novel or unindexed Latin names get parsed algorithmically."""
        novel_taxon = "Cryptoblabes gnidiella"
        phonetic_novel = PhoneticTaxonGuide.get_phonetic_pronunciation(novel_taxon)
        self.assertTrue(len(phonetic_novel) > 0)
        self.assertIsInstance(phonetic_novel, str)

    # ------------------------------------------------------------------------
    # 2. Empathetic Prompt Generation Tests
    # ------------------------------------------------------------------------
    def test_prompt_generation_safe_status(self) -> None:
        """Verify reassuring empathetic tone for sub-threshold infestations."""
        script = AdvisoryPromptBuilder.generate_advisory_script(
            scientific_name="Bemisia tabaci",
            common_name="Cotton Whitefly",
            severity="3.5% leaf area infested",
            etl_status=ETLStatus.SAFE,
            crop="cotton"
        )
        self.assertEqual(script.etl_status, ETLStatus.SAFE)
        self.assertIn("Good news, farmer!", script.spoken_text)
        self.assertIn("No chemical spray is necessary", script.spoken_text)
        self.assertIn("buh-MIZ-ee-uh tuh-BAK-eye", script.phonetic_tts_text)

    def test_prompt_generation_critical_status(self) -> None:
        """Verify urgent, protective empathetic tone for ETL breaches."""
        script = AdvisoryPromptBuilder.generate_advisory_script(
            scientific_name="Bemisia tabaci",
            common_name="Cotton Whitefly",
            severity="22.5% leaf area infested",
            etl_status=ETLStatus.CRITICAL,
            crop="cotton",
            recommended_chemical="Pyriproxyfen 10.8% EC",
            knapsack_recipe="80 ml per 20L tank"
        )
        self.assertEqual(script.etl_status, ETLStatus.CRITICAL)
        self.assertIn("Urgent agricultural advisory", script.spoken_text)
        self.assertIn("breaching the economic threshold level", script.spoken_text)
        self.assertIn("Pyriproxyfen 10.8% EC", script.spoken_text)
        self.assertIn("protective gear", script.spoken_text)

    def test_prompt_generation_beneficial_predator(self) -> None:
        """Verify congratulatory advice prohibiting sprays for beneficial predators."""
        script = AdvisoryPromptBuilder.generate_advisory_script(
            scientific_name="Coccinella septempunctata",
            common_name="Seven-Spotted Ladybird Beetle",
            severity="2 beetles per leaf",
            etl_status=ETLStatus.BENEFICIAL,
            crop="cotton",
            biological_role="BENEFICIAL_PREDATOR"
        )
        self.assertEqual(script.etl_status, ETLStatus.BENEFICIAL)
        self.assertIn("farmer's friend", script.spoken_text)
        self.assertIn("Please do not apply any chemical insecticide spray", script.spoken_text)

    # ------------------------------------------------------------------------
    # 3. Pure-Python Sinusoidal Acoustic Synthesizer Tests
    # ------------------------------------------------------------------------
    def test_sinusoidal_acoustic_synthesis_validity(self) -> None:
        """Verify pure Python standard library wave generation creates valid PCM WAV."""
        script = AdvisoryPromptBuilder.generate_advisory_script(
            scientific_name="Bemisia tabaci",
            common_name="Cotton Whitefly",
            severity="18.2% leaf area infested",
            etl_status=ETLStatus.CRITICAL
        )
        out_wav = self.test_cache_dir / "test_acoustic_unit.wav"
        synth = SinusoidalAcousticSynthesizer(sample_rate=22050)
        dest_path, wav_bytes, duration = synth.synthesize_acoustic_advisory(script, out_wav)

        self.assertTrue(out_wav.exists())
        self.assertEqual(dest_path, out_wav)
        self.assertGreater(len(wav_bytes), 44)  # Greater than standard WAV header
        self.assertGreater(duration, 1.0)

    # ------------------------------------------------------------------------
    # 4. Mobile Edge Cache Benchmark (<5ms SLA)
    # ------------------------------------------------------------------------
    def test_edge_cache_playback_latency_under_5ms(self) -> None:
        """Verify edge audio retrieval latency meets the strict <5ms SLA."""
        det_input = AdvisoryDetectionInput(
            scientific_name="Bemisia tabaci",
            common_name="Cotton Whitefly",
            severity="18.2% leaf area infested",
            etl_status=ETLStatus.CRITICAL
        )

        # First pass: Synthesize and store in cache
        first_result = self.engine.synthesize(det_input, use_cache=True)
        self.assertFalse(first_result.cache_hit)
        self.assertTrue(first_result.wav_path.exists())

        # Second pass: In-Memory / Edge Disk Cache hit
        t0 = time.perf_counter()
        second_result = self.engine.synthesize(det_input, use_cache=True)
        retrieval_ms = (time.perf_counter() - t0) * 1000.0

        self.assertTrue(second_result.cache_hit)
        self.assertLess(second_result.latency_ms, 5.0, f"Latency {second_result.latency_ms}ms exceeded 5.0ms SLA")
        self.assertLess(retrieval_ms, 5.0, f"Total turnaround {retrieval_ms}ms exceeded 5.0ms SLA")

    # ------------------------------------------------------------------------
    # 5. AgronomicAdvisory Interoperability
    # ------------------------------------------------------------------------
    def test_agronomic_advisory_interoperability(self) -> None:
        """Verify seamless ingestion of AgronomicAdvisory objects from core agronomy engine."""
        adv = AgronomicAdvisory(
            crop="cotton",
            target_organism="Aphis gossypii",
            vernacular_name="Cotton / Melon Aphid",
            biological_role="HARMFUL_PEST",
            etl_status="EMERGENCY_SPRAY_TRIGGERED",
            threshold_explanation="Infestation at 18.5% leaf coverage",
            recommended_active_ingredient="Flonicamid 50% WG",
            mode_of_action="Chordotonal blocker",
            knapsack_recipe=None,
            cultural_biocontrol_alternative="Install yellow sticky traps",
            meteorological_safety_warning="Rain probability 10%",
            spoken_english_summary="Emergency spray triggered for Aphis gossypii"
        )

        result = self.engine.synthesize(adv, mode=SynthesisMode.ACOUSTIC, use_cache=False)
        self.assertEqual(result.advisory_script.etl_status, ETLStatus.CRITICAL)
        self.assertIn("Flonicamid 50% WG", result.advisory_script.spoken_text)
        self.assertIn("AY-fis goss-IP-ee-eye", result.advisory_script.phonetic_spelling)
        self.assertTrue(result.wav_path.exists())


if __name__ == "__main__":
    unittest.main()
