package com.oracle.wear.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Text
import com.oracle.wear.config.OracleConfig
import com.oracle.wear.ui.theme.OracleColors

@Composable
fun OracleChipButton(
    label: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fill: Color = OracleColors.SurfaceChip,
    border: Color = OracleColors.SurfaceBorder,
    textColor: Color = OracleColors.TextPrimary
) {
    Box(
        modifier = modifier
            .defaultMinSize(
                minWidth = OracleConfig.MIN_TOUCH_TARGET_DP.dp,
                minHeight = OracleConfig.MIN_TOUCH_TARGET_DP.dp
            )
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Button
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(OracleConfig.FLANK_VISUAL_DP.dp)
                .clip(CircleShape)
                .background(fill)
                .border(1.dp, border, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = textColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun OraclePrimaryButton(
    label: String,
    contentDescription: String,
    onClick: () -> Unit,
    fill: Color,
    textColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(OracleConfig.PRIMARY_CTA_HEIGHT_DP.dp)
            .widthIn(
                min = OracleConfig.PRIMARY_CTA_MIN_WIDTH_DP.dp,
                max = OracleConfig.PRIMARY_CTA_MAX_WIDTH_DP.dp
            )
            .clip(RoundedCornerShape(24.dp))
            .background(fill)
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Button
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
fun StatusPill(
    label: String,
    accent: Color,
    muted: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .defaultMinSize(
                minWidth = OracleConfig.MIN_TOUCH_TARGET_DP.dp,
                minHeight = OracleConfig.STATUS_PILL_TOUCH_HEIGHT_DP.dp
            )
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Button
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(OracleColors.SurfaceChip)
                .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            Text(
                text = if (muted) "$label  MUTE" else label,
                color = accent,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp,
                maxLines = 1
            )
        }
    }
}
