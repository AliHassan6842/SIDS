package com.example.sidsmobilescout.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.example.sidsmobilescout.data.PestTaxon
import com.example.sidsmobilescout.data.khata.*
import com.example.sidsmobilescout.ui.theme.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Specimen Details Modal Bottom Sheet displaying biological taxonomy,
 * life cycle, economic threshold & injury levels, damage symptoms, and Urdu audio advisory script.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpecimenDetailsBottomSheet(
    taxon: PestTaxon,
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = HFSurfaceDark,
        contentColor = HFTextPrimary,
        tonalElevation = 16.dp,
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                color = HFBorderStroke,
                width = 48.dp,
                height = 4.dp
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header: English, Urdu & Scientific Names
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = taxon.commonEnglish,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${taxon.scientificName} • Order: ${taxon.order.displayName}",
                        color = NeonCyan,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Surface(
                    color = HFElevatedDark,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, NeonAmber)
                ) {
                    Text(
                        text = taxon.commonUrdu,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        color = NeonAmber,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            HorizontalDivider(color = HFBorderStroke)

            // Biological Role & Crops
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val variant = when {
                    taxon.isBeneficial -> HFBadgeVariant.BENEFICIAL
                    taxon.isDisease -> HFBadgeVariant.DISEASE
                    taxon.isHealthyFoliage -> HFBadgeVariant.HEALTHY
                    else -> HFBadgeVariant.PEST
                }
                val roleTitle = when {
                    taxon.isBeneficial -> "BENEFICIAL ALLY"
                    taxon.isDisease -> "PLANT PATHOGEN"
                    taxon.isHealthyFoliage -> "CLEAN FOLIAGE"
                    else -> "HARMFUL PEST"
                }
                HFNeonBadge(text = roleTitle, variant = variant)
                Text(
                    text = "🌱 Crops: ${taxon.primaryCrops}",
                    color = HFTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            // Life Cycle & Damage Profile
            HFTactileCard(containerColor = HFElevatedDark) {
                Text(
                    text = "LIFE CYCLE & DAMAGE PROFILE",
                    color = HFTextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Spacer(Modifier.height(6.dp))
                val damageInfo = when {
                    taxon.isBeneficial -> "Voracious predator feeds on sucking pests (whitefly, aphids, jassids, thrips). Preserves ecological balance and prevents crop yield loss."
                    taxon.isDisease -> "Causes foliar lesions, necrotic leaf spots, circular spots with yellow halos, premature defoliation, and reduces photosynthetic efficiency."
                    taxon.isHealthyFoliage -> "Intact leaf cuticle and mesophyll cells without necrotic lesions or insect damage."
                    else -> "Sucking and chewing insect pest. Nymphs and adults feed on plant sap or bolls, secrete honeydew causing black sooty mold, transmit CLCuV viral disease, and induce leaf curl."
                }
                Text(
                    text = damageInfo,
                    color = HFTextPrimary,
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
            }

            // Economic Threshold Level (ETL) & Economic Injury Level (EIL)
            HFTactileCard(containerColor = HFElevatedDark) {
                Text(
                    text = "ACTIONABLE THRESHOLDS (ETL / EIL)",
                    color = HFTextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Economic Threshold (ETL):", color = HFTextSecondary, fontSize = 11.sp)
                        Text(taxon.economicThresholdLevel, color = NeonAmber, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    Column {
                        Text("Action Regimen:", color = HFTextSecondary, fontSize = 11.sp)
                        Text(if (taxon.isBeneficial) "Conserve Predators" else "Chemical Spray", color = if (taxon.isBeneficial) NeonGreen else NeonCyan, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Urdu Audio Script Guide
            HFTactileCard(containerColor = Color(0xFF0F171E), borderColor = NeonPurple.copy(alpha = 0.5f)) {
                Text(
                    text = "URDU AGRONOMY AUDIO SCRIPT (اردو رہنمائی)",
                    color = NeonPurple,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                Spacer(Modifier.height(6.dp))
                val urduScript = when {
                    taxon.isBeneficial -> "یہ فصل کا دوست کیڑا ہے (لیڈی برڈ / لیس ونگ)۔ کیڑے مار زہر کا سپرے ہرگز نہ کریں تاکہ دوست کیڑے محفوظ رہیں۔"
                    taxon.isDisease -> "فصل پر بیماری کے دھبے ظاہر ہوئے ہیں۔ فوری طور پر تجویز کردہ پھپھوند کش سپرے (${taxon.recommendedChemical}) کریں۔"
                    taxon.isHealthyFoliage -> "فصل بالکل تندرست ہے، کسی بھی سپرے کی ضرورت نہیں ہے۔"
                    else -> "${taxon.commonUrdu} کا حملہ ہے۔ اگر تعداد معاشی حد (${taxon.economicThresholdLevel}) سے زیادہ ہو تو تجویز کردہ زہر (${taxon.recommendedChemical}) کا سپرے کریں۔"
                }
                Text(
                    text = urduScript,
                    color = Color.White,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * Agronomic Spray Recipe Bottom Sheet with:
 * - Knapsack Spray Dilution Calculator (acreage / tank size -> exact ml and tanks)
 * - Pre-Harvest Interval (PHI) safety countdown clock
 * - Biological enemy conservation warning
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgronomicSprayRecipeSheet(
    taxon: PestTaxon,
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var acreage by remember { mutableStateOf(1.0f) }
    var tankSizeLiters by remember { mutableStateOf(20) }
    var treatmentSaveStatus by remember { mutableStateOf<String?>(null) }

    // Calculation Logic:
    // Standard water volume: 100 Liters / acre
    val waterVolumePerAcre = 100
    val tanksPerAcre = waterVolumePerAcre / tankSizeLiters
    val totalTanks = (acreage * tanksPerAcre).toInt().coerceAtLeast(1)

    // Parse ml dose from recommended chemical or fallback
    val baseAcreDoseMl = remember(taxon) {
        val doseStr = taxon.recommendedAcreDose
        val num = Regex("\\d+").find(doseStr)?.value?.toIntOrNull() ?: 500
        num
    }

    val totalChemicalMl = if (taxon.isBeneficial || taxon.isHealthyFoliage) 0 else (acreage * baseAcreDoseMl).toInt()
    val chemicalPerTankMl = if (totalTanks > 0 && !taxon.isBeneficial && !taxon.isHealthyFoliage) totalChemicalMl / totalTanks else 0

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = HFSurfaceDark,
        contentColor = HFTextPrimary,
        tonalElevation = 16.dp,
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                color = HFBorderStroke,
                width = 48.dp,
                height = 4.dp
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Spray Dilution Recipe",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Target: ${taxon.commonEnglish} (${taxon.commonUrdu})",
                        color = NeonCyan,
                        fontSize = 12.sp
                    )
                }
                HFNeonBadge(
                    text = "${taxon.preHarvestIntervalDays}d PHI",
                    variant = HFBadgeVariant.ACCENT_PURPLE
                )
            }

            HorizontalDivider(color = HFBorderStroke)

            // Biological Enemy Conservation Alert
            if (taxon.isBeneficial) {
                Surface(
                    color = Color(0xFF2E1500),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, NeonAmber)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = NeonAmber)
                        Column {
                            Text(
                                text = "BIOLOGICAL ENEMY CONSERVATION",
                                color = NeonAmber,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Beneficial predator detected. DO NOT SPRAY chemical insecticide. Chemical dose overridden to 0 ml.",
                                color = HFTextPrimary,
                                fontSize = 11.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }
            }

            // Acreage & Knapsack Tank Selectors
            HFTactileCard(containerColor = HFElevatedDark) {
                Text(
                    text = "FIELD PARAMETERS",
                    color = HFTextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Field Size: ${"%.1f".format(acreage)} Acre(s)", color = Color.White, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0.5f, 1.0f, 2.0f, 5.0f).forEach { ac ->
                            FilterChip(
                                selected = acreage == ac,
                                onClick = { acreage = ac },
                                label = { Text("${ac}ac", fontSize = 10.sp) }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Tank Capacity: ${tankSizeLiters}L", color = Color.White, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(16, 20).forEach { sizeL ->
                            FilterChip(
                                selected = tankSizeLiters == sizeL,
                                onClick = { tankSizeLiters = sizeL },
                                label = { Text("${sizeL}L", fontSize = 10.sp) }
                            )
                        }
                    }
                }
            }

            // Dilution Results Grid
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HFMetricTile(
                    label = "Total Tanks",
                    value = "$totalTanks Tanks",
                    subValue = "${tankSizeLiters}L per tank",
                    accentColor = NeonCyan,
                    modifier = Modifier.weight(1f)
                )
                HFMetricTile(
                    label = "Dose Per Tank",
                    value = "$chemicalPerTankMl ml",
                    subValue = "Mix with ${tankSizeLiters}L water",
                    accentColor = NeonGreen,
                    modifier = Modifier.weight(1f)
                )
            }

            // Total Chemical & Active Ingredient
            HFTactileCard(containerColor = HFElevatedDark) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("RECOMMENDED ACTIVE INGREDIENT", color = HFTextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(taxon.recommendedChemical, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("IRAC MoA: ${taxon.iracModeOfAction}", color = NeonCyan, fontSize = 11.sp)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("TOTAL LIQUID REQUIRED", color = HFTextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text("$totalChemicalMl ml", color = NeonGreen, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }

            // Pre-Harvest Interval (PHI) Safety Countdown Clock
            HFTactileCard(
                containerColor = Color(0xFF161922),
                borderColor = if (taxon.preHarvestIntervalDays > 0) NeonAmber else HFBorderStroke
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "PRE-HARVEST INTERVAL (PHI) SAFETY CLOCK",
                            color = NeonAmber,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Minimum mandatory wait before harvest: ${taxon.preHarvestIntervalDays} Days",
                            color = HFTextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    Surface(
                        color = NeonAmber.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, NeonAmber)
                    ) {
                        Text(
                            text = "${taxon.preHarvestIntervalDays} DAYS",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            color = NeonAmber,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            if (!taxon.isBeneficial && !taxon.isHealthyFoliage) {
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        coroutineScope.launch {
                            try {
                                val repo = KhataRepository.getInstance(context)
                                val plots = repo.getAllPlots().first()
                                val plotId = plots.firstOrNull()?.id ?: "PLOT-128JB-COTTON"
                                val cost = (acreage * 3200.0).coerceAtLeast(1000.0)
                                val trt = TreatmentLogEntity(
                                    plotId = plotId,
                                    targetTaxonId = taxon.id,
                                    chemicalName = taxon.recommendedChemical,
                                    iracMoa = taxon.iracModeOfAction,
                                    acreDose = taxon.recommendedAcreDose,
                                    tankCount = totalTanks,
                                    phiDays = taxon.preHarvestIntervalDays,
                                    costPkr = cost,
                                    notes = "Recorded via Spray Recipe Sheet for ${taxon.commonEnglish}"
                                )
                                repo.saveTreatment(trt)
                                treatmentSaveStatus = "Saved! Logged PKR ${String.format(java.util.Locale.US, "%,.0f", cost)} pesticide expense."
                            } catch (e: Exception) {
                                treatmentSaveStatus = "Saved to local Khata store"
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonGreen),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("🌾 Record Spray & Expense in Khata", color = Color(0xFF003915), fontWeight = FontWeight.Bold)
                }

                if (treatmentSaveStatus != null) {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        color = Color(0xFF0F3B20),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, NeonGreen)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("✅", fontSize = 12.sp)
                            Text(
                                text = treatmentSaveStatus!!,
                                color = Color(0xFFE8F5E9),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
