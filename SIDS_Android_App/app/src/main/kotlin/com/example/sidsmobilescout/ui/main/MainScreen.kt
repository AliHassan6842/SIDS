package com.example.sidsmobilescout.ui.main

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.NavKey
import com.example.sidsmobilescout.audio.EnglishVoiceAdviser
import com.example.sidsmobilescout.data.PestCatalog
import com.example.sidsmobilescout.data.PestTaxon
import com.example.sidsmobilescout.ui.advisory.AdvisoryScreen
import com.example.sidsmobilescout.ui.components.SidsDrawerDestination
import com.example.sidsmobilescout.ui.diagnostics.DiagnosticsScreen
import com.example.sidsmobilescout.ui.khata.FarmerKhataScreen
import com.example.sidsmobilescout.ui.scout.ScoutScreen
import com.example.sidsmobilescout.ui.taxonomy.TaxonomyScreen
import com.example.sidsmobilescout.ui.theme.*

enum class MainTab(
    val title: String,
    val icon: String,
    val drawerDest: SidsDrawerDestination,
    val urduTitle: String = title
) {
    SCOUT("Scout", "🔍", SidsDrawerDestination.LIVE_SCOUT, "کھیت معائنہ"),
    ADVISORY("Advisory", "🌾", SidsDrawerDestination.SPRAY_CALCULATOR, "سپرے مشورہ"),
    TAXONOMY("Taxonomy", "📖", SidsDrawerDestination.PEST_LIBRARY, "فصل رہنمائی"),
    KHATA("Khata", "📋", SidsDrawerDestination.FARMER_KHATA, "کسان کھاتہ"),
    DIAGNOSTICS("Diagnostics", "⚙️", SidsDrawerDestination.SETTINGS, "ترتیبات");

    companion object {
        val PRIMARY_FARMER_TABS = listOf(SCOUT, KHATA, TAXONOMY)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    onItemClick: (NavKey) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    var selectedTab by remember { mutableStateOf(MainTab.SCOUT) }
    var selectedTaxon by remember { mutableStateOf<PestTaxon>(PestCatalog.ALL_22_TAXA[0]) }
    var detectedPestCount by remember { mutableIntStateOf(1) }
    var detectedBeneficialCount by remember { mutableIntStateOf(0) }

    val voiceAdviser = remember { EnglishVoiceAdviser(context) }
    DisposableEffect(Unit) {
        onDispose {
            voiceAdviser.shutdown()
        }
    }

    // Prevent hardware Back button from exiting app when on non-Scout tabs
    BackHandler(enabled = selectedTab != MainTab.SCOUT) {
        selectedTab = MainTab.SCOUT
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "🌿 SIDS",
                            color = NeonGreen,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = "• ${selectedTab.urduTitle} (${selectedTab.title})",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                },
                actions = {
                    // Quick 48dp touch-target pill for Spray Calculator / Advisory
                    Surface(
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .heightIn(min = 48.dp)
                            .clickable { selectedTab = MainTab.ADVISORY },
                        color = if (selectedTab == MainTab.ADVISORY) NeonGreen else HFElevatedDark,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (selectedTab == MainTab.ADVISORY) NeonGreen else HFBorderStroke)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("🌾", fontSize = 14.sp)
                            Text(
                                text = "سپرے / Spray",
                                color = if (selectedTab == MainTab.ADVISORY) Color(0xFF003314) else Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Discreet 48dp developer diagnostics button
                    IconButton(
                        onClick = { selectedTab = MainTab.DIAGNOSTICS },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Text("⚙️", fontSize = 18.sp)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = HFSurfaceDark,
                    titleContentColor = Color.White
                )
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = HFSurfaceDark,
                contentColor = Color.White,
                tonalElevation = 8.dp
            ) {
                MainTab.PRIMARY_FARMER_TABS.forEach { tab ->
                    val isSelected = selectedTab == tab
                    NavigationBarItem(
                        selected = isSelected,
                        onClick = { selectedTab = tab },
                        icon = {
                            Text(
                                text = tab.icon,
                                fontSize = if (isSelected) 20.sp else 18.sp
                            )
                        },
                        label = {
                            Text(
                                text = "${tab.urduTitle} • ${tab.title}",
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) NeonGreen else HFTextSecondary
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = NeonGreen,
                            indicatorColor = NeonGreen.copy(alpha = 0.2f)
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(HFBGDark)
        ) {
            when (selectedTab) {
                MainTab.SCOUT -> {
                    ScoutScreen(
                        activeTaxon = selectedTaxon,
                        onTaxonSelected = { selectedTaxon = it },
                        onNavigateToAdvisory = { selectedTab = MainTab.ADVISORY },
                        voiceAdviser = voiceAdviser
                    )
                }
                MainTab.ADVISORY -> {
                    AdvisoryScreen(
                        primaryTaxon = selectedTaxon,
                        pestCount = detectedPestCount,
                        beneficialPredatorCount = detectedBeneficialCount,
                        voiceAdviser = voiceAdviser,
                        onSaveToKhata = { /* Recorded in repository */ }
                    )
                }
                MainTab.TAXONOMY -> {
                    TaxonomyScreen()
                }
                MainTab.KHATA -> {
                    FarmerKhataScreen()
                }
                MainTab.DIAGNOSTICS -> {
                    DiagnosticsScreen()
                }
            }
        }
    }
}
