package com.xrotune.app.ui.splash

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Hand-drawn XroTune launch animation.
 *
 * All geometry lives in a fixed 1254x1254 design space and is scaled to the view
 * bounds, so the same numbers hold on any density or aspect ratio.
 *
 * Timeline (2.8s):
 *   0.00 - 0.50  green drop falls, stretching, squashes on impact
 *   0.50 - 0.90  bursts into 10 droplets with tapered gooey necks
 *   0.90 - 1.50  droplets spiral back and merge into a wobbling blob
 *   1.50 - 1.76  diagonal slash wipes the long X stroke in
 *   1.72 - 2.00  the two ink wedges spread in
 *   2.00 - 2.46  three sound-wave arcs pop with a jelly bounce
 *   2.06 - 2.42  badge settles back and lifts, green aura breathes in
 *   2.10 - 2.90  hairline, XROTUNE wordmark and tagline lock up
 *   2.42 - 2.62  one pulse
 *   2.98 - 3.28  circle fills the screen, iris hole opens onto the home screen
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

    // Long-stroke axis, derived once from the logo geometry.
    private var strokeLen = 0f
    private var strokeUx = 0f
    private var strokeUy = 0f
    private var strokeNx = 0f
    private var strokeNy = 0f

    private val bgPaint = Paint().apply {
        style = Paint.Style.FILL
        color = BG
    }

    private val greenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = GREEN
    }

    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = INK
    }

    /** Soft green aura behind the badge: depth on a pure-black canvas. */
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        shader = RadialGradient(
            CX, CY, R_LOGO * 2.05f,
            intArrayOf(0x6600FA7D, 0x2400FA7D, 0x0000FA7D),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = GREEN
        strokeWidth = 3f
        strokeCap = Paint.Cap.ROUND
    }

    private val wordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        textSize = 86f
        letterSpacing = 0.30f
        isSubpixelText = true
    }

    private val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9DB6A6.toInt()
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = 30f
        letterSpacing = 0.44f
        isSubpixelText = true
    }

    /** Ripple ring behind the badge during the opening beat. */
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = GREEN
        strokeWidth = 3.5f
    }

    /** Hot spot at the head of the diagonal slash. */
    private val sparkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        shader = RadialGradient(
            0f, 0f, 40f,
            intArrayOf(0xFFFFFFFF.toInt(), 0xCC00FA7D.toInt(), 0x0000FA7D),
            floatArrayOf(0f, 0.40f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    private val inkStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = INK
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = ARC_STROKE
    }

    // Allocated once. onDraw only resets and refills them, never allocates.
    private val strokePath = Path()
    private val wedgeTop = Path()
    private val wedgeBottom = Path()
    private val arcPath = Path()
    private val slashPath = Path()
    private val rectPath = Path()
    private val circlePath = Path()
    private val ringPath = Path()

    private val animator = ValueAnimator.ofFloat(0f, T_END).apply {
        duration = (T_END * 1000f).toLong()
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

        if (timeSec >= T_FILL_START) {
            drawFill(canvas, w, h)
            return
        }

        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)

        drawIntro(canvas)
        drawLogo(canvas)

        canvas.restore()
    }

    // ---------------------------------------------------------------- phases

    /**
     * Opening beat: a neon hairline snaps out of the centre while ripple rings push
     * outward, handing straight over to the badge spring.
     */
    private fun drawIntro(canvas: Canvas) {
        val fade = 1f - clamp01(
            (timeSec - T_INTRO_FADE_START) / (T_INTRO_FADE_END - T_INTRO_FADE_START)
        )
        if (fade <= 0f) return

        val sweep = easeOutCubic(clamp01(timeSec / T_HAIR_END))
        if (sweep > 0f) {
            linePaint.alpha = (190 * fade * sweep).toInt().coerceIn(0, 255)
            val half = 330f * sweep
            canvas.drawLine(CX - half, CY, CX + half, CY, linePaint)
        }

        for (i in RIPPLE_STARTS.indices) {
            val p = clamp01((timeSec - RIPPLE_STARTS[i]) / RIPPLE_DURATION)
            if (p <= 0f || p >= 1f) continue
            val r = lerp(R_LOGO * 0.26f, R_LOGO * 1.30f, easeOutCubic(p))
            ringPaint.alpha = ((1f - p) * (1f - p) * 130f * fade).toInt().coerceIn(0, 255)
            canvas.drawCircle(CX, CY, r, ringPaint)
        }
    }

    private fun drawLogo(canvas: Canvas) {
        // The badge springs in out of the intro hairline.
        val badgeIn = backOut(clamp01((timeSec - T_BADGE_START) / (T_BADGE_END - T_BADGE_START)))
        if (badgeIn <= 0.001f) return

        val pulse = if (timeSec < T_PULSE_START) {
            1f
        } else {
            val pp = clamp01((timeSec - T_PULSE_START) / (T_PULSE_END - T_PULSE_START))
            1f + 0.055f * sin(pp * PI.toFloat())
        }

        // The badge settles into place so the wordmark gets room underneath it.
        val settle = easeInOutCubic(clamp01((timeSec - T_SETTLE_START) / (T_SETTLE_END - T_SETTLE_START)))
        val badgeScale = lerp(1f, 0.82f, settle)
        val badgeLift = lerp(0f, -46f, settle)

        drawGlow(canvas)

        canvas.save()
        canvas.translate(0f, badgeLift)
        val group = badgeIn * pulse * badgeScale
        if (group != 1f) canvas.scale(group, group, CX, CY)

        canvas.drawCircle(CX, CY, R_LOGO, greenPaint)

        val slash = clamp01((timeSec - T_X_START) / (T_SLASH_END - T_X_START))
        if (slash >= 1f) {
            canvas.drawPath(strokePath, inkPaint)
        } else if (slash > 0f) {
            buildSlashClip(slashPath, slash)
            canvas.save()
            canvas.clipPath(slashPath)
            canvas.drawPath(strokePath, inkPaint)
            canvas.restore()

            val head = strokeLen * (slash * 1.16f - 0.08f)
            sparkPaint.alpha = (255 * (1f - slash) * (1f - slash)).toInt().coerceIn(0, 255)
            canvas.save()
            canvas.translate(262f + strokeUx * head, 828f + strokeUy * head)
            canvas.drawCircle(0f, 0f, 40f, sparkPaint)
            canvas.restore()
        }

        val inkIn = clamp01((timeSec - T_WEDGE_START) / (T_WEDGE_END - T_WEDGE_START))
        if (inkIn > 0f) {
            val s = backOut(inkIn)

            canvas.save()
            canvas.translate(WEDGE_A_X, WEDGE_A_Y)
            canvas.scale(s, s)
            canvas.translate(-WEDGE_A_X, -WEDGE_A_Y)
            canvas.drawPath(wedgeTop, inkPaint)
            canvas.restore()

            canvas.save()
            canvas.translate(WEDGE_B_X, WEDGE_B_Y)
            canvas.scale(s, s)
            canvas.translate(-WEDGE_B_X, -WEDGE_B_Y)
            canvas.drawPath(wedgeBottom, inkPaint)
            canvas.restore()
        }

        for (i in ARC_RADII.indices) {
            val p = clamp01((timeSec - (T_ARCS_START + i * 0.10f)) / 0.26f)
            if (p <= 0f) continue
            val s = backOut(p)
            val r = ARC_RADII[i]
            arcPath.reset()
            arcPath.addArc(ARC_CX - r, ARC_CY - r, ARC_CX + r, ARC_CY + r, ARC_START, ARC_SWEEP)
            canvas.save()
            canvas.translate(ARC_CX, ARC_CY)
            canvas.scale(s, s)
            canvas.translate(-ARC_CX, -ARC_CY)
            canvas.drawPath(arcPath, inkStroke)
            canvas.restore()
        }

        canvas.restore()

        drawBrand(canvas)
    }

    private fun drawGlow(canvas: Canvas) {
        val fadeIn = clamp01((timeSec - T_GLOW_START) / 0.55f)
        if (fadeIn <= 0f) return
        val breath = 0.55f + 0.45f * sin(timeSec * 2.1f)
        glowPaint.alpha = (150 * fadeIn * (0.7f + 0.3f * breath)).toInt().coerceIn(0, 255)
        canvas.drawCircle(CX, CY, R_LOGO * 2.05f, glowPaint)
    }

    /** Brand lockup: hairline, letterspaced wordmark, tagline. */
    private fun drawBrand(canvas: Canvas) {
        val sweep = easeOutCubic(clamp01((timeSec - (T_SETTLE_START + 0.04f)) / 0.34f))
        if (sweep <= 0f) return

        val baseline = CY + 470f
        val half = 92f * sweep
        linePaint.alpha = (150 * sweep).toInt().coerceIn(0, 255)
        canvas.drawLine(CX - half, baseline - 92f, CX + half, baseline - 92f, linePaint)

        wordPaint.alpha = (255 * sweep).toInt().coerceIn(0, 255)
        wordPaint.letterSpacing = lerp(0.52f, 0.30f, sweep)
        val wordWidth = wordPaint.measureText(WORDMARK)
        canvas.drawText(WORDMARK, CX - wordWidth * 0.5f, baseline, wordPaint)

        val tag = easeOutCubic(clamp01((timeSec - (T_SETTLE_START + 0.16f)) / 0.34f))
        if (tag > 0f) {
            tagPaint.alpha = (200 * tag).toInt().coerceIn(0, 255)
            tagPaint.letterSpacing = lerp(0.60f, 0.44f, tag)
            val tagWidth = tagPaint.measureText(TAGLINE)
            canvas.drawText(TAGLINE, CX - tagWidth * 0.5f, baseline + 52f, tagPaint)
        }
    }

    private fun drawFill(canvas: Canvas, w: Float, h: Float) {
        val cx = w * 0.5f
        val cy = h * 0.5f
        val maxRadius = sqrt(w * w + h * h) * 0.5f + 4f

        val expand = clamp01((timeSec - T_FILL_START) / (T_HOLE_START - T_FILL_START))
        val hole = clamp01((timeSec - T_HOLE_START) / (T_END - T_HOLE_START))

        if (hole <= 0f) {
            val radius = lerp(R_LOGO * scale, maxRadius, easeInOutCubic(expand))
            canvas.drawCircle(cx, cy, radius, greenPaint)
            return
        }
        if (hole >= 0.98f) return

        rectPath.reset()
        rectPath.addRect(0f, 0f, w, h, Path.Direction.CW)
        circlePath.reset()
        circlePath.addCircle(cx, cy, maxRadius * easeInOutCubic(hole) * 1.04f, Path.Direction.CW)
        ringPath.reset()
        ringPath.op(rectPath, circlePath, Path.Op.DIFFERENCE)
        canvas.drawPath(ringPath, greenPaint)
    }

    // ------------------------------------------------------------ logo build

    private fun buildLogo() {
        // Long stroke of the X: bold bar, pointed at both ends.
        taperedStroke(strokePath, 262f, 828f, 884f, 348f, 72, 0f, 120f, 0f, barPower = 0.30f)

        // The other diagonal, split by the long stroke into two ink wedges.
        taperedStroke(wedgeTop, 316f, 418f, 560f, 493f, 24, 110f, 84f, 6f)
        taperedStroke(wedgeBottom, 930f, 830f, 610f, 700f, 28, 112f, 86f, 6f)

        val dx = 884f - 262f
        val dy = 348f - 828f
        strokeLen = sqrt(dx * dx + dy * dy)
        strokeUx = dx / strokeLen
        strokeUy = dy / strokeLen
        strokeNx = -strokeUy
        strokeNy = strokeUx
    }

    /**
     * Closed outline around a straight axis, sampled once at build time so
     * drawing stays allocation free.
     *
     * With [barPower] > 0 the width follows midWidth * sin(pi*t)^barPower, which
     * gives the long stroke its bold, nearly constant body with pointed ends.
     * Otherwise it follows a quadratic taper through the three widths.
     */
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

    private fun strokeWidthAt(t: Float, a: Float, b: Float, c: Float, barPower: Float): Float {
        if (barPower > 0f) {
            val s = sin(t * PI.toFloat())
            return if (s <= 0.0001f) 0f else b * s.pow(barPower)
        }
        val u = 1f - t
        return u * u * a + 2f * t * u * b + t * t * c
    }

    /** Tapered ribbon between two points with a sideways bend — the gooey neck. */
    /** Convex quad covering everything the diagonal slash has already passed. */
    private fun buildSlashClip(path: Path, p: Float) {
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

    // ---------------------------------------------------------------- easing

    private fun clamp01(v: Float) = if (v < 0f) 0f else if (v > 1f) 1f else v

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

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

    /** Overshoots past 1 before settling — the jelly bounce. */
    private fun backOut(t: Float): Float {
        val c = 1.70158f
        val u = t - 1f
        return 1f + (c + 1f) * u * u * u + c * u * u
    }

    private companion object {
        const val DESIGN = 1254f

        const val T_HAIR_END = 0.38f
        const val T_INTRO_FADE_START = 0.22f
        const val T_INTRO_FADE_END = 0.62f
        const val T_GLOW_START = 0.10f
        const val T_BADGE_START = 0.14f
        const val T_BADGE_END = 0.50f
        const val T_X_START = 0.36f
        const val T_SLASH_END = 0.62f
        const val T_WEDGE_START = 0.56f
        const val T_WEDGE_END = 0.78f
        const val T_ARCS_START = 0.70f
        const val T_SETTLE_START = 0.72f
        const val T_SETTLE_END = 0.92f
        const val T_PULSE_START = 1.20f
        const val T_PULSE_END = 1.36f
        const val T_FILL_START = 1.52f
        const val T_HOLE_START = 1.68f
        const val T_END = 1.90f

        val RIPPLE_STARTS = floatArrayOf(0.05f, 0.16f, 0.27f)
        const val RIPPLE_DURATION = 0.62f

        const val WORDMARK = "XROTUNE"
        const val TAGLINE = "TUNE INTO YOUR SOUND"
        const val BG = 0xFF000000.toInt()
        const val GREEN = 0xFF00FA7D.toInt()
        const val INK = 0xFF000000.toInt()


        // Logo geometry, straight off the 1254x1254 artwork.
        const val CX = 627f
        const val CY = 627f
        const val R_LOGO = 502f

        const val WEDGE_A_X = 316f
        const val WEDGE_A_Y = 418f
        const val WEDGE_B_X = 930f
        const val WEDGE_B_Y = 830f

        const val ARC_CX = 700f
        const val ARC_CY = 618f
        const val ARC_START = -55f
        const val ARC_SWEEP = 110f
        const val ARC_STROKE = 38f
        val ARC_RADII = floatArrayOf(95f, 165f, 235f)
    }
}
