package ir.thepoo7an.chand.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/**
 * A tiny trend line for the rich widget rows, drawn into a small bitmap because Glance has no canvas.
 *
 * It only uses the sparkline the last refresh already stored in the snapshot: no extra network. The
 * bitmap is kept small (see [MAX_WIDTH_PX]) so the RemoteViews payload stays well under the binder limit.
 */
object WidgetSparkline {

    const val MIN_POINTS = 4
    const val MAX_POINTS = 24
    const val MAX_WIDTH_PX = 320
    const val MAX_HEIGHT_PX = 64

    /**
     * Downsamples [values] to at most [maxPoints] and maps them to 0..1 (0 = lowest). Returns an empty
     * list when there is nothing honest to draw: too few finite, positive points.
     * A flat series maps to a straight line in the middle.
     */
    fun normalize(values: List<Double>, maxPoints: Int = MAX_POINTS): List<Float> {
        val clean = values.filter { it.isFinite() && it > 0.0 }
        if (clean.size < MIN_POINTS || maxPoints < 2) return emptyList()
        val sampled = if (clean.size <= maxPoints) {
            clean
        } else {
            List(maxPoints) { i -> clean[(i.toLong() * (clean.size - 1) / (maxPoints - 1)).toInt()] }
        }
        val min = sampled.minOrNull() ?: return emptyList()
        val max = sampled.maxOrNull() ?: return emptyList()
        val span = max - min
        if (span <= 0.0 || span / max < 1e-9) return sampled.map { 0.5f }
        return sampled.map { ((it - min) / span).toFloat().coerceIn(0f, 1f) }
    }

    /** Draws the normalized series, or returns null when there is nothing to draw or drawing fails. */
    fun render(values: List<Double>, widthPx: Int, heightPx: Int, color: Int): Bitmap? {
        val points = normalize(values)
        if (points.isEmpty()) return null
        val w = widthPx.coerceIn(8, MAX_WIDTH_PX)
        val h = heightPx.coerceIn(4, MAX_HEIGHT_PX)
        return runCatching {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val stroke = (h / 14f).coerceIn(1.5f, 3f)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.STROKE
                strokeWidth = stroke
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val inset = stroke
            val usableH = h - 2 * inset
            val stepX = (w - 2 * inset) / (points.size - 1).coerceAtLeast(1)
            val path = Path()
            points.forEachIndexed { i, p ->
                val x = inset + i * stepX
                val y = inset + (1f - p) * usableH
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            Canvas(bitmap).drawPath(path, paint)
            bitmap
        }.getOrNull()
    }
}
