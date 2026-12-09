package com.example.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ============================================================================
// Cove — Adaptive Glass Shared Primitives
// ============================================================================

enum class GlassMaterial { SUBTLE, REGULAR, STRONG, ACCENT_TINTED }

/**
 * سطح زجاجي متكيف:
 * - في الوضع الداكن: تعبئة داكنة شبه شفافة + حدّ شعري فضي + لمعان علوي.
 * - في الوضع الفاتح: تعبئة بلورية بيضاء ناعمة + حدّ صخري واضح + لمعان علوي ساطع.
 */
@Composable
fun Modifier.glass(
    material: GlassMaterial = GlassMaterial.REGULAR,
    shape: Shape = RoundedCornerShape(CG.RadiusMd)
): Modifier {
    val colors = CoveColors
    val isDark = colors.isDark
    val glassBrush = if (isDark) {
        when (material) {
            GlassMaterial.SUBTLE -> Brush.verticalGradient(listOf(Color(0x80000000), Color(0x59000000)))
            GlassMaterial.REGULAR -> Brush.verticalGradient(listOf(Color(0xD9000000), Color(0x99000000)))
            GlassMaterial.STRONG -> Brush.verticalGradient(listOf(Color(0xF2000000), Color(0xCC000000)))
            GlassMaterial.ACCENT_TINTED -> Brush.verticalGradient(listOf(Color(0x3D3B82F6), Color(0x1F000000)))
        }
    } else {
        when (material) {
            GlassMaterial.SUBTLE -> Brush.verticalGradient(listOf(Color(0xB8FFFFFF), Color(0x94F8FAFC)))
            GlassMaterial.REGULAR -> Brush.verticalGradient(listOf(Color(0xEBFFFFFF), Color(0xD4F8FAFC)))
            GlassMaterial.STRONG -> Brush.verticalGradient(listOf(Color(0xFAFFFFFF), Color(0xEDF1F5F9)))
            GlassMaterial.ACCENT_TINTED -> Brush.verticalGradient(listOf(Color(0x262563EB), Color(0x14FFFFFF)))
        }
    }
    val borderBrush = if (isDark) {
        when (material) {
            GlassMaterial.ACCENT_TINTED -> Brush.verticalGradient(listOf(Color(0x6660A5FA), Color(0x1F3B82F6)))
            else -> Brush.verticalGradient(listOf(Color(0x3DFFFFFF), Color(0x0AFFFFFF)))
        }
    } else {
        when (material) {
            GlassMaterial.ACCENT_TINTED -> Brush.verticalGradient(listOf(Color(0x552563EB), Color(0x1F2563EB)))
            else -> Brush.verticalGradient(listOf(Color(0x290F172A), Color(0x140F172A)))
        }
    }
    val borderWidth = if (isDark) 0.5.dp else 0.75.dp
    val topBevelColor = colors.glassTopBevel

    return this
        .clip(shape)
        .background(glassBrush)
        .border(borderWidth, borderBrush, shape)
        .drawWithContent {
            drawContent()
            val sw = 1.dp.toPx()
            drawLine(
                color = topBevelColor,
                start = androidx.compose.ui.geometry.Offset(0f, sw / 2),
                end = androidx.compose.ui.geometry.Offset(size.width, sw / 2),
                strokeWidth = sw
            )
        }
}

fun Modifier.cobaltShadow(
    color: Color = Color(0x732563EB),
    offsetY: Float = 12f,
    blur: Float = 30f
): Modifier = this.drawBehind {
    val layers = 4
    for (i in layers downTo 1) {
        val t = i.toFloat() / layers
        val pad = -blur * t * 0.5f
        drawRoundRect(
            color = color.copy(alpha = color.alpha * 0.22f * t),
            topLeft = androidx.compose.ui.geometry.Offset(pad, offsetY * t + pad),
            size = androidx.compose.ui.geometry.Size(size.width - pad * 2, size.height - pad * 2),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(this.size.height / 2)
        )
    }
}

@Composable
fun Modifier.pressClickEffect(onClick: () -> Unit): Modifier {
    var isPressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.97f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "PressScale"
    )
    return this
        .graphicsLayer(scaleX = scale, scaleY = scale)
        .pointerInput(onClick) {
            detectTapGestures(
                onPress = {
                    isPressed = true
                    try { tryAwaitRelease() } finally { isPressed = false }
                },
                onTap = { onClick() }
            )
        }
}

@Composable
fun DoubleBezelCard(
    modifier: Modifier = Modifier,
    outerColor: Color = CoveColors.borderSubtle,
    innerColor: Color = CoveColors.cardAlpha,
    outerBorderColor: Color = CoveColors.borderStandard,
    innerBorderColor: Color = CoveColors.borderSubtle,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val outerShape = RoundedCornerShape(CG.RadiusLg)
    val innerShape = RoundedCornerShape(CG.RadiusSm)
    val outerModifier = if (onClick != null) modifier.clip(outerShape).pressClickEffect(onClick)
    else modifier.clip(outerShape)
    Box(
        modifier = outerModifier.glass(GlassMaterial.SUBTLE, outerShape).padding(8.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(innerShape)
                .background(innerColor)
                .border(0.5.dp, innerBorderColor, innerShape)
                .padding(16.dp)
        ) { content() }
    }
}

@Composable
fun PremiumButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = CoveColors.accentPrimary,
    contentColor: Color = CoveColors.onAccentPrimary,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    val colors = CoveColors
    Box(
        modifier = modifier
            .height(50.dp)
            .clip(CircleShape)
            .background(if (enabled) containerColor else colors.surfaceSubtle)
            .then(if (enabled) Modifier.pressClickEffect(onClick) else Modifier)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp),
                color = if (enabled) contentColor else colors.textMuted
            )
            if (icon != null && enabled) {
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier.size(26.dp).clip(CircleShape).background(contentColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(imageVector = icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

@Composable
fun PremiumBadge(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = CoveColors.badgeSoftBg,
    contentColor: Color = CoveColors.accentGlow
) {
    Box(
        modifier = modifier.clip(CircleShape).background(containerColor).padding(horizontal = 12.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = contentColor,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
        )
    }
}
