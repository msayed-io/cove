package com.example.ui.theme

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * خلفية Cove المتكيفة:
 *  - في الوضع الداكن (Stealth Silver): أساس OLED أسود نقي #000000 + إشعاع بلاتيني ناعم من الأعلى.
 *  - في الوضع الفاتح (Frosted Alabaster): أساس ألاباستر هادئ #F4F6FA + إشعاع سماوي بارد شفاف من الأعلى.
 */
@Composable
fun CobaltAtmosphericBackground(modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val bloomRadius = with(density) { 380.dp.toPx() }
    val colors = CoveColors

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.void)
            .drawBehind {
                drawCircleRadialBloom(
                    radius = bloomRadius,
                    bloomCenter = colors.bloomCenter,
                    bloomMid = colors.bloomMid
                )
            }
    )
}

private fun DrawScope.drawCircleRadialBloom(
    radius: Float,
    bloomCenter: Color,
    bloomMid: Color
) {
    drawRect(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to bloomCenter,
                0.45f to bloomMid,
                0.80f to Color.Transparent
            ),
            center = Offset(size.width * 0.5f, size.height * 0.10f),
            radius = radius
        ),
        size = size
    )
}

/**
 * حماية ذكية متدرجة لمنطقة شريط الحالة (Status Bar Gradient Protection)
 * وفق أحدث إرشادات Edge-to-Edge في أندرويد 15+:
 * - تتكيف تلقائياً مع لون خلفية الوضع الحالي (داكن OLED أو فاتح Alabaster).
 * - في وضع السكون أعلى الشاشة: تبقى شفافة لتتألق الخلفية تحت شريط الحالة.
 * - عند التمرير: تتدرج بسلاسة لحماية وضوح أيقونات البطارية والساعة والشبكة.
 */
@Composable
fun CoveStatusBarScrim(
    scrolled: Boolean,
    modifier: Modifier = Modifier,
    baseColor: Color = CoveColors.void,
    restingAlpha: Float = 0.0f,
    scrolledAlpha: Float = 0.94f,
    featherMultiplier: Float = 1.45f
) {
    val intensity by animateFloatAsState(
        targetValue = if (scrolled) scrolledAlpha else restingAlpha,
        animationSpec = tween(durationMillis = 220),
        label = "StatusBarScrimAlpha"
    )
    val density = LocalDensity.current
    val statusBars = WindowInsets.statusBars

    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                val topPx = statusBars.getTop(density)
                val heightPx = (topPx * featherMultiplier).roundToInt().coerceAtLeast(0)
                val placeable = measurable.measure(
                    constraints.copy(minHeight = heightPx, maxHeight = heightPx)
                )
                layout(placeable.width, placeable.height) {
                    placeable.placeRelative(0, 0)
                }
            }
            .drawBehind {
                if (size.height > 0f && intensity > 0.005f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to baseColor.copy(alpha = intensity),
                                0.52f to baseColor.copy(alpha = intensity * 0.78f),
                                0.80f to baseColor.copy(alpha = intensity * 0.34f),
                                1.0f to Color.Transparent
                            ),
                            startY = 0f,
                            endY = size.height
                        )
                    )
                }
            }
    )
}
