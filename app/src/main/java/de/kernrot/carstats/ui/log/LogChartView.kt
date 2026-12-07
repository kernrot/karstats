package de.kernrot.carstats.ui.log

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import de.kernrot.carstats.R
import kotlin.math.abs

data class LogChartPoint(
    val elapsedSec: Double,
    val value: Double,
)

data class LogChartSeries(
    val label: String,
    val points: List<LogChartPoint>,
)

class LogChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    companion object {
        val SERIES_COLORS = intArrayOf(
            Color.parseColor("#2E9E8F"), // petrol
            Color.parseColor("#3B82C4"), // steel blue
            Color.parseColor("#D98A2B"), // amber
            Color.parseColor("#4CAF6E"), // emerald
            Color.parseColor("#C95B5B"), // muted coral
            Color.parseColor("#8B6FC9"), // soft violet
            Color.parseColor("#5CA7B8"), // slate cyan
            Color.parseColor("#B89B42"), // ochre
        )
    }

    private var seriesList: List<LogChartSeries> = emptyList()
    private val density = resources.displayMetrics.density

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = ContextCompat.getColor(context, R.color.border_subtle)
        alpha = 140
    }

    private val axisTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11f * density
        color = ContextCompat.getColor(context, R.color.text_muted)
    }

    private val emptyTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 13f * density
        textAlign = Paint.Align.CENTER
        color = ContextCompat.getColor(context, R.color.text_muted)
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val path = Path()

    fun setSeries(series: List<LogChartSeries>) {
        seriesList = series
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val plottable = seriesList.filter { it.points.isNotEmpty() }
        if (plottable.isEmpty()) {
            canvas.drawText(
                "Noch keine numerischen Datenpunkte vorhanden.",
                width / 2f,
                height / 2f,
                emptyTextPaint
            )
            return
        }

        val padLeft = 12f * density
        val padRight = 12f * density
        val padTop = 12f * density
        val padBottom = 24f * density

        val chartWidth = (width - padLeft - padRight).coerceAtLeast(1f)
        val chartHeight = (height - padTop - padBottom).coerceAtLeast(1f)
        val bottomY = padTop + chartHeight

        // Horizontal gridlines (0%, 25%, 50%, 75%, 100%)
        for (i in 0..4) {
            val y = padTop + (chartHeight * i / 4f)
            canvas.drawLine(padLeft, y, padLeft + chartWidth, y, gridPaint)
        }

        val minTime = plottable.minOf { s -> s.points.first().elapsedSec }
        val maxTime = plottable.maxOf { s -> s.points.last().elapsedSec }
        val timeSpan = (maxTime - minTime).coerceAtLeast(1.0)

        // Draw each series normalized to its own min..max so all sensors stay clearly readable together
        seriesList.forEachIndexed { index, series ->
            val pts = series.points
            if (pts.isEmpty()) return@forEachIndexed

            val color = SERIES_COLORS[index % SERIES_COLORS.size]
            linePaint.color = color
            dotPaint.color = color

            val minVal = pts.minOf { it.value }
            val maxVal = pts.maxOf { it.value }
            val valSpan = maxVal - minVal

            if (pts.size == 1) {
                val x = padLeft + (((pts[0].elapsedSec - minTime) / timeSpan).toFloat() * chartWidth)
                val y = padTop + chartHeight * 0.5f
                canvas.drawCircle(x, y, 3.5f * density, dotPaint)
                return@forEachIndexed
            }

            val stride = if (pts.size > 600) (pts.size / 600).coerceAtLeast(1) else 1
            path.reset()
            var firstDrawn = true
            var i = 0
            while (i < pts.size) {
                val pt = pts[i]
                val x = padLeft + (((pt.elapsedSec - minTime) / timeSpan).toFloat() * chartWidth)
                val normY = if (valSpan > 1e-9) {
                    ((pt.value - minVal) / valSpan).toFloat()
                } else {
                    0.5f
                }
                val y = padTop + (1f - normY) * chartHeight
                if (firstDrawn) {
                    path.moveTo(x, y)
                    firstDrawn = false
                } else {
                    path.lineTo(x, y)
                }
                i += stride
            }
            if ((pts.size - 1) % stride != 0) {
                val pt = pts.last()
                val x = padLeft + (((pt.elapsedSec - minTime) / timeSpan).toFloat() * chartWidth)
                val normY = if (valSpan > 1e-9) ((pt.value - minVal) / valSpan).toFloat() else 0.5f
                val y = padTop + (1f - normY) * chartHeight
                path.lineTo(x, y)
            }
            canvas.drawPath(path, linePaint)

            // End dot for latest value
            val lastPt = pts.last()
            val lastX = padLeft + (((lastPt.elapsedSec - minTime) / timeSpan).toFloat() * chartWidth)
            val lastNormY = if (valSpan > 1e-9) ((lastPt.value - minVal) / valSpan).toFloat() else 0.5f
            val lastY = padTop + (1f - lastNormY) * chartHeight
            canvas.drawCircle(lastX, lastY, 3.2f * density, dotPaint)
        }

        // X-axis time labels (start, mid, end)
        val labelY = bottomY + 16f * density
        axisTextPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(formatElapsed(minTime), padLeft, labelY, axisTextPaint)

        axisTextPaint.textAlign = Paint.Align.CENTER
        canvas.drawText(formatElapsed(minTime + timeSpan / 2.0), padLeft + chartWidth / 2f, labelY, axisTextPaint)

        axisTextPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(formatElapsed(maxTime), padLeft + chartWidth, labelY, axisTextPaint)
    }

    private fun formatElapsed(sec: Double): String {
        val total = sec.toLong().coerceAtLeast(0L)
        val m = total / 60
        val s = total % 60
        return "%02d:%02d".format(m, s)
    }
}

fun formatSeriesRange(series: LogChartSeries): String {
    if (series.points.isEmpty()) return "keine numerischen Werte"
    val minV = series.points.minOf { it.value }
    val maxV = series.points.maxOf { it.value }
    val lastV = series.points.last().value
    return "aktuell ${formatCompactNum(lastV)} (${formatCompactNum(minV)} .. ${formatCompactNum(maxV)})"
}

private fun formatCompactNum(v: Double): String {
    return if (abs(v - v.toLong()) < 0.005) {
        v.toLong().toString()
    } else {
        "%.2f".format(v).trimEnd('0').trimEnd('.')
    }
}
