package com.example.ui.theme

import android.content.Context
import android.database.ContentObserver
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Rim ownership layer.
 * Nested controls (e.g. active lens inside a glass dock) receive 0.85x intensity.
 */
enum class RimLayer(val factor: Float) {
    SINGLE(1.0f),
    NESTED(0.85f)
}

/**
 * Explicit opt-in registry of Cove's glass controls that own a physical Specular Rim.
 * Cards, lists, backgrounds, and plain text are strictly excluded.
 */
enum class CoveRimTarget(val layer: RimLayer) {
    SEARCH_BAR_CAPSULE(RimLayer.SINGLE),
    DOCK_BAR(RimLayer.SINGLE),
    DOCK_ACTIVE_LENS(RimLayer.NESTED),
    SEARCH_MODE_CAPSULE(RimLayer.SINGLE),
    SEARCH_EXIT_CIRCLE(RimLayer.SINGLE),
    GALLERY_TITLE_CAPSULE(RimLayer.SINGLE),
    GALLERY_ROUND_BUTTON(RimLayer.SINGLE),
    HISTORY_SEARCH_CAPSULE(RimLayer.SINGLE),
    HISTORY_FILTER_PILL(RimLayer.SINGLE),
    MINI_PLAYER_CAPSULE(RimLayer.SINGLE),
    FILE_ACTION_MENU(RimLayer.SINGLE),
    FILE_ACTION_DIALOG(RimLayer.SINGLE),
    FILE_ACTION_CAPSULE(RimLayer.SINGLE),
    FILE_ACTION_ROUND_BUTTON(RimLayer.SINGLE),
    FILE_ACTION_MORE_BUTTON(RimLayer.SINGLE),
    SETTINGS_CAPSULE(RimLayer.SINGLE),
    SETTINGS_SEGMENT_PILL(RimLayer.NESTED),
    SETTINGS_SWITCH(RimLayer.SINGLE),
    SETTINGS_ROUND_BUTTON(RimLayer.SINGLE),
    SETTINGS_DIALOG(RimLayer.SINGLE)
}

@Immutable
data class SpecularRimConfig(
    /** Global intensity scale (--rim), clamped to [0f, 1f]. 0f turns off the rim completely. */
    val rim: Float = 1f,
    /** Accessibility reduced-transparency mode: 0.5x rim opacity and solid glass surfaces. */
    val reducedTransparency: Boolean = false,
    /** Diagnostic red-test mode: renders (255, 0, 0) instead of (255, 255, 255). */
    val redTestMode: Boolean = false
)

val LocalSpecularRimConfig = compositionLocalOf { SpecularRimConfig() }

/**
 * Cache of rasterized specular rim ImageBitmaps keyed by geometry + DPR + linear transform matrix.
 * Position, scroll offset, theme colors, --rim, layer, and accessibility opacity do NOT invalidate the raster.
 */
object SpecularRimCache {
    private const val MAX_ENTRIES = 64
    private val map = object : LinkedHashMap<String, ImageBitmap>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean {
            return size > MAX_ENTRIES
        }
    }

    @Volatile
    var rasterizeCount: Int = 0
        private set

    fun buildKey(
        wDp: Double,
        hDp: Double,
        rDp: Double,
        dpr: Double,
        m: LinearMatrix,
        redTestMode: Boolean
    ): String {
        val values = doubleArrayOf(wDp, hDp, rDp, dpr, m.m0, m.m1, m.m2, m.m3)
        return buildString(96) {
            for (i in values.indices) {
                if (i > 0) append('|')
                append(String.format(Locale.US, "%.5f", values[i]))
            }
            if (redTestMode) append("|R")
        }
    }

    @Synchronized
    fun getOrRasterize(
        key: String,
        wDp: Double,
        hDp: Double,
        rDp: Double,
        dpr: Double,
        m: LinearMatrix,
        redTestMode: Boolean
    ): ImageBitmap {
        map[key]?.let { return it }
        val raster = SpecularRimMath.rasterRim(
            w = wDp,
            h = hDp,
            r = rDp,
            m = m,
            dpr = dpr,
            redTestMode = redTestMode
        )
        val bitmap = Bitmap.createBitmap(raster.width, raster.height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(raster.pixels, 0, raster.width, 0, 0, raster.width, raster.height)
        val imageBitmap = bitmap.asImageBitmap()
        map[key] = imageBitmap
        rasterizeCount++
        return imageBitmap
    }

    @Synchronized
    fun clear() {
        map.clear()
    }

    @Synchronized
    fun resetStats() {
        rasterizeCount = 0
    }
}

private fun readSystemReducedTransparency(context: Context): Boolean = runCatching {
    Settings.Global.getInt(context.contentResolver, "disable_window_blurs", 0) == 1 ||
        Settings.Secure.getInt(context.contentResolver, "accessibility_reduce_transparency", 0) == 1
}.getOrDefault(false)

/**
 * Root observer analogous to observeRims() in web: attaches once at app root,
 * observes system reduced-transparency settings, and cleans up on dispose.
 */
@Composable
fun ObserveSpecularRims(
    rim: Float = 1f,
    redTestMode: Boolean = false,
    reducedTransparencyOverride: Boolean? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    var systemReducedTransparency by remember {
        mutableStateOf(readSystemReducedTransparency(context))
    }

    DisposableEffect(context) {
        val resolver = context.contentResolver
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                systemReducedTransparency = readSystemReducedTransparency(context)
            }
        }
        runCatching {
            resolver.registerContentObserver(
                Settings.Global.getUriFor("disable_window_blurs"),
                false,
                observer
            )
            resolver.registerContentObserver(
                Settings.Secure.getUriFor("accessibility_reduce_transparency"),
                false,
                observer
            )
        }
        onDispose {
            runCatching { resolver.unregisterContentObserver(observer) }
            SpecularRimCache.clear()
        }
    }

    val effectiveReducedTransparency = reducedTransparencyOverride ?: systemReducedTransparency
    val config = remember(rim, effectiveReducedTransparency, redTestMode) {
        SpecularRimConfig(
            rim = rim.coerceIn(0f, 1f),
            reducedTransparency = effectiveReducedTransparency,
            redTestMode = redTestMode
        )
    }

    CompositionLocalProvider(LocalSpecularRimConfig provides config) {
        content()
    }
}

