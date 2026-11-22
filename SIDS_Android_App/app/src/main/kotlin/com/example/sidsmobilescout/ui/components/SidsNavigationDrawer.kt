package com.example.sidsmobilescout.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sidsmobilescout.ui.theme.*

enum class SidsDrawerDestination(val title: String, val icon: ImageVector, val subtitle: String) {
    LIVE_SCOUT("Live Scout Camera", Icons.Default.CameraAlt, "ONNX Edge Inference & Canvas Overlay"),
    FARMER_KHATA("Farmer Khata CRM", Icons.Default.ReceiptLong, "Automated Scouting & Spray Ledger"),
    PEST_LIBRARY("22-Taxa Pest Library", Icons.Default.MenuBook, "Taxa Biology & Economic Injury Levels"),
    SPRAY_CALCULATOR("Spray Dilution Calculator", Icons.Default.Calculate, "Acreage & Knapsack Tank Formulation"),
    OFFLINE_SYNC("Offline Sync Center", Icons.Default.CloudOff, "Valkey / Bluetooth P2P Exporter"),
    SETTINGS("Settings", Icons.Default.Settings, "Device Model, INT8 & Audio Preferences")
}

/**
 * Modern Material 3 SIDS Navigation Drawer with dark styling (#12151E),
 * Farm Plot Profile Switcher, and offline readiness indicator.
 */
@Composable
fun SidsNavigationDrawer(
    drawerState: DrawerState,
    currentDestination: SidsDrawerDestination,
    onDestinationSelected: (SidsDrawerDestination) -> Unit,
    activePlotName: String = "Chak 128-JB Cotton",
    onPlotChanged: (String) -> Unit = {},
    content: @Composable () -> Unit
) {
    var plotDropdownExpanded by remember { mutableStateOf(false) }
    val plots = remember {
        listOf(
            "Chak 128-JB Cotton (12.5 Ac)",
            "Chak 45-RB Wheat (8.0 Ac)",
            "Chak 10-ML Sugarcane (5.0 Ac)",
            "+ Add New Farm Plot..."
        )
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        scrimColor = Color.Black.copy(alpha = 0.65f),
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = Color(0xFF12151E),
                drawerContentColor = HFTextPrimary,
                modifier = Modifier.width(320.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Drawer Header with SIDS Logo & Offline Badge
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                modifier = Modifier.size(44.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = NeonCyan.copy(alpha = 0.15f),
                                border = BorderStroke(1.dp, NeonCyan)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("🌿", fontSize = 22.sp)
                                }
                            }
                            Column {
                                Text(
                                    text = "SIDS Digital Scout",
                                    color = Color.White,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Autonomous Crop Protection AI",
                                    color = HFTextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        // Offline Status Pill Badge
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = HFElevatedDark,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, HFBorderStroke)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(NeonGreen)
                                    )
                                    Text(
                                        text = "Offline Ready • ONNX Local",
                                        color = NeonGreen,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(
                                    text = "v1.4 INT8",
                                    color = HFTextMuted,
                                    fontSize = 10.sp
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = HFBorderStroke)

                    // Active Farm Plot Profile Switcher
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "ACTIVE FARM PLOT",
                            color = HFTextMuted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Box(modifier = Modifier.fillMaxWidth()) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { plotDropdownExpanded = true },
                                color = HFElevatedDark,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.4f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.LocationOn,
                                            contentDescription = null,
                                            tint = NeonCyan,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = activePlotName,
                                            color = Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Default.ArrowDropDown,
                                        contentDescription = "Switch Plot",
                                        tint = NeonCyan
                                    )
                                }
                            }

                            DropdownMenu(
                                expanded = plotDropdownExpanded,
                                onDismissRequest = { plotDropdownExpanded = false },
                                modifier = Modifier.background(HFSurfaceDark)
                            ) {
                                plots.forEach { plot ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = plot,
                                                color = if (plot.contains("Add")) NeonCyan else HFTextPrimary,
                                                fontWeight = if (plot.startsWith(activePlotName)) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        onClick = {
                                            if (!plot.contains("Add")) {
                                                onPlotChanged(plot.substringBefore(" ("))
                                            }
                                            plotDropdownExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = HFBorderStroke)

                    // Navigation Menu Items
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        SidsDrawerDestination.entries.forEach { destination ->
                            val isSelected = destination == currentDestination
                            NavigationDrawerItem(
                                icon = {
                                    Icon(
                                        imageVector = destination.icon,
                                        contentDescription = destination.title,
                                        tint = if (isSelected) NeonCyan else HFTextSecondary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                },
                                label = {
                                    Column {
                                        Text(
                                            text = destination.title,
                                            color = if (isSelected) Color.White else HFTextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        )
                                        Text(
                                            text = destination.subtitle,
                                            color = if (isSelected) NeonCyan.copy(alpha = 0.8f) else HFTextMuted,
                                            fontSize = 10.sp
                                        )
                                    }
                                },
                                selected = isSelected,
                                onClick = { onDestinationSelected(destination) },
                                shape = RoundedCornerShape(12.dp),
                                colors = NavigationDrawerItemDefaults.colors(
                                    selectedContainerColor = NeonCyan.copy(alpha = 0.12f),
                                    unselectedContainerColor = Color.Transparent
                                ),
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                    }

                    // Footer
                    Text(
                        text = "Smart Insect Detection System • FYP 2026",
                        color = HFTextMuted,
                        fontSize = 10.sp,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }
            }
        },
        content = content
    )
}
