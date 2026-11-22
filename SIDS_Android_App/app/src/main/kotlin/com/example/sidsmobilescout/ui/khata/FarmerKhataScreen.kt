package com.example.sidsmobilescout.ui.khata

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sidsmobilescout.data.PestCatalog
import com.example.sidsmobilescout.data.khata.*
import com.example.sidsmobilescout.ui.components.*
import com.example.sidsmobilescout.ui.theme.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FarmerKhataScreen(
    modifier: Modifier = Modifier,
    viewModel: FarmerKhataViewModel? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current

    val vm = remember(viewModel) {
        viewModel ?: FarmerKhataViewModel.create(context)
    }

    val selectedTab by vm.selectedTab.collectAsState()
    val selectedPlotId by vm.selectedPlotId.collectAsState()
    val plots by vm.plots.collectAsState()
    val scoutingLogs by vm.scoutingLogs.collectAsState()
    val treatments by vm.treatments.collectAsState()
    val activePhiTreatments by vm.activePhiTreatments.collectAsState()
    val ledgerEntries by vm.ledgerEntries.collectAsState()
    val totalExpenses by vm.totalExpenses.collectAsState()
    val totalIncome by vm.totalIncome.collectAsState()
    val netBalance by vm.netBalance.collectAsState()

    var showCsvDialog by remember { mutableStateOf(false) }
    var generatedCsvContent by remember { mutableStateOf("") }
    var showAddPlotDialog by remember { mutableStateOf(false) }
    var showAddLedgerDialog by remember { mutableStateOf(false) }
    var snackbarMessage by remember { mutableStateOf<String?>(null) }

    val dateFormat = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.US) }
    val shortDateFormat = remember { SimpleDateFormat("dd MMM yyyy", Locale.US) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(HFBGDark)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Top Header Row with Export CSV Button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Farmer Digital Khata",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Offline-First CRM & Ledger Subsystem",
                    color = NeonCyan,
                    fontSize = 12.sp
                )
            }

            // Export CSV Button
            Button(
                onClick = {
                    coroutineScope.launch {
                        val csv = vm.exportCsv()
                        generatedCsvContent = csv
                        showCsvDialog = true
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan),
                shape = RoundedCornerShape(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("📤", fontSize = 12.sp)
                    Text(
                        text = "Export CSV",
                        color = Color(0xFF0A1929),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Plot Filter Chips Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedPlotId == null,
                onClick = { vm.selectPlot(null) },
                label = { Text("All Plots (${plots.size})", fontSize = 11.sp) }
            )
            plots.forEach { plot ->
                FilterChip(
                    selected = selectedPlotId == plot.id,
                    onClick = { vm.selectPlot(plot.id) },
                    label = { Text("${plot.name} (${plot.cropType})", fontSize = 11.sp) }
                )
            }
        }

        // 4 Main Khata Tabs Selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(HFElevatedDark, RoundedCornerShape(12.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            KhataTab.entries.forEach { tab ->
                val isSelected = selectedTab == tab
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { vm.selectTab(tab) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) NeonCyan.copy(alpha = 0.2f) else Color.Transparent,
                    border = if (isSelected) BorderStroke(1.dp, NeonCyan) else null
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(tab.icon, fontSize = 14.sp)
                        Text(
                            text = tab.title,
                            color = if (isSelected) NeonCyan else HFTextSecondary,
                            fontSize = 10.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }

        // Active Tab Content
        when (selectedTab) {
            KhataTab.SCOUTING_HISTORY -> {
                // Section: Scouting History
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "FIELD SCOUTING LOGS (${scoutingLogs.size})",
                            color = HFTextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = "📡 Offline Stored",
                            color = NeonGreen,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    if (scoutingLogs.isEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = HFSurfaceDark,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, HFBorderStroke)
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("🔍", fontSize = 32.sp)
                                Text("No Scouting Logs Yet", color = Color.White, fontWeight = FontWeight.Bold)
                                Text(
                                    "Scan crops using Live Camera or Photo mode to record your first field scout.",
                                    color = HFTextSecondary,
                                    fontSize = 12.sp,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(scoutingLogs, key = { it.id }) { log ->
                                val taxon = PestCatalog.getTaxonById(log.primaryTaxonId)
                                val plot = plots.find { it.id == log.plotId }
                                val plotName = plot?.name ?: "Plot ${log.plotId.take(8)}"

                                HFTactileCard(containerColor = HFSurfaceDark) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = plotName,
                                                color = Color.White,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "${log.scoutMode} • ${dateFormat.format(Date(log.timestamp))}",
                                                color = HFTextSecondary,
                                                fontSize = 11.sp
                                            )
                                        }

                                        val badgeVariant = when {
                                            taxon?.isBeneficial == true -> HFBadgeVariant.BENEFICIAL
                                            taxon?.isDisease == true -> HFBadgeVariant.DISEASE
                                            log.etlBreached -> HFBadgeVariant.PEST
                                            else -> HFBadgeVariant.HEALTHY
                                        }
                                        HFNeonBadge(
                                            text = if (log.etlBreached) "ETL BREACHED" else if (taxon?.isBeneficial == true) "BENEFICIAL" else "INSPECTION",
                                            variant = badgeVariant
                                        )
                                    }

                                    Spacer(Modifier.height(8.dp))
                                    HorizontalDivider(color = HFBorderStroke)
                                    Spacer(Modifier.height(8.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column {
                                            Text(
                                                text = taxon?.commonEnglish ?: "Taxon ID ${log.primaryTaxonId}",
                                                color = NeonCyan,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = taxon?.commonUrdu ?: "",
                                                color = HFTextSecondary,
                                                fontSize = 12.sp
                                            )
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = "${(log.confidence * 100).toInt()}% Conf",
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "${String.format(Locale.US, "%.1f", log.infestationCoveragePct)}% coverage",
                                                color = HFTextMuted,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }

                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = "Prescription: ${log.prescribedAction}",
                                        color = HFTextPrimary,
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            KhataTab.TREATMENTS_PHI -> {
                // Section: Treatments & Pre-Harvest Interval (PHI) Watchdog
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // PHI Safety Summary Banner
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = if (activePhiTreatments.isNotEmpty()) Color(0xFF332005) else Color(0xFF0F2618),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (activePhiTreatments.isNotEmpty()) NeonAmber else NeonGreen)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = if (activePhiTreatments.isNotEmpty()) "⚠️" else "🛡️",
                                fontSize = 24.sp
                            )
                            Column {
                                Text(
                                    text = if (activePhiTreatments.isNotEmpty())
                                        "${activePhiTreatments.size} Active Chemical Spray(s) in PHI"
                                    else
                                        "All Fields Safe for Harvest",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (activePhiTreatments.isNotEmpty())
                                        "Observe pre-harvest safety interval before picking to prevent toxic residues."
                                    else
                                        "Zero chemical withholding periods active on registered plots.",
                                    color = HFTextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }

                    Text(
                        text = "APPLIED TREATMENTS LOG (${treatments.size}):",
                        color = HFTextMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )

                    if (treatments.isEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = HFSurfaceDark,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, HFBorderStroke)
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("🌾", fontSize = 32.sp)
                                Text("No Treatments Recorded", color = Color.White, fontWeight = FontWeight.Bold)
                                Text(
                                    "When you apply a spray from the Spray Recipe sheet, it records here with an automated PHI clock and ledger debit.",
                                    color = HFTextSecondary,
                                    fontSize = 12.sp,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(treatments, key = { it.id }) { trt ->
                                val plot = plots.find { it.id == trt.plotId }
                                val plotName = plot?.name ?: "Plot ${trt.plotId.take(8)}"
                                val currentTime = System.currentTimeMillis()
                                val isSafe = trt.isHarvestSafe(currentTime)
                                val remainingDays = trt.remainingPhiDays(currentTime)

                                HFTactileCard(containerColor = HFSurfaceDark) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = trt.chemicalName,
                                                color = Color.White,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "$plotName • ${trt.iracMoa}",
                                                color = NeonCyan,
                                                fontSize = 11.sp
                                            )
                                        }

                                        HFNeonBadge(
                                            text = if (isSafe) "SAFE TO HARVEST" else "PHI: $remainingDays DAYS",
                                            variant = if (isSafe) HFBadgeVariant.HEALTHY else HFBadgeVariant.PEST
                                        )
                                    }

                                    Spacer(Modifier.height(8.dp))
                                    HorizontalDivider(color = HFBorderStroke)
                                    Spacer(Modifier.height(8.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column {
                                            Text("Dose: ${trt.acreDose}", color = HFTextSecondary, fontSize = 11.sp)
                                            Text("Tanks: ${trt.tankCount} knapsacks", color = HFTextSecondary, fontSize = 11.sp)
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = "Cost: PKR ${String.format(Locale.US, "%,.0f", trt.costPkr)}",
                                                color = Color.White,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "Safe Date: ${shortDateFormat.format(Date(trt.safeHarvestDate))}",
                                                color = if (isSafe) NeonGreen else NeonAmber,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            KhataTab.FARM_LEDGER -> {
                // Section: Financial Ledger
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 3 Financial Tiles
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HFMetricTile(
                            label = "Income",
                            value = "PKR ${String.format(Locale.US, "%,.0f", totalIncome)}",
                            accentColor = NeonGreen,
                            modifier = Modifier.weight(1f)
                        )
                        HFMetricTile(
                            label = "Expense",
                            value = "PKR ${String.format(Locale.US, "%,.0f", totalExpenses)}",
                            accentColor = NeonRed,
                            modifier = Modifier.weight(1f)
                        )
                        HFMetricTile(
                            label = "Net Balance",
                            value = "PKR ${String.format(Locale.US, "%,.0f", netBalance)}",
                            accentColor = if (netBalance >= 0) NeonCyan else NeonAmber,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "TRANSACTIONS (${ledgerEntries.size}):",
                            color = HFTextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )

                        OutlinedButton(
                            onClick = { showAddLedgerDialog = true },
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, NeonCyan),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("+ Add Entry", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    if (ledgerEntries.isEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = HFSurfaceDark,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, HFBorderStroke)
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("💰", fontSize = 32.sp)
                                Text("No Ledger Entries", color = Color.White, fontWeight = FontWeight.Bold)
                                Text(
                                    "Treatments automatically generate chemical expense debits here. You can also manually add seed, fertilizer, and labor costs.",
                                    color = HFTextSecondary,
                                    fontSize = 12.sp,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(ledgerEntries, key = { it.id }) { entry ->
                                val plot = plots.find { it.id == entry.plotId }
                                val plotName = plot?.name ?: "Plot ${entry.plotId.take(8)}"
                                val isExpense = entry.entryType == "EXPENSE"

                                HFTactileCard(containerColor = HFSurfaceDark) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = entry.category,
                                                color = Color.White,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "$plotName • ${dateFormat.format(Date(entry.timestamp))}",
                                                color = HFTextSecondary,
                                                fontSize = 11.sp
                                            )
                                        }

                                        Text(
                                            text = "${if (isExpense) "-" else "+"} PKR ${String.format(Locale.US, "%,.0f", entry.amountPkr)}",
                                            color = if (isExpense) NeonRed else NeonGreen,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                    }

                                    if (!entry.notes.isNullOrBlank()) {
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = entry.notes,
                                            color = HFTextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            KhataTab.FARM_PLOTS -> {
                // Section: Farm Plots
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "REGISTERED FARM PLOTS (${plots.size}):",
                            color = HFTextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )

                        OutlinedButton(
                            onClick = { showAddPlotDialog = true },
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, NeonCyan),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("+ Add Plot", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(plots, key = { it.id }) { plot ->
                            HFTactileCard(containerColor = HFSurfaceDark) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = plot.name,
                                            color = Color.White,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "Crop: ${plot.cropType} • GPS: ${plot.gpsCoordinates}",
                                            color = NeonCyan,
                                            fontSize = 11.sp
                                        )
                                    }

                                    Surface(
                                        color = NeonCyan.copy(alpha = 0.15f),
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.5f))
                                    ) {
                                        Text(
                                            text = "${plot.acreage} ACRES",
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            color = NeonCyan,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "Sown on: ${shortDateFormat.format(Date(plot.sowingDate))}",
                                    color = HFTextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // CSV Export Preview & Share Dialog
    if (showCsvDialog) {
        AlertDialog(
            onDismissRequest = { showCsvDialog = false },
            title = {
                Text("📤 Offline Khata CSV Export", color = Color.White, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "RFC-4180 offline summary ready to share via WhatsApp, Bluetooth, or SD card:",
                        color = HFTextSecondary,
                        fontSize = 12.sp
                    )
                    Surface(
                        color = HFElevatedDark,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = generatedCsvContent,
                            color = NeonCyan,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(10.dp),
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val sendIntent = Intent().apply {
                            action = Intent.ACTION_SEND
                            putExtra(Intent.EXTRA_TEXT, generatedCsvContent)
                            type = "text/csv"
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "Share Khata CSV"))
                        showCsvDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan)
                ) {
                    Text("Share Sheet", color = Color(0xFF0A1929), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(generatedCsvContent))
                        showCsvDialog = false
                    }
                ) {
                    Text("Copy to Clipboard", color = NeonCyan)
                }
            },
            containerColor = HFSurfaceDark
        )
    }

    // Add Plot Dialog
    if (showAddPlotDialog) {
        var plotName by remember { mutableStateOf("") }
        var cropType by remember { mutableStateOf("Cotton") }
        var acreageStr by remember { mutableStateOf("5.0") }

        AlertDialog(
            onDismissRequest = { showAddPlotDialog = false },
            title = { Text("Add New Farm Plot", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = plotName,
                        onValueChange = { plotName = it },
                        label = { Text("Plot Name (e.g. Chak 15-L Cotton)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = cropType,
                        onValueChange = { cropType = it },
                        label = { Text("Crop Type (Cotton, Wheat, Rice)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = acreageStr,
                        onValueChange = { acreageStr = it },
                        label = { Text("Acreage") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val acres = acreageStr.toDoubleOrNull() ?: 1.0
                        if (plotName.isNotBlank()) {
                            vm.addPlot(plotName, cropType, acres)
                            showAddPlotDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan)
                ) {
                    Text("Save Plot", color = Color(0xFF0A1929), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddPlotDialog = false }) {
                    Text("Cancel", color = HFTextSecondary)
                }
            },
            containerColor = HFSurfaceDark
        )
    }

    // Add Ledger Entry Dialog
    if (showAddLedgerDialog) {
        var entryType by remember { mutableStateOf("EXPENSE") }
        var category by remember { mutableStateOf("FERTILIZER") }
        var amountStr by remember { mutableStateOf("5000") }
        var party by remember { mutableStateOf("Dealer") }
        var notes by remember { mutableStateOf("") }

        val activePlot = plots.firstOrNull()?.id ?: "PLOT-DEFAULT"

        AlertDialog(
            onDismissRequest = { showAddLedgerDialog = false },
            title = { Text("Add Financial Entry", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = entryType == "EXPENSE",
                            onClick = { entryType = "EXPENSE" },
                            label = { Text("Expense (-)") }
                        )
                        FilterChip(
                            selected = entryType == "INCOME",
                            onClick = { entryType = "INCOME" },
                            label = { Text("Income (+)") }
                        )
                    }
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text("Category (FERTILIZER, SEED, LABOR, HARVEST)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = amountStr,
                        onValueChange = { amountStr = it },
                        label = { Text("Amount PKR") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Notes / Description") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val amt = amountStr.toDoubleOrNull() ?: 0.0
                        if (amt > 0.0) {
                            vm.addLedgerEntry(activePlot, entryType, category, amt, party, notes)
                            showAddLedgerDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan)
                ) {
                    Text("Record Entry", color = Color(0xFF0A1929), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddLedgerDialog = false }) {
                    Text("Cancel", color = HFTextSecondary)
                }
            },
            containerColor = HFSurfaceDark
        )
    }
}
