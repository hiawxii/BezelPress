package com.bezelpress.overlay

import android.content.Context
import android.graphics.BlurMaskFilter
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
import kotlin.math.abs

/**
 * Hardware-accelerated full-screen overlay (and reusable live preview widget) that renders
 * iOS-style elastic AMOLED-black bezel indentations with customizable outline color,
 * thickness, opacity, and feathered neon glow driven by independent spring physics.
 */
class BezelBulgeOverlayView(
    context: Context,
    private val isPreviewMode: Boolean = false
) : View(context) {

    @Volatile
    private var config: BezelConfig = BezelConfig()

    private var previewScaleFactor: Float = 1.0f
    private var showRestingGuidesInPreview: Boolean = false

    private var volumeUpProgress: Float = 0f
    private var volumeDownProgress: Float = 0f
    private var powerProgress: Float = 0f

    private val volumeUpSpring: SpringAnimation
    private val volumeDownSpring: SpringAnimation
    private val powerSpring: SpringAnimation

    private val fillPath = Path()
    private val rimPath = Path()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.FILL
    }

    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    // Cached BlurMaskFilters to avoid per-frame allocations at 120Hz/144Hz
    private var cachedOuterBlurRadiusPx: Float = -1f
    private var cachedOuterBlurFilter: BlurMaskFilter? = null
    private var cachedCoreBlurRadiusPx: Float = -1f
    private var cachedCoreBlurFilter: BlurMaskFilter? = null

    init {
        isClickable = false
        isFocusable = false
        setWillNotDraw(false)

        // Only use an offscreen hardware layer inside the small Compose preview widget;
        // SystemUI attaches a FLAG_HARDWARE_ACCELERATED window directly with LAYER_TYPE_NONE.
        if (isPreviewMode) {
            setLayerType(LAYER_TYPE_HARDWARE, null)
        } else {
            setLayerType(LAYER_TYPE_NONE, null)
        }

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

    fun onHardwareKeyEvent(keyCode: Int, action: Int) {
        if (!config.enabled && !isPreviewMode) return

        val isDown = when (action) {
            KeyEvent.ACTION_DOWN -> true
            KeyEvent.ACTION_UP -> false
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
        val rimStrokePx = (currentConfig.rimThicknessDp * density * scale).coerceAtLeast(0.75f)
        val glowRadiusPx = (currentConfig.rimGlowDp * density * scale).coerceAtLeast(0f)

        val saveCount = canvas.save()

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

        // Clip cleanly inside screen bounds so outer feathered glow & edge bleed never spill out
        canvas.clipRect(0f, 0f, logicalWidth, logicalHeight)

        drawButtonBulge(
            canvas = canvas,
            logicalWidth = logicalWidth,
            centerY = logicalHeight * currentConfig.volUpYPercent,
            rawProgress = volumeUpProgress,
            maxDepthPx = maxDepthPx,
            spreadPx = spreadPx,
            rimStrokePx = rimStrokePx,
            glowRadiusPx = glowRadiusPx,
            densityScale = density * scale,
            cfg = currentConfig
        )

        drawButtonBulge(
            canvas = canvas,
            logicalWidth = logicalWidth,
            centerY = logicalHeight * currentConfig.volDownYPercent,
            rawProgress = volumeDownProgress,
            maxDepthPx = maxDepthPx,
            spreadPx = spreadPx,
            rimStrokePx = rimStrokePx,
            glowRadiusPx = glowRadiusPx,
            densityScale = density * scale,
            cfg = currentConfig
        )

        drawButtonBulge(
            canvas = canvas,
            logicalWidth = logicalWidth,
            centerY = logicalHeight * currentConfig.powerYPercent,
            rawProgress = powerProgress,
            maxDepthPx = maxDepthPx,
            spreadPx = spreadPx,
            rimStrokePx = rimStrokePx,
            glowRadiusPx = glowRadiusPx,
            densityScale = density * scale,
            cfg = currentConfig
        )

        canvas.restoreToCount(saveCount)
    }

    private fun drawButtonBulge(
        canvas: Canvas,
        logicalWidth: Float,
        centerY: Float,
        rawProgress: Float,
        maxDepthPx: Float,
        spreadPx: Float,
        rimStrokePx: Float,
        glowRadiusPx: Float,
        densityScale: Float,
        cfg: BezelConfig
    ) {
        val inRestingPreview = isPreviewMode && showRestingGuidesInPreview
        val effectiveProgress = if (inRestingPreview) {
            PREVIEW_RESTING_PROGRESS + (1f - PREVIEW_RESTING_PROGRESS) * rawProgress.coerceAtLeast(0f)
        } else {
            rawProgress.coerceAtLeast(0f)
        }

        if (effectiveProgress <= IDLE_EPSILON) return

        val depthPx = maxDepthPx * effectiveProgress
        if (depthPx <= 0.1f) return

        val clampedProgress = effectiveProgress.coerceIn(0f, 1f)
        val dynamicHalfSpread = (spreadPx * 0.5f) * (0.92f + 0.08f * clampedProgress)

        buildBulgePaths(
            logicalWidth = logicalWidth,
            centerY = centerY,
            depthPx = depthPx,
            halfSpreadPx = dynamicHalfSpread,
            edge = cfg.edge
        )

        val rgb = cfg.rimColorArgb and 0x00FFFFFF
        // Keep outline/glow intensity fully previewable while resting in the companion app
        val visualAlphaProgress = if (inRestingPreview) {
            (0.85f + 0.15f * rawProgress.coerceIn(0f, 1f))
        } else {
            clampedProgress
        }

        // Pass 1: Soft outer feathered glow ("растушёвка") drawn underneath the black bezel fill
        // so light blooms cleanly into the screen while the bulge interior stays pure AMOLED black.
        if (cfg.showRimHighlight && glowRadiusPx > MIN_BLUR_RADIUS_PX) {
            val outerAlpha = (255f * cfg.rimOpacity * visualAlphaProgress * 0.85f)
                .toInt()
                .coerceIn(0, 255)
            if (outerAlpha > 0) {
                glowPaint.color = (outerAlpha shl 24) or rgb
                glowPaint.strokeWidth = rimStrokePx + glowRadiusPx * 0.65f
                glowPaint.maskFilter = getOuterBlurFilter(glowRadiusPx)
                canvas.drawPath(rimPath, glowPaint)
            }
        }

        // Pass 2: Pure AMOLED-black bezel indentation
        canvas.drawPath(fillPath, fillPaint)

        // Pass 3: Core rim outline on top of the black bulge edge
        if (cfg.showRimHighlight) {
            val coreAlpha = (255f * cfg.rimOpacity * visualAlphaProgress)
                .toInt()
                .coerceIn(0, 255)
            if (coreAlpha > 0) {
                rimPaint.color = (coreAlpha shl 24) or rgb
                rimPaint.strokeWidth = rimStrokePx
                rimPaint.maskFilter = if (glowRadiusPx > MIN_BLUR_RADIUS_PX) {
                    val softCoreRadius = (glowRadiusPx * 0.25f)
                        .coerceIn(MIN_BLUR_RADIUS_PX, 3.5f * densityScale.coerceAtLeast(1f))
                    getCoreBlurFilter(softCoreRadius)
                } else {
                    null
                }
                canvas.drawPath(rimPath, rimPaint)
            }
        }
    }

    private fun getOuterBlurFilter(radiusPx: Float): BlurMaskFilter {
        val safeRadius = radiusPx.coerceAtLeast(MIN_BLUR_RADIUS_PX)
        val existing = cachedOuterBlurFilter
        if (existing != null && abs(safeRadius - cachedOuterBlurRadiusPx) < BLUR_CACHE_EPSILON_PX) {
            return existing
        }
        return BlurMaskFilter(safeRadius, BlurMaskFilter.Blur.NORMAL).also {
            cachedOuterBlurRadiusPx = safeRadius
            cachedOuterBlurFilter = it
        }
    }

    private fun getCoreBlurFilter(radiusPx: Float): BlurMaskFilter {
        val safeRadius = radiusPx.coerceAtLeast(MIN_BLUR_RADIUS_PX)
        val existing = cachedCoreBlurFilter
        if (existing != null && abs(safeRadius - cachedCoreBlurRadiusPx) < BLUR_CACHE_EPSILON_PX) {
            return existing
        }
        return BlurMaskFilter(safeRadius, BlurMaskFilter.Blur.NORMAL).also {
            cachedCoreBlurRadiusPx = safeRadius
            cachedCoreBlurFilter = it
        }
    }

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
        private const val PREVIEW_RESTING_PROGRESS = 0.48f
        private const val MIN_BLUR_RADIUS_PX = 0.5f
        private const val BLUR_CACHE_EPSILON_PX = 0.25f
    }
}
