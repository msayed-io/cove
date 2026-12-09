package com.example.ui.theme

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Records the scrolling scene layer so [CoveProgressiveTopBlur] can render
 * two masked backdrop-blur passes underneath top floating capsules without
 * touching, blurring, or intercepting touches on the capsules or list itself.
 *
 * Passing [invalidationKey] (e.g. reading LazyListState/ScrollState offset)
 * ensures Compose re-records the GraphicsLayer on every scroll frame even when
 * scrolling occurs inside nested LazyColumn RenderNodes.
 */
@Composable
fun rememberProgressiveBlurBackdrop(): GraphicsLayer = rememberGraphicsLayer()

fun Modifier.progressiveBlurBackdrop(
    backdropLayer: GraphicsLayer,
    invalidationKey: () -> Any = { 0 }
): Modifier =
    this.drawWithContent {
        invalidationKey()
        if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
            backdropLayer.record {
                this@drawWithContent.drawContent()
            }
            drawLayer(backdropLayer)
        } else {
            drawContent()
        }
    }

@RequiresApi(Build.VERSION_CODES.S)
private fun createBlurSaturateRenderEffect(radiusPx: Float, saturation: Float = 1.15f): RenderEffect {
    val safeRadius = radiusPx.coerceAtLeast(0.5f)
    val blur = AndroidRenderEffect.createBlurEffect(safeRadius, safeRadius, Shader.TileMode.CLAMP)
    val satMatrix = ColorMatrix().apply { setSaturation(saturation) }
    val satEffect = AndroidRenderEffect.createColorFilterEffect(ColorMatrixColorFilter(satMatrix))
    return AndroidRenderEffect.createChainEffect(blur, satEffect).asComposeRenderEffect()
}

/**
 * Progressive Top Blur (التدرّج العلوي الاحترافي):
 * - Positioned below top capsules (lower zIndex) and above scrolling content.
 * - Strictly non-interactive (`pointer-events: none` / excluded from accessibility).
 * - Height = max(minTopInset, statusBarTop + extraTopOffset) + edgeTailHeight (default 88.dp).
 * - On Android 12+ (API 31+) with transparency enabled: two masked blur+saturate passes
 *   (6.dp across full height with 25%->100% mask, 22.dp across top 70% with 0%->100% mask).
 * - On older APIs or reduced-transparency mode: linear fade from `--bg` (`CoveColors.void`)
 *   at 25% to transparent at 100%.
 */
@Composable
fun CoveProgressiveTopBlur(
    backdropLayer: GraphicsLayer,
    modifier: Modifier = Modifier,
    invalidationKey: () -> Any = { 0 },
    visible: Boolean = true,
    extraTopOffset: Dp = 0.dp,
    edgeTailHeight: Dp = 88.dp,
    minTopInset: Dp = 14.dp
) {
    val visibilityAlpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "ProgressiveTopBlurAlpha"
    )
    if (visibilityAlpha <= 0.005f) return

    val colors = CoveColors
    val rimConfig = LocalSpecularRimConfig.current
    val density = LocalDensity.current
    val statusBars = WindowInsets.statusBars

    val minTopPx = with(density) { minTopInset.toPx() }
    val extraTopPx = with(density) { extraTopOffset.toPx() }
    val tailPx = with(density) { edgeTailHeight.toPx() }
    val bloomRadiusPx = with(density) { 380.dp.toPx() }
    val blur6Px = with(density) { 6.dp.toPx() }
    val blur22Px = with(density) { 22.dp.toPx() }

    val supportsBackdropBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !rimConfig.reducedTransparency

    val blur6Effect = remember(blur6Px, supportsBackdropBlur) {
        if (supportsBackdropBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            createBlurSaturateRenderEffect(blur6Px, 1.15f)
        } else null
    }
    val blur22Effect = remember(blur22Px, supportsBackdropBlur) {
        if (supportsBackdropBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            createBlurSaturateRenderEffect(blur22Px, 1.15f)
        } else null
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics { }
            .graphicsLayer {
                alpha = visibilityAlpha
            }
            .layout { measurable, constraints ->
                val statusTopPx = statusBars.getTop(density).toFloat()
                val topOffsetPx = max(minTopPx, statusTopPx + extraTopPx)
                val totalHeightPx = (topOffsetPx + tailPx).roundToInt().coerceAtLeast(1)
                val childConstraints = constraints.copy(minHeight = totalHeightPx, maxHeight = totalHeightPx)
                val placeable = measurable.measure(childConstraints)
                layout(placeable.width, placeable.height) {
                    placeable.placeRelative(0, 0)
                }
            }
    ) {
        if (!supportsBackdropBlur || blur6Effect == null || blur22Effect == null) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        drawRect(
                            brush = Brush.verticalGradient(
                                0.0f to colors.void,
                                0.25f to colors.void,
                                1.0f to Color.Transparent
                            )
                        )
                    }
            )
        } else {
            // Pass 1: 6.dp soft blur + 1.15x saturation across full height, mask 0%..25% opaque -> 100% transparent
            MaskedBackdropBlurPass(
                backdropLayer = backdropLayer,
                invalidationKey = invalidationKey,
                renderEffect = blur6Effect,
                voidColor = colors.void,
                bloomCenter = colors.bloomCenter,
                bloomMid = colors.bloomMid,
                bloomRadiusPx = bloomRadiusPx,
                maskStops = arrayOf(
                    0.0f to Color.Black,
                    0.25f to Color.Black,
                    1.0f to Color.Transparent
                ),
                modifier = Modifier.fillMaxSize()
            )

            // Pass 2: 22.dp strong blur + 1.15x saturation bounded to top 70%, mask 0% opaque -> 100% transparent
            MaskedBackdropBlurPass(
                backdropLayer = backdropLayer,
                invalidationKey = invalidationKey,
                renderEffect = blur22Effect,
                voidColor = colors.void,
                bloomCenter = colors.bloomCenter,
                bloomMid = colors.bloomMid,
                bloomRadiusPx = bloomRadiusPx,
                maskStops = arrayOf(
                    0.0f to Color.Black,
                    1.0f to Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.70f)
                    .align(Alignment.TopCenter)
            )
        }
    }
}

@Composable
private fun MaskedBackdropBlurPass(
    backdropLayer: GraphicsLayer,
    invalidationKey: () -> Any,
    renderEffect: RenderEffect,
    voidColor: Color,
    bloomCenter: Color,
    bloomMid: Color,
    bloomRadiusPx: Float,
    maskStops: Array<Pair<Float, Color>>,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clipToBounds()
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.verticalGradient(colorStops = maskStops),
                    blendMode = BlendMode.DstIn
                )
            }
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .graphicsLayer {
                    this.renderEffect = renderEffect
                    clip = true
                }
                .drawBehind {
                    invalidationKey()
                    drawRect(voidColor)
                    val fullHeight = if (backdropLayer.size.height > 0) {
                        backdropLayer.size.height.toFloat()
                    } else {
                        size.height
                    }
                    drawRect(
                        brush = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.0f to bloomCenter,
                                0.45f to bloomMid,
                                0.80f to Color.Transparent
                            ),
                            center = Offset(size.width * 0.5f, fullHeight * 0.10f),
                            radius = bloomRadiusPx
                        ),
                        size = size
                    )
                    if (drawContext.canvas.nativeCanvas.isHardwareAccelerated &&
                        backdropLayer.size.width > 0 &&
                        backdropLayer.size.height > 0
                    ) {
                        drawLayer(backdropLayer)
                    }
                }
        )
    }
}
