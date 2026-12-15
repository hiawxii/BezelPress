package com.bezelpress.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.Surface
import android.view.View
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.bezelpress.BezelConfig
import com.bezelpress.ScreenEdge

/**
 * Hardware-accelerated full-screen overlay (and reusable live preview widget) that renders
 * iOS-style elastic AMOLED-black bezel indentations driven by independent spring physics.
 */
class BezelBulgeOverlayView(
    context: Context,
    private val isPreviewMode: Boolean = false
) : View(context) {

    @Volatile
    private var config: BezelConfig = BezelConfig()

    // Scale factor for rendering proportionally inside the miniature preview card
    private var previewScaleFactor: Float = 1.0f

    // When true in preview mode, draws faint resting guide bulges so alignment is visible live
    private var showRestingGuidesInPreview: Boolean = false

    // Independent normalized progress values (0f..1f) allowing simultaneous multi-button combos
    private var volumeUpProgress: Float = 0f
    private var volumeDownProgress: Float = 0f
    private var powerProgress: Float = 0f

    private val volumeUpSpring: SpringAnimation
    private val volumeDownSpring: SpringAnimation
    private val powerSpring: SpringAnimation

    // Pre-allocated drawing objects (zero allocations in onDraw)
    private val fillPath = Path()
    private val rimPath = Path()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.FILL
    }

    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x26FFFFFF // Subtle tactile inner rim highlight
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x55000000
        style = Paint.Style.FILL
    }

    init {
        isClickable = false
        isFocusable = false
        setWillNotDraw(false)
        setLayerType(LAYER_TYPE_HARDWARE, null)

        volumeUpSpring = createButtonSpring { value ->
            volumeUpProgress = value.coerceIn(0f, 1.35f)
            postInvalidateOnAnimation()
        }
        volumeDownSpring = createButtonSpring { value ->
            volumeDownProgress = value.coerceIn(0f, 1.35f)
            postInvalidateOnAnimation()
        }
        powerSpring = createButtonSpring { value ->
            powerProgress = value.coerceIn(0f, 1.35f)
            postInvalidateOnAnimation()
        }
    }

    private fun createButtonSpring(onUpdate: (Float) -> Unit): SpringAnimation {
        return SpringAnimation(FloatValueHolder(0f)).apply {
            // Required for normalized 0f..1f values so 120Hz/144Hz motion settles smoothly
            minimumVisibleChange = 0.002f
            spring = SpringForce(0f).apply {
                stiffness = SpringForce.STIFFNESS_MEDIUM
                dampingRatio = PRESS_DAMPING_RATIO
            }
            addUpdateListener { _, value, _ ->
                onUpdate(value)
            }
        }
    }

    fun setPreviewParams(scaleFactor: Float, showRestingGuides: Boolean) {
        previewScaleFactor = scaleFactor.coerceIn(0.15f, 1.0f)
        showRestingGuidesInPreview = showRestingGuides
        invalidate()
    }

    fun updateConfig(newConfig: BezelConfig) {
        val clean = newConfig.sanitized()
        config = clean
        if (!clean.enabled && !isPreviewMode) {
            runOnMainThread {
                animateSpring(volumeUpSpring, pressed = false)
                animateSpring(volumeDownSpring, pressed = false)
                animateSpring(powerSpring, pressed = false)
            }
        }
        postInvalidateOnAnimation()
    }

    /**
     * Triggers press (`ACTION_DOWN`) or release (`ACTION_UP` / `ACTION_CANCEL`) spring animation
     * for one of the three supported hardware keys.
     */
    fun onHardwareKeyEvent(keyCode: Int, action: Int) {
        if (!config.enabled && !isPreviewMode) return

        val isDown = when (action) {
            KeyEvent.ACTION_DOWN -> true
            KeyEvent.ACTION_UP, KeyEvent.ACTION_CANCEL -> false
            else -> return
        }

        val targetSpring = when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> volumeUpSpring
            KeyEvent.KEYCODE_VOLUME_DOWN -> volumeDownSpring
            KeyEvent.KEYCODE_POWER -> powerSpring
            else -> return
        }

        runOnMainThread {
            if (isDown && config.hapticTick) {
                performHapticFeedback(
                    HapticFeedbackConstants.CLOCK_TICK,
                    HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
                )
            }
            animateSpring(targetSpring, pressed = isDown)
        }
    }

    private fun animateSpring(animation: SpringAnimation, pressed: Boolean) {
        val speedMultiplier = config.springSpeed.coerceIn(0.5f, 2.0f)
        val springForce = animation.spring ?: SpringForce().also { animation.spring = it }

        if (pressed) {
            springForce.stiffness = SpringForce.STIFFNESS_MEDIUM * speedMultiplier
            springForce.dampingRatio = PRESS_DAMPING_RATIO
            animation.animateToFinalPosition(1.0f)
        } else {
            springForce.stiffness = SpringForce.STIFFNESS_LOW * speedMultiplier
            springForce.dampingRatio = RELEASE_DAMPING_RATIO
            animation.animateToFinalPosition(0.0f)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val hasActiveBulge =
            volumeUpProgress > IDLE_EPSILON ||
                volumeDownProgress > IDLE_EPSILON ||
                powerProgress > IDLE_EPSILON

        if (!hasActiveBulge && !(isPreviewMode && showRestingGuidesInPreview)) {
            return
        }

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val currentConfig = config
        val density = resources.displayMetrics.density
        val scale = if (isPreviewMode) previewScaleFactor else 1.0f

        val maxDepthPx = currentConfig.bulgeDepthDp * density * scale
        val spreadPx = currentConfig.bulgeSpreadDp * density * scale
        val rimStrokePx = (1.0f * density * scale).coerceAtLeast(1.0f)

        val saveCount = canvas.save()

        // In system-wide overlay mode, map canvas coordinates to the phone's natural portrait
        // orientation so the bezel bulge stays locked to the physical buttons even in landscape.
        val logicalWidth: Float
        val logicalHeight: Float
        val rotation = if (isPreviewMode) Surface.ROTATION_0 else (display?.rotation ?: Surface.ROTATION_0)

        when (rotation) {
            Surface.ROTATION_90 -> {
                canvas.translate(0f, h)
                canvas.rotate(-90f)
                logicalWidth = h
                logicalHeight = w
            }
            Surface.ROTATION_180 -> {
                canvas.translate(w, h)
                canvas.rotate(180f)
                logicalWidth = w
                logicalHeight = h
            }
            Surface.ROTATION_270 -> {
                canvas.translate(w, 0f)
                canvas.rotate(90f)
                logicalWidth = h
                logicalHeight = w
            }
            else -> {
                logicalWidth = w
                logicalHeight = h
            }
        }

        drawButtonBulge(
            canvas = canvas,
            logicalWidth = logicalWidth,
            centerY = logicalHeight * currentConfig.volUpYPercent,
            progress = volumeUpProgress,
            maxDepthPx = maxDepthPx,
            spreadPx = spreadPx,
            rimStrokePx = rimStrokePx,
            edge = currentConfig.edge,
            showRim = currentConfig.showRimHighlight
        )

        drawButtonBulge(
            canvas = canvas,
            logicalWidth = logicalWidth,
            centerY = logicalHeight * currentConfig.volDownYPercent,
            progress = volumeDownProgress,
            maxDepthPx = maxDepthPx,
            spreadPx = spreadPx,
            rimStrokePx = rimStrokePx,
            edge = currentConfig.edge,
            showRim = currentConfig.showRimHighlight
        )

        drawButtonBulge(
            canvas = canvas,
            logicalWidth = logicalWidth,
            centerY = logicalHeight * currentConfig.powerYPercent,
            progress = powerProgress,
            maxDepthPx = maxDepthPx,
            spreadPx = spreadPx,
            rimStrokePx = rimStrokePx,
            edge = currentConfig.edge,
            showRim = currentConfig.showRimHighlight
        )

        canvas.restoreToCount(saveCount)
    }

    private fun drawButtonBulge(
        canvas: Canvas,
        logicalWidth: Float,
        centerY: Float,
        progress: Float,
        maxDepthPx: Float,
        spreadPx: Float,
        rimStrokePx: Float,
        edge: ScreenEdge,
        showRim: Boolean
    ) {
        val effectiveProgress = progress.coerceAtLeast(0f)
        val isGuideOnly = effectiveProgress <= IDLE_EPSILON

        if (isGuideOnly) {
            if (!isPreviewMode || !showRestingGuidesInPreview) return
            // Draw a subtle 28% depth preview contour so the user can align sliders immediately
            buildBulgePaths(
                logicalWidth = logicalWidth,
                centerY = centerY,
                depthPx = maxDepthPx * 0.28f,
                halfSpreadPx = spreadPx * 0.5f,
                edge = edge
            )
            canvas.drawPath(fillPath, guidePaint)
            return
        }

        val depthPx = maxDepthPx * effectiveProgress
        if (depthPx <= 0.1f) return

        // Slightly elongate vertical spread as bulge pushes deeper for liquid-elastic realism
        val dynamicHalfSpread = (spreadPx * 0.5f) * (0.92f + 0.08f * effectiveProgress.coerceAtMost(1f))

        buildBulgePaths(
            logicalWidth = logicalWidth,
            centerY = centerY,
            depthPx = depthPx,
            halfSpreadPx = dynamicHalfSpread,
            edge = edge
        )

        // Pure AMOLED black indentation fill
        canvas.drawPath(fillPath, fillPaint)

        // Optional subtle inner rim highlight fading in smoothly with progress
        if (showRim) {
            rimPaint.strokeWidth = rimStrokePx
            val alpha = (0x26 * effectiveProgress.coerceIn(0f, 1f)).toInt().coerceIn(0, 0x3A)
            rimPaint.color = (alpha shl 24) or 0x00FFFFFF
            canvas.drawPath(rimPath, rimPaint)
        }
    }

    /**
     * Constructs a symmetric C1-continuous cubic Bezier bell curve with zero slope (vertical
     * tangents) at both top and bottom shoulders and at the inward apex.
     */
    private fun buildBulgePaths(
        logicalWidth: Float,
        centerY: Float,
        depthPx: Float,
        halfSpreadPx: Float,
        edge: ScreenEdge
    ) {
        fillPath.reset()
        rimPath.reset()

        val topY = centerY - halfSpreadPx
        val bottomY = centerY + halfSpreadPx

        // Shoulder & apex tangent handles tuned for smooth liquid-bezel curvature
        val outerHandleOffset = halfSpreadPx * 0.54f
        val innerHandleOffset = halfSpreadPx * 0.42f

        val edgeX: Float
        val backBleedX: Float
        val peakX: Float

        if (edge == ScreenEdge.RIGHT) {
            edgeX = logicalWidth
            backBleedX = logicalWidth + EDGE_BLEED_PX
            peakX = logicalWidth - depthPx
        } else {
            edgeX = 0f
            backBleedX = -EDGE_BLEED_PX
            peakX = depthPx
        }

        // Open inner contour (used for the optional tactile rim highlight)
        rimPath.moveTo(edgeX, topY)
        rimPath.cubicTo(
            edgeX, centerY - outerHandleOffset,
            peakX, centerY - innerHandleOffset,
            peakX, centerY
        )
        rimPath.cubicTo(
            peakX, centerY + innerHandleOffset,
            edgeX, centerY + outerHandleOffset,
            edgeX, bottomY
        )

        // Closed filled bezel deformation extending slightly beyond edgeX to avoid AA seams
        fillPath.moveTo(backBleedX, topY)
        fillPath.lineTo(edgeX, topY)
        fillPath.cubicTo(
            edgeX, centerY - outerHandleOffset,
            peakX, centerY - innerHandleOffset,
            peakX, centerY
        )
        fillPath.cubicTo(
            peakX, centerY + innerHandleOffset,
            edgeX, centerY + outerHandleOffset,
            edgeX, bottomY
        )
        fillPath.lineTo(backBleedX, bottomY)
        fillPath.close()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        volumeUpSpring.cancel()
        volumeDownSpring.cancel()
        powerSpring.cancel()
    }

    private fun runOnMainThread(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            post(action)
        }
    }

    companion object {
        private const val PRESS_DAMPING_RATIO = 0.72f
        private const val RELEASE_DAMPING_RATIO = 0.80f
        private const val IDLE_EPSILON = 0.0015f
        private const val EDGE_BLEED_PX = 2.0f
    }
}
