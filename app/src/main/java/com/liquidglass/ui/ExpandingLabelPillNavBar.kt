package com.liquidglass.ui

import android.content.Context
import android.graphics.*
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLUtils
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewTreeObserver
import androidx.annotation.ColorInt
import java.lang.ref.WeakReference
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.*

/**
 * 2026 Expanding Active-Label Pill Navigation Bar — Native Android 10+ (API 29+)
 *
 * Architecture:
 * - TextureView + dedicated EGL14 OpenGL ES 3.0 (#version 300 es) render thread.
 * - True premultiplied alpha transparency (works over any XML/Compose layout on API 29+ with zero RenderEffect/AGSL dependency).
 * - Live Backdrop Optical Refraction (API 29+): event-driven ViewTreeObserver.OnDrawListener + Choreographer-coalesced
 *   clipped region capture + GLUtils.texSubImage2D + 9-tap Vogel frost + lenticular RGB chromatic dispersion.
 * - Analytical 32-bit GPU SDF (sdRoundedBox + gradRoundedBox) for anti-aliased capsule & trailing orb.
 * - Dual-texture optical refraction (inactiveTex vs activeTex) with magnification and Fresnel inner specular.
 * - GPU-computed 1px physical screen-space Specular Rim matching the web engine.
 * - 250Hz sub-stepped Spring physics for identical feel across 60Hz, 90Hz, and 120Hz displays.
 * - Power-efficient: render thread sleeps when springs and backdrop are at rest (0% idle CPU/GPU).
 */
class ExpandingLabelPillNavBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : TextureView(context, attrs, defStyleAttr), TextureView.SurfaceTextureListener {

    enum class BarMode {
        /** 4-tab or N-tab floating capsule (optional trailing detached action/search orb). */
        FLOATING_CAPSULE,
        /** Inactive tabs show icons only; active/dragged tab dynamically expands to reveal its label. */
        EXPANDING_LABEL,
        /** Pure icon-only floating glass dock. */
        ICON_ONLY
    }

    enum class IconType {
        HOME, GRID, RADIO, LIBRARY, COMPASS, BOOKMARK, PLUS, INBOX, PROFILE,
        SPARKLE, MIC, SEARCH, PLAY, PREV, NEXT, DOCS, MUSIC, VIDEO, PHOTOS, SETTINGS
    }

    data class TabItem(
        val id: String,
        val label: String,
        val icon: IconType
    )

    data class GlassTheme(
        @ColorInt val trackFill: Int,
        @ColorInt val activeBg: Int,
        @ColorInt val inactiveText: Int,
        @ColorInt val activeText: Int,
        @ColorInt val accentText: Int,
        val glassTint: FloatArray,
        val edgeTint: FloatArray,
        val isDark: Boolean
    ) {
        companion object {
            fun light() = GlassTheme(
                trackFill = Color.parseColor("#CFCFD2"),
                activeBg = Color.parseColor("#E3E3E6"),
                inactiveText = Color.argb(225, 24, 24, 28),
                activeText = Color.parseColor("#000000"),
                accentText = Color.parseColor("#007AFF"),
                glassTint = floatArrayOf(0.89f, 0.89f, 0.90f),
                edgeTint = floatArrayOf(1.0f, 1.0f, 1.0f),
                isDark = false
            )

            fun glacier() = GlassTheme(
                trackFill = Color.parseColor("#DCE3EF"),
                activeBg = Color.parseColor("#F8FAFF"),
                inactiveText = Color.parseColor("#64748B"),
                activeText = Color.parseColor("#0F172A"),
                accentText = Color.parseColor("#4F46E5"),
                glassTint = floatArrayOf(0.96f, 0.98f, 1.0f),
                edgeTint = floatArrayOf(0.85f, 0.92f, 1.0f),
                isDark = false
            )

            fun pastel() = GlassTheme(
                trackFill = Color.parseColor("#E4D8F2"),
                activeBg = Color.parseColor("#FBF8FF"),
                inactiveText = Color.argb(133, 35, 20, 60),
                activeText = Color.parseColor("#1A0F2E"),
                accentText = Color.parseColor("#9333EA"),
                glassTint = floatArrayOf(0.99f, 0.97f, 1.0f),
                edgeTint = floatArrayOf(1.0f, 0.93f, 0.98f),
                isDark = false
            )

            fun dark() = GlassTheme(
                trackFill = Color.parseColor("#2C2C2E"),
                activeBg = Color.parseColor("#3A3A3C"),
                inactiveText = Color.argb(245, 255, 255, 255),
                activeText = Color.parseColor("#FFFFFF"),
                accentText = Color.parseColor("#0A84FF"),
                glassTint = floatArrayOf(0.24f, 0.24f, 0.26f),
                edgeTint = floatArrayOf(1.0f, 1.0f, 1.0f),
                isDark = true
            )
        }
    }

    // =========================================================================
    //  Public Configuration API
    // =========================================================================

    var onTabSelectedListener: ((index: Int, item: TabItem) -> Unit)? = null
    var onTrailingOrbClickListener: (() -> Unit)? = null

    private var barMode: BarMode = BarMode.EXPANDING_LABEL
    private var theme: GlassTheme = GlassTheme.light()
    private var items: List<TabItem> = listOf(
        TabItem("docs", "Docs", IconType.DOCS),
        TabItem("music", "Audio", IconType.MUSIC),
        TabItem("video", "Video", IconType.VIDEO),
        TabItem("photos", "Photos", IconType.PHOTOS)
    )
    private var trailingOrbIcon: IconType? = null
    @ColorInt private var trailingOrbBgColor: Int? = null
    @ColorInt private var trailingOrbIconColor: Int? = null

    fun configure(
        tabs: List<TabItem>,
        mode: BarMode = BarMode.EXPANDING_LABEL,
        theme: GlassTheme = GlassTheme.light(),
        initialIndex: Int = 2,
        trailingOrb: IconType? = null,
        @ColorInt trailingOrbColor: Int? = null,
        @ColorInt trailingOrbTint: Int? = null
    ) {
        require(tabs.isNotEmpty()) { "tabs must not be empty" }
        this.items = tabs
        this.barMode = mode
        this.theme = theme
        this.trailingOrbIcon = trailingOrb
        this.trailingOrbBgColor = trailingOrbColor
        this.trailingOrbIconColor = trailingOrbTint
        val safeIdx = initialIndex.coerceIn(0, tabs.lastIndex)
        activeIdx = safeIdx
        lastExpandingIdx = safeIdx
        resetGeometryAndSprings(safeIdx)
        requestTextureRedraw()
        wakeRenderer()
    }

    fun setTheme(newTheme: GlassTheme) {
        this.theme = newTheme
        requestTextureRedraw()
        if (backdropEnabled) scheduleBackdropCapture()
        wakeRenderer()
    }

    fun selectTab(index: Int, animate: Boolean = true) {
        val idx = index.coerceIn(0, items.lastIndex)
        var changedItem: TabItem? = null
        if (animate) {
            synchronized(stateLock) {
                val target = snapTarget(idx)
                changedItem = go(target.first, target.second, idx)
            }
        } else {
            synchronized(stateLock) {
                if (idx != activeIdx) changedItem = items[idx]
                activeIdx = idx
                lastExpandingIdx = idx
            }
            resetGeometryAndSprings(idx)
            requestTextureRedraw()
        }
        changedItem?.let { onTabSelectedListener?.invoke(idx, it) }
        wakeRenderer()
    }

