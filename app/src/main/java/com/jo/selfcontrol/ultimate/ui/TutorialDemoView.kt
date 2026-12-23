package com.jo.selfcontrol.ultimate.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator

enum class TutorialDemoType {
    DELAY,
    APP_LIMITS,
    CURFEW,
    WHITELIST,
    FOCUS,
    PARTIAL_ACCESS
}

/**
 * Lightweight looping vector animation shown inside each feature's "How it works" dialog,
 * like a mini video-game tutorial explaining the concept visually without static screenshots.
 */
class TutorialDemoView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var demoType: TutorialDemoType = TutorialDemoType.DELAY
        set(value) {
            field = value
            invalidate()
        }

    private var t = 0f // 0f..1f looping progress
    private var animator: ValueAnimator? = null

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#141417")
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#27272A")
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
    }
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1C1C21")
        style = Paint.Style.FILL
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F4F4F5")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A1A1AA")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }

    private val rect = RectF()
    private val tmpRect = RectF()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startAnim()
    }

    override fun onDetachedFromWindow() {
        stopAnim()
        super.onDetachedFromWindow()
    }

    private fun startAnim() {
        if (animator != null) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 4200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                t = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopAnim() {
        animator?.cancel()
        animator = null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = dp(156f).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Soft rounded stage container
        rect.set(dp(1f), dp(1f), w - dp(1f), h - dp(1f))
        canvas.drawRoundRect(rect, dp(16f), dp(16f), bgPaint)
        canvas.drawRoundRect(rect, dp(16f), dp(16f), borderPaint)

        when (demoType) {
            TutorialDemoType.DELAY -> drawDelayDemo(canvas, w, h)
            TutorialDemoType.APP_LIMITS -> drawAppLimitsDemo(canvas, w, h)
            TutorialDemoType.CURFEW -> drawCurfewDemo(canvas, w, h)
            TutorialDemoType.WHITELIST -> drawWhitelistDemo(canvas, w, h)
            TutorialDemoType.FOCUS -> drawFocusDemo(canvas, w, h)
            TutorialDemoType.PARTIAL_ACCESS -> drawPartialAccessDemo(canvas, w, h)
        }
    }

    private fun drawPill(canvas: Canvas, cx: Float, cy: Float, pw: Float, ph: Float, bg: Int, fg: Int, label: String, textSizeDp: Float = 11f) {
        tmpRect.set(cx - pw / 2f, cy - ph / 2f, cx + pw / 2f, cy + ph / 2f)
        fillPaint.color = bg
        canvas.drawRoundRect(tmpRect, ph / 2f, ph / 2f, fillPaint)
        textPaint.color = fg
        textPaint.textSize = dp(textSizeDp)
        val fm = textPaint.fontMetrics
        canvas.drawText(label, cx, cy - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    // 1. DELAY: Left card "Tighten -> Instant", Right card "Relax -> Wait timer"
    private fun drawDelayDemo(canvas: Canvas, w: Float, h: Float) {
        val gap = dp(10f)
        val cardW = (w - dp(32f) - gap) / 2f
        val top = dp(20f)
        val bot = h - dp(20f)

        // Left card: Tighten (applied instantly in first half)
        val lx = dp(16f)
        tmpRect.set(lx, top, lx + cardW, bot)
        canvas.drawRoundRect(tmpRect, dp(12f), dp(12f), cardPaint)
        canvas.drawRoundRect(tmpRect, dp(12f), dp(12f), borderPaint)

        val tightenActive = t < 0.5f
        val leftCx = lx + cardW / 2f
        textPaint.color = Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(12f)
        canvas.drawText("Tighten rule", leftCx, top + dp(26f), textPaint)
        subPaint.textSize = dp(10f)
        canvas.drawText("60m → 30m", leftCx, top + dp(43f), subPaint)

        val instantProgress = (t * 4f).coerceIn(0f, 1f)
        val greenBg = if (tightenActive || instantProgress >= 1f) Color.parseColor("#0F2418") else Color.parseColor("#141417")
        val greenFg = Color.parseColor("#22C55E")
        drawPill(canvas, leftCx, bot - dp(28f), cardW - dp(22f), dp(26f), greenBg, greenFg, "✓ Instant", 11f)

        // Right card: Relax (locked behind countdown ring)
        val rx = lx + cardW + gap
        tmpRect.set(rx, top, rx + cardW, bot)
        canvas.drawRoundRect(tmpRect, dp(12f), dp(12f), cardPaint)
        canvas.drawRoundRect(tmpRect, dp(12f), dp(12f), borderPaint)

        val rightCx = rx + cardW / 2f
        textPaint.color = Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(12f)
        canvas.drawText("Relax / Delete", rightCx, top + dp(26f), textPaint)
        subPaint.textSize = dp(10f)
        canvas.drawText("30m → 60m", rightCx, top + dp(43f), subPaint)

        // Animated ring
        val cy = top + dp(76f)
        val r = dp(16f)
        strokePaint.strokeWidth = dp(4f)
        strokePaint.color = Color.parseColor("#27272A")
        canvas.drawCircle(rightCx, cy, r, strokePaint)
        strokePaint.color = Color.parseColor("#EF4444")
        tmpRect.set(rightCx - r, cy - r, rightCx + r, cy + r)
        canvas.drawArc(tmpRect, -90f, t * 360f, false, strokePaint)
        textPaint.color = Color.parseColor("#EF4444")
        textPaint.textSize = dp(9f)
        val minsLeft = ((1f - t) * 12f).toInt().coerceAtLeast(1)
        canvas.drawText("${minsLeft}h", rightCx, cy + dp(3.2f), textPaint)
    }

    // 2. APP LIMITS: Daily budget bar filling up -> turns red & locks
    private fun drawAppLimitsDemo(canvas: Canvas, w: Float, h: Float) {
        val pad = dp(18f)
        tmpRect.set(pad, dp(22f), w - pad, h - dp(22f))
        canvas.drawRoundRect(tmpRect, dp(14f), dp(14f), cardPaint)
        canvas.drawRoundRect(tmpRect, dp(14f), dp(14f), borderPaint)

        val barL = pad + dp(18f)
        val barR = w - pad - dp(18f)
        val barW = barR - barL
        val barTop = dp(76f)
        val barH = dp(18f)

        val fillP = (t * 1.25f).coerceIn(0f, 1f)
        val isBlocked = fillP >= 0.99f
        val mins = (fillP * 30f).toInt()

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(13f)
        canvas.drawText("Social App", barL, dp(50f), textPaint)

        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.color = if (isBlocked) Color.parseColor("#F87171") else Color.parseColor("#EF4444")
        textPaint.textSize = dp(12f)
        canvas.drawText(if (isBlocked) "30 / 30 min • Blocked" else "$mins / 30 min", barR, dp(50f), textPaint)
        textPaint.textAlign = Paint.Align.CENTER

        // Track
        tmpRect.set(barL, barTop, barR, barTop + barH)
        fillPaint.color = Color.parseColor("#27272A")
        canvas.drawRoundRect(tmpRect, barH / 2f, barH / 2f, fillPaint)

        // Fill
        val barColor = when {
            isBlocked -> Color.parseColor("#EF4444")
            fillP > 0.72f -> Color.parseColor("#D97706")
            else -> Color.parseColor("#EF4444")
        }
        if (fillP > 0.02f) {
            tmpRect.set(barL, barTop, barL + barW * fillP, barTop + barH)
            fillPaint.color = barColor
            canvas.drawRoundRect(tmpRect, barH / 2f, barH / 2f, fillPaint)
        }

        // Status pill
        val statusBg = if (isBlocked) Color.parseColor("#2A1215") else Color.parseColor("#2A1215")
        val statusFg = if (isBlocked) Color.parseColor("#F87171") else Color.parseColor("#EF4444")
        val label = if (isBlocked) "🔒 Blocked until midnight (00:00)" else "⏱ Counting foreground time..."
        drawPill(canvas, w / 2f, h - dp(40f), barW, dp(24f), statusBg, statusFg, label, 10.5f)
    }

    // 3. CURFEW: Moving dot across 24h bar entering purple night zone (locked + muted)
    private fun drawCurfewDemo(canvas: Canvas, w: Float, h: Float) {
        val pad = dp(20f)
        tmpRect.set(pad, dp(20f), w - pad, h - dp(20f))
        canvas.drawRoundRect(tmpRect, dp(14f), dp(14f), cardPaint)
        canvas.drawRoundRect(tmpRect, dp(14f), dp(14f), borderPaint)

        val trackL = pad + dp(20f)
        val trackR = w - pad - dp(20f)
        val trackW = trackR - trackL
        val trackY = dp(76f)

        // Base day track
        strokePaint.color = Color.parseColor("#27272A")
        strokePaint.strokeWidth = dp(10f)
        canvas.drawLine(trackL, trackY, trackR, trackY, strokePaint)

        // Night curfew zone (middle 45% of track)
        val zoneL = trackL + trackW * 0.30f
        val zoneR = trackL + trackW * 0.78f
        strokePaint.color = Color.parseColor("#EF4444")
        canvas.drawLine(zoneL, trackY, zoneR, trackY, strokePaint)

        // Moving sun/moon marker
        val markerX = trackL + trackW * t
        val inCurfew = markerX in zoneL..zoneR
        fillPaint.color = Color.parseColor("#1C1C21")
        canvas.drawCircle(markerX, trackY, dp(11f), fillPaint)
        strokePaint.color = if (inCurfew) Color.parseColor("#EF4444") else Color.parseColor("#F59E0B")
        strokePaint.strokeWidth = dp(3f)
        canvas.drawCircle(markerX, trackY, dp(11f), strokePaint)

        subPaint.textSize = dp(10f)
        canvas.drawText("22:00", zoneL, trackY - dp(18f), subPaint)
        canvas.drawText("07:00", zoneR, trackY - dp(18f), subPaint)

        textPaint.color = Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(12.5f)
        canvas.drawText(if (inCurfew) "Night Curfew Active" else "Daytime — Allowed", w / 2f, dp(42f), textPaint)

        drawPill(
            canvas,
            w / 2f,
            h - dp(40f),
            trackW,
            dp(24f),
            if (inCurfew) Color.parseColor("#2A1215") else Color.parseColor("#0F2418"),
            if (inCurfew) Color.parseColor("#F87171") else Color.parseColor("#22C55E"),
            if (inCurfew) "🌙 Apps locked & notifications muted" else "☀️ Apps available normally",
            10.5f
        )
    }

    // 4. WHITELIST: New app arrives -> blocked in quarantine -> approved after delay
    private fun drawWhitelistDemo(canvas: Canvas, w: Float, h: Float) {
        val cy = h / 2f - dp(4f)
        val startX = dp(46f)
        val gateX = w / 2f
        val endX = w - dp(46f)

        // Dotted path
        strokePaint.color = Color.parseColor("#3F1D24")
        strokePaint.strokeWidth = dp(2.5f)
        canvas.drawLine(startX, cy, endX, cy, strokePaint)

        // Shield gate in the middle
        tmpRect.set(gateX - dp(26f), cy - dp(28f), gateX + dp(26f), cy + dp(28f))
        fillPaint.color = Color.parseColor("#0F2418")
        canvas.drawRoundRect(tmpRect, dp(12f), dp(12f), fillPaint)
        strokePaint.color = Color.parseColor("#22C55E")
        strokePaint.strokeWidth = dp(2f)
        canvas.drawRoundRect(tmpRect, dp(12f), dp(12f), strokePaint)
        textPaint.color = Color.parseColor("#22C55E")
        textPaint.textSize = dp(16f)
        canvas.drawText("🛡", gateX, cy + dp(6f), textPaint)

        // Moving app token: approaches gate (0..0.3), waits in quarantine (0.3..0.75), passes (0.75..1.0)
        val tokenX = when {
            t < 0.30f -> startX + (gateX - dp(38f) - startX) * (t / 0.30f)
            t < 0.75f -> gateX - dp(38f)
            else -> (gateX - dp(38f)) + (endX - (gateX - dp(38f))) * ((t - 0.75f) / 0.25f)
        }
        val approved = t >= 0.75f
        val waiting = t in 0.30f..0.75f

        tmpRect.set(tokenX - dp(18f), cy - dp(18f), tokenX + dp(18f), cy + dp(18f))
        fillPaint.color = if (approved) Color.parseColor("#22C55E") else Color.parseColor("#EF4444")
        canvas.drawRoundRect(tmpRect, dp(10f), dp(10f), fillPaint)
        textPaint.color = Color.WHITE
        textPaint.textSize = dp(10f)
        canvas.drawText("NEW", tokenX, cy + dp(3.5f), textPaint)

        val msg = when {
            approved -> "✓ Approved — now usable"
            waiting -> "⏳ Quarantine delay running..."
            else -> "New app installed → blocked by default"
        }
        drawPill(
            canvas,
            w / 2f,
            h - dp(26f),
            w - dp(40f),
            dp(24f),
            if (approved) Color.parseColor("#0F2418") else Color.parseColor("#2A1215"),
            if (approved) Color.parseColor("#22C55E") else Color.parseColor("#EF4444"),
            msg,
            10.5f
        )
    }

    // 5. FOCUS: Countdown ring locking apps + DND
    private fun drawFocusDemo(canvas: Canvas, w: Float, h: Float) {
        val cx = w / 2f
        val cy = dp(66f)
        val r = dp(34f)

        strokePaint.strokeWidth = dp(7f)
        strokePaint.color = Color.parseColor("#3F1D24")
        canvas.drawCircle(cx, cy, r, strokePaint)

        strokePaint.color = Color.parseColor("#EF4444")
        tmpRect.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(tmpRect, -90f, (1f - t) * 360f, false, strokePaint)

        val mins = ((1f - t) * 60f).toInt()
        textPaint.color = Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(14f)
        canvas.drawText(String.format("00:%02d", mins), cx, cy + dp(5f), textPaint)

        drawPill(
            canvas,
            cx,
            h - dp(26f),
            w - dp(44f),
            dp(24f),
            Color.parseColor("#2A1215"),
            Color.parseColor("#F87171"),
            "🔥 Locked + Do Not Disturb until timer ends",
            10.5f
        )
    }

    // 6. PARTIAL ACCESS: Mini phone switches to forbidden tab -> instant redirect back
    private fun drawPartialAccessDemo(canvas: Canvas, w: Float, h: Float) {
        val phoneW = dp(92f)
        val phoneH = dp(104f)
        val px = w / 2f - phoneW / 2f
        val py = dp(12f)

        tmpRect.set(px, py, px + phoneW, py + phoneH)
        canvas.drawRoundRect(tmpRect, dp(14f), dp(14f), cardPaint)
        strokePaint.color = Color.parseColor("#3F1D24")
        strokePaint.strokeWidth = dp(2f)
        canvas.drawRoundRect(tmpRect, dp(14f), dp(14f), strokePaint)

        val inForbidden = t in 0.35f..0.62f
        val redirected = t > 0.62f

        // Screen content
        tmpRect.set(px + dp(8f), py + dp(12f), px + phoneW - dp(8f), py + phoneH - dp(24f))
        fillPaint.color = when {
            inForbidden -> Color.parseColor("#3F1D24")
            else -> Color.parseColor("#2A1215")
        }
        canvas.drawRoundRect(tmpRect, dp(8f), dp(8f), fillPaint)

        textPaint.textSize = dp(10f)
        textPaint.color = if (inForbidden) Color.parseColor("#F87171") else Color.parseColor("#F87171")
        canvas.drawText(
            when {
                inForbidden -> "⛔ Shorts"
                else -> "✓ Home"
            },
            w / 2f,
            py + dp(46f),
            textPaint
        )

        // Bottom tab bar hint
        val tabY = py + phoneH - dp(13f)
        fillPaint.color = if (!inForbidden) Color.parseColor("#EF4444") else Color.parseColor("#3F1D24")
        canvas.drawCircle(w / 2f - dp(18f), tabY, dp(4f), fillPaint)
        fillPaint.color = if (inForbidden) Color.parseColor("#EF4444") else Color.parseColor("#3F1D24")
        canvas.drawCircle(w / 2f + dp(18f), tabY, dp(4f), fillPaint)

        val label = when {
            inForbidden -> "Blocked tab detected → redirecting!"
            redirected -> "↩ Safely back on useful screen"
            else -> "Keep Home / Chats, block addictive tabs"
        }
        drawPill(
            canvas,
            w / 2f,
            h - dp(20f),
            w - dp(36f),
            dp(22f),
            if (inForbidden) Color.parseColor("#2A1215") else Color.parseColor("#2A1215"),
            if (inForbidden) Color.parseColor("#F87171") else Color.parseColor("#F87171"),
            label,
            10f
        )
    }
}
