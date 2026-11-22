package com.example.sidsmobilescout.data

enum class AdvisorySeverity(val label: String) {
    SAFE("SAFE (Below Threshold)"),
    WARNING("WARNING (Approaching Threshold)"),
    CRITICAL("CRITICAL ALERT (Threshold Exceeded)"),
    BENEFICIAL("BENEFICIAL PREDATOR DETECTED")
}

data class KnapsackCalculation(
    val fieldAcres: Float,
    val tankCapacityLiters: Int,
    val totalWaterVolumeLiters: Float,
    val totalTanksNeeded: Int,
    val dosePerTank: String,
    val totalChemicalDose: String
)

data class AgronomyAdvisory(
    val severity: AdvisorySeverity,
    val heading: String,
    val details: String,
    val chemicalFormula: String,
    val acreDose: String,
    val knapsackCalculation: KnapsackCalculation,
    val iracModeOfAction: String,
    val preHarvestIntervalDays: Int,
    val beneficialProtectionActive: Boolean,
    val voicePromptFull: String,
    val voicePromptShort: String
)

object AgronomyEngine {

    fun calculateKnapsack(
        taxon: PestTaxon,
        fieldAcres: Float = 1.0f,
        tankCapacityLiters: Int = 20
    ): KnapsackCalculation {
        // Standard field volume: 100 Liters of spray liquid per acre for knapsack sprayers
        val waterPerAcre = 100.0f
        val totalWater = waterPerAcre * fieldAcres
        val tanksCount = Math.ceil((totalWater / tankCapacityLiters).toDouble()).toInt().coerceAtLeast(1)

        val dosePerTank = when (taxon.id) {
            0 -> "${(100 * (tankCapacityLiters / 20.0)).toInt()} ml"
            1 -> "${(12 * (tankCapacityLiters / 20.0)).toInt()} g"
            2 -> "${(20 * (tankCapacityLiters / 20.0)).toInt()} ml"
            3 -> "${(40 * (tankCapacityLiters / 20.0)).toInt()} g"
            4 -> "${(10 * (tankCapacityLiters / 20.0)).toInt()} ml"
            5 -> "${(12 * (tankCapacityLiters / 20.0)).toInt()} ml"
            6 -> "${(50 * (tankCapacityLiters / 20.0)).toInt()} ml"
            7 -> "${(24 * (tankCapacityLiters / 20.0)).toInt()} g"
            8 -> "${(80 * (tankCapacityLiters / 20.0)).toInt()} g"
            9 -> "${(80 * (tankCapacityLiters / 20.0)).toInt()} ml"
            10 -> "${(20 * (tankCapacityLiters / 20.0)).toInt()} ml"
            12 -> "${(12 * (tankCapacityLiters / 20.0)).toInt()} g"
            13 -> "${(40 * (tankCapacityLiters / 20.0)).toInt()} ml"
            17 -> "${(50 * (tankCapacityLiters / 20.0)).toInt()} ml"
            21 -> "${(40 * (tankCapacityLiters / 20.0)).toInt()} ml"
            else -> "${(25 * (tankCapacityLiters / 20.0)).toInt()} ml/g"
        }

        return KnapsackCalculation(
            fieldAcres = fieldAcres,
            tankCapacityLiters = tankCapacityLiters,
            totalWaterVolumeLiters = totalWater,
            totalTanksNeeded = tanksCount,
            dosePerTank = "$dosePerTank per ${tankCapacityLiters}L tank",
            totalChemicalDose = "${taxon.recommendedAcreDose} (for $fieldAcres acres)"
        )
    }

