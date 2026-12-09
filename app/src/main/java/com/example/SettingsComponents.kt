package com.example

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.ui.theme.CG
import com.example.ui.theme.CoveArabic
import com.example.ui.theme.CoveColors
import com.example.ui.theme.CoveRimTarget
import com.example.ui.theme.GlassMaterial
import com.example.ui.theme.glass
import com.example.ui.theme.pressClickEffect
import com.example.ui.theme.specularRim

/**
 * Title header separating grouped glass settings sections.
 */
@Composable
internal fun SettingsSectionHeader(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    val colors = CoveColors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.accentGlow,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = title,
            color = colors.textSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = CoveArabic
        )
    }
}

/**
 * Grouped Cobalt Glass Card matching Cove's 30dp rounded glass container language.
 */
@Composable
internal fun SettingsGlassGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .glass(GlassMaterial.REGULAR, RoundedCornerShape(CG.RadiusCard))
            .padding(vertical = 6.dp),
        content = content
    )
}

/**
 * Bespoke Cove capsule toggle switch with physical Specular Rim and spring thumb physics.
 */
@Composable
internal fun CoveGlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    val colors = CoveColors
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 2.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "CoveSwitchThumb"
    )
    val trackBgColor by animateColorAsState(
        targetValue = if (checked) colors.accentPrimary else colors.segTrack,
        label = "CoveSwitchTrack"
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) colors.onAccentPrimary else colors.textSecondary,
        label = "CoveSwitchThumbColor"
    )

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 54.dp, minHeight = 48.dp)
            .clip(CircleShape)
            .clickable(
                role = Role.Switch,
                onClickLabel = contentDescription,
                onClick = { onCheckedChange(!checked) }
            )
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(52.dp)
                .height(30.dp)
                .specularRim(
                    target = CoveRimTarget.SETTINGS_SWITCH,
                    capsule = true,
                    radius = 15.dp
                )
                .clip(CircleShape)
                .background(
                    brush = if (checked) {
                        Brush.horizontalGradient(listOf(colors.accentPrimary, colors.accentPrimaryEnd))
                    } else {
                        SolidColor(trackBgColor)
                    }
                )
                .border(
                    width = if (colors.isDark) 0.5.dp else 0.8.dp,
                    color = if (checked) colors.accentPrimary else colors.borderStandard,
                    shape = CircleShape
                )
                .padding(horizontal = 2.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(thumbColor)
            )
        }
    }
}

/**
 * Cove Segmented Capsule Selector matching CobaltHome & Dock lens capsules.
 */
@Composable
internal fun <T> CoveSegmentedCapsuleBar(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    tagPrefix: String,
    modifier: Modifier = Modifier
) {
    val colors = CoveColors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .specularRim(
                target = CoveRimTarget.SETTINGS_CAPSULE,
                capsule = true,
                radius = 24.dp
            )
            .clip(CircleShape)
            .background(colors.segTrack)
            .border(
                width = if (colors.isDark) 0.6.dp else 0.8.dp,
                color = colors.borderStandard,
                shape = CircleShape
            )
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEachIndexed { index, (value, label) ->
            val active = value == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 40.dp)
                    .then(
                        if (active) {
                            Modifier.specularRim(
                                target = CoveRimTarget.SETTINGS_SEGMENT_PILL,
                                capsule = true,
                                radius = 20.dp
                            )
                        } else Modifier
                    )
                    .clip(CircleShape)
                    .background(
                        brush = if (active) {
                            Brush.horizontalGradient(listOf(colors.accentPrimary, colors.accentPrimaryEnd))
                        } else {
                            SolidColor(Color.Transparent)
                        }
                    )
                    .pressClickEffect { onSelect(value) }
                    .testTag("${tagPrefix}_$index")
                    .padding(horizontal = 8.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = if (active) colors.onAccentPrimary else colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    fontFamily = CoveArabic,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Standard Settings row with circular Cove glass medallion icon and trailing CoveGlassSwitch.
 */
@Composable
internal fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    iconTint: Color = CoveColors.accentGlow
) {
    val colors = CoveColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(colors.badgeSoftBg)
                .border(0.6.dp, colors.badgeBorder, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(19.dp)
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                color = colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = CoveArabic,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = colors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                fontFamily = CoveArabic,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        CoveGlassSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            testTag = testTag,
            contentDescription = title
        )
    }
}

