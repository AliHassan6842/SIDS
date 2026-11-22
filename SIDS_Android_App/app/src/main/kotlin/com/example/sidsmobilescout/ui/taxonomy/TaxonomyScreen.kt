package com.example.sidsmobilescout.ui.taxonomy

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sidsmobilescout.data.EntomologicalOrder
import com.example.sidsmobilescout.data.PestCatalog
import com.example.sidsmobilescout.data.PestTaxon
import com.example.sidsmobilescout.ui.components.*
import com.example.sidsmobilescout.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaxonomyScreen(modifier: Modifier = Modifier) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedOrder by remember { mutableStateOf<EntomologicalOrder?>(null) }
    var selectedFilterCategory by remember { mutableStateOf(SearchFilterCategory.ALL) }
    var expandedTaxonId by remember { mutableStateOf<Int?>(null) }

    // Bottom sheet for specimen details
    var selectedSheetTaxon by remember { mutableStateOf<PestTaxon?>(null) }

    val filteredList = remember(searchQuery, selectedOrder, selectedFilterCategory) {
        PestCatalog.ALL_22_TAXA.filter { taxon ->
            val matchesOrder = selectedOrder == null || taxon.order == selectedOrder

            val matchesCategory = when (selectedFilterCategory) {
                SearchFilterCategory.ALL -> true
                SearchFilterCategory.PESTS -> !taxon.isBeneficial && !taxon.isHealthyFoliage && !taxon.isDisease
                SearchFilterCategory.PREDATORS -> taxon.isBeneficial
                SearchFilterCategory.DISEASES -> taxon.isDisease
                SearchFilterCategory.TREATMENTS -> !taxon.isBeneficial && !taxon.isHealthyFoliage &&
                    taxon.recommendedChemical.isNotBlank() &&
                    !taxon.recommendedChemical.startsWith("DO NOT") &&
                    !taxon.recommendedChemical.startsWith("No chemical")
            }

            val matchesQuery = searchQuery.isBlank() ||
                taxon.commonEnglish.contains(searchQuery, ignoreCase = true) ||
                taxon.scientificName.contains(searchQuery, ignoreCase = true) ||
                taxon.commonUrdu.contains(searchQuery, ignoreCase = true) ||
                taxon.primaryCrops.contains(searchQuery, ignoreCase = true) ||
                taxon.recommendedChemical.contains(searchQuery, ignoreCase = true)

            matchesOrder && matchesCategory && matchesQuery
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(HFBGDark)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Modern Section Header
        HFSectionHeader(
            title = "Agricultural Pest Taxonomy",
            subtitle = "22 Core Crop Species & Actionable ETL Thresholds",
            neonDotColor = NeonCyan
        )

        // Gemini-Style Animated Infinite-Line Search Bar
        GeminiSearchBar(
            query = searchQuery,
            onQueryChange = { searchQuery = it },
            placeholderText = "Search 22 crop taxa, agronomy rules, or khata...",
            selectedFilter = selectedFilterCategory,
            onFilterSelected = { selectedFilterCategory = it },
            onVoiceClick = {
                // Voice hint quick toggle
                if (searchQuery.isEmpty()) {
                    searchQuery = "Whitefly"
                } else {
                    searchQuery = ""
                }
            }
        )

        // Entomological Order Filter Chips Carousel
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedOrder == null,
                onClick = { selectedOrder = null },
                label = { Text("All Orders (${PestCatalog.ALL_22_TAXA.size})", fontSize = 11.sp) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = NeonCyan.copy(alpha = 0.2f),
                    selectedLabelColor = NeonCyan,
                    containerColor = HFElevatedDark,
                    labelColor = HFTextSecondary
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selectedOrder == null,
                    selectedBorderColor = NeonCyan,
                    borderColor = HFBorderStroke
                )
            )
            EntomologicalOrder.entries.forEach { order ->
                val isSelected = selectedOrder == order
                FilterChip(
                    selected = isSelected,
                    onClick = { selectedOrder = if (isSelected) null else order },
                    label = { Text(order.displayName.split(" ")[0], fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = NeonCyan.copy(alpha = 0.2f),
                        selectedLabelColor = NeonCyan,
                        containerColor = HFElevatedDark,
                        labelColor = HFTextSecondary
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        selectedBorderColor = NeonCyan,
                        borderColor = HFBorderStroke
                    )
                )
            }
        }

        // Count Indicator
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Showing ${filteredList.size} of ${PestCatalog.ALL_22_TAXA.size} taxa",
                color = HFTextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "ONNX Quantized Taxa 0..21",
                color = HFTextMuted,
                fontSize = 10.sp
            )
        }

        // List of Taxa with Hugging Face Tactile Cards
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(filteredList, key = { it.id }) { taxon ->
                val isExpanded = expandedTaxonId == taxon.id
                ModernTaxonCard(
                    taxon = taxon,
                    isExpanded = isExpanded,
                    onToggleExpand = {
                        expandedTaxonId = if (isExpanded) null else taxon.id
                    },
                    onInspectDetails = {
                        selectedSheetTaxon = taxon
                    }
                )
            }
        }
    }

    // Modal Bottom Sheet on inspection
    selectedSheetTaxon?.let { taxon ->
        SpecimenDetailsBottomSheet(
            taxon = taxon,
            onDismissRequest = { selectedSheetTaxon = null }
        )
    }
}