    fun evaluateAdvisory(
        primaryTaxon: PestTaxon,
        pestCount: Int,
        beneficialPredatorCount: Int = 0,
        fieldAcres: Float = 1.0f,
        tankCapacityLiters: Int = 20
    ): AgronomyAdvisory {
        val knapsack = calculateKnapsack(primaryTaxon, fieldAcres, tankCapacityLiters)

        // Case A: Beneficial Predator Detected
        if (primaryTaxon.isBeneficial) {
            val fullPrompt = "Wonderful news, farmer! The detected insect is ${primaryTaxon.commonEnglish}, scientifically known as ${primaryTaxon.scientificName}. This is a beneficial predator and a true farmer's friend. It naturally hunts harmful crop pests like aphids, thrips, and bollworm eggs. Please do not apply any chemical insecticide spray; protect this natural biological ally."
            val shortPrompt = "Great news! ${primaryTaxon.commonEnglish} detected. Beneficial predator. Do not spray."

            return AgronomyAdvisory(
                severity = AdvisorySeverity.BENEFICIAL,
                heading = "BENEFICIAL PREDATOR DETECTED - DO NOT SPRAY",
                details = "Natural biological control is actively hunting harmful pests in your field. Preserving predators saves pesticide costs and avoids chemical resistance.",
                chemicalFormula = "CONSERVE NATURAL ENEMY (No Chemical Spray)",
                acreDose = "0 ml",
                knapsackCalculation = knapsack,
                iracModeOfAction = "Biological Control Agent (Safe for biodiversity)",
                preHarvestIntervalDays = 0,
                beneficialProtectionActive = true,
                voicePromptFull = fullPrompt,
                voicePromptShort = shortPrompt
            )
        }

        // Case B: Healthy Canopy
        if (primaryTaxon.isHealthyFoliage) {
            val fullPrompt = "Reassuring news, farmer. Clean crop foliage detected with zero pest infestation. Your crop canopy is healthy. No chemical intervention is needed. Continue routine field scouting."
            val shortPrompt = "Field safe. Clean crop foliage. No spray needed."

            return AgronomyAdvisory(
                severity = AdvisorySeverity.SAFE,
                heading = "CLEAN CROP CANOPY - ZERO INFESTATION",
                details = "No economic insect or fungal threshold breached. Continue balanced irrigation and normal agronomic practices.",
                chemicalFormula = "No Chemical Required",
                acreDose = "0 ml",
                knapsackCalculation = knapsack,
                iracModeOfAction = "Good Agricultural Practice (GAP)",
                preHarvestIntervalDays = 0,
                beneficialProtectionActive = false,
                voicePromptFull = fullPrompt,
                voicePromptShort = shortPrompt
            )
        }

        // Dynamic threshold adjustment if beneficials are present
        val dynamicThreshold = if (beneficialPredatorCount > 0) {
            primaryTaxon.etlNumericThreshold * (1.0f + 0.5f * beneficialPredatorCount.coerceAtMost(3))
        } else {
            primaryTaxon.etlNumericThreshold
        }

        // Case C: Critical ETL Breached
        if (pestCount >= dynamicThreshold) {
            val predatorWarning = if (beneficialPredatorCount > 0) {
                " Note: $beneficialPredatorCount beneficial ladybirds/lacewings are present; use selective IGR chemistry to minimize predator mortality."
            } else ""

            val fullPrompt = "Urgent agricultural advisory for your crop. Detection confirms ${primaryTaxon.commonEnglish}, scientifically known as ${primaryTaxon.scientificName}. Infestation count of $pestCount has breached the Economic Threshold Level of ${primaryTaxon.etlNumericThreshold.toInt()}. Prompt intervention is required to protect your harvest.$predatorWarning Recommended active formula: ${primaryTaxon.recommendedChemical}. Dilution: ${knapsack.dosePerTank}. Please ensure operators wear certified protective gloves and mask."
            val shortPrompt = "Urgent alert: ${primaryTaxon.commonEnglish} at $pestCount has breached economic threshold. Action required."

            return AgronomyAdvisory(
                severity = AdvisorySeverity.CRITICAL,
                heading = "CRITICAL ALERT - ECONOMIC THRESHOLD EXCEEDED",
                details = "Pest density ($pestCount) has breached economic injury level (${primaryTaxon.economicThresholdLevel}). Immediate targeted intervention is recommended to prevent yield loss.$predatorWarning",
                chemicalFormula = primaryTaxon.recommendedChemical,
                acreDose = primaryTaxon.recommendedAcreDose,
                knapsackCalculation = knapsack,
                iracModeOfAction = primaryTaxon.iracModeOfAction,
                preHarvestIntervalDays = primaryTaxon.preHarvestIntervalDays,
                beneficialProtectionActive = beneficialPredatorCount > 0,
                voicePromptFull = fullPrompt,
                voicePromptShort = shortPrompt
            )
        }

        // Case D: Warning / Monitoring
        if (pestCount >= dynamicThreshold * 0.5f) {
            val fullPrompt = "Scout notice for your field. We detected ${primaryTaxon.commonEnglish}, scientifically known as ${primaryTaxon.scientificName}. Infestation count is at $pestCount, approaching the economic threshold of ${primaryTaxon.etlNumericThreshold.toInt()}. Please remain vigilant. Re-scout your crop within forty-eight hours."
            val shortPrompt = "Scout notice: ${primaryTaxon.commonEnglish} count $pestCount is approaching threshold. Re-scout in 48 hours."

            return AgronomyAdvisory(
                severity = AdvisorySeverity.WARNING,
                heading = "WARNING - PEST POPULATION MONITORING REQUIRED",
                details = "Pest count ($pestCount) is below economic spray threshold, but increasing. Re-inspect field in 48 hours. Avoid premature broad-spectrum spray to conserve natural enemies.",
                chemicalFormula = "Monitor field (Pre-order: ${primaryTaxon.recommendedChemical})",
                acreDose = "Standby dosage: ${primaryTaxon.recommendedAcreDose}",
                knapsackCalculation = knapsack,
                iracModeOfAction = primaryTaxon.iracModeOfAction,
                preHarvestIntervalDays = primaryTaxon.preHarvestIntervalDays,
                beneficialProtectionActive = beneficialPredatorCount > 0,
                voicePromptFull = fullPrompt,
                voicePromptShort = shortPrompt
            )
        }

        // Case E: Safe Sub-Threshold
        val fullPrompt = "Reassuring news, farmer. Infestation of ${primaryTaxon.commonEnglish} is at $pestCount, safely below the economic injury threshold of ${primaryTaxon.etlNumericThreshold.toInt()}. No chemical spray is necessary. Save your input cost."
        val shortPrompt = "Field safe: ${primaryTaxon.commonEnglish} at $pestCount is below economic threshold. No spray needed."

        return AgronomyAdvisory(
            severity = AdvisorySeverity.SAFE,
            heading = "SAFE - POPULATION WELL BELOW THRESHOLD",
            details = "Infestation ($pestCount) is minor and naturally suppressed. Chemical application is unnecessary and uneconomical.",
            chemicalFormula = "No Chemical Spray Needed",
            acreDose = "0 ml",
            knapsackCalculation = knapsack,
            iracModeOfAction = "Natural Environmental Suppression",
            preHarvestIntervalDays = 0,
            beneficialProtectionActive = beneficialPredatorCount > 0,
            voicePromptFull = fullPrompt,
            voicePromptShort = shortPrompt
        )
    }
}
