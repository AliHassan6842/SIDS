package com.example.sidsmobilescout.ui.advisory

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.example.sidsmobilescout.audio.EnglishVoiceAdviser
import com.example.sidsmobilescout.data.*
import com.example.sidsmobilescout.data.khata.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdvisoryScreen(
    primaryTaxon: PestTaxon = PestCatalog.ALL_22_TAXA[0],
    pestCount: Int = 1,
    beneficialPredatorCount: Int = 0,
    voiceAdviser: EnglishVoiceAdviser,
    onSaveToKhata: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var fieldAcres by remember { mutableFloatStateOf(1.0f) }
    var tankCapacity by remember { mutableIntStateOf(20) }
    var saveSuccessMessage by remember { mutableStateOf<String?>(null) }

    val isPlaying by voiceAdviser.isPlaying.collectAsState()
    val speechRate by voiceAdviser.speechRate.collectAsState()

    val advisory = remember(primaryTaxon, pestCount, beneficialPredatorCount, fieldAcres, tankCapacity) {
        AgronomyEngine.evaluateAdvisory(
            primaryTaxon = primaryTaxon,
            pestCount = pestCount,
            beneficialPredatorCount = beneficialPredatorCount,
            fieldAcres = fieldAcres,
            tankCapacityLiters = tankCapacity
        )
    }

    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0F171E))
            .verticalScroll(scrollState)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        Column {
            Text(
                text = "Agronomy Advisory & Tank Calculator",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Zero-Hallucination FAO/IRAC Chemical Guidance",
                color = Color(0xFF00E5FF),
                fontSize = 12.sp
            )
        }

        // Severity Status Banner
        val bannerBg = when (advisory.severity) {
            AdvisorySeverity.CRITICAL -> Color(0xFFD50000)
            AdvisorySeverity.WARNING -> Color(0xFFFF6D00)
            AdvisorySeverity.BENEFICIAL -> Color(0xFF00C853)
            AdvisorySeverity.SAFE -> Color(0xFF0288D1)
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = bannerBg,
            shape = RoundedCornerShape(12.dp),
            shadowElevation = 4.dp
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = advisory.heading,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = when (advisory.severity) {
                            AdvisorySeverity.CRITICAL -> "🚨 CRITICAL"
                            AdvisorySeverity.WARNING -> "⚠️ WARNING"
                            AdvisorySeverity.BENEFICIAL -> "🛡️ BENEFICIAL"
                            AdvisorySeverity.SAFE -> "✅ SAFE"
                        },
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = advisory.details,
                    color = Color.White.copy(alpha = 0.95f),
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            }
        }

        // Knapsack Sprayer Tank Dilution Calculator
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF152230)),
            border = BorderStroke(1.dp, Color(0xFF263238))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "🧮 Knapsack Tank Dilution Calculator",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Surface(
                        color = Color(0xFF00B0FF).copy(alpha = 0.2f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "Standard: 100L/Acre",
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            color = Color(0xFF00E5FF),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // Field Acres Selector Slider & Presets
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Field Area to Spray:", color = Color(0xFFB0BEC5), fontSize = 12.sp)
                        Text("${"%.1f".format(fieldAcres)} Acres", color = Color(0xFF00E5FF), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = fieldAcres,
                        onValueChange = { fieldAcres = it },
                        valueRange = 0.5f..10.0f,
                        steps = 18,
                        colors = SliderDefaults.colors(
                            thumbColor = Color(0xFF00E5FF),
                            activeTrackColor = Color(0xFF00E5FF),
                            inactiveTrackColor = Color(0xFF37474F)
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0.5f, 1.0f, 2.0f, 5.0f).forEach { acrePreset ->
                            FilterChip(
                                selected = Math.abs(fieldAcres - acrePreset) < 0.1f,
                                onClick = { fieldAcres = acrePreset },
                                label = { Text("${acrePreset} ac", fontSize = 11.sp) }
                            )
                        }
                    }
                }

                // Tank Capacity Chips
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Knapsack Sprayer Tank Size:", color = Color(0xFFB0BEC5), fontSize = 12.sp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(16, 20, 25).forEach { cap ->
                            FilterChip(
                                selected = tankCapacity == cap,
                                onClick = { tankCapacity = cap },
                                label = { Text("$cap Liters Tank", fontSize = 12.sp) }
                            )
                        }
                    }
                }

                HorizontalDivider(color = Color(0xFF263238))

                // Calculated Output Badges
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("TOTAL WATER", color = Color(0xFF90A4AE), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text("${advisory.knapsackCalculation.totalWaterVolumeLiters.toInt()} Liters", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                    Column {
                        Text("TANKS NEEDED", color = Color(0xFF90A4AE), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text("${advisory.knapsackCalculation.totalTanksNeeded} Tanks", color = Color(0xFF00E5FF), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                    Column {
                        Text("DOSE PER TANK", color = Color(0xFF90A4AE), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(advisory.knapsackCalculation.dosePerTank.split(" per")[0], color = Color(0xFF00E676), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Chemical Prescription & Safety Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF152230)),
            border = BorderStroke(1.dp, Color(0xFF263238))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "🧪 Prescription Formulation & IRAC Action",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )

                Surface(
                    color = Color(0xFF0B141D),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Color(0xFF37474F))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("ACTIVE FORMULA:", color = Color(0xFF90A4AE), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = advisory.chemicalFormula,
                            color = Color(0xFF00E5FF),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text("IRAC MODE OF ACTION:", color = Color(0xFF90A4AE), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = advisory.iracModeOfAction,
                            color = Color(0xFFECEFF1),
                            fontSize = 12.sp
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("PRE-HARVEST INTERVAL (PHI)", color = Color(0xFF90A4AE), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = if (advisory.preHarvestIntervalDays > 0) "${advisory.preHarvestIntervalDays} Days Safety" else "0 Days (Safe)",
                            color = if (advisory.preHarvestIntervalDays > 0) Color(0xFFFFB74D) else Color(0xFF00E676),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Surface(
                        color = Color(0xFF263238),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "Wear Mask & Gloves",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            color = Color(0xFFB0BEC5),
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        // Offline English Voice Player Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2A38)),
            border = BorderStroke(1.5.dp, Color(0xFF00E5FF).copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "🔊 Offline Voice Adviser (English)",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (isPlaying) {
                        Surface(
                            color = Color(0xFF00E676).copy(alpha = 0.2f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "Speaking...",
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                color = Color(0xFF00E676),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Voice Play / Stop Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            if (isPlaying) {
                                voiceAdviser.stop()
                            } else {
                                voiceAdviser.speak(advisory.voicePromptFull)
                            }
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isPlaying) Color(0xFFFF5252) else Color(0xFF00E5FF)
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = if (isPlaying) "⏹️ Stop Voice" else "▶️ Listen Full Advisory",
                            color = Color(0xFF0A1929),
                            fontWeight = FontWeight.Bold
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            voiceAdviser.speak(advisory.voicePromptShort)
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0xFF00E5FF))
                    ) {
                        Text("⚡ Summary", color = Color(0xFF00E5FF), fontSize = 12.sp)
                    }
                }

                // Speech Speed Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Speed:", color = Color(0xFF90A4AE), fontSize = 11.sp)
                    listOf(0.75f, 1.0f, 1.25f).forEach { rate ->
                        FilterChip(
                            selected = speechRate == rate,
                            onClick = { voiceAdviser.setSpeed(rate) },
                            label = { Text("${rate}x", fontSize = 10.sp) }
                        )
                    }
                }

                // Transcript Preview Box
                Surface(
                    color = Color(0xFF0F171E),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, Color(0xFF263238))
                ) {
                    Text(
                        text = "\"${advisory.voicePromptFull}\"",
                        modifier = Modifier.padding(10.dp),
                        color = Color(0xFFB0BEC5),
                        fontSize = 11.sp,
                        lineHeight = 16.sp
                    )
                }
            }
        }

        // Save to Farmer Khata Action
        Button(
            onClick = {
                val actionText = if (advisory.chemicalFormula.contains("No Chemical") || advisory.chemicalFormula.contains("CONSERVE")) {
                    advisory.chemicalFormula
                } else {
                    "${advisory.chemicalFormula} (${advisory.knapsackCalculation.dosePerTank})"
                }
                coroutineScope.launch {
                    try {
                        val repo = KhataRepository.getInstance(context)
                        val plots = repo.getAllPlots().first()
                        val plotId = plots.firstOrNull()?.id ?: "PLOT-128JB-COTTON"
                        repo.saveObservation(
                            SaveObservationRequest(
                                plotId = plotId,
                                primaryTaxonId = primaryTaxon.id,
                                taxonName = primaryTaxon.commonEnglish,
                                count = pestCount,
                                isEtlBreached = advisory.severity == AdvisorySeverity.CRITICAL,
                                prescribedAction = actionText,
                                scoutMode = "ADVISORY_RECOMMENDATION",
                                notes = "Field area: ${"%.1f".format(fieldAcres)} acres"
                            )
                        )
                        onSaveToKhata()
                    } catch (e: Exception) {
                        // Keep robust
                    }
                }
                saveSuccessMessage = "Observation saved to Farmer Scouting Khata!"
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676)),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text("💾 Save Observation to Farmer Khata", color = Color(0xFF003314), fontWeight = FontWeight.Bold)
        }

        if (saveSuccessMessage != null) {
            Surface(
                color = Color(0xFF1B5E20),
                shape = RoundedCornerShape(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("✅ $saveSuccessMessage", color = Color(0xFFE8F5E9), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
