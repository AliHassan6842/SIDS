package com.example.sidsmobilescout.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sidsmobilescout.ui.theme.*

enum class HFBadgeVariant {
    PEST,
    BENEFICIAL,
    DISEASE,
    HEALTHY,
    NEUTRAL,
    ACCENT_PURPLE
}

/**
 * Hugging Face style tactile dark card with subtle border stroke and optional accent highlight.
 */
@Composable
fun HFTactileCard(
    modifier: Modifier = Modifier,
    containerColor: Color = HFSurfaceDark,
    borderColor: Color = HFBorderStroke,
    borderWidth: Dp = 1.dp,
    shape: RoundedCornerShape = RoundedCornerShape(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val clickableModifier = if (onClick != null) modifier.clickable { onClick() } else modifier

    Card(
        modifier = clickableModifier.fillMaxWidth(),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(borderWidth, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            content = content
        )
    }
}

/**
 * High-visibility Neon Pill Badge for biological roles and detection metrics.
 */
@Composable
fun HFNeonBadge(
    text: String,
    variant: HFBadgeVariant = HFBadgeVariant.NEUTRAL,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null
) {
    val (neonColor, bgColor) = when (variant) {
        HFBadgeVariant.PEST -> Pair(NeonCyan, NeonCyan.copy(alpha = 0.15f))
        HFBadgeVariant.BENEFICIAL -> Pair(NeonGreen, NeonGreen.copy(alpha = 0.15f))
        HFBadgeVariant.DISEASE -> Pair(NeonRed, NeonRed.copy(alpha = 0.15f))
        HFBadgeVariant.HEALTHY -> Pair(NeonCyan, NeonCyan.copy(alpha = 0.15f))
        HFBadgeVariant.ACCENT_PURPLE -> Pair(NeonPurple, NeonPurple.copy(alpha = 0.15f))
        HFBadgeVariant.NEUTRAL -> Pair(HFTextSecondary, HFBorderStroke.copy(alpha = 0.5f))
    }

    Surface(
        modifier = modifier,
        color = bgColor,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, neonColor.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            leadingIcon?.invoke()
            Text(
                text = text,
                color = neonColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp
            )
        }
    }
}

/**
 * Modern tactile metric tile for displaying key agronomic statistics (coverage, confidence, latency).
 */
@Composable
fun HFMetricTile(
    label: String,
    value: String,
    accentColor: Color = NeonCyan,
    modifier: Modifier = Modifier,
    subValue: String? = null
) {
    Surface(
        modifier = modifier,
        color = HFElevatedDark,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, HFBorderStroke)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label.uppercase(),
                color = HFTextMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
            Text(
                text = value,
                color = accentColor,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold
            )
            if (subValue != null) {
                Text(
                    text = subValue,
                    color = HFTextSecondary,
                    fontSize = 11.sp
                )
            }
        }
    }
}

/**
 * Modern Hugging Face header with neon indicator dot.
 */
@Composable
fun HFSectionHeader(
    title: String,
    subtitle: String? = null,
    neonDotColor: Color = NeonCyan,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(neonDotColor)
            )
            Text(
                text = title,
                color = HFTextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }
        if (subtitle != null) {
            Text(
                text = subtitle,
                color = HFTextSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(start = 16.dp)
            )
        }
    }
}