@Composable
fun ModernTaxonCard(
    taxon: PestTaxon,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onInspectDetails: () -> Unit
) {
    val borderColor = when {
        taxon.isBeneficial -> NeonGreen
        taxon.isHealthyFoliage -> NeonCyan
        taxon.isDisease -> NeonRed
        else -> HFBorderStroke
    }

    HFTactileCard(
        borderColor = borderColor,
        onClick = onToggleExpand
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = taxon.commonEnglish,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${taxon.scientificName} • ${taxon.order.displayName.split(" ")[0]}",
                        color = NeonCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = taxon.commonUrdu,
                        color = NeonAmber,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                val variant = when {
                    taxon.isBeneficial -> HFBadgeVariant.BENEFICIAL
                    taxon.isHealthyFoliage -> HFBadgeVariant.HEALTHY
                    taxon.isDisease -> HFBadgeVariant.DISEASE
                    else -> HFBadgeVariant.PEST
                }
                val label = when {
                    taxon.isBeneficial -> "ALLY"
                    taxon.isHealthyFoliage -> "CLEAN"
                    taxon.isDisease -> "DISEASE"
                    else -> "PEST"
                }
                HFNeonBadge(text = label, variant = variant)
            }

            // Summary Crops Line
            Text(
                text = "🌱 Crops: ${taxon.primaryCrops}",
                color = HFTextSecondary,
                fontSize = 11.sp,
                maxLines = if (isExpanded) Int.MAX_VALUE else 1
            )

            // Expanded Details
            if (isExpanded) {
                HorizontalDivider(color = HFBorderStroke, modifier = Modifier.padding(vertical = 4.dp))

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Economic Threshold (ETL):", color = HFTextMuted, fontSize = 11.sp)
                        Text(taxon.economicThresholdLevel, color = NeonAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Recommended Chemical:", color = HFTextMuted, fontSize = 11.sp)
                        Text(taxon.recommendedChemical, color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Knapsack 20L Dose:", color = HFTextMuted, fontSize = 11.sp)
                        Text(taxon.knapsackDosePer20L, color = NeonGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("IRAC MoA & PHI:", color = HFTextMuted, fontSize = 11.sp)
                        Text("${taxon.iracModeOfAction} • ${taxon.preHarvestIntervalDays}d PHI", color = HFTextSecondary, fontSize = 10.sp)
                    }

                    Spacer(Modifier.height(4.dp))

                    OutlinedButton(
                        onClick = onInspectDetails,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, NeonPurple)
                    ) {
                        Text("🔍 Full Biological Inspection Sheet", color = NeonPurple, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
