package com.example.ui.theme

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * Screen-space normal specular rim model. No fill, shadow or blur.
 * Matrices contain only the linear part of the transform in DOM/parent order:
 * column-major [m0, m1, m2, m3] corresponding to:
 * | m0  m2 |
 * | m1  m3 |
 */
data class LinearMatrix(
    val m0: Double,
    val m1: Double,
    val m2: Double,
    val m3: Double
) {
    companion object {
        val IDENTITY = LinearMatrix(1.0, 0.0, 0.0, 1.0)
    }
}

data class BoundarySample(
    val distance: Double,
    val nx: Double,
    val ny: Double
)

data class RimSample(
    val coverage: Double,
    val intensity: Double
)

data class RimRaster(
    val pixels: IntArray,
    val width: Int,
    val height: Int
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RimRaster) return false
        return width == other.width && height == other.height && pixels.contentEquals(other.pixels)
    }

    override fun hashCode(): Int {
        var result = pixels.contentHashCode()
        result = 31 * result + width
        result = 31 * result + height
        return result
    }
}

object SpecularRimMath {
    private val SQRT2 = sqrt(2.0)

    fun multiply(a: LinearMatrix, b: LinearMatrix): LinearMatrix = LinearMatrix(
        m0 = a.m0 * b.m0 + a.m2 * b.m1,
        m1 = a.m1 * b.m0 + a.m3 * b.m1,
        m2 = a.m0 * b.m2 + a.m2 * b.m3,
        m3 = a.m1 * b.m2 + a.m3 * b.m3
    )

    /**
     * Physical specular rim intensity for outward screen-space normal (nx, ny).
     * Light L = (-1/sqrt(2), -1/sqrt(2)), screen y downward.
     * I = 0.06 + 0.54 * max(0, n·L)^6 + 0.28 * max(0, -n·L)^6
     */
    fun intensity(nx: Double, ny: Double): Double {
        val dot = -(nx + ny) / SQRT2
        return 0.06 + 0.54 * max(0.0, dot).pow(6.0) + 0.28 * max(0.0, -dot).pow(6.0)
    }

    /** Signed distance and outward normal of a rounded rectangle. */
    fun boundary(x: Double, y: Double, w: Double, h: Double, radius: Double): BoundarySample {
        val r = max(0.0, min(radius, min(w / 2.0, h / 2.0)))
        val px = x - w / 2.0
        val py = y - h / 2.0
        val qx = abs(px) - (w / 2.0 - r)
        val qy = abs(py) - (h / 2.0 - r)
        val ox = max(qx, 0.0)
        val oy = max(qy, 0.0)
        val length = hypot(ox, oy)
        val distance = min(max(qx, qy), 0.0) + length - r
        val nx = when {
            length > 0.0 -> sign(px) * ox / length
            qx > qy -> sign(px)
            else -> 0.0
        }
        val ny = when {
            length > 0.0 -> sign(py) * oy / length
            qx > qy -> 0.0
            else -> sign(py)
        }
        return BoundarySample(distance = distance, nx = nx, ny = ny)
    }

    fun sampleRim(
        x: Double,
        y: Double,
        w: Double,
        h: Double,
        r: Double,
        m: LinearMatrix = LinearMatrix.IDENTITY,
        dpr: Double = 1.0
    ): RimSample {
        val b = boundary(x, y, w, h, r)
        val det = m.m0 * m.m3 - m.m1 * m.m2
        if (abs(det) < 1e-8) return RimSample(coverage = 0.0, intensity = 0.0)
        // Normals transform by inverse transpose: rotation never rotates the light.
        val sx = (m.m3 * b.nx - m.m1 * b.ny) / det
        val sy = (-m.m2 * b.nx + m.m0 * b.ny) / det
        val norm = hypot(sx, sy)
        if (norm == 0.0) return RimSample(coverage = 0.0, intensity = 0.0)
        val d = b.distance / norm
        val aa = 1.0 / dpr
        val coverage = max(0.0, min(1.0, 0.5 - (abs(d + 0.5) - 0.5) / aa))
        return RimSample(coverage = coverage, intensity = intensity(sx / norm, sy / norm))
    }

    fun rasterRim(
        w: Double,
        h: Double,
        r: Double,
        m: LinearMatrix = LinearMatrix.IDENTITY,
        dpr: Double = 1.0,
        redTestMode: Boolean = false
    ): RimRaster {
        // Higher local sampling for a scaled control keeps the *screen* stroke 1px.
        val scale = max(max(hypot(m.m0, m.m1), hypot(m.m2, m.m3)), 0.01)
        // Transform matrices can have finite precision drift (e.g. 120.00000001 after 90° turn).
        val pw = max(1, ceil(w * dpr * scale - 1e-4).toInt())
        val ph = max(1, ceil(h * dpr * scale - 1e-4).toInt())
        val pixels = IntArray(pw * ph)
        val det = abs(m.m0 * m.m3 - m.m1 * m.m2)
        if (det < 1e-8) return RimRaster(pixels = pixels, width = pw, height = ph)

        val inverseBound = sqrt(m.m0 * m.m0 + m.m1 * m.m1 + m.m2 * m.m2 + m.m3 * m.m3) / det
        val band = (1.0 + 1.0 / dpr) * inverseBound
        val radius = max(0.0, min(r, min(w / 2.0, h / 2.0)))

        // Only the boundary band is sampled; work scales with perimeter, not area.
        for (row in 0 until ph) {
            val y = (row + 0.5) * h / ph
            val dy = max(max(radius - y, y - (h - radius)), 0.0)
            val outer = radius - sqrt(max(0.0, (radius + band) * (radius + band) - dy * dy))
            val innerRad = max(0.0, radius - band)
            val inner = max(band, radius - sqrt(max(0.0, innerRad * innerRad - dy * dy)))
            val full = y < band || y > h - band || dy > max(0.0, radius - band)
            val left = max(0, kotlin.math.floor(outer * pw / w).toInt())
            val leftEnd = min(pw, ceil(inner * pw / w).toInt())
            val right = max(leftEnd, kotlin.math.floor((w - inner) * pw / w).toInt())
            val rightEnd = min(pw, ceil((w - outer) * pw / w).toInt())

            var col = if (full) 0 else left
            val colEnd = if (full) pw else rightEnd
            while (col < colEnd) {
                if (!full && col >= leftEnd && col < right) {
                    col = right
                    continue
                }
                val s = sampleRim((col + 0.5) * w / pw, y, w, h, radius, m, dpr)
                if (s.coverage > 0.0) {
                    val alpha = (255.0 * s.coverage * s.intensity).roundToInt().coerceIn(0, 255)
                    if (alpha > 0) {
                        pixels[row * pw + col] = if (redTestMode) {
                            (alpha shl 24) or 0x00FF0000
                        } else {
                            (alpha shl 24) or 0x00FFFFFF
                        }
                    }
                }
                col++
            }
        }
        return RimRaster(pixels = pixels, width = pw, height = ph)
    }

    internal fun angleToRadians(value: Double, unit: String = "deg"): Double = when (unit) {
        "turn" -> value * 2.0 * PI
        "rad" -> value
        else -> value * PI / 180.0
    }
}
