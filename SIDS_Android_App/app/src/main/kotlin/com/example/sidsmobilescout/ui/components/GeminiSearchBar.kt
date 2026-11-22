package com.example.sidsmobilescout.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sidsmobilescout.ui.theme.*

enum class SearchFilterCategory(val label: String) {
    ALL("All"),
    PESTS("Pests"),
    PREDATORS("Predators"),
    DISEASES("Diseases"),
    TREATMENTS("Treatments")
}

/**
 * Gemini-Style Search Bar optimized for rural farmers:
 * - Minimum 48dp accessible touch targets on clear, voice, and filter chips
 * - Battery-aware border sweep (animates only when query is active, static gradient at idle)
 */
@Composable
fun GeminiSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholderText: String = "کیڑا تلاش کریں / Search 22 crop taxa...",
    selectedFilter: SearchFilterCategory = SearchFilterCategory.ALL,
    onFilterSelected: (SearchFilterCategory) -> Unit = {},
    onVoiceClick: () -> Unit = {}
) {
    val isActiveSearch = query.isNotEmpty()
    val rotationAngle = if (isActiveSearch) {
        val infiniteTransition = rememberInfiniteTransition(label = "geminiBorderSweep")
        val angle by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 4000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "rotationAngle"
        )
        angle
    } else {
        0f
    }

    val gradientColors = remember {
        listOf(
            Color(0xFF00E5FF), // Cyan
            Color(0xFF8A2BE2), // Violet
            Color(0xFF00E676), // Emerald
            Color(0xFFFFB300), // Amber
            Color(0xFF00E5FF)  // Loop back
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Search Input Bar Container (56.dp height for comfortable 48.dp inner buttons)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .clip(RoundedCornerShape(28.dp))
                .drawWithContent {
                    drawContent()
                    val strokeWidth = 2.dp.toPx()
                    val sweepBrush = Brush.sweepGradient(
                        colors = gradientColors,
                        center = Offset(size.width / 2f, size.height / 2f)
                    )
                    rotate(rotationAngle) {
                        drawRoundRect(
                            brush = sweepBrush,
                            size = size,
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(28.dp.toPx()),
                            style = Stroke(width = strokeWidth)
                        )
                    }
                }
                .background(HFSurfaceDark)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "Search",
                    tint = NeonCyan,
                    modifier = Modifier.size(22.dp)
                )

                Box(modifier = Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            text = placeholderText,
                            color = HFTextSecondary,
                            fontSize = 14.sp,
                            maxLines = 1
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(
                            color = HFTextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        cursorBrush = SolidColor(NeonCyan),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Accessible 48dp Clear Button
                if (query.isNotEmpty()) {
                    IconButton(
                        onClick = { onQueryChange("") },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Clear,
                            contentDescription = "Clear search",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // Accessible 48dp Voice Button
                Surface(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable { onVoiceClick() },
                    color = NeonPurple.copy(alpha = 0.25f),
                    shape = CircleShape
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = "Voice Search",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }

        // Quick Filter Chips Row (48dp minimum height)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SearchFilterCategory.entries.forEach { category ->
                val isSelected = selectedFilter == category
                FilterChip(
                    selected = isSelected,
                    onClick = { onFilterSelected(category) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    label = {
                        Text(
                            text = category.label,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = NeonCyan.copy(alpha = 0.25f),
                        selectedLabelColor = NeonCyan,
                        containerColor = HFElevatedDark,
                        labelColor = Color.White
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
    }
}