/**
 * Interactive Settings action row with trailing capsule status pill.
 */
@Composable
internal fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    trailingBadge: String?,
    onClick: () -> Unit,
    testTag: String,
    enabled: Boolean = true,
    isDestructive: Boolean = false,
    trailingSlot: (@Composable () -> Unit)? = null
) {
    val colors = CoveColors
    val badgeBg = when {
        isDestructive -> colors.errorContainer.copy(alpha = if (colors.isDark) 0.55f else 0.9f)
        else -> colors.surfaceSubtle
    }
    val badgeText = when {
        isDestructive -> colors.error
        else -> colors.textPrimary
    }
    val iconColor = if (isDestructive) colors.error else colors.accentGlow

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (isDestructive) badgeBg else colors.badgeSoftBg)
                .border(
                    width = 0.6.dp,
                    color = if (isDestructive) colors.error.copy(alpha = 0.35f) else colors.badgeBorder,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(19.dp)
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                color = colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = CoveArabic,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = colors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                fontFamily = CoveArabic,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (trailingSlot != null) {
            trailingSlot()
        } else if (!trailingBadge.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .specularRim(
                        target = CoveRimTarget.SETTINGS_CAPSULE,
                        capsule = true,
                        radius = 16.dp
                    )
                    .clip(CircleShape)
                    .background(badgeBg)
                    .border(
                        width = if (colors.isDark) 0.5.dp else 0.75.dp,
                        color = if (isDestructive) colors.error.copy(alpha = 0.35f) else colors.borderStandard,
                        shape = CircleShape
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = trailingBadge,
                    color = badgeText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = CoveArabic,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Confirmation dialog styled identically to MyFilesScreen's Cove Specular Rim dialog.
 */
@Composable
internal fun CoveConfirmActionDialog(
    icon: ImageVector,
    title: String,
    description: String,
    confirmText: String,
    isDestructive: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val colors = CoveColors
    val accentTint = if (isDestructive) Color(0xFFEF4444) else colors.accentPrimary
    val confirmFill = if (isDestructive) Color(0xFFDC2626) else colors.accentPrimary
    val confirmContent = if (isDestructive) Color.White else colors.onAccentPrimary

    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 320.dp)
                .specularRim(
                    target = CoveRimTarget.SETTINGS_DIALOG,
                    radius = 30.dp
                )
                .clip(RoundedCornerShape(30.dp))
                .background(colors.elevated.copy(alpha = 1f))
                .border(
                    width = if (colors.isDark) 0.5.dp else 0.8.dp,
                    color = colors.borderStandard,
                    shape = RoundedCornerShape(30.dp)
                )
                .padding(24.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(accentTint.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentTint,
                        modifier = Modifier.size(26.dp)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = title,
                    color = colors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = CoveArabic,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = description,
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                    fontFamily = CoveArabic,
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp
                )

                Spacer(modifier = Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .specularRim(
                                target = CoveRimTarget.SETTINGS_CAPSULE,
                                capsule = true,
                                radius = 22.dp
                            )
                            .clip(CircleShape)
                            .background(colors.secondaryButtonBg)
                            .border(
                                width = if (colors.isDark) 0.5.dp else 0.8.dp,
                                color = colors.borderStandard,
                                shape = CircleShape
                            )
                            .clickable(onClick = onDismiss)
                            .testTag("settings_dialog_cancel"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "إلغاء",
                            color = colors.secondaryButtonContent,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            fontFamily = CoveArabic
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .specularRim(
                                target = CoveRimTarget.SETTINGS_CAPSULE,
                                capsule = true,
                                radius = 22.dp
                            )
                            .clip(CircleShape)
                            .background(confirmFill)
                            .clickable {
                                onConfirm()
                                onDismiss()
                            }
                            .testTag("settings_dialog_confirm"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = confirmText,
                            color = confirmContent,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = CoveArabic
                        )
                    }
                }
            }
        }
    }
}
