package jp.try0401.novelreader

import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.text.style.ReplacementSpan
import kotlin.math.max
import kotlin.math.min

/** 漢字の原文を置き換えず、その上に読みを描画するルビ表示用Span。 */
class RubyTextSpan(
    private val reading: String,
    private val scale: Float = 0.5f
) : ReplacementSpan() {
    private fun rubyPaint(base: Paint): TextPaint =
        TextPaint(base).apply {
            textSize = base.textSize * scale
            isAntiAlias = true
        }

    override fun getSize(
        paint: Paint,
        text: CharSequence,
        start: Int,
        end: Int,
        fontMetrics: Paint.FontMetricsInt?
    ): Int {
        val baseWidth = paint.measureText(text, start, end)
        val readingPaint = rubyPaint(paint)
        val readingWidth = readingPaint.measureText(reading)
        val width = max(baseWidth, readingWidth).toInt()
        if (fontMetrics != null) {
            val rubyMetrics = readingPaint.fontMetrics
            val extraHeight = (rubyMetrics.bottom - rubyMetrics.top + paint.textSize * 0.08f).toInt()
            val newAscent = fontMetrics.ascent - extraHeight
            fontMetrics.ascent = min(fontMetrics.ascent, newAscent)
            fontMetrics.top = min(fontMetrics.top, newAscent)
        }
        return width
    }

    override fun draw(
        canvas: Canvas,
        text: CharSequence,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint
    ) {
        val base = text.subSequence(start, end).toString()
        val baseWidth = paint.measureText(base)
        val readingPaint = rubyPaint(paint)
        val readingWidth = readingPaint.measureText(reading)
        val width = max(baseWidth, readingWidth)
        val baseX = x + (width - baseWidth) / 2f
        val rubyX = x + (width - readingWidth) / 2f
        val rubyBaseline = y + paint.fontMetrics.ascent -
            paint.textSize * 0.08f - readingPaint.fontMetrics.bottom
        canvas.drawText(reading, rubyX, rubyBaseline, readingPaint)
        canvas.drawText(base, baseX, y.toFloat(), paint)
    }
}
