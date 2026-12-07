package de.kernrot.carstats.ui.details

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import de.kernrot.carstats.R
import de.kernrot.carstats.automotive.SensorUpdateSample

class SensorSparklineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private var samples: List<SensorUpdateSample> = emptyList()

    private val density = resources.displayMetrics.density

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = ContextCompat.getColor(context, R.color.accent_primary)
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        val base = ContextCompat.getColor(context, R.color.accent_primary)
        color = Color.argb(42, Color.red(base), Color.green(base), Color.blue(base))
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.accent_primary)
    }

    private val baselinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = ContextCompat.getColor(context, R.color.border_subtle)
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10f * density
        color = ContextCompat.getColor(context, R.color.text_muted)
    }

    private val linePath = Path()
    private val fillPath = Path()

    fun setSamples(newSamples: List<SensorUpdateSample>) {
        samples = newSamples
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (samples.size < 2) return

        val padH = 6f * density
        val padTop = 6f * density
        val padBottom = 6f * density
        val drawWidth = (width - padH * 2f).coerceAtLeast(1f)
        val drawHeight = (height - padTop - padBottom).coerceAtLeast(1f)

        val minTime = samples.first().timestampMs
        val maxTime = samples.last().timestampMs
        val timeSpan = (maxTime - minTime).coerceAtLeast(1L).toFloat()

        // Draw subtle bottom baseline
        val bottomY = padTop + drawHeight
        canvas.drawLine(padH, bottomY, padH + drawWidth, bottomY, baselinePaint)

        val numericSamples = samples.mapNotNull { sample ->
            sample.numericValue?.let { sample.timestampMs to it }
        }

        if (numericSamples.size >= 2) {
            val minVal = numericSamples.minOf { it.second }
            val maxVal = numericSamples.maxOf { it.second }
            val valSpan = maxVal - minVal

            linePath.reset()
            fillPath.reset()

            var firstX = padH
            var lastX = padH

            numericSamples.forEachIndexed { index, (ts, v) ->
                val x = padH + ((ts - minTime) / timeSpan) * drawWidth
                val normY = if (valSpan > 1e-9) {
                    ((v - minVal) / valSpan).toFloat()
                } else {
                    0.5f
                }
                val y = padTop + (1f - normY) * drawHeight

                if (index == 0) {
                    firstX = x
                    linePath.moveTo(x, y)
                    fillPath.moveTo(x, bottomY)
                    fillPath.lineTo(x, y)
                } else {
                    linePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
                lastX = x
            }

            fillPath.lineTo(lastX, bottomY)
            fillPath.close()

            canvas.drawPath(fillPath, fillPaint)
            canvas.drawPath(linePath, linePaint)

            val dotRadius = 2.6f * density
            if (numericSamples.size <= 25) {
                for ((ts, v) in numericSamples) {
                    val x = padH + ((ts - minTime) / timeSpan) * drawWidth
                    val normY = if (valSpan > 1e-9) {
                        ((v - minVal) / valSpan).toFloat()
                    } else {
                        0.5f
                    }
                    val y = padTop + (1f - normY) * drawHeight
                    canvas.drawCircle(x, y, dotRadius, dotPaint)
                }
            } else {
                val (lastTs, lastV) = numericSamples.last()
                val x = padH + ((lastTs - minTime) / timeSpan) * drawWidth
                val normY = if (valSpan > 1e-9) ((lastV - minVal) / valSpan).toFloat() else 0.5f
                val y = padTop + (1f - normY) * drawHeight
                canvas.drawCircle(x, y, dotRadius, dotPaint)
            }

            // Compact min/max label on left
            val rangeLabel = if (valSpan > 1e-9) {
                "${formatCompact(minVal)} .. ${formatCompact(maxVal)}"
            } else {
                formatCompact(minVal)
            }
            canvas.drawText(rangeLabel, padH + 2f * density, padTop + 10f * density, labelPaint)
        } else {
            // Non-numeric updates: draw event ticks along timeline
            val dotRadius = 3f * density
            val midY = padTop + drawHeight * 0.5f
            for (sample in samples) {
                val x = padH + ((sample.timestampMs - minTime) / timeSpan) * drawWidth
                canvas.drawLine(x, padTop + 4f * density, x, bottomY, linePaint)
                canvas.drawCircle(x, midY, dotRadius, dotPaint)
            }
        }
    }

    private fun formatCompact(v: Double): String {
        return if (kotlin.math.abs(v - v.toLong()) < 0.005) {
            v.toLong().toString()
        } else {
            "%.2f".format(v).trimEnd('0').trimEnd('.')
        }
    }
}
