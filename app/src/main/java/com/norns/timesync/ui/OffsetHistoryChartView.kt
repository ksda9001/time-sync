package com.norns.timesync.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import androidx.core.content.ContextCompat
import com.norns.timesync.R
import com.norns.timesync.data.SyncLogEntry
import kotlin.math.abs
import kotlin.math.max

class OffsetHistoryChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(3f)
        color = ContextCompat.getColor(context, R.color.ink_deep)
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        color = ContextCompat.getColor(context, R.color.glass_stroke)
    }
    private val zeroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        color = ContextCompat.getColor(context, R.color.ink_muted)
        alpha = 130
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textSize = sp(12f)
        color = ContextCompat.getColor(context, R.color.ink_muted)
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textSize = sp(12f)
        color = ContextCompat.getColor(context, R.color.ink_deep)
    }

    private var entries: List<SyncLogEntry> = emptyList()

    fun submitEntries(history: List<SyncLogEntry>) {
        entries = history
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val content = RectF(dp(18f), dp(18f), width - dp(18f), height - dp(28f))
        if (entries.size < 2) {
            canvas.drawText(context.getString(R.string.message_chart_empty), content.left, content.centerY(), valuePaint)
            return
        }

        val offsets = entries.mapNotNull { it.offsetMillis }
        if (offsets.size < 2) {
            canvas.drawText(context.getString(R.string.message_chart_empty), content.left, content.centerY(), valuePaint)
            return
        }

        val maxAbs = max(10.0, offsets.maxOf { abs(it) })
        val minY = -maxAbs * 1.15
        val maxY = maxAbs * 1.15
        val chartTop = content.top + dp(10f)
        val chartBottom = content.bottom - dp(26f)
        val chartHeight = chartBottom - chartTop
        val chartLeft = content.left
        val chartRight = content.right
        val chartWidth = chartRight - chartLeft

        canvas.drawRoundRect(RectF(content.left, chartTop, content.right, chartBottom), dp(18f), dp(18f), gridPaint)

        val zeroY = mapOffsetToY(0.0, minY, maxY, chartTop, chartBottom)
        canvas.drawLine(chartLeft, zeroY, chartRight, zeroY, zeroPaint)

        val path = Path()
        val fillPath = Path()
        entries.forEachIndexed { index, entry ->
            val offset = entry.offsetMillis ?: return@forEachIndexed
            val x = chartLeft + chartWidth * index / (entries.lastIndex.coerceAtLeast(1).toFloat())
            val y = mapOffsetToY(offset, minY, maxY, chartTop, chartBottom)
            if (index == 0) {
                path.moveTo(x, y)
                fillPath.moveTo(x, chartBottom)
                fillPath.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(chartRight, chartBottom)
        fillPath.close()

        fillPaint.shader = LinearGradient(
            0f,
            chartTop,
            0f,
            chartBottom,
            ContextCompat.getColor(context, R.color.glass_cyan),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(fillPath, fillPaint)
        canvas.drawPath(path, linePaint)

        canvas.drawText(UiFormatters.formatOffset(maxY), chartLeft, chartTop - dp(2f), labelPaint)
        canvas.drawText(UiFormatters.formatOffset(minY), chartLeft, chartBottom + dp(18f), labelPaint)

        val first = entries.first()
        val middle = entries[entries.size / 2]
        val last = entries.last()
        canvas.drawText(UiFormatters.formatShortTime(first.timestampMillis), chartLeft, content.bottom, labelPaint)
        canvas.drawText(UiFormatters.formatShortTime(middle.timestampMillis), chartLeft + chartWidth / 2f - dp(20f), content.bottom, labelPaint)
        canvas.drawText(UiFormatters.formatShortTime(last.timestampMillis), chartRight - dp(42f), content.bottom, labelPaint)
    }

    private fun mapOffsetToY(offset: Double, minY: Double, maxY: Double, top: Float, bottom: Float): Float {
        val ratio = ((offset - minY) / (maxY - minY)).toFloat()
        return bottom - ratio * (bottom - top)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    private fun sp(value: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)
}