/**
 * Attaches a physically calculated 1px screen-space Specular Rim to an explicitly opted-in control.
 * Draws on top of content without altering layout size, position, padding, or touch handling.
 */
fun Modifier.specularRim(
    target: CoveRimTarget,
    radius: Dp = 0.dp,
    capsule: Boolean = false,
    configOverride: SpecularRimConfig? = null
): Modifier = this.then(
    SpecularRimElement(
        target = target,
        radius = radius,
        capsule = capsule,
        configOverride = configOverride
    )
)

private class SpecularRimNode(
    var target: CoveRimTarget,
    var radius: Dp,
    var capsule: Boolean,
    var configOverride: SpecularRimConfig?
) : Modifier.Node(),
    DrawModifierNode,
    CompositionLocalConsumerModifierNode,
    GlobalPositionAwareModifierNode {

    private var cachedKey: String? = null
    private var cachedBitmap: ImageBitmap? = null
    private var linearMatrix: LinearMatrix = LinearMatrix.IDENTITY

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        linearMatrix = extractLinearMatrix(coordinates)
    }

    override fun ContentDrawScope.draw() {
        drawContent()

        val config = configOverride ?: currentValueOf(LocalSpecularRimConfig)
        val accessibilityFactor = if (config.reducedTransparency) 0.5f else 1f
        val finalOpacity = config.rim.coerceIn(0f, 1f) * target.layer.factor * accessibilityFactor
        if (finalOpacity <= 0f) return

        val dpr = currentValueOf(LocalDensity).density.toDouble().coerceAtLeast(0.5)
        val wDp = size.width / dpr
        val hDp = size.height / dpr
        if (wDp <= 0.0 || hDp <= 0.0) return

        val rDp = if (capsule) {
            min(wDp, hDp) / 2.0
        } else {
            radius.value.toDouble().coerceIn(0.0, min(wDp, hDp) / 2.0)
        }

        val coords = runCatching { requireLayoutCoordinates() }.getOrNull()
        val m = if (coords != null && coords.isAttached) {
            extractLinearMatrix(coords).also { linearMatrix = it }
        } else {
            linearMatrix
        }

        val key = SpecularRimCache.buildKey(wDp, hDp, rDp, dpr, m, config.redTestMode)
        val bitmap = if (cachedKey == key && cachedBitmap != null) {
            cachedBitmap!!
        } else {
            SpecularRimCache.getOrRasterize(
                key = key,
                wDp = wDp,
                hDp = hDp,
                rDp = rDp,
                dpr = dpr,
                m = m,
                redTestMode = config.redTestMode
            ).also {
                cachedKey = key
                cachedBitmap = it
            }
        }

        val dstW = size.width.roundToInt().coerceAtLeast(1)
        val dstH = size.height.roundToInt().coerceAtLeast(1)
        val quality = if (bitmap.width == dstW && bitmap.height == dstH) {
            FilterQuality.None
        } else {
            FilterQuality.Low
        }

        drawImage(
            image = bitmap,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(bitmap.width, bitmap.height),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(dstW, dstH),
            alpha = finalOpacity,
            filterQuality = quality
        )
    }

    private fun extractLinearMatrix(coordinates: LayoutCoordinates): LinearMatrix {
        if (!coordinates.isAttached) return LinearMatrix.IDENTITY
        val p0 = coordinates.localToWindow(Offset.Zero)
        val px = coordinates.localToWindow(Offset(1000f, 0f))
        val py = coordinates.localToWindow(Offset(0f, 1000f))
        if (!p0.isSpecified || !px.isSpecified || !py.isSpecified) return LinearMatrix.IDENTITY

        val m0 = ((px.x - p0.x) / 1000f).toDouble()
        val m1 = ((px.y - p0.y) / 1000f).toDouble()
        val m2 = ((py.x - p0.x) / 1000f).toDouble()
        val m3 = ((py.y - p0.y) / 1000f).toDouble()
        val det = m0 * m3 - m1 * m2
        return if (abs(det) < 1e-8) LinearMatrix.IDENTITY else LinearMatrix(m0, m1, m2, m3)
    }
}

private class SpecularRimElement(
    val target: CoveRimTarget,
    val radius: Dp,
    val capsule: Boolean,
    val configOverride: SpecularRimConfig?
) : ModifierNodeElement<SpecularRimNode>() {

    override fun create(): SpecularRimNode = SpecularRimNode(
        target = target,
        radius = radius,
        capsule = capsule,
        configOverride = configOverride
    )

    override fun update(node: SpecularRimNode) {
        node.target = target
        node.radius = radius
        node.capsule = capsule
        node.configOverride = configOverride
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SpecularRimElement) return false
        return target == other.target &&
            radius == other.radius &&
            capsule == other.capsule &&
            configOverride == other.configOverride
    }

    override fun hashCode(): Int {
        var result = target.hashCode()
        result = 31 * result + radius.hashCode()
        result = 31 * result + capsule.hashCode()
        result = 31 * result + (configOverride?.hashCode() ?: 0)
        return result
    }
}