    /**
     * Enables real-time Apple-grade optical refraction of a live View behind this navigation bar
     * (e.g., RecyclerView, NestedScrollView, ViewPager2, ComposeView, or root content container).
     * Works identically on Android 10 (API 29) and above with zero polling and zero idle battery drain.
     *
     * @param sourceView The View behind the bar to sample, or null to disable live backdrop refraction.
     * @param captureScale Resolution scale for backdrop capture (0.5f = 4x fewer pixels, fast & smooth).
     * @param frostBlurRadius Optical frost radius in logical dp for the resting glass bar.
     * @param glassOpacity Opacity of the translucent glass tint over the live refracted backdrop.
     * @param fallbackBgColor Optional background color beneath transparent source views.
     */
    @JvmOverloads
    fun setBackdropSource(
        sourceView: View?,
        captureScale: Float = 0.5f,
        frostBlurRadius: Float = 2.4f,
        glassOpacity: Float = 0.18f,
        @ColorInt fallbackBgColor: Int? = null
    ) {
        detachBackdropObserver()
        backdropSourceRef = sourceView?.let { WeakReference(it) }
        backdropEnabled = sourceView != null
        backdropCaptureScale = captureScale.coerceIn(0.25f, 1.0f)
        backdropFrostRadius = frostBlurRadius.coerceIn(0f, 8f)
        backdropGlassOpacity = glassOpacity.coerceIn(0.1f, 0.95f)
        backdropFallbackBg = fallbackBgColor

        requestTextureRedraw()
        if (sourceView != null && isAttachedToWindow) {
            attachBackdropObserver(sourceView)
            scheduleBackdropCapture()
        }
        wakeRenderer()
    }

    /** Manually triggers a single coalesced backdrop capture (e.g., if updating a video/Surface manually). */
    fun notifyBackdropChanged() {
        if (backdropEnabled) scheduleBackdropCapture()
    }

    // =========================================================================
    //  Live Backdrop Capture State (Event-Driven, Zero Polling)
    // =========================================================================

    private var backdropSourceRef: WeakReference<View>? = null
    @Volatile private var backdropEnabled = false
    private var backdropCaptureScale = 0.5f
    @Volatile private var backdropFrostRadius = 2.4f
    @Volatile private var backdropGlassOpacity = 0.18f
    @ColorInt private var backdropFallbackBg: Int? = null

    private var backdropObserverAttached = false
    private var isCapturingBackdrop = false
    private val backdropCapturePending = AtomicBoolean(false)
    private val backdropDirty = AtomicBoolean(false)
    private val backdropLock = Any()
    private var backdropBitmap: Bitmap? = null
    private val navWindowLoc = IntArray(2)
    private val srcWindowLoc = IntArray(2)

    private val backdropDrawListener = ViewTreeObserver.OnDrawListener {
        if (!isCapturingBackdrop && backdropEnabled && isAttachedToWindow && surfaceReady.get()) {
            scheduleBackdropCapture()
        }
    }

    private fun attachBackdropObserver(src: View) {
        if (backdropObserverAttached) return
        val vto = src.viewTreeObserver
        if (vto.isAlive) {
            vto.addOnDrawListener(backdropDrawListener)
            backdropObserverAttached = true
        }
    }

    private fun detachBackdropObserver() {
        backdropCapturePending.set(false)
        if (!backdropObserverAttached) return
        val src = backdropSourceRef?.get()
        val vto = src?.viewTreeObserver
        if (vto != null && vto.isAlive) {
            vto.removeOnDrawListener(backdropDrawListener)
        }
        backdropObserverAttached = false
    }

    private fun scheduleBackdropCapture() {
        if (!backdropEnabled || !isAttachedToWindow) return
        if (backdropCapturePending.compareAndSet(false, true)) {
            postOnAnimation { captureBackdropNow() }
        }
    }

    private fun captureBackdropNow() {
        backdropCapturePending.set(false)
        val src = backdropSourceRef?.get() ?: return
        if (src === this || !backdropEnabled || !isAttachedToWindow || !src.isAttachedToWindow) return
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        getLocationInWindow(navWindowLoc)
        src.getLocationInWindow(srcWindowLoc)
        val relX = (navWindowLoc[0] - srcWindowLoc[0]).toFloat()
        val relY = (navWindowLoc[1] - srcWindowLoc[1]).toFloat()

        val bw = max(1, (w * backdropCaptureScale).roundToInt())
        val bh = max(1, (h * backdropCaptureScale).roundToInt())

        synchronized(backdropLock) {
            var bmp = backdropBitmap
            if (bmp == null || bmp.width != bw || bmp.height != bh) {
                bmp?.recycle()
                bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                backdropBitmap = bmp
            }

            isCapturingBackdrop = true
            try {
                val c = Canvas(bmp!!)
                val bg = backdropFallbackBg ?: if (theme.isDark) Color.BLACK else Color.WHITE
                c.drawColor(bg)
                c.save()
                c.scale(backdropCaptureScale, backdropCaptureScale)
                c.translate(-relX, -relY)
                c.clipRect(relX, relY, relX + w.toFloat(), relY + h.toFloat())
                try {
                    src.draw(c)
                } catch (_: Throwable) {
                    // Fallback safely if a child view uses HARDWARE bitmaps or unsupported software draw ops
                } finally {
                    c.restore()
                }
            } finally {
                isCapturingBackdrop = false
            }
            backdropDirty.set(true)
        }
        wakeRenderer()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val src = backdropSourceRef?.get()
        if (backdropEnabled && src != null) {
            attachBackdropObserver(src)
            scheduleBackdropCapture()
        }
    }

    override fun onDetachedFromWindow() {
        detachBackdropObserver()
        super.onDetachedFromWindow()
    }

    // =========================================================================
    //  Spring Physics & Layout State (Logical DP Coordinates)
    // =========================================================================

    private class Spring(var x: Float, var w: Float, var z: Float) {
        var v: Float = 0f
        var t: Float = x

        fun step(dt: Float) {
            val a = -w * w * (x - t) - 2f * z * w * v
            v += a * dt
            x += v * dt
        }

        fun snap(value: Float) {
            x = value
            t = value
            v = 0f
        }

        fun isActive(eps: Float = 0.02f): Boolean =
            abs(v) > eps || abs(x - t) > eps
    }

    private val density = resources.displayMetrics.density
    private val padX = 24f
    private val padY = 20f

    private var logicalW = 356f
    private var logicalH = 62f
    private var barW = 286f
    private var barPad = 4f
    private var pillH = 54f
    private var slotW = 69.5f
    private var minX = 38f
    private var maxX = 248f
    private var infW = 18f
    private var infH = 14f
    private var magFactor = 0.10f

    // Expanding mode springs
    private val expandingInactW = 58f
    private val expandingActW = 140f
    private var slotXSprings: MutableList<Spring> = mutableListOf()
    private var labelAlphaSprings: MutableList<Spring> = mutableListOf()
    private var lastExpandingIdx = 2

    // Core lens springs
    private val cxSpring = Spring(38f, 11f, 0.72f)
    private val wdSpring = Spring(72f, 13f, 0.70f)
    private val kSpring = Spring(0f, 24f, 1.0f)
    private val glassSpring = Spring(0f, 22f, 1.0f)

    private var activeIdx = 2
    private var held = false
    private var moving = false
    private var startDist = 0f

    // Touch / Drag state
    private data class DragState(
        val x0: Float,
        val off: Float,
        val inside: Boolean,
        var moved: Boolean,
        var lastX: Float,
        var lastT: Long,
        var vx: Float,
        val targetIdx: Int,
        val onOrb: Boolean
    )

    private var drag: DragState? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val holdRunnable = Runnable {
        val d = drag
        if (d != null && d.inside) {
            press()
            glassSpring.t = 1f
            wakeRenderer()
        }
    }

