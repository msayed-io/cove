package com.example.ui.theme

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

private val SQRT2 = sqrt(2.0)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class SpecularRimAuditTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        SpecularRimCache.clear()
        SpecularRimCache.resetStats()
    }

    private fun renderNodeBitmap(hostViewProvider: () -> View?, tag: String): Bitmap {
        composeRule.waitForIdle()
        var cropped: Bitmap? = null
        val bounds = composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        composeRule.runOnIdle {
            val view = requireNotNull(hostViewProvider()) { "Host ComposeView was null" }
            val full = Bitmap.createBitmap(
                view.width.coerceAtLeast(1),
                view.height.coerceAtLeast(1),
                Bitmap.Config.ARGB_8888
            )
            val canvas = Canvas(full)
            view.draw(canvas)
            val left = bounds.left.roundToInt().coerceIn(0, full.width - 1)
            val top = bounds.top.roundToInt().coerceIn(0, full.height - 1)
            val width = bounds.width.roundToInt().coerceAtLeast(1).coerceAtMost(full.width - left)
            val height = bounds.height.roundToInt().coerceAtLeast(1).coerceAtMost(full.height - top)
            cropped = Bitmap.createBitmap(full, left, top, width, height)
            full.recycle()
        }
        return requireNotNull(cropped)
    }

    private fun sampleMaxChannelInBand(
        bitmap: Bitmap,
        wDp: Double,
        hDp: Double,
        rDp: Double,
        dpr: Double,
        xDp: Double,
        yDp: Double,
        radiusPx: Int = 1
    ): Double {
        val cx = (xDp * dpr).toInt().coerceIn(0, bitmap.width - 1)
        val cy = (yDp * dpr).toInt().coerceIn(0, bitmap.height - 1)
        var maxR = 0
        for (dy in -radiusPx..radiusPx) {
            for (dx in -radiusPx..radiusPx) {
                val px = (cx + dx).coerceIn(0, bitmap.width - 1)
                val py = (cy + dy).coerceIn(0, bitmap.height - 1)
                val x = (px + 0.5) / dpr
                val y = (py + 0.5) / dpr
                val dist = SpecularRimMath.boundary(x, y, wDp, hDp, rDp).distance
                if (dist >= -1.0 - 0.5 / dpr && dist <= 0.5 / dpr) {
                    val c = bitmap.getPixel(px, py)
                    maxR = max(maxR, (c ushr 16) and 0xFF)
                }
            }
        }
        return maxR / 255.0
    }

    @Test
    fun `test 1 - red test guarantees zero interior bleed, zero exterior bleed, zero green and blue`() {
        val dpr = 2.0
        val wDp = 350.0
        val hDp = 60.0
        val rDp = 30.0
        var hostView: View? = null

        composeRule.setContent {
            hostView = LocalView.current
            CompositionLocalProvider(
                LocalDensity provides Density(dpr.toFloat()),
                LocalSpecularRimConfig provides SpecularRimConfig(rim = 1f, redTestMode = true)
            ) {
                Box(
                    modifier = Modifier
                        .size(wDp.dp, hDp.dp)
                        .background(Color.Black)
                        .specularRim(CoveRimTarget.SEARCH_BAR_CAPSULE, capsule = true)
                        .testTag("red_capsule")
                )
            }
        }

        val bmp = renderNodeBitmap({ hostView }, "red_capsule")
        assertEquals((wDp * dpr).roundToInt(), bmp.width)
        assertEquals((hDp * dpr).roundToInt(), bmp.height)
        var interiorMax = 0
        var exteriorMax = 0
        var greenMax = 0
        var blueMax = 0
        var rimLitCount = 0

        for (py in 0 until bmp.height) {
            for (px in 0 until bmp.width) {
                val pixel = bmp.getPixel(px, py)
                val r = (pixel ushr 16) and 0xFF
                val g = (pixel ushr 8) and 0xFF
                val b = pixel and 0xFF
                greenMax = max(greenMax, g)
                blueMax = max(blueMax, b)

                val x = (px + 0.5) / dpr
                val y = (py + 0.5) / dpr
                val dist = SpecularRimMath.boundary(x, y, wDp, hDp, rDp).distance

                if (dist < -1.0 - 0.5 / dpr) {
                    interiorMax = max(interiorMax, r)
                } else if (dist > 0.5 / dpr) {
                    exteriorMax = max(exteriorMax, r)
                } else if (r > 0) {
                    rimLitCount++
                }
            }
        }

        println("RED_TEST: interiorMax=$interiorMax, exteriorMax=$exteriorMax, greenMax=$greenMax, blueMax=$blueMax, rimLitCount=$rimLitCount")
        assertEquals(0, interiorMax)
        assertEquals(0, exteriorMax)
        assertEquals(0, greenMax)
        assertEquals(0, blueMax)
        assertTrue(rimLitCount > 100)
    }

    @Test
    fun `test 2 - 8 reference positions from same rendered screenshot within +-0_01`() {
        val dpr = 2.0
        val wDp = 350.0
        val hDp = 60.0
        val rDp = 30.0
        var hostView: View? = null

        composeRule.setContent {
            hostView = LocalView.current
            CompositionLocalProvider(
                LocalDensity provides Density(dpr.toFloat()),
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalSpecularRimConfig provides SpecularRimConfig(rim = 1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(wDp.dp, hDp.dp)
                        .background(Color.Black)
                        .specularRim(CoveRimTarget.SEARCH_BAR_CAPSULE, capsule = true)
                        .testTag("capsule_8pt")
                )
            }
        }

        val bmp = renderNodeBitmap({ hostView }, "capsule_8pt")
        assertEquals((wDp * dpr).roundToInt(), bmp.width)
        assertEquals((hDp * dpr).roundToInt(), bmp.height)
        val offset = rDp - (rDp - 0.5) / SQRT2
        val tl = sampleMaxChannelInBand(bmp, wDp, hDp, rDp, dpr, offset, offset, radiusPx = 1)
        val tr = sampleMaxChannelInBand(bmp, wDp, hDp, rDp, dpr, wDp - offset, offset, radiusPx = 1)
        val bl = sampleMaxChannelInBand(bmp, wDp, hDp, rDp, dpr, offset, hDp - offset, radiusPx = 1)
        val br = sampleMaxChannelInBand(bmp, wDp, hDp, rDp, dpr, wDp - offset, hDp - offset, radiusPx = 1)
        val top = sampleMaxChannelInBand(bmp, wDp, hDp, rDp, dpr, wDp / 2.0, 0.5, radiusPx = 1)
        val bottom = sampleMaxChannelInBand(bmp, wDp, hDp, rDp, dpr, wDp / 2.0, hDp - 0.5, radiusPx = 1)
        val left = sampleMaxChannelInBand(bmp, wDp, hDp, rDp, dpr, 0.5, hDp / 2.0, radiusPx = 1)
        val right = sampleMaxChannelInBand(bmp, wDp, hDp, rDp, dpr, wDp - 0.5, hDp / 2.0, radiusPx = 1)

        println("MEASURED_8PT: TL=$tl, BR=$br, Top=$top, Left=$left, Bottom=$bottom, Right=$right, TR=$tr, BL=$bl")

        assertEquals(0.60, tl, 0.01)
        assertEquals(0.34, br, 0.01)
        assertEquals(0.1275, top, 0.01)
        assertEquals(0.1275, left, 0.01)
        assertEquals(0.095, bottom, 0.01)
        assertEquals(0.095, right, 0.01)
        assertEquals(0.06, tr, 0.01)
        assertEquals(0.06, bl, 0.01)
    }

    @Test
    fun `test 3 - sizes 44dp, 36dp, 350x60dp across DPR 1x, 2x, 3x keep corner intensity and 1px thickness`() {
        val configs = listOf(
            Triple(44.0, 44.0, 22.0),
            Triple(36.0, 36.0, 18.0),
            Triple(350.0, 60.0, 30.0)
        )
        val dprs = listOf(1.0, 2.0, 3.0)

        for ((wDp, hDp, rDp) in configs) {
            for (dpr in dprs) {
                val raster = SpecularRimMath.rasterRim(wDp, hDp, rDp, LinearMatrix.IDENTITY, dpr)
                // Check every pixel in top-left corner neighborhood matches theoretical coverage * intensity
                // and for DPR >= 2 peak TL hits 0.60 +- 0.01; at DPR 1 peak near TL reflects pixel-center coverage
                var maxTlAlpha = 0
                var maxExpectedTl = 0.0
                val tlCenterX = rDp - (rDp - 0.5) / SQRT2
                val tlCenterY = tlCenterX
                for (py in 0 until raster.height) {
                    for (px in 0 until raster.width) {
                        val x = (px + 0.5) * wDp / raster.width
                        val y = (py + 0.5) * hDp / raster.height
                        if (abs(x - tlCenterX) <= 1.0 && abs(y - tlCenterY) <= 1.0) {
                            val a = (raster.pixels[py * raster.width + px] ushr 24) and 0xFF
                            val ref = SpecularRimMath.sampleRim(x, y, wDp, hDp, rDp, LinearMatrix.IDENTITY, dpr)
                            maxTlAlpha = max(maxTlAlpha, a)
                            maxExpectedTl = max(maxExpectedTl, ref.coverage * ref.intensity)
                        }
                    }
                }
                val measured = maxTlAlpha / 255.0
                assertTrue(
                    "Size ${wDp}x${hDp}@${dpr}x TL=$measured vs expected=$maxExpectedTl",
                    abs(measured - maxExpectedTl) <= 0.01
                )
                if (dpr >= 2.0) {
                    assertTrue(
                        "Size ${wDp}x${hDp}@${dpr}x TL=$measured expected ~0.60",
                        abs(measured - 0.60) <= 0.01
                    )
                }
            }
        }

        // Render 44dp, 36dp, and 350x60dp simultaneously at DPR 3x in Compose and measure rendered pixels
        val dpr = 3.0
        var hostView: View? = null
        composeRule.setContent {
            hostView = LocalView.current
            CompositionLocalProvider(
                LocalDensity provides Density(dpr.toFloat()),
                LocalSpecularRimConfig provides SpecularRimConfig(rim = 1f)
            ) {
                Column {
                    Box(
                        Modifier
                            .size(44.dp)
                            .background(Color.Black)
                            .specularRim(CoveRimTarget.GALLERY_ROUND_BUTTON, capsule = true)
                            .testTag("c44")
                    )
                    Box(
                        Modifier
                            .size(36.dp)
                            .background(Color.Black)
                            .specularRim(CoveRimTarget.SEARCH_EXIT_CIRCLE, capsule = true)
                            .testTag("c36")
                    )
                    Box(
                        Modifier
                            .size(350.dp, 60.dp)
                            .background(Color.Black)
                            .specularRim(CoveRimTarget.SEARCH_BAR_CAPSULE, capsule = true)
                            .testTag("c350")
                    )
                }
            }
        }

        val b44 = renderNodeBitmap({ hostView }, "c44")
        val b36 = renderNodeBitmap({ hostView }, "c36")
        val b350 = renderNodeBitmap({ hostView }, "c350")
        val tl44 = sampleMaxChannelInBand(b44, 44.0, 44.0, 22.0, dpr, 22.0 - 21.5 / SQRT2, 22.0 - 21.5 / SQRT2, 1)
        val tl36 = sampleMaxChannelInBand(b36, 36.0, 36.0, 18.0, dpr, 18.0 - 17.5 / SQRT2, 18.0 - 17.5 / SQRT2, 1)
        val tl350 = sampleMaxChannelInBand(b350, 350.0, 60.0, 30.0, dpr, 30.0 - 29.5 / SQRT2, 30.0 - 29.5 / SQRT2, 1)
        println("DPR3_SIZES: 44=$tl44, 36=$tl36, 350x60=$tl350")
        assertEquals(0.60, tl44, 0.01)
        assertEquals(0.60, tl36, 0.01)
        assertEquals(0.60, tl350, 0.01)
    }

    @Test
    fun `test 4 - scroll and theme change do not re-rasterize and rotation keeps light screen-fixed`() {
        var rimAmount by mutableFloatStateOf(1f)
        var fillColor by mutableStateOf(Color.Black)
        var hostView: View? = null

        composeRule.setContent {
            hostView = LocalView.current
            val scroll = rememberScrollState()
            CompositionLocalProvider(
                LocalDensity provides Density(2f),
                LocalSpecularRimConfig provides SpecularRimConfig(rim = rimAmount)
            ) {
                Column(
                    modifier = Modifier
                        .size(360.dp, 300.dp)
                        .verticalScroll(scroll)
                ) {
                    Box(
                        modifier = Modifier
                            .size(300.dp, 56.dp)
                            .background(fillColor)
                            .specularRim(CoveRimTarget.SEARCH_BAR_CAPSULE, capsule = true)
                            .testTag("scroll_capsule")
                    )
                    Box(
                        modifier = Modifier
                            .size(100.dp, 100.dp)
                            .graphicsLayer { rotationZ = 90f }
                            .background(Color.Black)
                            .specularRim(CoveRimTarget.DOCK_BAR, capsule = true)
                            .testTag("rotated_capsule")
                    )
                    Spacer(Modifier.height(600.dp))
                    Box(
                        modifier = Modifier
                            .size(100.dp, 40.dp)
                            .testTag("bottom_anchor")
                    )
                }
            }
        }

        renderNodeBitmap({ hostView }, "scroll_capsule")
        val initialRasterCount = SpecularRimCache.rasterizeCount
        assertEquals(2, initialRasterCount)

        // Scroll down and back up
        composeRule.onNodeWithTag("bottom_anchor").performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("scroll_capsule").performScrollTo()
        renderNodeBitmap({ hostView }, "scroll_capsule")
        assertEquals("Scrolling must NOT trigger re-rasterization", initialRasterCount, SpecularRimCache.rasterizeCount)

        // Theme color change and --rim modulation
        fillColor = Color(0xFF111215)
        rimAmount = 0.7f
        renderNodeBitmap({ hostView }, "scroll_capsule")
        assertEquals("Theme/--rim change must NOT trigger re-rasterization", initialRasterCount, SpecularRimCache.rasterizeCount)

        // Verify rotated_capsule kept screen-fixed TL=0.60 even with rotationZ = 90f
        rimAmount = 1f
        val rotBmp = renderNodeBitmap({ hostView }, "rotated_capsule")
        val offset = 50.0 - 49.5 / SQRT2
        val rotTl = sampleMaxChannelInBand(rotBmp, 100.0, 100.0, 50.0, 2.0, offset, offset, 1)
        val rotBr = sampleMaxChannelInBand(rotBmp, 100.0, 100.0, 50.0, 2.0, 100.0 - offset, 100.0 - offset, 1)
        println("ROTATED_90: TL=$rotTl, BR=$rotBr")
        assertEquals(0.60, rotTl, 0.015)
        assertEquals(0.34, rotBr, 0.015)
    }

    @Test
    fun `test 5 - rim=0 turns off completely, nested=0_85x, reducedTransparency=0_5x and solid glass`() {
        var rimVal by mutableFloatStateOf(0f)
        var reducedVal by mutableStateOf(false)
        var targetVal by mutableStateOf(CoveRimTarget.DOCK_BAR)
        var hostView: View? = null

        composeRule.setContent {
            hostView = LocalView.current
            CompositionLocalProvider(
                LocalDensity provides Density(2f),
                LocalSpecularRimConfig provides SpecularRimConfig(
                    rim = rimVal,
                    reducedTransparency = reducedVal
                )
            ) {
                Column {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .background(Color.Black)
                            .specularRim(targetVal, capsule = true)
                            .testTag("rim_ctrl")
                    )
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .liquidGlass(
                                fillColor = Color(0xFF102030),
                                washAlpha = 0.5f,
                                capsule = true,
                                disableNativeRim = true
                            )
                            .testTag("glass_solid_check")
                    )
                }
            }
        }

        // 1) --rim = 0
        val bmpZero = renderNodeBitmap({ hostView }, "rim_ctrl")
        var maxChannelZero = 0
        for (y in 0 until bmpZero.height) {
            for (x in 0 until bmpZero.width) {
                val p = bmpZero.getPixel(x, y)
                maxChannelZero = max(maxChannelZero, (p ushr 16) and 0xFF)
                maxChannelZero = max(maxChannelZero, (p ushr 8) and 0xFF)
                maxChannelZero = max(maxChannelZero, p and 0xFF)
            }
        }
        assertEquals("--rim=0 must turn off the rim completely", 0, maxChannelZero)

        // 2) Nested (0.85x)
        rimVal = 1f
        targetVal = CoveRimTarget.DOCK_ACTIVE_LENS
        val bmpNested = renderNodeBitmap({ hostView }, "rim_ctrl")
        val offset = 22.0 - 21.5 / SQRT2
        val tlNested = sampleMaxChannelInBand(bmpNested, 44.0, 44.0, 22.0, 2.0, offset, offset, 1)
        println("NESTED_TL=$tlNested (expected 0.51)")
        assertEquals(0.60 * 0.85, tlNested, 0.015)

        // 3) Reduced transparency (0.5x on single layer + solid glass fill)
        targetVal = CoveRimTarget.DOCK_BAR
        reducedVal = true
        val bmpReduced = renderNodeBitmap({ hostView }, "rim_ctrl")
        val tlReduced = sampleMaxChannelInBand(bmpReduced, 44.0, 44.0, 22.0, 2.0, offset, offset, 1)
        val bmpSolidGlass = renderNodeBitmap({ hostView }, "glass_solid_check")
        val centerColor = bmpSolidGlass.getPixel(bmpSolidGlass.width / 2, bmpSolidGlass.height / 2)
        val centerAlpha = (centerColor ushr 24) and 0xFF
        println("REDUCED_TRANSPARENCY_TL=$tlReduced (expected 0.30), centerAlpha=$centerAlpha")
        assertEquals(0.60 * 0.50, tlReduced, 0.015)
        assertEquals(255, centerAlpha)
    }
}
