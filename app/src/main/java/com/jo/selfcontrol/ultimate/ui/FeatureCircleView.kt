package com.jo.selfcontrol.ultimate.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat

class FeatureCircleView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    // Subtle crimson-slate border stroke
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3F1D24")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }

    // Dark obsidian card fill
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#141417")
        style = Paint.Style.FILL
    }

    // Soft crimson circular badge behind icon
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2A1215")
        style = Paint.Style.FILL
    }

    // Title: crisp off-white
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F4F4F5")
        textSize = 42f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }

    // Subtitle: muted zinc
    private val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A1A1AA")
        textSize = 22f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }

    private var featureTitle = ""
    private var summaryText = ""
    private var featureIcon: Drawable? = null
    private var accentColor: Int = Color.parseColor("#EF4444")
    private var badgeBgColor: Int = Color.parseColor("#2A1215")
    private var strokeBaseColor: Int = Color.parseColor("#3F1D24")
    var summaryTextColor: Int? = null
        set(value) {
            field = value
            invalidate()
        }
    private var contentLayout: LinearLayout? = null
    private var scrollView: ScrollView? = null
    var onClickListener: (() -> Unit)? = null

    /**
     * 0f = circle outline (summary mode)
     * 1f = white rectangle with border (detail mode)
     */
    var morphProgress = 0f
        set(value) {
            field = value
            invalidate()
        }

    init {
        setWillNotDraw(false)
        elevation = 4f * context.resources.displayMetrics.density

        scrollView = ScrollView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            isNestedScrollingEnabled = true
            isVerticalScrollBarEnabled = false
            visibility = android.view.View.GONE
        }

        contentLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            gravity = Gravity.CENTER_HORIZONTAL
            val density = context.resources.displayMetrics.density
            setPadding((20 * density).toInt(), (58 * density).toInt(), (20 * density).toInt(), (44 * density).toInt())
        }

        scrollView?.addView(contentLayout)
        addView(scrollView)
    }

    fun setZoomedState(isZoomed: Boolean) {
        scrollView?.visibility = if (isZoomed) android.view.View.VISIBLE else android.view.View.GONE
        invalidate()
    }

    fun setFeatureTitle(title: String) {
        this.featureTitle = title
        invalidate()
    }

    fun setFeatureIcon(
        resId: Int,
        accentColor: Int,
        badgeBgColor: Int = Color.argb(
            26,
            Color.red(accentColor),
            Color.green(accentColor),
            Color.blue(accentColor)
        ),
        borderColor: Int? = null
    ) {
        this.accentColor = accentColor
        this.badgeBgColor = badgeBgColor
        if (borderColor != null) {
            this.strokeBaseColor = borderColor
        }
        val raw = ContextCompat.getDrawable(context, resId)?.mutate()
        if (raw != null) {
            val wrapped = DrawableCompat.wrap(raw)
            DrawableCompat.setTint(wrapped, accentColor)
            featureIcon = wrapped
        }
        invalidate()
    }

    fun setSummaryText(text: String, color: Int? = null) {
        if (this.summaryText != text || this.summaryTextColor != color) {
            this.summaryText = text
            this.summaryTextColor = color
            invalidate()
        }
    }

    fun addContent(view: android.view.View) {
        contentLayout?.addView(view)
    }

    fun clearContent() {
        contentLayout?.removeAllViews()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val density = context.resources.displayMetrics.density
        val pad = 2f * density

        val rect = RectF(pad, pad, w - pad, h - pad)

        // Corner radius: circle -> rounded rect
        val circleRadius = Math.min(w, h) / 2f - pad
        val rectRadius = 24f * density
        val cornerRadius = circleRadius + (rectRadius - circleRadius) * morphProgress

        // Subtle fill + refined border
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, fillPaint)
        outlinePaint.color = strokeBaseColor
        outlinePaint.strokeWidth = (if (morphProgress > 0.5f) 1.2f else 1.5f) * density
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, outlinePaint)

        val isZoomedIn = scrollView?.visibility == android.view.View.VISIBLE

        if (isZoomedIn) {
            // Zoomed: icon + title centered at top
            titlePaint.textSize = 18f * density
            titlePaint.color = Color.parseColor("#F4F4F5")
            val icon = featureIcon
            if (icon != null) {
                val iconSize = (18f * density).toInt()
                val gap = 8f * density
                val textW = titlePaint.measureText(featureTitle)
                val totalW = iconSize + gap + textW
                val startX = (w - totalW) / 2f
                val badgeR = 14f * density
                val cy = 32f * density
                val badgeCx = startX + iconSize / 2f
                badgePaint.color = badgeBgColor
                badgePaint.alpha = 255
                canvas.drawCircle(badgeCx, cy, badgeR, badgePaint)
                icon.setBounds(
                    (badgeCx - iconSize / 2f).toInt(),
                    (cy - iconSize / 2f).toInt(),
                    (badgeCx + iconSize / 2f).toInt(),
                    (cy + iconSize / 2f).toInt()
                )
                icon.alpha = 255
                icon.draw(canvas)
                val fm = titlePaint.fontMetrics
                val textBaseline = cy - (fm.ascent + fm.descent) / 2f
                titlePaint.textAlign = Paint.Align.LEFT
                canvas.drawText(featureTitle, startX + iconSize + gap, textBaseline, titlePaint)
                titlePaint.textAlign = Paint.Align.CENTER
            } else {
                canvas.drawText(featureTitle, w / 2f, 36f * density, titlePaint)
            }
        } else {
            // Summary: tinted icon badge + title + subtitle centered
            val isHub = w > context.resources.displayMetrics.widthPixels * 0.3f
            val icon = featureIcon
            val alphaProgress = (1f - morphProgress / 0.35f).coerceIn(0f, 1f)

            var titleSize = if (isHub) 14.5f * density else 11.5f * density
            titlePaint.textSize = titleSize
            titlePaint.color = Color.parseColor("#F4F4F5")
            val maxTitleW = (Math.min(w, h) * 0.76f) - pad * 2
            val measuredTitleW = titlePaint.measureText(featureTitle)
            if (measuredTitleW > maxTitleW && measuredTitleW > 0) {
                titleSize = (titleSize * (maxTitleW / measuredTitleW)).coerceAtLeast(8.5f * density)
                titlePaint.textSize = titleSize
            }

            if (icon != null && alphaProgress > 0f) {
                val badgeR = if (isHub) 19f * density else 14f * density
                val iconSize = (if (isHub) 20f * density else 15f * density).toInt()
                val cy = h / 2f - (if (isHub) 19f * density else 15f * density)

                badgePaint.color = badgeBgColor
                badgePaint.alpha = (alphaProgress * Color.alpha(badgeBgColor)).toInt().coerceAtLeast(
                    (alphaProgress * 30).toInt()
                )
                canvas.drawCircle(w / 2f, cy, badgeR, badgePaint)

                icon.setBounds(
                    (w / 2f - iconSize / 2f).toInt(),
                    (cy - iconSize / 2f).toInt(),
                    (w / 2f + iconSize / 2f).toInt(),
                    (cy + iconSize / 2f).toInt()
                )
                icon.alpha = (alphaProgress * 255).toInt()
                icon.draw(canvas)

                val titleY = h / 2f + (if (isHub) 13f * density else 10f * density)
                canvas.drawText(featureTitle, w / 2f, titleY, titlePaint)

                if (summaryText.isNotEmpty() && morphProgress < 0.3f) {
                    val subAlpha = (1f - morphProgress / 0.3f).coerceIn(0f, 1f)
                    val baseColor = summaryTextColor ?: Color.parseColor("#A1A1AA")
                    subtitlePaint.color = baseColor
                    subtitlePaint.alpha = (subAlpha * 230).toInt()

                    var subSize = if (isHub) 10.5f * density else 8.8f * density
                    subtitlePaint.textSize = subSize
                    val maxTextW = (Math.min(w, h) * 0.66f) - pad * 2
                    val measuredW = subtitlePaint.measureText(summaryText)
                    if (measuredW > maxTextW && measuredW > 0) {
                        subSize = (subSize * (maxTextW / measuredW)).coerceAtLeast(7f * density)
                        subtitlePaint.textSize = subSize
                    }
                    canvas.drawText(summaryText, w / 2f, h / 2f + (if (isHub) 27f * density else 21f * density), subtitlePaint)
                }
            } else {
                val titleY = if (summaryText.isNotEmpty()) h / 2f - 7f * density else h / 2f + 5f * density
                canvas.drawText(featureTitle, w / 2f, titleY, titlePaint)

                if (summaryText.isNotEmpty() && morphProgress < 0.3f) {
                    val subAlpha = (1f - morphProgress / 0.3f).coerceIn(0f, 1f)
                    val baseColor = summaryTextColor ?: Color.parseColor("#A1A1AA")
                    subtitlePaint.color = baseColor
                    subtitlePaint.alpha = (subAlpha * 230).toInt()

                    var subSize = if (isHub) 11.5f * density else 9.2f * density
                    subtitlePaint.textSize = subSize
                    val maxTextW = (Math.min(w, h) * 0.82f) - pad * 2
                    val measuredW = subtitlePaint.measureText(summaryText)
                    if (measuredW > maxTextW && measuredW > 0) {
                        subSize = (subSize * (maxTextW / measuredW)).coerceAtLeast(7f * density)
                        subtitlePaint.textSize = subSize
                    }
                    canvas.drawText(summaryText, w / 2f, h / 2f + (if (isHub) 14f * density else 11f * density), subtitlePaint)
                }
            }
        }

        super.onDraw(canvas)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            onClickListener?.invoke()
            return true
        }
        return true
    }
}