    // Offscreen bitmaps for dual-texture refraction
    private val texDirty = AtomicBoolean(true)
    private val stateLock = Any()
    private var inactiveBitmap: Bitmap? = null
    private var activeBitmap: Bitmap? = null
    private var texScale = 3f
    private val labelTypeface: Typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)

    // =========================================================================
    //  GL Thread & EGL14 State
    // =========================================================================

    private var renderThread: RenderThread? = null
    private val surfaceReady = AtomicBoolean(false)
    private var surfaceWidthPx = 0
    private var surfaceHeightPx = 0

    init {
        isOpaque = false
        surfaceTextureListener = this
        resetGeometryAndSprings(2)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredW = ((logicalW + padX * 2f) * density).roundToInt()
        val desiredH = ((logicalH + padY * 2f) * density).roundToInt()
        val w = resolveSize(desiredW, widthMeasureSpec)
        val h = resolveSize(desiredH, heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    private fun computeLayoutMetrics() {
        val hasOrb = barMode == BarMode.FLOATING_CAPSULE && trailingOrbIcon != null
        val orbGap = 10f
        when (barMode) {
            BarMode.FLOATING_CAPSULE -> {
                logicalH = 62f
                barPad = 4f
                pillH = logicalH - barPad * 2f
                barW = (items.size * 69.5f + barPad * 2f).coerceIn(200f, 310f)
                logicalW = if (hasOrb) barW + orbGap + logicalH else barW
                slotW = (barW - barPad * 2f) / items.size
                minX = barPad + 0.5f * slotW
                maxX = barPad + (items.size - 0.5f) * slotW
                infW = 20f; infH = 16f; magFactor = 0.10f
            }
            BarMode.EXPANDING_LABEL -> {
                logicalH = 58f
                barPad = 5f
                pillH = logicalH - barPad * 2f
                barW = barPad * 2f + expandingActW + (items.size - 1) * expandingInactW
                logicalW = barW
                minX = barPad + expandingActW * 0.5f
                maxX = barW - barPad - expandingActW * 0.5f
                infW = 16f; infH = 13f; magFactor = 0.08f
            }
            BarMode.ICON_ONLY -> {
                logicalH = 56f
                barPad = 4f
                pillH = logicalH - barPad * 2f
                barW = (items.size * 60.4f + barPad * 2f).coerceIn(180f, 330f)
                logicalW = barW
                slotW = (barW - barPad * 2f) / items.size
                minX = barPad + 0.5f * slotW
                maxX = barPad + (items.size - 0.5f) * slotW
                infW = 18f; infH = 15f; magFactor = 0.12f
            }
        }
    }

    private fun expandingLayoutFor(selIdx: Int): List<Pair<Float, Float>> {
        var cursor = barPad
        return items.indices.map { i ->
            val w = if (i == selIdx) expandingActW else expandingInactW
            val cx = cursor + w * 0.5f
            cursor += w
            cx to w
        }
    }

    private fun resetGeometryAndSprings(selIdx: Int) {
        synchronized(stateLock) {
            computeLayoutMetrics()
            if (barMode == BarMode.EXPANDING_LABEL) {
                val lay = expandingLayoutFor(selIdx)
                slotXSprings = lay.map { Spring(it.first, 12f, 0.78f) }.toMutableList()
                labelAlphaSprings = items.indices.map { i ->
                    Spring(if (i == selIdx) 1f else 0f, 24f, 0.95f)
                }.toMutableList()
                cxSpring.snap(lay[selIdx].first)
                wdSpring.snap(expandingActW)
            } else {
                val cx = barPad + (selIdx + 0.5f) * slotW
                val pw = slotW + 4f
                cxSpring.snap(cx)
                wdSpring.snap(pw)
            }
            kSpring.snap(0f)
            glassSpring.snap(0f)
            held = false
            moving = false
        }
        requestLayout()
    }

    private fun hitTest(x: Float): Int {
        return if (barMode == BarMode.EXPANDING_LABEL) {
            var best = 0
            var bestD = Float.MAX_VALUE
            for (i in slotXSprings.indices) {
                val d = abs(x - slotXSprings[i].x)
                if (d < bestD) { bestD = d; best = i }
            }
            best
        } else {
            ((x - barPad) / slotW).toInt().coerceIn(0, items.lastIndex)
        }
    }

    private fun snapTarget(idx: Int): Pair<Float, Float> {
        return if (barMode == BarMode.EXPANDING_LABEL) {
            val lay = expandingLayoutFor(idx)
            for (k in lay.indices) {
                slotXSprings[k].t = lay[k].first
                labelAlphaSprings[k].t = if (k == idx) 1f else 0f
            }
            lastExpandingIdx = idx
            lay[idx].first to expandingActW
        } else {
            val cx = barPad + (idx + 0.5f) * slotW
            cx to (slotW + 4f)
        }
    }

    private fun press() {
        held = true
        kSpring.w = 24f; kSpring.z = 1.0f; kSpring.t = 1f
    }

    private fun release() {
        held = false
        kSpring.w = 15f; kSpring.z = 0.45f; kSpring.t = 0f
    }

    private fun go(targetX: Float, targetW: Float, idx: Int): TabItem? {
        cxSpring.t = targetX
        wdSpring.t = targetW
        cxSpring.w = 11f; cxSpring.z = 0.72f
        startDist = abs(cxSpring.x - cxSpring.t)
        moving = startDist > 2f
        if (!moving || !held) release()
        return if (idx != activeIdx) {
            activeIdx = idx
            items[idx]
        } else null
    }

    // =========================================================================
    //  Touch & Drag Handling
    // =========================================================================

    private fun toLogicalX(rawX: Float): Float {
        val totalLogicalW = logicalW + padX * 2f
        val scale = if (width > 0) width / totalLogicalW else density
        return rawX / scale - padX
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val lx = toLogicalX(event.x)
        val hasOrb = barMode == BarMode.FLOATING_CAPSULE && trailingOrbIcon != null
        val isOnOrb = hasOrb && lx > barW + 4f

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                synchronized(stateLock) {
                    val inside = !isOnOrb && abs(lx - cxSpring.x) < (wdSpring.x + infW) * 0.5f
                    drag = DragState(
                        x0 = lx,
                        off = lx - cxSpring.x,
                        inside = inside,
                        moved = false,
                        lastX = lx,
                        lastT = System.nanoTime(),
                        vx = 0f,
                        targetIdx = if (isOnOrb) -1 else hitTest(lx),
                        onOrb = isOnOrb
                    )
                    moving = false
                    if (inside) {
                        mainHandler.postDelayed(holdRunnable, 90L)
                    }
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                synchronized(stateLock) {
                    val d = drag ?: return true
                    val now = System.nanoTime()
                    if (abs(lx - d.x0) > 3f) d.moved = true
                    if (d.moved && d.inside) {
                        if (!held) {
                            press()
                            glassSpring.t = 1f
                        }
                        var p = lx - d.off
                        if (p < minX) p = minX + (p - minX) * 0.28f
                        else if (p > maxX) p = maxX + (p - maxX) * 0.28f

                        val dt = max((now - d.lastT) / 1_000_000_000f, 0.004f)
                        d.vx = d.vx * 0.65f + ((lx - d.lastX) / dt) * 0.35f
                        cxSpring.x = p; cxSpring.t = p; cxSpring.v = 0f

                        if (barMode == BarMode.EXPANDING_LABEL) {
                            val best = hitTest(p)
                            if (best != lastExpandingIdx) {
                                val lay = expandingLayoutFor(best)
                                for (k in lay.indices) {
                                    slotXSprings[k].t = lay[k].first
                                    labelAlphaSprings[k].t = if (k == best) 1f else 0f
                                }
                                lastExpandingIdx = best
                            }
                        }
                    }
                    d.lastX = lx
                    d.lastT = now
                }
                wakeRenderer()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                mainHandler.removeCallbacks(holdRunnable)
                parent?.requestDisallowInterceptTouchEvent(false)
                var orbClicked = false
                var selectedIdx = -1
                var selectedItem: TabItem? = null
                synchronized(stateLock) {
                    val d = drag ?: return true
                    drag = null
                    glassSpring.t = 0f
                    if (d.onOrb && !d.moved) {
                        orbClicked = true
                    } else if (d.moved && d.inside) {
                        cxSpring.v = d.vx.coerceIn(-900f, 900f)
                        val idx = hitTest(cxSpring.x + cxSpring.v * 0.055f).coerceIn(0, items.lastIndex)
                        val target = snapTarget(idx)
                        selectedItem = go(target.first, target.second, idx)
                        if (selectedItem != null) selectedIdx = idx
                    } else if (!d.onOrb) {
                        release()
                        val idx = d.targetIdx.coerceIn(0, items.lastIndex)
                        val target = snapTarget(idx)
                        selectedItem = go(target.first, target.second, idx)
                        if (selectedItem != null) selectedIdx = idx
                    }
                }
                if (orbClicked) onTrailingOrbClickListener?.invoke()
                selectedItem?.let { onTabSelectedListener?.invoke(selectedIdx, it) }
                wakeRenderer()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    // =========================================================================
    //  Offscreen Texture Rendering (Inactive & Active Bitmaps)
    // =========================================================================

    private fun requestTextureRedraw() {
        texDirty.set(true)
    }

    private fun ensureBitmaps(): Pair<Bitmap, Bitmap> {
        val totalW = ((logicalW + padX * 2f) * texScale).roundToInt().coerceAtLeast(1)
        val totalH = ((logicalH + padY * 2f) * texScale).roundToInt().coerceAtLeast(1)
        var inact = inactiveBitmap
        var act = activeBitmap
        if (inact == null || inact.width != totalW || inact.height != totalH) {
            inact?.recycle()
            act?.recycle()
            inact = Bitmap.createBitmap(totalW, totalH, Bitmap.Config.ARGB_8888)
            act = Bitmap.createBitmap(totalW, totalH, Bitmap.Config.ARGB_8888)
            inactiveBitmap = inact
            activeBitmap = act
        }
        return inact!! to act!!
    }

    private fun drawDualTextures() {
        val (inactBmp, actBmp) = ensureBitmaps()
        drawSingleTexture(inactBmp, isAct = false)
        drawSingleTexture(actBmp, isAct = true)
    }

    private fun drawSingleTexture(bmp: Bitmap, isAct: Boolean) {
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        canvas.save()
        canvas.scale(texScale, texScale)

        // When live backdrop is enabled, keep activeTex background transparent so live refracted pixels show through!
        if (isAct && !backdropEnabled) {
            canvas.drawColor(theme.activeBg)
        } else if (!isAct && barMode == BarMode.FLOATING_CAPSULE && trailingOrbIcon != null) {
            val orbCx = padX + barW + 10f + logicalH * 0.5f
            val orbCy = padY + logicalH * 0.5f
            val orbIconCol = trailingOrbIconColor ?: theme.activeText
            drawVectorIcon(canvas, trailingOrbIcon!!, orbCx, orbCy, orbIconCol, filled = false)
        }

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = labelTypeface
        }

        when (barMode) {
            BarMode.FLOATING_CAPSULE -> {
                textPaint.textSize = 10.5f
                textPaint.textAlign = Paint.Align.CENTER
                val col = if (isAct) theme.accentText else theme.inactiveText
                textPaint.color = col
                items.forEachIndexed { idx, item ->
                    val cx = padX + barPad + (idx + 0.5f) * slotW
                    drawVectorIcon(canvas, item.icon, cx, padY + 23f, col, filled = isAct)
                    canvas.drawText(item.label, cx, padY + 49f, textPaint)
                }
            }
            BarMode.EXPANDING_LABEL -> {
                textPaint.textSize = 13.5f
                textPaint.textAlign = Paint.Align.LEFT
                val col = if (isAct) theme.activeText else theme.inactiveText
                items.forEachIndexed { idx, item ->
                    val a = labelAlphaSprings.getOrNull(idx)?.x?.coerceIn(0f, 1f) ?: 0f
                    val cx = padX + (slotXSprings.getOrNull(idx)?.x ?: 0f)
                    val iconOffset = -26f * a
                    drawVectorIcon(canvas, item.icon, cx + iconOffset, padY + logicalH * 0.5f, col, filled = isAct)
                    if (isAct && a > 0.02f) {
                        textPaint.color = col
                        textPaint.alpha = (a * 255f).roundToInt().coerceIn(0, 255)
                        val fm = textPaint.fontMetrics
                        val baselineY = padY + logicalH * 0.5f - (fm.ascent + fm.descent) * 0.5f
                        canvas.drawText(item.label, cx - 8f, baselineY, textPaint)
                    }
                }
            }
            BarMode.ICON_ONLY -> {
                val col = if (isAct) theme.accentText else theme.inactiveText
                items.forEachIndexed { idx, item ->
                    val cx = padX + barPad + (idx + 0.5f) * slotW
                    drawVectorIcon(canvas, item.icon, cx, padY + logicalH * 0.5f, col, filled = isAct)
                }
            }
        }
        canvas.restore()
    }

    private fun drawVectorIcon(
        canvas: Canvas,
        icon: IconType,
        cx: Float,
        cy: Float,
        @ColorInt color: Int,
        filled: Boolean
    ) {
        canvas.save()
        canvas.translate(cx, cy)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeWidth = 1.85f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            style = if (filled) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        }

        when (icon) {
            IconType.HOME -> {
                val path = Path().apply {
                    moveTo(-8.5f, -1f); lineTo(0f, -8.5f); lineTo(8.5f, -1f)
                    lineTo(8.5f, 8f); quadTo(8.5f, 9f, 7.5f, 9f)
                    lineTo(2.8f, 9f); lineTo(2.8f, 3.2f); lineTo(-2.8f, 3.2f); lineTo(-2.8f, 9f)
                    lineTo(-7.5f, 9f); quadTo(-8.5f, 9f, -8.5f, 8f); close()
                }
                canvas.drawPath(path, p)
            }
            IconType.GRID -> {
                val s = 3.3f; val g = 1.7f
                val coords = arrayOf(
                    floatArrayOf(-g - s * 2, -g - s * 2),
                    floatArrayOf(g, -g - s * 2),
                    floatArrayOf(-g - s * 2, g),
                    floatArrayOf(g, g)
                )
                for (c in coords) {
                    canvas.drawRoundRect(c[0], c[1], c[0] + s * 2, c[1] + s * 2, 2f, 2f, p)
                }
            }
            IconType.RADIO -> {
                val fillP = Paint(p).apply { style = Paint.Style.FILL }
                canvas.drawCircle(0f, 0.5f, 2.1f, fillP)
                p.style = Paint.Style.STROKE
                for (rad in floatArrayOf(5.2f, 8.8f)) {
                    val rect = RectF(-rad, 0.5f - rad, rad, 0.5f + rad)
                    canvas.drawArc(rect, -140f, 100f, false, p)
                    canvas.drawArc(rect, 40f, 100f, false, p)
                }
            }
            IconType.LIBRARY -> {
                canvas.drawRoundRect(-7.5f, -4f, 7.5f, 8.5f, 2.3f, 2.3f, p)
                p.style = Paint.Style.STROKE
                canvas.drawLine(-5.2f, -7f, 5.2f, -7f, p)
                canvas.drawLine(-3.2f, -9.6f, 3.2f, -9.6f, p)
            }
            IconType.SEARCH -> {
                p.style = Paint.Style.STROKE
                canvas.drawCircle(-1.5f, -1.5f, 6.5f, p)
                canvas.drawLine(3.2f, 3.2f, 8f, 8f, p)
            }
            IconType.PLUS -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = 2.2f
                canvas.drawLine(-7f, 0f, 7f, 0f, p)
                canvas.drawLine(0f, -7f, 0f, 7f, p)
            }
            IconType.SPARKLE -> {
                val path = Path().apply {
                    moveTo(0f, -8.5f); quadTo(0f, 0f, 8.5f, 0f)
                    quadTo(0f, 0f, 0f, 8.5f); quadTo(0f, 0f, -8.5f, 0f)
                    quadTo(0f, 0f, 0f, -8.5f); close()
                }
                canvas.drawPath(path, p)
            }
            IconType.PROFILE -> {
                canvas.drawCircle(0f, -3.5f, 3.6f, p)
                val rect = RectF(-6.8f, 1.7f, 6.8f, 15.3f)
                canvas.drawArc(rect, 207f, 126f, false, p)
            }
            IconType.DOCS -> {
                canvas.drawRoundRect(-6.5f, -8.5f, 6.5f, 8.5f, 2.2f, 2.2f, p)
                val inner = Paint(p).apply {
                    style = Paint.Style.STROKE
                    this.color = if (filled) Color.WHITE else color
                }
                canvas.drawLine(-3.2f, -3f, 3.2f, -3f, inner)
                canvas.drawLine(-3.2f, 0.5f, 3.2f, 0.5f, inner)
                canvas.drawLine(-3.2f, 4f, 1.5f, 4f, inner)
            }
            IconType.MUSIC -> {
                canvas.drawCircle(-2.5f, 5.2f, 3.2f, p)
                val path = Path().apply {
                    moveTo(0.7f, 5.2f); lineTo(0.7f, -7.5f)
                    lineTo(6.5f, -5.5f); lineTo(6.5f, -2.5f); lineTo(0.7f, -4.3f)
                }
                canvas.drawPath(path, p)
            }
            IconType.VIDEO -> {
                canvas.drawRoundRect(-8.5f, -5.5f, 3f, 5.5f, 2.2f, 2.2f, p)
                val tri = Path().apply {
                    moveTo(3.5f, -2.5f); lineTo(8.5f, -5.5f); lineTo(8.5f, 5.5f); lineTo(3.5f, 2.5f); close()
                }
                canvas.drawPath(tri, p)
            }
            IconType.PHOTOS -> {
                canvas.drawRoundRect(-8.5f, -7f, 8.5f, 7f, 2.4f, 2.4f, p)
                val inner = Paint(p).apply {
                    style = Paint.Style.STROKE
                    this.color = if (filled) Color.WHITE else color
                }
                val mtn = Path().apply {
                    moveTo(-6f, 4.5f); lineTo(-1.5f, -0.5f); lineTo(2f, 3f); lineTo(4.5f, 0.5f); lineTo(6.5f, 4.5f)
                }
                canvas.drawPath(mtn, inner)
            }
            IconType.COMPASS -> {
                canvas.drawCircle(0f, 0f, 8.5f, p)
                val inner = Paint(p).apply {
                    style = Paint.Style.STROKE
                    this.color = if (filled) Color.WHITE else color
                }
                val needle = Path().apply {
                    moveTo(-3.5f, 3.5f); lineTo(0f, -1.5f); lineTo(3.5f, -3.5f); lineTo(1.5f, 0f); close()
                }
                canvas.drawPath(needle, inner)
            }
            IconType.BOOKMARK -> {
                val path = Path().apply {
                    moveTo(-5.5f, -8.5f); lineTo(5.5f, -8.5f); lineTo(5.5f, 8.5f)
                    lineTo(0f, 4.2f); lineTo(-5.5f, 8.5f); close()
                }
                canvas.drawPath(path, p)
            }
            IconType.INBOX -> {
                canvas.drawRoundRect(-8.5f, -6f, 8.5f, 6f, 2.5f, 2.5f, p)
                val inner = Paint(p).apply {
                    style = Paint.Style.STROKE
                    this.color = if (filled) Color.WHITE else color
                }
                val flap = Path().apply {
                    moveTo(-8f, -4.5f); lineTo(0f, 1.5f); lineTo(8f, -4.5f)
                }
                canvas.drawPath(flap, inner)
            }
            IconType.MIC -> {
                canvas.drawRoundRect(-3f, -8f, 3f, 1.5f, 3f, 3f, p)
                p.style = Paint.Style.STROKE
                canvas.drawArc(RectF(-6f, -4.5f, 6f, 7.5f), 0f, 180f, false, p)
                canvas.drawLine(0f, 7.5f, 0f, 10f, p)
            }
            IconType.PLAY -> {
                val path = Path().apply { moveTo(-4f, -6.5f); lineTo(7f, 0f); lineTo(-4f, 6.5f); close() }
                canvas.drawPath(path, p)
            }
            IconType.PREV -> {
                val path = Path().apply { moveTo(5f, -6f); lineTo(-4f, 0f); lineTo(5f, 6f); close() }
                canvas.drawPath(path, p)
                p.style = Paint.Style.FILL
                canvas.drawRect(-6f, -6f, -4f, 6f, p)
            }
            IconType.NEXT -> {
                val path = Path().apply { moveTo(-5f, -6f); lineTo(4f, 0f); lineTo(-5f, 6f); close() }
                canvas.drawPath(path, p)
                p.style = Paint.Style.FILL
                canvas.drawRect(4f, -6f, 6f, 6f, p)
            }
            IconType.SETTINGS -> {
                val outerR = 8.4f
                val innerR = 6.2f
                val teeth = 8
                val gearPath = Path()
                for (i in 0 until teeth) {
                    val baseAngle = (i * 2.0 * Math.PI) / teeth
                    val a1 = baseAngle - 0.16
                    val a2 = baseAngle + 0.16
                    val a3 = baseAngle + Math.PI / teeth - 0.18
                    val a4 = baseAngle + Math.PI / teeth + 0.18
                    val p1x = (outerR * cos(a1)).toFloat()
                    val p1y = (outerR * sin(a1)).toFloat()
                    val p2x = (outerR * cos(a2)).toFloat()
                    val p2y = (outerR * sin(a2)).toFloat()
                    val p3x = (innerR * cos(a3)).toFloat()
                    val p3y = (innerR * sin(a3)).toFloat()
                    val p4x = (innerR * cos(a4)).toFloat()
                    val p4y = (innerR * sin(a4)).toFloat()
                    if (i == 0) gearPath.moveTo(p1x, p1y) else gearPath.lineTo(p1x, p1y)
                    gearPath.lineTo(p2x, p2y)
                    gearPath.lineTo(p3x, p3y)
                    gearPath.lineTo(p4x, p4y)
                }
                gearPath.close()
                canvas.drawPath(gearPath, p)
                val centerPaint = Paint(p).apply {
                    style = Paint.Style.STROKE
                    if (filled) {
                        this.color = if (theme.isDark) Color.BLACK else Color.WHITE
                    }
                }
                canvas.drawCircle(0f, 0f, 2.7f, centerPaint)
            }
        }
        canvas.restore()
    }

    // =========================================================================
    //  TextureView.SurfaceTextureListener
    // =========================================================================

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        renderThread?.shutdown()
        surfaceWidthPx = width
        surfaceHeightPx = height
        texDirty.set(true)
        if (backdropEnabled && backdropBitmap != null) backdropDirty.set(true)
        surfaceReady.set(true)
        renderThread = RenderThread(surface).apply { start() }
        if (backdropEnabled) scheduleBackdropCapture()
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        surfaceWidthPx = width
        surfaceHeightPx = height
        if (backdropEnabled) scheduleBackdropCapture()
        wakeRenderer()
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        surfaceReady.set(false)
        renderThread?.shutdown()
        renderThread = null
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    private fun wakeRenderer() {
        renderThread?.wake()
    }

    // =========================================================================
    //  Dedicated OpenGL ES 3.0 Render Thread
    // =========================================================================

    private inner class RenderThread(private val surfaceTexture: SurfaceTexture) : Thread("LiquidGlassGL") {
        private val lock = Object()
        @Volatile private var running = true
        @Volatile private var needsFrame = true

        private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

        private var program = 0
        private var vao = 0
        private var texInactive = 0
        private var texActive = 0
        private var texBackdrop = 0
        private var texAllocW = 0
        private var texAllocH = 0
        private var backdropAllocW = 0
        private var backdropAllocH = 0

        fun wake() {
            synchronized(lock) {
                needsFrame = true
                lock.notifyAll()
            }
        }

        fun shutdown() {
            running = false
            wake()
            try { join(500) } catch (_: InterruptedException) {}
        }

        override fun run() {
            if (!initEGL()) {
                releaseEGL()
                return
            }
            initGL()

            var lastNs = System.nanoTime()
            while (running && surfaceReady.get()) {
                val nowNs = System.nanoTime()
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = nowNs

                val nSteps = max(1, ceil(dt / 0.004f).toInt())
                val h = dt / nSteps

                var isStillActive: Boolean
                var cx: Float; var wd: Float; var k: Float; var g: Float
                synchronized(stateLock) {
                    for (s in 0 until nSteps) {
                        if (!(drag?.moved == true && drag?.inside == true)) cxSpring.step(h)
                        wdSpring.step(h)
                        kSpring.step(h)
                        glassSpring.step(h)
                        if (barMode == BarMode.EXPANDING_LABEL) {
                            for (sp in slotXSprings) sp.step(h)
                            for (sp in labelAlphaSprings) sp.step(h)
                        }
                    }

                    if (moving && held && abs(cxSpring.x - cxSpring.t) < 0.38f * startDist) release()
                    if (moving && abs(cxSpring.x - cxSpring.t) < 0.3f && abs(cxSpring.v) < 4f) moving = false

                    val expandingActive = barMode == BarMode.EXPANDING_LABEL &&
                        (slotXSprings.any { it.isActive(0.05f) } || labelAlphaSprings.any { it.isActive(0.01f) })
                    if (expandingActive) texDirty.set(true)

                    isStillActive = drag != null || cxSpring.isActive() || wdSpring.isActive() ||
                        kSpring.isActive() || glassSpring.isActive() || expandingActive

                    cx = cxSpring.x
                    wd = wdSpring.x
                    k = kSpring.x
                    g = max(0f, glassSpring.x)
                }

                if (texDirty.compareAndSet(true, false)) {
                    synchronized(stateLock) { drawDualTextures() }
                    uploadTextures()
                }

                if (backdropDirty.compareAndSet(true, false)) {
                    uploadBackdropTexture()
                }

                drawGLFrame(cx, wd, k, g)
                EGL14.eglSwapBuffers(eglDisplay, eglSurface)

                if (!isStillActive) {
                    synchronized(lock) {
                        needsFrame = false
                        while (running && !needsFrame) {
                            try { lock.wait() } catch (_: InterruptedException) {}
                        }
                        lastNs = System.nanoTime()
                    }
                }
            }

            releaseGL()
            releaseEGL()
        }

        private fun initEGL(): Boolean {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false
            val version = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return false

            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, 0x0040, // EGL_OPENGL_ES3_BIT_KHR
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] == 0) {
                return false
            }
            val config = configs[0]!!
            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, config, surfaceTexture, intArrayOf(EGL14.EGL_NONE), 0)
            return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
        }

        private fun initGL() {
            val vs = compileShader(GLES30.GL_VERTEX_SHADER, VS_SRC)
            val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, FS_SRC)
            program = GLES30.glCreateProgram().also {
                GLES30.glAttachShader(it, vs)
                GLES30.glAttachShader(it, fs)
                GLES30.glLinkProgram(it)
            }
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteShader(fs)

            val quad = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
            val vboBuf: FloatBuffer = ByteBuffer.allocateDirect(quad.size * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer().put(quad).apply { position(0) }

            val vaos = IntArray(1)
            val vbos = IntArray(1)
            GLES30.glGenVertexArrays(1, vaos, 0)
            GLES30.glGenBuffers(1, vbos, 0)
            vao = vaos[0]
            GLES30.glBindVertexArray(vao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbos[0])
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.size * 4, vboBuf, GLES30.GL_STATIC_DRAW)
            val posLoc = GLES30.glGetAttribLocation(program, "a_pos")
            GLES30.glEnableVertexAttribArray(posLoc)
            GLES30.glVertexAttribPointer(posLoc, 2, GLES30.GL_FLOAT, false, 0, 0)

            val texs = IntArray(3)
            GLES30.glGenTextures(3, texs, 0)
            texInactive = texs[0]
            texActive = texs[1]
            texBackdrop = texs[2]
            for (t in texs) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            }

            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        }

        private fun uploadTextures() {
            val inact = inactiveBitmap ?: return
            val act = activeBitmap ?: return
            val resize = inact.width != texAllocW || inact.height != texAllocH
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texInactive)
            if (resize) GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, inact, 0)
            else GLUtils.texSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, inact)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texActive)
            if (resize) GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, act, 0)
            else GLUtils.texSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, act)
            if (resize) {
                texAllocW = inact.width
                texAllocH = inact.height
            }
        }

        private fun uploadBackdropTexture() {
            synchronized(backdropLock) {
                val bmp = backdropBitmap ?: return
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texBackdrop)
                if (bmp.width != backdropAllocW || bmp.height != backdropAllocH) {
                    GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
                    backdropAllocW = bmp.width
                    backdropAllocH = bmp.height
                } else {
                    GLUtils.texSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, bmp)
                }
            }
        }

        private fun drawGLFrame(cx: Float, wd: Float, k: Float, g: Float) {
            val wPx = surfaceWidthPx.coerceAtLeast(1)
            val hPx = surfaceHeightPx.coerceAtLeast(1)
            GLES30.glViewport(0, 0, wPx, hPx)
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

            GLES30.glUseProgram(program)
            GLES30.glBindVertexArray(vao)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texInactive)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "u_inactiveTex"), 0)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texActive)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "u_activeTex"), 1)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texBackdrop)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "u_backdropTex"), 2)

            val resW = logicalW + padX * 2f
            val resH = logicalH + padY * 2f
            val pillW = max(24f, wd + infW * k)
            val pillHeight = max(20f, pillH + infH * k)
            val mag = max(0.9f, 1f + magFactor * k)
            val pxScale = 1f / max(0.5f, (wPx / resW))

            GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "u_res"), resW, resH)
            GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "u_pillCenter"), padX + cx, padY + logicalH * 0.5f)
            GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "u_pillHalfSize"), pillW * 0.5f, pillHeight * 0.5f)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "u_lift"), max(0f, g * k))
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "u_refract"), g * 1.25f)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "u_mag"), mag)
            GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "u_magPivot"), padX + cx, padY + logicalH * 0.5f)

            GLES30.glUniform3fv(GLES30.glGetUniformLocation(program, "u_glassTint"), 1, theme.glassTint, 0)
            GLES30.glUniform3fv(GLES30.glGetUniformLocation(program, "u_edgeTint"), 1, theme.edgeTint, 0)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "u_isDark"), if (theme.isDark) 1f else 0f)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "u_pxScale"), pxScale)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "u_dpr"), density)

            val hasBackdrop = backdropEnabled && backdropAllocW > 0
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "u_backdropEnabled"), if (hasBackdrop) 1f else 0f)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "u_frostRadius"), backdropFrostRadius)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "u_glassOpacity"), backdropGlassOpacity)

            // Parent Track SDF
            GLES30.glUniform4f(
                GLES30.glGetUniformLocation(program, "u_trackRect"),
                padX + barW * 0.5f, padY + logicalH * 0.5f, barW * 0.5f, logicalH * 0.5f
            )
            val tc = colorToVec4(theme.trackFill)
            GLES30.glUniform4f(GLES30.glGetUniformLocation(program, "u_trackColor"), tc[0], tc[1], tc[2], tc[3])

            // Optional Trailing Detached Orb SDF
            if (barMode == BarMode.FLOATING_CAPSULE && trailingOrbIcon != null) {
                val orbR = logicalH * 0.5f
                GLES30.glUniform4f(
                    GLES30.glGetUniformLocation(program, "u_extraRect"),
                    padX + barW + 10f + orbR, padY + orbR, orbR, orbR
                )
                val ec = colorToVec4(trailingOrbBgColor ?: theme.trackFill)
                GLES30.glUniform4f(GLES30.glGetUniformLocation(program, "u_extraColor"), ec[0], ec[1], ec[2], ec[3])
            } else {
                GLES30.glUniform4f(GLES30.glGetUniformLocation(program, "u_extraRect"), 0f, 0f, 0f, 0f)
                GLES30.glUniform4f(GLES30.glGetUniformLocation(program, "u_extraColor"), 0f, 0f, 0f, 0f)
            }

            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        }

        private fun compileShader(type: Int, src: String): Int {
            val sh = GLES30.glCreateShader(type)
            GLES30.glShaderSource(sh, src)
            GLES30.glCompileShader(sh)
            return sh
        }

        private fun releaseGL() {
            if (program != 0) GLES30.glDeleteProgram(program)
            if (texInactive != 0) GLES30.glDeleteTextures(3, intArrayOf(texInactive, texActive, texBackdrop), 0)
        }

        private fun releaseEGL() {
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
                if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
                EGL14.eglTerminate(eglDisplay)
            }
        }
    }

    private fun colorToVec4(@ColorInt c: Int): FloatArray = floatArrayOf(
        Color.red(c) / 255f,
        Color.green(c) / 255f,
        Color.blue(c) / 255f,
        Color.alpha(c) / 255f
    )

    companion object {
        private const val VS_SRC = """#version 300 es
            in vec2 a_pos;
            out vec2 v_uv;
            void main() {
                v_uv = a_pos * 0.5 + 0.5;
                v_uv.y = 1.0 - v_uv.y;
                gl_Position = vec4(a_pos, 0.0, 1.0);
            }
        """

        private const val FS_SRC = """#version 300 es
            precision highp float;
            in vec2 v_uv;
            out vec4 outColor;

            uniform sampler2D u_inactiveTex;
            uniform sampler2D u_activeTex;
            uniform sampler2D u_backdropTex;
            uniform vec2 u_res;
            uniform vec2 u_pillCenter;
            uniform vec2 u_pillHalfSize;
            uniform float u_lift;
            uniform float u_refract;
            uniform float u_mag;
            uniform vec2 u_magPivot;
            uniform vec3 u_glassTint;
            uniform vec3 u_edgeTint;
            uniform float u_isDark;
            uniform vec4 u_trackRect;
            uniform vec4 u_trackColor;
            uniform vec4 u_extraRect;
            uniform vec4 u_extraColor;
            uniform float u_pxScale;
            uniform float u_dpr;
            uniform float u_backdropEnabled;
            uniform float u_frostRadius;
            uniform float u_glassOpacity;

            float sdRoundedBox(vec2 p, vec2 b, float r) {
                vec2 q = abs(p) - b + r;
                return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
            }

            vec2 gradRoundedBox(vec2 p, vec2 b, float r) {
                float eps = 0.35;
                float dx = sdRoundedBox(p + vec2(eps, 0.0), b, r) - sdRoundedBox(p - vec2(eps, 0.0), b, r);
                float dy = sdRoundedBox(p + vec2(0.0, eps), b, r) - sdRoundedBox(p - vec2(0.0, eps), b, r);
                vec2 g = vec2(dx, dy);
                float len = length(g);
                return len > 1e-5 ? g / len : vec2(0.0);
            }

            vec2 magUVWithFactor(vec2 uv, float magFactor) {
                vec2 px = uv * u_res;
                vec2 unscaled = (px - u_magPivot) / magFactor + u_magPivot;
                return clamp(unscaled / u_res, 0.001, 0.999);
            }

            vec3 boostVibrancy(vec3 col, float sat) {
                float luma = dot(col, vec3(0.299, 0.587, 0.114));
                return clamp(mix(vec3(luma), col, sat), 0.0, 1.0);
            }

            // 9-tap Vogel disc optical frost (sharp when radiusDp -> 0 at rim, smooth at center)
            vec3 sampleBackdropFrosted(vec2 uv, float radiusDp) {
                if (radiusDp <= 0.05) {
                    return texture(u_backdropTex, clamp(uv, 0.001, 0.999)).rgb;
                }
                vec2 r = radiusDp / u_res;
                vec3 sum = texture(u_backdropTex, clamp(uv, 0.001, 0.999)).rgb * 0.20;
                sum += texture(u_backdropTex, clamp(uv + vec2( 0.35,  0.00) * r, 0.001, 0.999)).rgb * 0.12;
                sum += texture(u_backdropTex, clamp(uv + vec2(-0.35,  0.22) * r, 0.001, 0.999)).rgb * 0.12;
                sum += texture(u_backdropTex, clamp(uv + vec2(-0.08, -0.45) * r, 0.001, 0.999)).rgb * 0.12;
                sum += texture(u_backdropTex, clamp(uv + vec2( 0.55,  0.52) * r, 0.001, 0.999)).rgb * 0.10;
                sum += texture(u_backdropTex, clamp(uv + vec2(-0.62, -0.42) * r, 0.001, 0.999)).rgb * 0.10;
                sum += texture(u_backdropTex, clamp(uv + vec2( 0.72, -0.48) * r, 0.001, 0.999)).rgb * 0.08;
                sum += texture(u_backdropTex, clamp(uv + vec2(-0.32,  0.84) * r, 0.001, 0.999)).rgb * 0.08;
                sum += texture(u_backdropTex, clamp(uv + vec2( 0.15, -0.92) * r, 0.001, 0.999)).rgb * 0.08;
                return sum;
            }

            void main() {
                vec2 px = v_uv * u_res;
                vec2 p = px - u_pillCenter;
                float r = u_pillHalfSize.y;
                float d = sdRoundedBox(p, u_pillHalfSize, r);

                float outsideAlpha = 0.0;
                vec3 trackRGB = vec3(0.0);
                float trackDist = 1e5;
                vec2 trackNormal = vec2(0.0);

                if (u_trackRect.z > 0.5) {
                    float dTrack = sdRoundedBox(px - u_trackRect.xy, u_trackRect.zw, u_trackRect.w);
                    float wTrack = max(u_pxScale * 1.15, 0.45);
                    float aTrack = smoothstep(wTrack, -wTrack, dTrack) * u_trackColor.a;
                    if (aTrack > outsideAlpha) {
                        outsideAlpha = aTrack;
                        trackRGB = u_trackColor.rgb;
                        trackDist = dTrack;
                        trackNormal = gradRoundedBox(px - u_trackRect.xy, u_trackRect.zw, u_trackRect.w);
                    }
                }
                if (u_extraRect.z > 0.5) {
                    float dExtra = sdRoundedBox(px - u_extraRect.xy, u_extraRect.zw, u_extraRect.w);
                    float wExtra = max(u_pxScale * 1.15, 0.45);
                    float aExtra = smoothstep(wExtra, -wExtra, dExtra) * u_extraColor.a;
                    if (aExtra > outsideAlpha) {
                        outsideAlpha = aExtra;
                        trackRGB = u_extraColor.rgb;
                        trackDist = dExtra;
                        trackNormal = gradRoundedBox(px - u_extraRect.xy, u_extraRect.zw, u_extraRect.w);
                    }
                }

                // Layer 1: Unified Spherical Edge Wrap + Adaptive Edge-to-Center Frost (Parent Capsule & Detached Orb)
                if (u_backdropEnabled > 0.5 && outsideAlpha > 0.002) {
                    float tEdge = clamp(max(-trackDist, 0.0) / 16.5, 0.0, 1.0);
                    // Steep spherical bevel curve matching iOS 26 rim wrap: crispest wave right at the outer glass edge
                    float tSlope = pow(1.0 - tEdge, 2.35);
                    float tMag = tSlope * 16.5;

                    // Pure optical dispersion (0.992 / 1.000 / 1.008) — zero neon rainbow artifacts
                    vec2 tOffR = (trackNormal * tMag * 0.992) / u_res;
                    vec2 tOffG = (trackNormal * tMag * 1.000) / u_res;
                    vec2 tOffB = (trackNormal * tMag * 1.008) / u_res;

                    // Crystal-clear rim (0.35x frost) for sharp spherical wave, transitioning smoothly to 1.10x center frost
                    float trackFrost = u_frostRadius * mix(0.35, 1.10, smoothstep(0.05, 0.65, tEdge));
                    vec3 frostBg;
                    frostBg.r = sampleBackdropFrosted(v_uv - tOffR, trackFrost).r;
                    frostBg.g = sampleBackdropFrosted(v_uv - tOffG, trackFrost).g;
                    frostBg.b = sampleBackdropFrosted(v_uv - tOffB, trackFrost).b;
                    frostBg = boostVibrancy(frostBg, 1.18);

                    // Adaptive Luminance tint
                    float bgLuma = dot(frostBg, vec3(0.299, 0.587, 0.114));
                    vec3 adaptiveTint = u_isDark > 0.5
                        ? mix(vec3(0.36, 0.37, 0.40), trackRGB, 0.22)
                        : mix(vec3(0.95, 0.96, 0.98), trackRGB, 0.22);
                    float tintMix = u_isDark > 0.5
                        ? clamp(u_glassOpacity * 1.25, 0.14, 0.34)
                        : clamp(u_glassOpacity + (1.0 - bgLuma) * 0.08, 0.12, 0.32);
                    trackRGB = mix(frostBg, adaptiveTint, tintMix);

                    // Soft silvery-white Rim Glow & 1px Specular Rim on capsule & detached orb
                    float tFresnel = pow(tSlope, 1.9) * (0.45 + 0.55 * (dot(trackNormal, normalize(vec2(-0.45, -0.89))) * 0.5 + 0.5));
                    trackRGB += vec3(1.0) * (tFresnel * mix(0.22, 0.15, u_isDark));

                    float aaTrackRim = 1.0 / max(1.0, u_dpr);
                    float trackRimCov = clamp(0.5 - (abs(trackDist + 0.5) - 0.5) / aaTrackRim, 0.0, 1.0);
                    float trackRimInt = 0.06 + 0.36 * pow(max(0.0, -trackNormal.y), 4.5) + 0.20 * pow(max(0.0, trackNormal.y), 4.5);
                    trackRGB = mix(trackRGB, vec3(1.0), trackRimCov * trackRimInt);

                    // Soft 3D drop shadow cast by the floating active pill onto the capsule
                    float shadowDist = sdRoundedBox(p - vec2(0.0, 1.6), u_pillHalfSize + vec2(0.5), r + 0.5);
                    float dropShadow = exp(-max(shadowDist, 0.0) * 0.32) * smoothstep(-1.0, 2.5, d) * mix(0.12, 0.26, u_isDark) * clamp(u_lift, 0.0, 1.0);
                    trackRGB *= (1.0 - dropShadow);
                }

                vec4 fgSample = texture(u_inactiveTex, v_uv);
                vec3 fgRGB = fgSample.a > 0.002 ? fgSample.rgb / fgSample.a : vec3(0.0);
                vec3 outsideCol = mix(trackRGB, fgRGB, fgSample.a);
                outsideAlpha = max(outsideAlpha, fgSample.a);

                if (d > 1.2) {
                    outColor = vec4(outsideCol * outsideAlpha, outsideAlpha);
                    return;
                }

                float edgeDist = max(-d, 0.0);
                float rimWidth = mix(11.0, 15.5, clamp(u_lift, 0.0, 1.2));
                float t = clamp(edgeDist / rimWidth, 0.0, 1.0);

                float slope = pow(1.0 - t, 2.2) * (1.0 - smoothstep(0.92, 1.0, t));
                vec2 normal2D = gradRoundedBox(p, u_pillHalfSize, r);

                float zSlope = slope * 2.1;
                vec3 N = normalize(vec3(normal2D * zSlope, 1.0));
                vec3 V = vec3(0.0, 0.0, 1.0);

                // LOCKED: Original icon/text refraction & magnification (u_activeTex) — untouched
                float refractMag = slope * 10.5 * u_refract * mix(0.76, 1.18, clamp(u_lift, 0.0, 1.2));
                vec2 offsetR = (normal2D * refractMag * 0.985) / u_res;
                vec2 offsetG = (normal2D * refractMag * 1.000) / u_res;
                vec2 offsetB = (normal2D * refractMag * 1.015) / u_res;

                vec3 glassCol;
                if (u_backdropEnabled > 0.5) {
                    // Layer 2: Deep Convex Spherical Rim Lensing on live backdrop (un-damped at outer edge)
                    float bgRimWidth = mix(15.5, 19.5, clamp(u_lift, 0.0, 1.2));
                    float tBg = clamp(edgeDist / bgRimWidth, 0.0, 1.0);
                    float bgSlope = pow(1.0 - tBg, 2.0);

                    float liftT = clamp(u_lift, 0.0, 1.0);
                    // At rest (u_lift == 0): Soft Tinted Glass Pill (bgMag = 1.0, <= 2.4dp gentle edge).
                    // On Press & Hold / Drag (u_lift -> 1): smoothly transitions to full liquid lens (100% unchanged).
                    float bgStrength = mix(0.12, max(u_refract, 1.0), liftT);
                    float bgMag = mix(1.0, max(u_mag, 1.13), liftT);
                    float bgRefractMag = bgSlope * 21.0 * bgStrength * mix(0.95, 1.25, clamp(u_lift, 0.0, 1.2));

                    vec2 bgOffR = (normal2D * bgRefractMag * 0.992) / u_res;
                    vec2 bgOffG = (normal2D * bgRefractMag * 1.000) / u_res;
                    vec2 bgOffB = (normal2D * bgRefractMag * 1.008) / u_res;

                    // Homogeneous soft frost at rest; adaptive edge-to-center frost when lifted
                    float lensFrost = u_frostRadius * mix(1.35, 0.85 * smoothstep(0.10, 0.75, tBg), liftT);
                    vec3 bgRefracted;
                    bgRefracted.r = sampleBackdropFrosted(magUVWithFactor(v_uv - bgOffR, bgMag), lensFrost).r;
                    bgRefracted.g = sampleBackdropFrosted(magUVWithFactor(v_uv - bgOffG, bgMag), lensFrost).g;
                    bgRefracted.b = sampleBackdropFrosted(magUVWithFactor(v_uv - bgOffB, bgMag), lensFrost).b;
                    bgRefracted = boostVibrancy(bgRefracted, mix(1.12, 1.22, liftT));

                    // Balanced medium smoked glass at rest (matching Apple iOS 26 active pill); smooth transition to lifted drag lens
                    vec3 restTint = u_isDark > 0.5 ? vec3(0.14, 0.15, 0.17) : vec3(0.82, 0.84, 0.87);
                    vec3 dragTint = u_isDark > 0.5 ? vec3(0.24, 0.25, 0.28) : vec3(0.99, 0.995, 1.0);
                    vec3 lensTint = mix(restTint, dragTint, liftT);
                    float bgTint = u_isDark > 0.5 ? mix(0.30, 0.26, liftT) : mix(0.28, 0.22, liftT);
                    vec3 lensBase = mix(bgRefracted, lensTint, bgTint);
                    lensBase *= mix(u_isDark > 0.5 ? 0.84 : 0.92, 1.0, liftT);

                    // Subtle inner depth shadow near the lower edge of the thick glass pill
                    float innerDepth = smoothstep(0.0, 5.0, edgeDist) * (1.0 - smoothstep(5.0, 12.0, edgeDist)) * max(0.0, normal2D.y);
                    lensBase *= (1.0 - innerDepth * mix(0.06, 0.14, u_isDark));

                    // Composite crisp active icons/labels (with locked u_activeTex refraction) on top
                    vec4 actSample;
                    actSample.r = texture(u_activeTex, magUVWithFactor(v_uv - offsetR, u_mag)).r;
                    actSample.g = texture(u_activeTex, magUVWithFactor(v_uv - offsetG, u_mag)).g;
                    actSample.b = texture(u_activeTex, magUVWithFactor(v_uv - offsetB, u_mag)).b;
                    actSample.a = texture(u_activeTex, magUVWithFactor(v_uv - offsetG, u_mag)).a;
                    vec3 actRGB = actSample.a > 0.002 ? actSample.rgb / actSample.a : vec3(0.0);
                    glassCol = mix(lensBase, actRGB, actSample.a);
                } else {
                    vec3 refracted;
                    refracted.r = texture(u_activeTex, magUVWithFactor(v_uv - offsetR, u_mag)).r;
                    refracted.g = texture(u_activeTex, magUVWithFactor(v_uv - offsetG, u_mag)).g;
                    refracted.b = texture(u_activeTex, magUVWithFactor(v_uv - offsetB, u_mag)).b;

                    float centerTint = mix(0.08, 0.16, u_isDark);
                    glassCol = mix(refracted, u_glassTint, centerTint);
                }

                float activeGlass = clamp(u_lift, 0.0, 1.0);
                float lensGlow = activeGlass;
                vec2 lightDir = normalize(vec2(-0.45, -0.89));
                float dirLight = dot(normal2D, lightDir) * 0.5 + 0.5;
                float fresnel = pow(1.0 - max(dot(N, V), 0.0), 2.4);

                float innerSpecular = fresnel * (0.45 + 0.55 * dirLight);
                float topSheen = smoothstep(0.6, -1.0, p.y / u_pillHalfSize.y) * 0.05 * lensGlow;

                vec3 specularColor = mix(vec3(1.0), u_edgeTint, 0.35);
                glassCol += specularColor * (innerSpecular * 0.36 * lensGlow * mix(1.0, 0.78, u_isDark));
                glassCol += vec3(1.0) * topSheen;

                // GPU Physical 1px Screen-Space Specular Rim (soft 0.20x at rest, full 1.0x when lifted/dragged)
                float aaRim = 1.0 / max(1.0, u_dpr);
                float rimCov = clamp(0.5 - (abs(d + 0.5) - 0.5) / aaRim, 0.0, 1.0);
                float rimInt = 0.08 + 0.46 * pow(max(0.0, -normal2D.y), 4.5) + 0.28 * pow(max(0.0, normal2D.y), 4.5);
                float rimScale = activeGlass;
                glassCol = mix(glassCol, vec3(1.0), rimCov * rimInt * rimScale);

                float wLens = max(u_pxScale * 1.15, 0.45);
                float aa = smoothstep(wLens, -wLens, d);
                vec3 finalPremul = glassCol * aa + (outsideCol * outsideAlpha) * (1.0 - aa);
                float finalA = aa + outsideAlpha * (1.0 - aa);

                outColor = vec4(finalPremul, finalA);
            }
        """
    }
}
