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
    DELAY_TIGHTEN,
    DELAY_RELAX,
    DELAY_CURFEW,
    DELAY_SESSION,
    DELAY_SCHEDULE,
    DELAY_PER_RULE,
    UNINSTALL,
    APP_LIMITS,
    CURFEW,
    WHITELIST,
    FOCUS,
    PARTIAL_ACCESS
}

/**
 * Looping animated mini-smartphone walkthrough shown inside each feature's
 * "How it works" dialog and the 6-page Beginner Guide.
 * Simulates a fake phone + fake app + animated touch cursor tapping buttons
 * so anyone immediately understands how each feature works — zero APK bloat.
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
    private val phoneBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#09090B")
        style = Paint.Style.FILL
    }
    private val phoneBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3F3F46")
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
    }
    private val phoneScreenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#141417")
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
    private val phoneRect = RectF()
    private val screenRect = RectF()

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
            duration = 9000L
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
        val h = dp(232f).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Outer obsidian stage
        rect.set(dp(1f), dp(1f), w - dp(1f), h - dp(1f))
        canvas.drawRoundRect(rect, dp(16f), dp(16f), bgPaint)
        canvas.drawRoundRect(rect, dp(16f), dp(16f), borderPaint)

        // Larger, easier-to-read mini smartphone frame (left side) with narration on right
        val phoneW = dp(122f).coerceAtMost(w * 0.44f)
        val phoneH = h - dp(24f)
        val px = dp(12f)
        val py = dp(12f)
        phoneRect.set(px, py, px + phoneW, py + phoneH)
        canvas.drawRoundRect(phoneRect, dp(18f), dp(18f), phoneBodyPaint)
        canvas.drawRoundRect(phoneRect, dp(18f), dp(18f), phoneBorderPaint)

        val padS = dp(5f)
        screenRect.set(px + padS, py + dp(13f), px + phoneW - padS, py + phoneH - dp(10f))
        canvas.drawRoundRect(screenRect, dp(12f), dp(12f), phoneScreenPaint)

        // Tiny speaker notch
        tmpRect.set(px + phoneW / 2f - dp(13f), py + dp(5f), px + phoneW / 2f + dp(13f), py + dp(8f))
        fillPaint.color = Color.parseColor("#27272A")
        canvas.drawRoundRect(tmpRect, dp(2f), dp(2f), fillPaint)

        // Tiny home indicator bar
        tmpRect.set(px + phoneW / 2f - dp(16f), py + phoneH - dp(6.5f), px + phoneW / 2f + dp(16f), py + phoneH - dp(4f))
        canvas.drawRoundRect(tmpRect, dp(1.5f), dp(1.5f), fillPaint)

        // Right-side explanation panel bounds
        val infoX = px + phoneW + dp(14f)
        val infoW = w - infoX - dp(12f)

        when (demoType) {
            TutorialDemoType.DELAY -> drawDelayPhoneDemo(canvas, screenRect, infoX, infoW, h)
            TutorialDemoType.DELAY_TIGHTEN -> drawDelayTightenDemo(canvas, screenRect, infoX, infoW, h)
            TutorialDemoType.DELAY_RELAX -> drawDelayRelaxDemo(canvas, screenRect, infoX, infoW, h)
            TutorialDemoType.DELAY_CURFEW -> drawDelayCurfewDemo(canvas, screenRect, infoX, infoW, h)
            TutorialDemoType.DELAY_SESSION -> drawDelaySessionDemo(canvas, screenRect, infoX, infoW, h)
            TutorialDemoType.DELAY_SCHEDULE -> drawDelayScheduleDemo(canvas, screenRect, infoX, infoW, h)
            TutorialDemoType.DELAY_PER_RULE -> drawDelayPerRuleDemo(canvas, screenRect, infoX, infoW, h)
            TutorialDemoType.UNINSTALL -> drawUninstallDemo(canvas, screenRect, infoX, infoW, h)
            TutorialDemoType.APP_LIMITS -> drawAppLimitsPhoneDemo(canvas, screenRect, infoX, infoW, h)
            TutorialDemoType.CURFEW -> drawCurfewPhoneDemo(canvas, screenRect, infoX, infoW, h)
            TutorialDemoType.WHITELIST -> drawWhitelistPhoneDemo(canvas, screenRect, infoX, infoW, h)
            TutorialDemoType.FOCUS -> drawFocusPhoneDemo(canvas, screenRect, infoX, infoW, h)
            TutorialDemoType.PARTIAL_ACCESS -> drawPartialAccessPhoneDemo(canvas, screenRect, infoX, infoW, h)
        }
    }

    private fun drawTapCursor(canvas: Canvas, cx: Float, cy: Float, pulse: Float) {
        val p = pulse.coerceIn(0f, 1f)
        // Expanding ripple
        fillPaint.color = Color.argb(((1f - p) * 120).toInt(), 239, 68, 68)
        canvas.drawCircle(cx, cy, dp(4f + p * 8f), fillPaint)
        // Soft finger dot so underlying label stays legible
        fillPaint.color = Color.argb(175, 255, 255, 255)
        canvas.drawCircle(cx, cy, dp(3.8f), fillPaint)
        strokePaint.color = Color.parseColor("#EF4444")
        strokePaint.strokeWidth = dp(1.4f)
        canvas.drawCircle(cx, cy, dp(3.8f), strokePaint)
    }

    private fun drawPill(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        pw: Float,
        ph: Float,
        bg: Int,
        fg: Int,
        label: String,
        textSizeDp: Float = 9f
    ) {
        tmpRect.set(cx - pw / 2f, cy - ph / 2f, cx + pw / 2f, cy + ph / 2f)
        fillPaint.color = bg
        canvas.drawRoundRect(tmpRect, ph / 2f, ph / 2f, fillPaint)
        textPaint.color = fg
        var sizePx = dp(textSizeDp)
        textPaint.textSize = sizePx
        val maxW = (pw - dp(10f)).coerceAtLeast(dp(12f))
        val measured = textPaint.measureText(label)
        if (measured > maxW && measured > 0f) {
            sizePx = (sizePx * (maxW / measured)).coerceAtLeast(dp(6.5f))
            textPaint.textSize = sizePx
        }
        val fm = textPaint.fontMetrics
        canvas.drawText(label, cx, cy - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    private fun drawInfoPanel(
        canvas: Canvas,
        x: Float,
        w: Float,
        h: Float,
        stepTag: String,
        title: String,
        line1: String,
        line2: String,
        badgeText: String,
        badgeBg: Int,
        badgeFg: Int
    ) {
        val prevAlign = textPaint.textAlign
        textPaint.textAlign = Paint.Align.LEFT
        subPaint.textAlign = Paint.Align.LEFT

        textPaint.color = Color.parseColor("#EF4444")
        textPaint.textSize = dp(9.5f)
        canvas.drawText(stepTag, x, dp(42f), textPaint)

        // Auto-fit headline inside panel width so it never clips
        var titlePx = dp(14.5f)
        textPaint.color = Color.parseColor("#F4F4F5")
        textPaint.textSize = titlePx
        val tw = textPaint.measureText(title)
        if (tw > w && tw > 0f) {
            titlePx = (titlePx * (w / tw)).coerceAtLeast(dp(10.5f))
            textPaint.textSize = titlePx
        }
        canvas.drawText(title, x, dp(66f), textPaint)

        subPaint.color = Color.parseColor("#D4D4D8")
        var linePx = dp(10.5f)
        subPaint.textSize = linePx
        val maxLineW = maxOf(subPaint.measureText(line1), subPaint.measureText(line2))
        if (maxLineW > w && maxLineW > 0f) {
            linePx = (linePx * (w / maxLineW)).coerceAtLeast(dp(8f))
            subPaint.textSize = linePx
        }
        canvas.drawText(line1, x, dp(96f), subPaint)
        canvas.drawText(line2, x, dp(114f), subPaint)

        textPaint.textAlign = Paint.Align.CENTER
        subPaint.textAlign = Paint.Align.CENTER
        drawPill(canvas, x + w / 2f, h - dp(42f), w, dp(30f), badgeBg, badgeFg, badgeText, 10f)

        textPaint.textAlign = prevAlign
    }

    // 1. DELAY: Tap "Lower limit" (instant) vs Tap "Delete rule" (wait timer)
    private fun drawDelayPhoneDemo(canvas: Canvas, s: RectF, infoX: Float, infoW: Float, h: Float) {
        val cx = s.centerX()
        val phase2 = t >= 0.5f
        val local = if (phase2) (t - 0.5f) * 2f else t * 2f

        textPaint.color = Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(8.5f)
        canvas.drawText("Custos Rules", cx, s.top + dp(16f), textPaint)

        // Two buttons inside fake phone
        val btn1Y = s.top + dp(46f)
        val btn2Y = s.top + dp(84f)
        val btnW = s.width() - dp(12f)
        drawPill(
            canvas, cx, btn1Y, btnW, dp(22f),
            if (!phase2 && local > 0.35f) Color.parseColor("#14532D") else Color.parseColor("#27272A"),
            if (!phase2 && local > 0.35f) Color.parseColor("#4ADE80") else Color.parseColor("#F4F4F5"),
            "60m → 30m", 8f
        )
        drawPill(
            canvas, cx, btn2Y, btnW, dp(22f),
            if (phase2 && local > 0.35f) Color.parseColor("#450A0A") else Color.parseColor("#27272A"),
            if (phase2 && local > 0.35f) Color.parseColor("#F87171") else Color.parseColor("#F4F4F5"),
            "Delete rule", 8f
        )

        if (!phase2) {
            if (local < 0.6f) drawTapCursor(canvas, s.right - dp(12f), btn1Y + dp(8f), local / 0.6f)
            drawPill(canvas, cx, s.bottom - dp(20f), btnW, dp(18f), Color.parseColor("#0F2418"), Color.parseColor("#22C55E"), "✓ Instant!", 7.5f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "STEP 1 / 2 · TIGHTEN",
                "Stricter = Instant",
                "Tap 60m → 30m inside",
                "the app: applied right away.",
                "✓ No waiting to protect yourself",
                Color.parseColor("#0F2418"), Color.parseColor("#22C55E")
            )
        } else {
            // Countdown ring
            val ry = s.bottom - dp(22f)
            val r = dp(10f)
            strokePaint.strokeWidth = dp(2.5f)
            strokePaint.color = Color.parseColor("#27272A")
            canvas.drawCircle(cx, ry, r, strokePaint)
            strokePaint.color = Color.parseColor("#EF4444")
            tmpRect.set(cx - r, ry - r, cx + r, ry + r)
            canvas.drawArc(tmpRect, -90f, local * 360f, false, strokePaint)
            if (local < 0.6f) drawTapCursor(canvas, s.right - dp(12f), btn2Y + dp(8f), local / 0.6f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "STEP 2 / 2 · RELAX",
                "Delete = Wait Timer",
                "Tap Delete rule: Custos",
                "starts your cooling-off timer.",
                "⏳ Stops impulsive unlocking",
                Color.parseColor("#2A1215"), Color.parseColor("#F87171")
            )
        }
    }

    // 1b. DELAY TIGHTEN: Lowering a limit (60m -> 30m) or raising delay applies instantly
    private fun drawDelayTightenDemo(canvas: Canvas, s: RectF, infoX: Float, infoW: Float, h: Float) {
        val cx = s.centerX()
        val applied = t >= 0.42f
        val btnW = s.width() - dp(12f)

        textPaint.color = Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(9f)
        canvas.drawText("App Limit", cx, s.top + dp(18f), textPaint)

        // Limit badge
        tmpRect.set(s.left + dp(8f), s.top + dp(32f), s.right - dp(8f), s.top + dp(70f))
        fillPaint.color = if (applied) Color.parseColor("#0F2418") else Color.parseColor("#27272A")
        canvas.drawRoundRect(tmpRect, dp(10f), dp(10f), fillPaint)
        textPaint.color = if (applied) Color.parseColor("#4ADE80") else Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(13f)
        canvas.drawText(if (applied) "30 min/day" else "60 min/day", cx, s.top + dp(55f), textPaint)

        val btnY = s.top + dp(102f)
        drawPill(canvas, cx, btnY, btnW, dp(24f), Color.parseColor("#166534"), Color.WHITE, "Make Stricter", 8.5f)

        if (!applied) {
            drawTapCursor(canvas, s.right - dp(12f), btnY + dp(9f), t / 0.42f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "HARDENING · EXAMPLE",
                "Making It Stricter",
                "Lower 60m → 30m, add",
                "curfew hours, or raise delay.",
                "Tap to tighten → Instant",
                Color.parseColor("#1C1C21"), Color.parseColor("#F4F4F5")
            )
        } else {
            drawPill(canvas, cx, s.bottom - dp(24f), btnW, dp(22f), Color.parseColor("#0F2418"), Color.parseColor("#22C55E"), "✓ Applied Now", 8f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "HARDENING · INSTANT",
                "Zero Wait Needed",
                "Custos never slows you down",
                "when protecting yourself.",
                "✓ 30 min active right away",
                Color.parseColor("#0F2418"), Color.parseColor("#22C55E")
            )
        }
    }

    // 1c. DELAY RELAX: Loosening a rule (30m -> 60m / delete) queues behind countdown ring
    private fun drawDelayRelaxDemo(canvas: Canvas, s: RectF, infoX: Float, infoW: Float, h: Float) {
        val cx = s.centerX()
        val waiting = t >= 0.35f
        val btnW = s.width() - dp(12f)

        textPaint.color = Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(9f)
        canvas.drawText("App Limit", cx, s.top + dp(18f), textPaint)

        tmpRect.set(s.left + dp(8f), s.top + dp(32f), s.right - dp(8f), s.top + dp(66f))
        fillPaint.color = if (waiting) Color.parseColor("#2A1215") else Color.parseColor("#27272A")
        canvas.drawRoundRect(tmpRect, dp(10f), dp(10f), fillPaint)
        textPaint.color = if (waiting) Color.parseColor("#F87171") else Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(12f)
        canvas.drawText("30 min/day", cx, s.top + dp(53f), textPaint)

        val btnY = s.top + dp(94f)
        drawPill(canvas, cx, btnY, btnW, dp(22f), Color.parseColor("#991B1B"), Color.WHITE, "Raise to 60m", 8.5f)

        if (!waiting) {
            drawTapCursor(canvas, s.right - dp(12f), btnY + dp(9f), t / 0.35f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "RELAXING · EXAMPLE",
                "Making It Easier",
                "Raise 30m → 60m, delete a",
                "rule, or lower your delay.",
                "Tap to relax → Queued",
                Color.parseColor("#1C1C21"), Color.parseColor("#F4F4F5")
            )
        } else {
            val localP = ((t - 0.35f) / 0.65f).coerceIn(0f, 1f)
            val ry = s.bottom - dp(32f)
            val r = dp(16f)
            strokePaint.strokeWidth = dp(4f)
            strokePaint.color = Color.parseColor("#27272A")
            canvas.drawCircle(cx, ry, r, strokePaint)
            strokePaint.color = Color.parseColor("#EF4444")
            tmpRect.set(cx - r, ry - r, cx + r, ry + r)
            canvas.drawArc(tmpRect, -90f, localP * 360f, false, strokePaint)
            val minsLeft = ((1f - localP) * 20f).toInt().coerceAtLeast(1)
            textPaint.color = Color.parseColor("#EF4444")
            textPaint.textSize = dp(8.5f)
            canvas.drawText("${minsLeft}m", cx, ry + dp(3f), textPaint)

            drawInfoPanel(
                canvas, infoX, infoW, h,
                "RELAXING · PROTECTED",
                "Cooling-Off Timer",
                "Rule stays locked at 30m",
                "until the timer hits zero.",
                "⏳ Cancel anytime to stay strong",
                Color.parseColor("#2A1215"), Color.parseColor("#F87171")
            )
        }
    }

    // 1d. DELAY CURFEW: Shortening/deleting waits; duplicate coverage is instant
    private fun drawDelayCurfewDemo(canvas: Canvas, s: RectF, infoX: Float, infoW: Float, h: Float) {
        val cx = s.centerX()
        val phase2 = t >= 0.5f
        val btnW = s.width() - dp(12f)

        textPaint.color = Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(9f)
        canvas.drawText("Curfew Rule", cx, s.top + dp(18f), textPaint)

        // Two stacked curfew cards
        tmpRect.set(s.left + dp(8f), s.top + dp(32f), s.right - dp(8f), s.top + dp(68f))
        fillPaint.color = if (!phase2) Color.parseColor("#2A1215") else Color.parseColor("#1C1C21")
        canvas.drawRoundRect(tmpRect, dp(8f), dp(8f), fillPaint)
        textPaint.color = Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(8.5f)
        canvas.drawText(if (!phase2) "22:00 → 07:00" else "Sat 23:00 → 13:00", cx, s.top + dp(53f), textPaint)

        if (!phase2) {
            drawPill(canvas, cx, s.top + dp(96f), btnW, dp(22f), Color.parseColor("#991B1B"), Color.WHITE, "Delete Curfew", 8f)
            drawPill(canvas, cx, s.bottom - dp(24f), btnW, dp(22f), Color.parseColor("#2A1215"), Color.parseColor("#F87171"), "⏳ Waits 20m", 8f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "CURFEW + DELAY",
                "Losing Blocked Time",
                "Shortening or deleting a",
                "unique curfew waits first.",
                "⏳ Old schedule stays active",
                Color.parseColor("#2A1215"), Color.parseColor("#F87171")
            )
        } else {
            tmpRect.set(s.left + dp(8f), s.top + dp(76f), s.right - dp(8f), s.top + dp(112f))
            fillPaint.color = Color.parseColor("#0F2418")
            canvas.drawRoundRect(tmpRect, dp(8f), dp(8f), fillPaint)
            textPaint.color = Color.parseColor("#4ADE80")
            textPaint.textSize = dp(8.5f)
            canvas.drawText("Sun 00:00 → 13:00", cx, s.top + dp(97f), textPaint)
            drawPill(canvas, cx, s.bottom - dp(24f), btnW, dp(22f), Color.parseColor("#0F2418"), Color.parseColor("#22C55E"), "✓ Duplicate OK", 8f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "SMART OVERLAP CHECK",
                "Covered = Instant",
                "If another rule already blocks",
                "every minute, no delay needed.",
                "✓ Zero protection lost",
                Color.parseColor("#0F2418"), Color.parseColor("#22C55E")
            )
        }
    }

    // 1f. DELAY SESSION: Max session time + cooldown break inside App Limits
    private fun drawDelaySessionDemo(canvas: Canvas, s: RectF, infoX: Float, infoW: Float, h: Float) {
        val cx = s.centerX()
        val cooling = t >= 0.48f
        val btnW = s.width() - dp(12f)

        textPaint.color = Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(9f)
        canvas.drawText("Session Limit", cx, s.top + dp(18f), textPaint)

        // Two stacked boxes: session duration + cooldown
        tmpRect.set(s.left + dp(8f), s.top + dp(34f), s.right - dp(8f), s.top + dp(74f))
        fillPaint.color = if (!cooling) Color.parseColor("#0F2418") else Color.parseColor("#27272A")
        canvas.drawRoundRect(tmpRect, dp(9f), dp(9f), fillPaint)
        subPaint.textSize = dp(7.5f)
        subPaint.color = Color.parseColor("#A1A1AA")
        canvas.drawText("Open max", cx, s.top + dp(49f), subPaint)
        textPaint.textSize = dp(11f)
        textPaint.color = if (!cooling) Color.parseColor("#4ADE80") else Color.parseColor("#F4F4F5")
        canvas.drawText(if (!cooling) "5 min" else "0m left", cx, s.top + dp(66f), textPaint)

        tmpRect.set(s.left + dp(8f), s.top + dp(84f), s.right - dp(8f), s.top + dp(124f))
        fillPaint.color = if (cooling) Color.parseColor("#2A1215") else Color.parseColor("#1C1C21")
        canvas.drawRoundRect(tmpRect, dp(9f), dp(9f), fillPaint)
        subPaint.textSize = dp(7.5f)
        subPaint.color = if (cooling) Color.parseColor("#FCA5A5") else Color.parseColor("#A1A1AA")
        canvas.drawText("Break cooldown", cx, s.top + dp(99f), subPaint)
        textPaint.textSize = dp(11f)
        textPaint.color = if (cooling) Color.parseColor("#EF4444") else Color.parseColor("#F4F4F5")
        canvas.drawText(if (cooling) "30 min lock" else "Then 30m off", cx, s.top + dp(116f), textPaint)

        if (!cooling) {
            drawPill(canvas, cx, s.bottom - dp(24f), btnW, dp(22f), Color.parseColor("#0F2418"), Color.parseColor("#22C55E"), "Shorten = Now", 8f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "APP LIMITS · SESSIONS",
                "Short Bursts Only",
                "Limit each visit (e.g. 5m)",
                "then force a 30m break.",
                "✓ Tighter session = Instant",
                Color.parseColor("#0F2418"), Color.parseColor("#22C55E")
            )
        } else {
            drawPill(canvas, cx, s.bottom - dp(24f), btnW, dp(22f), Color.parseColor("#2A1215"), Color.parseColor("#F87171"), "Relax = Timer", 8f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "COOLDOWN + DELAY",
                "Longer Visit = Wait",
                "Raising 5m → 15m or cutting",
                "cooldown waits for delay.",
                "⏳ Stops doomscroll loops",
                Color.parseColor("#2A1215"), Color.parseColor("#F87171")
            )
        }
    }

    // 1g. DELAY SCHEDULE: Different global delay by days of week & hours
    private fun drawDelayScheduleDemo(canvas: Canvas, s: RectF, infoX: Float, infoW: Float, h: Float) {
        val cx = s.centerX()
        val inWorkWindow = t >= 0.45f
        val btnW = s.width() - dp(12f)

        textPaint.color = Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(9f)
        canvas.drawText("Delay Schedule", cx, s.top + dp(18f), textPaint)

        // Day chips row
        val days = arrayOf("M", "T", "W", "T", "F", "S", "S")
        val chipW = (s.width() - dp(16f)) / 7f
        val chipY = s.top + dp(40f)
        for (i in days.indices) {
            val dx = s.left + dp(8f) + chipW * (i + 0.5f)
            val isActiveDay = if (inWorkWindow) i < 5 else i >= 5
            tmpRect.set(dx - chipW * 0.42f, chipY - dp(8f), dx + chipW * 0.42f, chipY + dp(8f))
            fillPaint.color = if (isActiveDay) Color.parseColor("#DC2626") else Color.parseColor("#27272A")
            canvas.drawRoundRect(tmpRect, dp(4f), dp(4f), fillPaint)
            textPaint.color = if (isActiveDay) Color.WHITE else Color.parseColor("#A1A1AA")
            textPaint.textSize = dp(6.5f)
            canvas.drawText(days[i], dx, chipY + dp(2.3f), textPaint)
        }

        // Time window card
        tmpRect.set(s.left + dp(8f), s.top + dp(60f), s.right - dp(8f), s.top + dp(96f))
        fillPaint.color = if (inWorkWindow) Color.parseColor("#2A1215") else Color.parseColor("#1C1C21")
        canvas.drawRoundRect(tmpRect, dp(9f), dp(9f), fillPaint)
        subPaint.textSize = dp(7.5f)
        subPaint.color = if (inWorkWindow) Color.parseColor("#FCA5A5") else Color.parseColor("#A1A1AA")
        canvas.drawText(if (inWorkWindow) "Mon–Fri · 09:00 → 18:00" else "Weekend · Default", cx, s.top + dp(75f), subPaint)
        textPaint.textSize = dp(10.5f)
        textPaint.color = if (inWorkWindow) Color.parseColor("#EF4444") else Color.parseColor("#F4F4F5")
        canvas.drawText(if (inWorkWindow) "14:00 (Active)" else "20:00 (Base)", cx, s.top + dp(90f), textPaint)

        // Effective delay card
        drawPill(
            canvas, cx, s.bottom - dp(28f), btnW, dp(26f),
            if (inWorkWindow) Color.parseColor("#991B1B") else Color.parseColor("#27272A"),
            Color.WHITE,
            if (inWorkWindow) "Delay: 2 hours" else "Delay: 20 min",
            8.5f
        )

        if (!inWorkWindow) {
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "OUTSIDE SCHEDULE",
                "Base Delay Applies",
                "Outside scheduled hours,",
                "Custos uses your base delay.",
                "⏱ e.g. 20 min on weekends",
                Color.parseColor("#1C1C21"), Color.parseColor("#F4F4F5")
            )
        } else {
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "SCHEDULED RULE",
                "Auto-Boost by Day/Hour",
                "Pick days & hours to raise",
                "your delay automatically.",
                "📅 Mon–Fri 09–18h → 2h delay",
                Color.parseColor("#2A1215"), Color.parseColor("#F87171")
            )
        }
    }

    // 1e. DELAY PER-RULE: Global delay vs stricter per-rule timer
    private fun drawDelayPerRuleDemo(canvas: Canvas, s: RectF, infoX: Float, infoW: Float, h: Float) {
        val cx = s.centerX()
        val pulse = (t * 2f) % 1f
        val btnW = s.width() - dp(12f)

        textPaint.color = Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(9f)
        canvas.drawText("Timers", cx, s.top + dp(18f), textPaint)

        // Global delay box
        tmpRect.set(s.left + dp(8f), s.top + dp(34f), s.right - dp(8f), s.top + dp(74f))
        fillPaint.color = Color.parseColor("#27272A")
        canvas.drawRoundRect(tmpRect, dp(9f), dp(9f), fillPaint)
        subPaint.textSize = dp(7.5f)
        subPaint.color = Color.parseColor("#A1A1AA")
        canvas.drawText("Global delay", cx, s.top + dp(49f), subPaint)
        textPaint.textSize = dp(11.5f)
        textPaint.color = Color.parseColor("#F4F4F5")
        canvas.drawText("20 min", cx, s.top + dp(66f), textPaint)

        // Per-rule stricter timer box
        tmpRect.set(s.left + dp(8f), s.top + dp(86f), s.right - dp(8f), s.top + dp(126f))
        fillPaint.color = Color.parseColor("#2A1215")
        canvas.drawRoundRect(tmpRect, dp(9f), dp(9f), fillPaint)
        strokePaint.color = if (pulse > 0.5f) Color.parseColor("#EF4444") else Color.parseColor("#7F1D1D")
        strokePaint.strokeWidth = dp(1.8f)
        canvas.drawRoundRect(tmpRect, dp(9f), dp(9f), strokePaint)
        subPaint.textSize = dp(7.5f)
        subPaint.color = Color.parseColor("#FCA5A5")
        canvas.drawText("Custom rule timer", cx, s.top + dp(101f), subPaint)
        textPaint.textSize = dp(11.5f)
        textPaint.color = Color.parseColor("#EF4444")
        canvas.drawText("6 hours", cx, s.top + dp(118f), textPaint)

        drawPill(canvas, cx, s.bottom - dp(24f), btnW, dp(22f), Color.parseColor("#2A1215"), Color.parseColor("#F87171"), "6h wins!", 8.5f)

        drawInfoPanel(
            canvas, infoX, infoW, h,
            "PRIORITY RULE",
            "Strictest Always Wins",
            "Add a custom timer on any",
            "rule to outrank global delay.",
            "🔒 e.g. 6h beats 20m global",
            Color.parseColor("#2A1215"), Color.parseColor("#F87171")
        )
    }

    // 1g. UNINSTALL: 3-step animated flow (Align to global -> Delay 0 -> Unlock & Uninstall)
    private fun drawUninstallDemo(canvas: Canvas, s: RectF, infoX: Float, infoW: Float, h: Float) {
        val cx = s.centerX()
        val btnW = s.width() - dp(12f)
        val stage = when {
            t < 0.34f -> 0
            t < 0.67f -> 1
            else -> 2
        }
        val local = when (stage) {
            0 -> t / 0.34f
            1 -> (t - 0.34f) / 0.33f
            else -> (t - 0.67f) / 0.33f
        }

        textPaint.color = Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(8.5f)
        canvas.drawText(if (stage == 2) "App Info" else "Delay Screen", cx, s.top + dp(18f), textPaint)

        // 3 mini step cards inside fake phone
        val c1Done = stage >= 1 || local > 0.5f
        val c2Done = stage >= 2 || (stage == 1 && local > 0.5f)
        val c3Done = stage == 2 && local > 0.45f

        val rowYs = floatArrayOf(s.top + dp(46f), s.top + dp(82f), s.top + dp(118f))
        val labels = arrayOf(
            if (c1Done) "✓ Aligned" else "1. Align rules",
            if (c2Done) "✓ Delay: 0s" else "2. Delay → 0",
            if (c3Done) "✓ Unlocked!" else "3. Request"
        )
        val bgs = arrayOf(
            if (c1Done) Color.parseColor("#0F2418") else Color.parseColor("#27272A"),
            if (c2Done) Color.parseColor("#0F2418") else Color.parseColor("#27272A"),
            if (c3Done) Color.parseColor("#0F2418") else Color.parseColor("#991B1B")
        )
        val fgs = arrayOf(
            if (c1Done) Color.parseColor("#4ADE80") else Color.parseColor("#F4F4F5"),
            if (c2Done) Color.parseColor("#4ADE80") else Color.parseColor("#F4F4F5"),
            if (c3Done) Color.parseColor("#4ADE80") else Color.WHITE
        )

        for (i in 0..2) {
            drawPill(canvas, cx, rowYs[i], btnW, dp(24f), bgs[i], fgs[i], labels[i], 8f)
        }

        if (stage == 2) {
            drawPill(canvas, cx, s.bottom - dp(24f), btnW, dp(22f), Color.parseColor("#DC2626"), Color.WHITE, "Uninstall", 8f)
            if (local < 0.7f) drawTapCursor(canvas, s.right - dp(12f), s.bottom - dp(15f), local / 0.7f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "STEP 3 / 3 · UNINSTALL",
                "Tap Request & Remove",
                "Tap 'Request Settings Unlock'",
                "then Uninstall in App Info.",
                "✓ Safe, zero lockouts",
                Color.parseColor("#0F2418"), Color.parseColor("#22C55E")
            )
        } else if (stage == 1) {
            if (local < 0.7f) drawTapCursor(canvas, s.right - dp(12f), rowYs[1] + dp(9f), local / 0.7f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "STEP 2 / 3 · DELAY 0",
                "Set Global Delay to 0",
                "Lower your global delay to 0",
                "& wait for any pending timer.",
                "⏳ No pending change allowed",
                Color.parseColor("#2A1215"), Color.parseColor("#F87171")
            )
        } else {
            if (local < 0.7f) drawTapCursor(canvas, s.right - dp(12f), rowYs[0] + dp(9f), local / 0.7f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "STEP 1 / 3 · ALIGN",
                "Align All Rules First",
                "Reset any custom rule timer",
                "back to 'Global delay'.",
                "📊 Check Delays Overview",
                Color.parseColor("#1C1C21"), Color.parseColor("#F4F4F5")
            )
        }
    }

    // 2. APP LIMITS: Fake phone opens Social App -> progress bar fills -> bounced home
    private fun drawAppLimitsPhoneDemo(canvas: Canvas, s: RectF, infoX: Float, infoW: Float, h: Float) {
        val cx = s.centerX()
        val blocked = t >= 0.72f
        val barP = (t / 0.72f).coerceIn(0f, 1f)

        if (!blocked) {
            textPaint.color = Color.parseColor("#F4F4F5")
            textPaint.textSize = dp(8.5f)
            canvas.drawText("Fake Social", cx, s.top + dp(18f), textPaint)

            // Fake feed cards
            for (i in 0..1) {
                val fy = s.top + dp(32f + i * 36f)
                tmpRect.set(s.left + dp(8f), fy, s.right - dp(8f), fy + dp(28f))
                fillPaint.color = Color.parseColor("#27272A")
                canvas.drawRoundRect(tmpRect, dp(6f), dp(6f), fillPaint)
            }

            // Progress bar inside phone
            val barL = s.left + dp(8f)
            val barR = s.right - dp(8f)
            val barY = s.bottom - dp(26f)
            tmpRect.set(barL, barY, barR, barY + dp(8f))
            fillPaint.color = Color.parseColor("#27272A")
            canvas.drawRoundRect(tmpRect, dp(4f), dp(4f), fillPaint)
            tmpRect.set(barL, barY, barL + (barR - barL) * barP, barY + dp(8f))
            fillPaint.color = Color.parseColor("#EF4444")
            canvas.drawRoundRect(tmpRect, dp(4f), dp(4f), fillPaint)

            subPaint.textSize = dp(7.5f)
            canvas.drawText("${(barP * 30).toInt()} / 30 min", cx, s.bottom - dp(8f), subPaint)

            drawTapCursor(canvas, cx + dp(10f), s.top + dp(66f), (t * 3f) % 1f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "USING THE APP",
                "Daily Budget Counting",
                "Time counts only while",
                "the app is open on screen.",
                "⏱ Resets daily at 00:00",
                Color.parseColor("#1C1C21"), Color.parseColor("#F4F4F5")
            )
        } else {
            // Bounced / blocked screen
            fillPaint.color = Color.parseColor("#2A1215")
            canvas.drawCircle(cx, s.centerY() - dp(10f), dp(18f), fillPaint)
            textPaint.textSize = dp(16f)
            textPaint.color = Color.parseColor("#EF4444")
            canvas.drawText("🔒", cx, s.centerY() - dp(4f), textPaint)
            textPaint.textSize = dp(8.5f)
            textPaint.color = Color.parseColor("#F4F4F5")
            canvas.drawText("Time's up!", cx, s.centerY() + dp(22f), textPaint)
            subPaint.textSize = dp(7f)
            canvas.drawText("Back to Home", cx, s.centerY() + dp(34f), subPaint)

            drawInfoPanel(
                canvas, infoX, infoW, h,
                "LIMIT REACHED",
                "App Blocked Instantly",
                "Custos closes the app and",
                "sends you back home.",
                "🔒 Locked until midnight (00:00)",
                Color.parseColor("#2A1215"), Color.parseColor("#F87171")
            )
        }
    }

    // 3. CURFEW: Night hits -> app locked + notifications muted
    private fun drawCurfewPhoneDemo(canvas: Canvas, s: RectF, infoX: Float, infoW: Float, h: Float) {
        val cx = s.centerX()
        val isNight = t >= 0.45f
        val hour = if (!isNight) 20 + (t * 4.5f).toInt() else 22

        textPaint.color = if (isNight) Color.parseColor("#EF4444") else Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(11f)
        canvas.drawText(String.format("%02d:00", hour), cx, s.top + dp(22f), textPaint)

        // Fake app icon
        val iy = s.centerY() - dp(4f)
        tmpRect.set(cx - dp(18f), iy - dp(18f), cx + dp(18f), iy + dp(18f))
        fillPaint.color = if (isNight) Color.parseColor("#2A1215") else Color.parseColor("#27272A")
        canvas.drawRoundRect(tmpRect, dp(10f), dp(10f), fillPaint)
        textPaint.textSize = dp(14f)
        canvas.drawText(if (isNight) "🌙" else "📱", cx, iy + dp(5f), textPaint)

        if (!isNight) {
            drawPill(canvas, cx, s.bottom - dp(22f), s.width() - dp(14f), dp(18f), Color.parseColor("#0F2418"), Color.parseColor("#22C55E"), "Allowed", 7.5f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "DAYTIME",
                "Apps Work Normally",
                "Before your curfew hour,",
                "everything opens as usual.",
                "☀️ Schedule: 22:00 → 07:00",
                Color.parseColor("#1C1C21"), Color.parseColor("#F4F4F5")
            )
        } else {
            drawPill(canvas, cx, s.bottom - dp(22f), s.width() - dp(14f), dp(18f), Color.parseColor("#2A1215"), Color.parseColor("#F87171"), "🔕 Muted", 7.5f)
            if (t < 0.75f) drawTapCursor(canvas, cx, iy, (t - 0.45f) / 0.3f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "CURFEW ACTIVE",
                "Locked (Mute Optional)",
                "Tapping the app returns you",
                "home & asks to mute alerts.",
                "🌙 Sleep peacefully",
                Color.parseColor("#2A1215"), Color.parseColor("#F87171")
            )
        }
    }

    // 4. WHITELIST: New app installed -> quarantined unless allowed
    private fun drawWhitelistPhoneDemo(canvas: Canvas, s: RectF, infoX: Float, infoW: Float, h: Float) {
        val cx = s.centerX()
        val quarantined = t >= 0.42f

        textPaint.color = Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(8f)
        canvas.drawText("Play Store", cx, s.top + dp(16f), textPaint)

        // New app icon card
        val iy = s.centerY() - dp(12f)
        tmpRect.set(s.left + dp(8f), iy - dp(18f), s.right - dp(8f), iy + dp(18f))
        fillPaint.color = if (quarantined) Color.parseColor("#2A1215") else Color.parseColor("#27272A")
        canvas.drawRoundRect(tmpRect, dp(8f), dp(8f), fillPaint)
        textPaint.textSize = dp(8.5f)
        textPaint.color = Color.parseColor("#F4F4F5")
        canvas.drawText(if (quarantined) "🛡️ Held" else "New App", cx, iy + dp(3f), textPaint)

        val btnY = s.bottom - dp(24f)
        if (!quarantined) {
            drawPill(canvas, cx, btnY, s.width() - dp(14f), dp(20f), Color.parseColor("#DC2626"), Color.WHITE, "Install", 8f)
            drawTapCursor(canvas, s.right - dp(16f), btnY + dp(8f), t / 0.42f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "NEW INSTALL",
                "You Tap Install",
                "Default delay is 0h &",
                "Whitelist starts OFF.",
                "🛡️ Enable it when ready",
                Color.parseColor("#1C1C21"), Color.parseColor("#F4F4F5")
            )
        } else {
            drawPill(canvas, cx, btnY, s.width() - dp(14f), dp(20f), Color.parseColor("#0F2418"), Color.parseColor("#22C55E"), "Request", 8f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "ZERO-TRUST MODE",
                "Quarantined Until OK",
                "When enabled, new apps",
                "wait for your chosen delay.",
                "✓ Request access anytime",
                Color.parseColor("#0F2418"), Color.parseColor("#22C55E")
            )
        }
    }

    // 5. FOCUS MODE: One tap locks distractions + turns on DND
    private fun drawFocusPhoneDemo(canvas: Canvas, s: RectF, infoX: Float, infoW: Float, h: Float) {
        val cx = s.centerX()
        val active = t >= 0.4f

        textPaint.color = Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(8.5f)
        canvas.drawText("Focus Mode", cx, s.top + dp(18f), textPaint)

        val btnY = s.centerY() - dp(4f)
        fillPaint.color = if (active) Color.parseColor("#DC2626") else Color.parseColor("#27272A")
        canvas.drawCircle(cx, btnY, dp(22f), fillPaint)
        textPaint.textSize = dp(15f)
        canvas.drawText(if (active) "🔥" else "▶", cx, btnY + dp(5f), textPaint)

        if (!active) {
            drawTapCursor(canvas, cx + dp(8f), btnY + dp(6f), t / 0.4f)
            drawPill(canvas, cx, s.bottom - dp(20f), s.width() - dp(14f), dp(18f), Color.parseColor("#27272A"), Color.parseColor("#A1A1AA"), "Tap Start", 7.5f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "DEEP WORK",
                "Start a Focus Session",
                "Pick your distracting apps",
                "and duration (e.g. 45 min).",
                "▶ One tap to lock in",
                Color.parseColor("#1C1C21"), Color.parseColor("#F4F4F5")
            )
        } else {
            drawPill(canvas, cx, s.bottom - dp(20f), s.width() - dp(14f), dp(18f), Color.parseColor("#2A1215"), Color.parseColor("#F87171"), "Locked", 7.5f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "LOCKED IN",
                "Distractions Blocked",
                "Selected apps are closed",
                "with optional alert muting.",
                "🔥 Zero interruptions",
                Color.parseColor("#2A1215"), Color.parseColor("#F87171")
            )
        }
    }

    // 6. PARTIAL ACCESS: Inside an app, keep DMs, block Reels tab
    private fun drawPartialAccessPhoneDemo(canvas: Canvas, s: RectF, infoX: Float, infoW: Float, h: Float) {
        val cx = s.centerX()
        val tapReels = t >= 0.45f

        textPaint.color = Color.parseColor("#F4F4F5")
        textPaint.textSize = dp(8.5f)
        canvas.drawText("Fake Social", cx, s.top + dp(16f), textPaint)

        // Screen body
        tmpRect.set(s.left + dp(8f), s.top + dp(26f), s.right - dp(8f), s.bottom - dp(30f))
        fillPaint.color = if (tapReels) Color.parseColor("#2A1215") else Color.parseColor("#0F2418")
        canvas.drawRoundRect(tmpRect, dp(8f), dp(8f), fillPaint)
        textPaint.textSize = dp(9f)
        textPaint.color = if (tapReels) Color.parseColor("#F87171") else Color.parseColor("#22C55E")
        canvas.drawText(if (tapReels) "✂ Reels" else "💬 Messages", cx, s.centerY() - dp(2f), textPaint)
        subPaint.textSize = dp(7.5f)
        canvas.drawText(if (tapReels) "Blocked!" else "Allowed ✓", cx, s.centerY() + dp(12f), subPaint)

        // Bottom tab bar inside fake phone
        val tabY = s.bottom - dp(16f)
        val dmX = s.left + s.width() * 0.28f
        val reelX = s.left + s.width() * 0.72f
        drawPill(canvas, dmX, tabY, dp(32f), dp(14f), if (!tapReels) Color.parseColor("#14532D") else Color.parseColor("#27272A"), Color.WHITE, "DMs", 6.5f)
        drawPill(canvas, reelX, tabY, dp(32f), dp(14f), if (tapReels) Color.parseColor("#DC2626") else Color.parseColor("#27272A"), Color.WHITE, "Reels", 6.5f)

        if (!tapReels) {
            drawTapCursor(canvas, dmX, tabY + dp(10f), t / 0.45f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "KEEP WHAT'S USEFUL",
                "Messages Stay Open",
                "Use DMs or Search normally",
                "inside the same app.",
                "✓ Only bad tabs blocked",
                Color.parseColor("#0F2418"), Color.parseColor("#22C55E")
            )
        } else {
            drawTapCursor(canvas, reelX, tabY + dp(10f), (t - 0.45f) / 0.55f)
            drawInfoPanel(
                canvas, infoX, infoW, h,
                "SURGICAL BLOCK",
                "Reels Tab Kicked Back",
                "Tapping the blocked tab",
                "instantly bounces you out.",
                "✂ Stop doomscrolling",
                Color.parseColor("#2A1215"), Color.parseColor("#F87171")
            )
        }
    }
}
