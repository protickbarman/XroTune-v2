package com.xrotune.app.ui.splash

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Cinematic 3000ms brand intro driven by a single clock:
 *
 *   0.00-0.40  particles wake in the dark, camera pushes in
 *   0.40-0.90  two emerald streaks converge with liquid trails
 *   0.90-1.45  impact flash, the X forms, a light sweep crosses it
 *   1.45-1.90  sound-wave rings pulse on a fixed visual rhythm
 *   1.90-2.40  wordmark letters and tagline reveal
 *   2.40-2.72  brand hold with a slow float
 *   2.72-3.00  emerald iris fills the screen and opens onto home
 *
 * Geometry lives in a 1254x1254 design space and is scaled to the view, so the logo keeps
 * its proportions on any density or aspect ratio. Paths, paints and particle buffers are
 * allocated once; onDraw only resets and refills them.
 */
class SplashView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var timeSec = 0f
    private var cancelled = false
    private var onFinished: (() -> Unit)? = null

    private var scale = 1f
    private var offsetX = 0f
    private var offsetY = 0f
    private val density = resources.displayMetrics.density

    private var strokeLen = 0f
    private var strokeUx = 0f
    private var strokeUy = 0f
    private var strokeNx = 0f
    private var strokeNy = 0f

    private val particleCount = if (isLowRamDevice(context)) 48 else 112

    private val bgPaint = Paint().apply { style = Paint.Style.FILL; color = BG }

    private val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        shader = LinearGradient(
            300f, 340f, 900f, 860f,
            intArrayOf(0xFFB6FFD2.toInt(), 0xFF00FF66.toInt(), 0xFF009B44.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    private val irisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = EMERALD
    }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        shader = RadialGradient(
            CX, CY, R_LOGO * 1.55f,
            intArrayOf(0x5900FF66, 0x1F00FF66, 0x0000FF66),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = EMERALD
    }

    private val streakCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFFFFFFFF.toInt()
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
    }

    private val streakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = EMERALD
        strokeWidth = 12f
        strokeCap = Paint.Cap.ROUND
    }

    private val streakGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = EMERALD
        strokeWidth = 46f
        strokeCap = Paint.Cap.ROUND
        alpha = 46
    }

    private val sparkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        shader = RadialGradient(
            0f, 0f, 74f,
            intArrayOf(0xFFFFFFFF.toInt(), 0xCC00FF66.toInt(), 0x0000FF66),
            floatArrayOf(0f, 0.35f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    private val flashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        shader = RadialGradient(
            CX, CY, 420f,
            intArrayOf(0xCCB6FFD2.toInt(), 0x6600FF66, 0x0000FF66),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = EMERALD
        strokeWidth = 4f
    }

    private val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        shader = LinearGradient(
            0f, 0f, 240f, 0f,
            intArrayOf(0x00FFFFFF, 0x66FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = EMERALD
        strokeWidth = 3f
        strokeCap = Paint.Cap.ROUND
    }

    private val wordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        textSize = 92f
        isSubpixelText = true
    }

    private val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9ED9B4.toInt()
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = 31f
        letterSpacing = 0.40f
        isSubpixelText = true
    }

    // Allocated once, reset and refilled per frame.
    private val strokePath = Path()
    private val wedgeTop = Path()
    private val wedgeBottom = Path()
    private val logoPath = Path()
    private val unionPath = Path()
    private val clipPath = Path()
    private val rectPath = Path()
    private val circlePath = Path()
    private val ringPath = Path()
    private val sweepRect = RectF()

    private val pX = FloatArray(MAX_PARTICLES)
    private val pY = FloatArray(MAX_PARTICLES)
    private val pDepth = FloatArray(MAX_PARTICLES)
    private val pSpeed = FloatArray(MAX_PARTICLES)
    private val pPhase = FloatArray(MAX_PARTICLES)
    private val pAlpha = FloatArray(MAX_PARTICLES)

    private val animator = ValueAnimator.ofFloat(0f, SplashTimeline.END).apply {
        duration = SplashTimeline.DURATION_MS
        interpolator = LinearInterpolator()
        addUpdateListener {
            timeSec = it.animatedValue as Float
            postInvalidateOnAnimation()
        }
        addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationCancel(animation: Animator) {
                cancelled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (!cancelled) onFinished?.invoke()
            }
        })
    }

    init {
        setBackgroundColor(BG)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        seedParticles()
        buildLogo()
    }

    fun play(onFinished: (() -> Unit)? = null) {
        if (animator.isRunning) animator.cancel()
        this.onFinished = onFinished
        cancelled = false
        timeSec = 0f
        visibility = VISIBLE
        animator.start()
        invalidate()
    }

    fun stop() {
        animator.cancel()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        scale = min(w / DESIGN, h / DESIGN)
        offsetX = (w - DESIGN * scale) * 0.5f
        offsetY = (h - DESIGN * scale) * 0.5f
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        if (timeSec >= SplashTimeline.FILL_START) {
            drawIris(canvas, w, h)
            return
        }

        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)
        // Slow camera push-in keeps the frame alive without moving the layout.
        val cam = 1f + 0.045f * easeInOutCubic(clamp01(timeSec / 2.4f))
        canvas.scale(cam, cam, CX, CY)

        drawAmbientGlow(canvas)
        drawParticles(canvas)
        drawStreaks(canvas)
        drawImpact(canvas)
        drawLogo(canvas)
        drawRings(canvas)
        drawBrand(canvas)

        canvas.restore()
    }

    /** Scene 1: the volumetric source that everything else lights against. */
    private fun drawAmbientGlow(canvas: Canvas) {
        val fadeIn = clamp01(timeSec / 0.9f)
        val breathe = 0.72f + 0.28f * sin(timeSec * 1.9f)
        val out = 1f - clamp01((timeSec - 2.55f) / 0.25f)
        glowPaint.alpha = (110 * fadeIn * breathe * out).toInt().coerceIn(0, 255)
        canvas.drawCircle(CX, CY, R_LOGO * 1.55f, glowPaint)
    }

    /** Scenes 1-3: particles drift up, then get pulled into the impact point. */
    private fun drawParticles(canvas: Canvas) {
        val appear = clamp01(timeSec / 0.55f)
        val pull = smoothstep(0.35f, 0.92f, timeSec)
        val fade = 1f - smoothstep(1.00f, 1.55f, timeSec)
        if (appear <= 0f || fade <= 0f) return

        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w * 0.5f
        val cy = h * 0.5f

        for (i in 0 until particleCount) {
            val depth = pDepth[i]
            val drift = (timeSec * pSpeed[i]) % 1f
            val ny = (pY[i] - drift + 1f) % 1f
            var x = pX[i] * w
            var y = ny * h
            x += (cx - x) * pull * 0.88f
            y += (cy - y) * pull * 0.88f

            val twinkle = 0.55f + 0.45f * sin(timeSec * 2.6f + pPhase[i])
            val alpha = pAlpha[i] * appear * fade * twinkle
            particlePaint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
            canvas.drawCircle(x, y, (1.1f + 2.6f * depth) * density, particlePaint)
        }
    }

    /** Scene 2: the two streaks that converge at [SplashTimeline.IMPACT]. */
    private fun drawStreaks(canvas: Canvas) {
        val p = clamp01(
            (timeSec - SplashTimeline.STREAK_START) /
                (SplashTimeline.IMPACT - SplashTimeline.STREAK_START)
        )
        if (p <= 0f) return
        val e = easeInOutCubic(p)
        val fade = 1f - clamp01((timeSec - SplashTimeline.IMPACT) / 0.30f)
        if (fade <= 0f) return

        drawStreak(canvas, CX - 780f, CY - 540f, e, fade)
        drawStreak(canvas, CX + 780f, CY + 540f, e, fade)
    }

    private fun drawStreak(canvas: Canvas, sx: Float, sy: Float, e: Float, fade: Float) {
        val headX = sx + (CX - sx) * e
        val headY = sy + (CY - sy) * e
        // The trail lags the head so the streak reads as liquid metal, not a line.
        val tailX = headX + (sx - CX) * (0.10f + 0.34f * (1f - e))
        val tailY = headY + (sy - CY) * (0.10f + 0.34f * (1f - e))

        streakGlowPaint.alpha = (52 * fade).toInt().coerceIn(0, 255)
        canvas.drawLine(tailX, tailY, headX, headY, streakGlowPaint)

        streakPaint.alpha = (235 * fade).toInt().coerceIn(0, 255)
        canvas.drawLine(tailX, tailY, headX, headY, streakPaint)

        streakCorePaint.alpha = (255 * fade).toInt().coerceIn(0, 255)
        canvas.drawLine(tailX, tailY, headX, headY, streakCorePaint)

        sparkPaint.alpha = (200 * fade * (0.4f + 0.6f * e)).toInt().coerceIn(0, 255)
        canvas.save()
        canvas.translate(headX, headY)
        canvas.drawCircle(0f, 0f, 74f, sparkPaint)
        canvas.restore()
    }

    /** Scene 3: the controlled flash and shockwave at the convergence point. */
    private fun drawImpact(canvas: Canvas) {
        val p = clamp01((timeSec - SplashTimeline.IMPACT) / 0.42f)
        if (p <= 0f || p >= 1f) return
        flashPaint.alpha = ((1f - p) * (1f - p) * 235f).toInt().coerceIn(0, 255)
        canvas.drawCircle(CX, CY, 380f + 260f * easeOutCubic(p), flashPaint)

        ringPaint.alpha = ((1f - p) * 150f).toInt().coerceIn(0, 255)
        ringPaint.strokeWidth = 6f - 3f * p
        canvas.drawCircle(CX, CY, 120f + 520f * easeOutCubic(p), ringPaint)
    }

    /** Scene 3: the X forms out of the energy and takes a light sweep. */
    private fun drawLogo(canvas: Canvas) {
        if (timeSec < SplashTimeline.IMPACT) return
        val form = clamp01((timeSec - SplashTimeline.IMPACT) / 0.34f)
        if (form <= 0f) return

        // The long stroke is wiped in, the wedges pop a beat later.
        val wipe = easeOutCubic(clamp01((timeSec - SplashTimeline.IMPACT) / 0.26f))
        val wedge = backOut(clamp01((timeSec - SplashTimeline.IMPACT - 0.14f) / 0.26f))
        val settle = 0.94f + 0.06f * backOut(form)
        val float = sin(timeSec * 1.5f) * 2.4f

        canvas.save()
        canvas.translate(0f, float)
        canvas.scale(settle, settle, CX, CY)

        if (wipe > 0f) {
            if (wipe >= 1f) {
                canvas.drawPath(strokePath, logoPaint)
            } else {
                buildWipeClip(clipPath, wipe)
                canvas.save()
                canvas.clipPath(clipPath)
                canvas.drawPath(strokePath, logoPaint)
                canvas.restore()
            }
        }
        if (wedge > 0f) {
            canvas.save()
            canvas.translate(WEDGE_A_X, WEDGE_A_Y)
            canvas.scale(wedge, wedge)
            canvas.translate(-WEDGE_A_X, -WEDGE_A_Y)
            canvas.drawPath(wedgeTop, logoPaint)
            canvas.restore()

            canvas.save()
            canvas.translate(WEDGE_B_X, WEDGE_B_Y)
            canvas.scale(wedge, wedge)
            canvas.translate(-WEDGE_B_X, -WEDGE_B_Y)
            canvas.drawPath(wedgeBottom, logoPaint)
            canvas.restore()
        }

        // Cinematic light sweep across the mark once it is solid.
        val sweep = clamp01((timeSec - 1.12f) / 0.42f)
        if (sweep > 0f && sweep < 1f) {
            canvas.save()
            canvas.clipPath(logoPath)
            val travel = -260f + 1500f * easeInOutCubic(sweep)
            canvas.translate(travel, 0f)
            sweepRect.set(0f, 240f, 240f, 1010f)
            canvas.drawRect(sweepRect, sweepPaint)
            canvas.restore()
        }

        canvas.restore()
    }

    /** Scene 4: visualizer rings. The rhythm is a fixed sine, never audio input. */
    private fun drawRings(canvas: Canvas) {
        val p = clamp01(
            (timeSec - SplashTimeline.RINGS_START) /
                (SplashTimeline.RINGS_END - SplashTimeline.RINGS_START)
        )
        if (p <= 0f) return
        // Fixed visual rhythm, ~2.3 Hz. No audio is involved anywhere in this view.
        val beat = 0.5f + 0.5f * sin((timeSec - SplashTimeline.RINGS_START) * 2f * PI.toFloat() * 2.3f)

        for (i in 0 until RING_COUNT) {
            val stagger = clamp01((p - i * 0.11f) / 0.55f)
            if (stagger <= 0f) continue
            val radius = R_LOGO * (0.60f + i * 0.155f) + 26f * beat + 34f * stagger
            ringPaint.strokeWidth = 5f - i * 0.8f
            ringPaint.alpha = ((1f - i * 0.17f) * (55f + 80f * beat) * stagger).toInt().coerceIn(0, 255)
            canvas.drawCircle(CX, CY, radius, ringPaint)
        }
    }

    /** Scenes 5-6: wordmark letters, tagline, then the hold. */
    private fun drawBrand(canvas: Canvas) {
        val start = SplashTimeline.BRAND_START
        if (timeSec < start) return

        val baseline = CY + 400f
        val line = easeOutCubic(clamp01((timeSec - start) / 0.24f))
        if (line > 0f) {
            linePaint.alpha = (120 * line).toInt().coerceIn(0, 255)
            val half = 88f * line
            canvas.drawLine(CX - half, baseline - 96f, CX + half, baseline - 96f, linePaint)
        }

        var total = 0f
        for (i in WORDMARK.indices) total += wordPaint.measureText(WORDMARK, i, i + 1) + TRACKING
        total -= TRACKING

        var x = CX - total * 0.5f
        for (i in WORDMARK.indices) {
            val lp = easeOutCubic(clamp01((timeSec - start - 0.04f - i * 0.032f) / 0.30f))
            if (lp > 0f) {
                wordPaint.alpha = (255 * lp).toInt().coerceIn(0, 255)
                canvas.drawText(WORDMARK, i, i + 1, x, baseline + (1f - lp) * 24f, wordPaint)
            }
            x += wordPaint.measureText(WORDMARK, i, i + 1) + TRACKING
        }

        val sweep = clamp01((timeSec - 2.10f) / 0.40f)
        if (sweep > 0f && sweep < 1f) {
            canvas.save()
            clipPath.reset()
            clipPath.addRect(CX - total * 0.5f, baseline - 100f, CX + total * 0.5f, baseline + 18f, Path.Direction.CW)
            canvas.clipPath(clipPath)
            val travel = CX - total * 0.5f - 240f + (total + 480f) * easeInOutCubic(sweep)
            canvas.translate(travel, 0f)
            sweepRect.set(0f, baseline - 110f, 240f, baseline + 30f)
            canvas.drawRect(sweepRect, sweepPaint)
            canvas.restore()
        }

        val tag = easeOutCubic(clamp01((timeSec - start - 0.34f) / 0.34f))
        if (tag > 0f) {
            tagPaint.alpha = (200 * tag).toInt().coerceIn(0, 255)
            val tagWidth = tagPaint.measureText(TAGLINE)
            canvas.drawText(TAGLINE, CX - tagWidth * 0.5f, baseline + 62f + (1f - tag) * 14f, tagPaint)
        }
    }

    /** Scene 7: fill the screen with emerald, then open a hole onto the home screen. */
    private fun drawIris(canvas: Canvas, w: Float, h: Float) {
        val cx = w * 0.5f
        val cy = h * 0.5f
        val maxRadius = sqrt(w * w + h * h) * 0.5f + 4f

        val expand = clamp01(
            (timeSec - SplashTimeline.FILL_START) /
                (SplashTimeline.HOLE_START - SplashTimeline.FILL_START)
        )
        val hole = clamp01(
            (timeSec - SplashTimeline.HOLE_START) /
                (SplashTimeline.END - SplashTimeline.HOLE_START)
        )

        if (hole <= 0f) {
            val radius = R_LOGO * scale * 1.1f + (maxRadius - R_LOGO * scale) * easeInOutCubic(expand)
            canvas.drawCircle(cx, cy, radius, irisPaint)
            return
        }
        if (hole >= 0.99f) return

        rectPath.reset()
        rectPath.addRect(0f, 0f, w, h, Path.Direction.CW)
        circlePath.reset()
        circlePath.addCircle(cx, cy, maxRadius * easeInOutCubic(hole) * 1.05f, Path.Direction.CW)
        ringPath.reset()
        ringPath.op(rectPath, circlePath, Path.Op.DIFFERENCE)
        canvas.drawPath(ringPath, irisPaint)
    }

    // ------------------------------------------------------------- logo build

    private fun buildLogo() {
        taperedStroke(strokePath, 262f, 828f, 884f, 348f, 72, 0f, 120f, 0f, barPower = 0.30f)
        taperedStroke(wedgeTop, 316f, 418f, 560f, 493f, 24, 110f, 84f, 6f)
        taperedStroke(wedgeBottom, 930f, 830f, 610f, 700f, 28, 112f, 86f, 6f)

        unionPath.reset()
        unionPath.op(strokePath, wedgeTop, Path.Op.UNION)
        logoPath.reset()
        logoPath.op(unionPath, wedgeBottom, Path.Op.UNION)

        val dx = 884f - 262f
        val dy = 348f - 828f
        strokeLen = sqrt(dx * dx + dy * dy)
        strokeUx = dx / strokeLen
        strokeUy = dy / strokeLen
        strokeNx = -strokeUy
        strokeNy = strokeUx
    }

    /** Closed outline around a straight axis, sampled once so drawing stays allocation free. */
    private fun taperedStroke(
        path: Path,
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        steps: Int,
        startWidth: Float,
        midWidth: Float,
        endWidth: Float,
        barPower: Float = 0f
    ) {
        val dx = x1 - x0
        val dy = y1 - y0
        val len = sqrt(dx * dx + dy * dy)
        val nx = -dy / len
        val ny = dx / len

        path.reset()
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val w = strokeWidthAt(t, startWidth, midWidth, endWidth, barPower) * 0.5f
            val px = x0 + dx * t + nx * w
            val py = y0 + dy * t + ny * w
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        for (i in steps downTo 0) {
            val t = i / steps.toFloat()
            val w = strokeWidthAt(t, startWidth, midWidth, endWidth, barPower) * 0.5f
            path.lineTo(x0 + dx * t - nx * w, y0 + dy * t - ny * w)
        }
        path.close()
    }

    private fun strokeWidthAt(t: Float, start: Float, mid: Float, end: Float, barPower: Float): Float {
        if (barPower > 0f) {
            val s = sin(t * PI.toFloat())
            return mid * s.toDouble().pow(barPower.toDouble()).toFloat()
        }
        val oneMinus = 1f - t
        return oneMinus * oneMinus * start + 2f * oneMinus * t * mid + t * t * end
    }

    /** Convex quad covering everything the wipe has already passed. */
    private fun buildWipeClip(path: Path, p: Float) {
        val head = strokeLen * (p * 1.16f - 0.08f)
        val cx = 262f + strokeUx * head
        val cy = 828f + strokeUy * head
        val tailX = -strokeUx * (strokeLen + 900f)
        val tailY = -strokeUy * (strokeLen + 900f)
        val half = 900f

        path.reset()
        path.moveTo(cx + strokeNx * half, cy + strokeNy * half)
        path.lineTo(cx - strokeNx * half, cy - strokeNy * half)
        path.lineTo(cx - strokeNx * half + tailX, cy - strokeNy * half + tailY)
        path.lineTo(cx + strokeNx * half + tailX, cy + strokeNy * half + tailY)
        path.close()
    }

    private fun seedParticles() {
        var seed = 0x2545F4914F6CDD1DL
        for (i in 0 until MAX_PARTICLES) {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val a = ((seed ushr 33) and 0x7FFFFFFF).toFloat() / 0x7FFFFFFF.toFloat()
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val b = ((seed ushr 33) and 0x7FFFFFFF).toFloat() / 0x7FFFFFFF.toFloat()
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val c = ((seed ushr 33) and 0x7FFFFFFF).toFloat() / 0x7FFFFFFF.toFloat()

            pX[i] = a
            pY[i] = b
            pDepth[i] = 0.30f + 0.70f * c
            pSpeed[i] = 0.018f + 0.055f * a
            pPhase[i] = b * 6.2831855f
            pAlpha[i] = 0.22f + 0.62f * c
        }
    }

    // ----------------------------------------------------------------- easing

    private fun clamp01(v: Float) = if (v < 0f) 0f else if (v > 1f) 1f else v

    private fun smoothstep(edge0: Float, edge1: Float, v: Float): Float {
        val t = clamp01((v - edge0) / (edge1 - edge0))
        return t * t * (3f - 2f * t)
    }

    private fun easeOutCubic(t: Float): Float {
        val u = 1f - t
        return 1f - u * u * u
    }

    private fun easeInOutCubic(t: Float): Float {
        if (t < 0.5f) return 4f * t * t * t
        val u = -2f * t + 2f
        return 1f - u * u * u * 0.5f
    }

    private fun backOut(t: Float): Float {
        val c = 1.70158f
        val u = t - 1f
        return 1f + (c + 1f) * u * u * u + c * u * u
    }

    private fun isLowRamDevice(context: Context): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        return am?.isLowRamDevice == true
    }

    private companion object {
        const val DESIGN = 1254f
        const val CX = 627f
        const val CY = 627f
        const val R_LOGO = 470f

        const val WORDMARK = "XROTUNE"
        const val TAGLINE = "TUNE INTO YOUR SOUND"
        const val TRACKING = 11f

        const val BG = 0xFF000000.toInt()
        const val EMERALD = 0xFF00FF66.toInt()

        const val WEDGE_A_X = 316f
        const val WEDGE_A_Y = 418f
        const val WEDGE_B_X = 930f
        const val WEDGE_B_Y = 830f

        const val RING_COUNT = 4
        const val MAX_PARTICLES = 112
    }
}
