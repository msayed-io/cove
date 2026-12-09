package com.example.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

private val SQRT2 = sqrt(2.0)

class SpecularRimMathTest {

    private fun assertClose(actual: Double, expected: Double, tolerance: Double = 1e-10) {
        assertTrue(
            "Expected $expected ± $tolerance, got $actual (diff=${abs(actual - expected)})",
            abs(actual - expected) < tolerance
        )
    }

    @Test
    fun `physical rim reference intensities at all 8 positions`() {
        val n = 1.0 / SQRT2
        assertClose(SpecularRimMath.intensity(-n, -n), 0.60)
        assertClose(SpecularRimMath.intensity(n, n), 0.34)
        assertClose(SpecularRimMath.intensity(0.0, -1.0), 0.1275)
        assertClose(SpecularRimMath.intensity(-1.0, 0.0), 0.1275)
        assertClose(SpecularRimMath.intensity(0.0, 1.0), 0.095)
        assertClose(SpecularRimMath.intensity(1.0, 0.0), 0.095)
        assertClose(SpecularRimMath.intensity(n, -n), 0.06)
        assertClose(SpecularRimMath.intensity(-n, n), 0.06)
    }

    @Test
    fun `edge-only 1px ring for 350x60, 44x44, and 36x36 at DPR 1, 2, 3`() {
        val shapes = listOf(
            Triple(350.0, 60.0, 30.0),
            Triple(44.0, 44.0, 22.0),
            Triple(36.0, 36.0, 18.0)
        )
        val dprs = listOf(1.0, 2.0, 3.0)

        for ((w, h, r) in shapes) {
            for (dpr in dprs) {
                val frame = SpecularRimMath.rasterRim(w, h, r, LinearMatrix.IDENTITY, dpr)
                var count = 0
                for (row in 0 until frame.height) {
                    for (col in 0 until frame.width) {
                        val argb = frame.pixels[row * frame.width + col]
                        val alpha = (argb ushr 24) and 0xFF
                        val red = (argb ushr 16) and 0xFF
                        val green = (argb ushr 8) and 0xFF
                        val blue = argb and 0xFF

                        val x = (col + 0.5) * w / frame.width
                        val y = (row + 0.5) * h / frame.height
                        val d = SpecularRimMath.boundary(x, y, w, h, r).distance

                        if (d < -1.0 - 0.5 / dpr || d > 0.5 / dpr) {
                            assertEquals(
                                "Outside 1px band plus pixel AA at ($x, $y) for ${w}x${h}@${dpr}x",
                                0,
                                alpha
                            )
                        }
                        if (alpha > 0) {
                            count++
                            assertEquals(255, red)
                            assertEquals(255, green)
                            assertEquals(255, blue)
                        }
                        val reference = SpecularRimMath.sampleRim(x, y, w, h, r, LinearMatrix.IDENTITY, dpr)
                        assertEquals(
                            (255.0 * reference.coverage * reference.intensity).roundToInt(),
                            alpha
                        )
                    }
                }
                assertTrue("Expected >100 lit rim pixels for ${w}x${h}@${dpr}x, got $count", count > 100)
                assertEquals(
                    0.0,
                    SpecularRimMath.sampleRim(w / 2.0, h / 2.0, w, h, r).coverage,
                    0.0
                )
            }
        }
    }

    @Test
    fun `rotation keeps light screen-fixed and scaled stroke stays one screen pixel`() {
        val turn = LinearMatrix(0.0, 1.0, -1.0, 0.0)
        assertClose(SpecularRimMath.sampleRim(175.0, 0.5, 350.0, 60.0, 30.0, turn).intensity, 0.095)

        val scale = LinearMatrix(2.0, 0.0, 0.0, 2.0)
        assertClose(SpecularRimMath.sampleRim(175.0, 0.25, 350.0, 60.0, 30.0, scale, 3.0).coverage, 1.0)
        assertClose(SpecularRimMath.sampleRim(175.0, 0.75, 350.0, 60.0, 30.0, scale, 3.0).coverage, 0.0)

        val s = 1.0 / SQRT2
        val rotate45 = LinearMatrix(s, s, -s, s)
        assertClose(SpecularRimMath.sampleRim(0.5, 30.0, 350.0, 60.0, 30.0, rotate45).intensity, 0.60)
    }

    @Test
    fun `nonuniform scale uses inverse-transpose normals`() {
        val m = LinearMatrix(1.3, 0.0, 0.0, 1.15)
        val d = SpecularRimMath.sampleRim(8.95, 8.95, 60.0, 60.0, 30.0, m, 3.0)
        val nx = -1.0 / 1.3
        val ny = -1.0 / 1.15
        val n = hypot(nx, ny)
        assertClose(d.intensity, SpecularRimMath.intensity(nx / n, ny / n))
    }
}
