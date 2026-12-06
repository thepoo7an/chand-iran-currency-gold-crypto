package ir.thepoo7an.chand.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import ir.thepoo7an.chand.R
import ir.thepoo7an.chand.ui.theme.PriceTrendDirection
import kotlin.math.ceil
import kotlin.math.max

/**
 * Draws a [ShareCardContent] into a 1080 px wide bitmap, entirely on the device (no network).
 *
 * Plain [Canvas] + [StaticLayout] rather than a Compose capture: it runs off the main thread, needs no
 * window, and lays Persian text out right-to-left with the bundled Vazirmatn font.
 */
object ShareCardRenderer {

    const val WIDTH_PX: Int = 1080
    private const val PAD = 64f
    private const val ROW_GAP = 22f

    private data class Colors(
        val background: Int,
        val surface: Int,
        val border: Int,
        val text: Int,
        val muted: Int,
        val gain: Int,
        val loss: Int,
        val neutral: Int,
        val warning: Int,
        val warningBg: Int,
        val accent: Int
    )

    private fun colorsFor(palette: ShareCardPalette): Colors = when (palette) {
        ShareCardPalette.LIGHT -> Colors(
            background = 0xFFF4F6FA.toInt(),
            surface = 0xFFFFFFFF.toInt(),
            border = 0xFFE1E6EE.toInt(),
            text = 0xFF0F172A.toInt(),
            muted = 0xFF5B6475.toInt(),
            gain = 0xFF0E9F6E.toInt(),
            loss = 0xFFD92D20.toInt(),
            neutral = 0xFF5B6475.toInt(),
            warning = 0xFF9A5B00.toInt(),
            warningBg = 0xFFFFF2D6.toInt(),
            accent = 0xFF2563EB.toInt()
        )
        ShareCardPalette.DARK -> Colors(
            background = 0xFF0E131B.toInt(),
            surface = 0xFF161E2A.toInt(),
            border = 0xFF263244.toInt(),
            text = 0xFFF1F5F9.toInt(),
            muted = 0xFF9AA6B8.toInt(),
            gain = 0xFF34D399.toInt(),
            loss = 0xFFF87171.toInt(),
            neutral = 0xFF9AA6B8.toInt(),
            warning = 0xFFFBBF24.toInt(),
            warningBg = 0xFF3A2E12.toInt(),
            accent = 0xFF60A5FA.toInt()
        )
        ShareCardPalette.AMOLED -> Colors(
            background = 0xFF000000.toInt(),
            surface = 0xFF0D0F14.toInt(),
            border = 0xFF22262E.toInt(),
            text = 0xFFF5F5F5.toInt(),
            muted = 0xFF9CA3AF.toInt(),
            gain = 0xFF34D399.toInt(),
            loss = 0xFFF87171.toInt(),
            neutral = 0xFF9CA3AF.toInt(),
            warning = 0xFFFBBF24.toInt(),
            warningBg = 0xFF2E2510.toInt(),
            accent = 0xFF60A5FA.toInt()
        )
    }

    fun render(context: Context, content: ShareCardContent): Bitmap {
        val regular = loadTypeface(context, content.isRtl)
        val bold = Typeface.create(regular, Typeface.BOLD)
        val logo = runCatching { ContextCompat.getDrawable(context, R.mipmap.ic_launcher) }.getOrNull()
        return render(content, regular, bold, logo)
    }

    /** Font-agnostic entry point (tests pass the platform default typefaces). */
    fun render(content: ShareCardContent, regular: Typeface, bold: Typeface, logo: Drawable?): Bitmap {
        val c = colorsFor(content.palette)
        val ops = mutableListOf<(Canvas) -> Unit>()
        val inner = WIDTH_PX - 2 * PAD
        var y = PAD

        // Header: logo + app name + subtitle on the start side.
        val logoSize = 112f
        val titleX = logoSize + 28f
        val title = layout(content.appName, paint(bold, 60f, c.text), inner - titleX, content.isRtl)
        val subtitle = layout(content.subtitle, paint(regular, 32f, c.muted), inner - titleX, content.isRtl)
        val headerTop = y
        val headerHeight = max(logoSize, title.height + 6f + subtitle.height)
        ops.add { canvas ->
            val logoLeft = if (content.isRtl) WIDTH_PX - PAD - logoSize else PAD
            drawLogo(canvas, logo, logoLeft, headerTop, logoSize, c, content.appName)
            val textLeft = if (content.isRtl) PAD else PAD + titleX
            val textTop = headerTop + (headerHeight - title.height - 6f - subtitle.height) / 2f
            drawLayout(canvas, title, textLeft, textTop)
            drawLayout(canvas, subtitle, textLeft, textTop + title.height + 6f)
        }
        y += headerHeight + 30f

        // Date and Tehran time.
        val date = layout(content.dateText, paint(bold, 38f, c.text), inner, content.isRtl)
        val time = layout(content.timeText, paint(regular, 32f, c.muted), inner, content.isRtl)
        val dateTop = y
        ops.add { canvas ->
            drawLayout(canvas, date, PAD, dateTop)
            drawLayout(canvas, time, PAD, dateTop + date.height + 4f)
        }
        y += date.height + 4f + time.height + 30f

        // Rows.
        val rowPadH = 32f
        val rowPadV = 26f
        val rowInner = inner - 2 * rowPadH
        for (row in content.rows) {
            val pricePaint = paint(bold, 46f, c.text)
            val unitPaint = paint(regular, 28f, c.muted)
            val priceLine = layout("${row.priceText} ${row.unitText}", pricePaint, rowInner * 0.6f, content.isRtl, Layout.Alignment.ALIGN_OPPOSITE)
            val priceWidth = priceLine.getLineWidth(0)
            val nameWidth = (rowInner - priceWidth - 24f).coerceAtLeast(rowInner * 0.3f)
            val name = layout(row.name, paint(bold, 40f, c.text), nameWidth, content.isRtl)

            val metaParts = listOfNotNull(
                row.symbol.takeIf { it.isNotBlank() },
                row.sourceText.takeIf { it.isNotBlank() }
            )
            val changeColor = when (row.changeDirection) {
                PriceTrendDirection.UP -> c.gain
                PriceTrendDirection.DOWN -> c.loss
                PriceTrendDirection.NEUTRAL -> c.neutral
            }
            val change = row.changeText?.let {
                layout(it, paint(bold, 30f, changeColor), rowInner * 0.5f, false, Layout.Alignment.ALIGN_NORMAL)
            }
            val changeWidth = change?.getLineWidth(0) ?: 0f
            val metaWidth = (rowInner - changeWidth - 24f).coerceAtLeast(rowInner * 0.3f)
            val meta = layout(metaParts.joinToString(" · "), paint(regular, 28f, c.muted), metaWidth, content.isRtl)
            val age = layout(row.ageText, paint(regular, 28f, if (row.isStale) c.warning else c.muted), rowInner, content.isRtl, maxLines = 2)
            val labels = row.labels.takeIf { it.isNotEmpty() }?.let {
                layout(it.joinToString(" · "), paint(bold, 27f, c.warning), rowInner - 32f, content.isRtl, maxLines = 2)
            }

            val line1 = max(name.height.toFloat(), priceLine.height.toFloat())
            val line2 = max(meta.height.toFloat(), change?.height?.toFloat() ?: 0f)
            val labelsBlock = labels?.let { it.height + 16f + 10f } ?: 0f
            val rowHeight = rowPadV + line1 + 8f + line2 + 6f + age.height + labelsBlock + rowPadV
            val top = y
            ops.add { canvas ->
                val rect = RectF(PAD, top, WIDTH_PX - PAD, top + rowHeight)
                canvas.drawRoundRect(rect, 34f, 34f, fill(c.surface))
                canvas.drawRoundRect(rect, 34f, 34f, stroke(if (row.isStale) c.warning else c.border, if (row.isStale) 3f else 2f))
                val left = PAD + rowPadH
                var cy = top + rowPadV
                // Name on the start side, price on the end side.
                drawLayout(canvas, name, if (content.isRtl) left + rowInner - nameWidth else left, cy + (line1 - name.height) / 2f)
                val priceLeft = if (content.isRtl) left else left + rowInner - rowInner * 0.6f
                drawLayout(canvas, priceLine, priceLeft, cy + (line1 - priceLine.height) / 2f)
                cy += line1 + 8f
                drawLayout(canvas, meta, if (content.isRtl) left + rowInner - metaWidth else left, cy + (line2 - meta.height) / 2f)
                change?.let {
                    val chipLeft = if (content.isRtl) left else left + rowInner - changeWidth
                    drawLayout(canvas, it, chipLeft, cy + (line2 - it.height) / 2f)
                }
                cy += line2 + 6f
                drawLayout(canvas, age, left, cy)
                cy += age.height
                labels?.let {
                    cy += 10f
                    val pillWidth = it.width.toFloat().coerceAtMost(rowInner - 32f)
                    val usedWidth = (0 until it.lineCount).maxOf { line -> it.getLineWidth(line) } + 32f
                    val pillLeft = if (content.isRtl) left + rowInner - usedWidth else left
                    canvas.drawRoundRect(RectF(pillLeft, cy, pillLeft + usedWidth, cy + it.height + 16f), 18f, 18f, fill(c.warningBg))
                    val textLeft = if (content.isRtl) pillLeft + usedWidth - 16f - pillWidth else pillLeft + 16f
                    drawLayout(canvas, it, textLeft, cy + 8f)
                }
            }
            y += rowHeight + ROW_GAP
        }

        content.moreRowsText?.let { text ->
            val more = layout(text, paint(regular, 30f, c.muted), inner, content.isRtl)
            val top = y
            ops.add { canvas -> drawLayout(canvas, more, PAD, top) }
            y += more.height + ROW_GAP
        }

        content.staleNotice?.let { text ->
            val notice = layout(text, paint(regular, 29f, c.warning), inner, content.isRtl, maxLines = 3)
            val top = y
            ops.add { canvas -> drawLayout(canvas, notice, PAD, top) }
            y += notice.height + ROW_GAP
        }

        // Footer.
        y += 8f
        val dividerY = y
        val footerTitle = layout(content.footerTitle, paint(bold, 32f, c.text), inner, content.isRtl)
        val footerTagline = layout(content.footerTagline, paint(regular, 27f, c.muted), inner, content.isRtl)
        val footerHint = layout(content.footerHint, paint(regular, 27f, c.accent), inner, content.isRtl, maxLines = 2)
        val footerTop = dividerY + 26f
        ops.add { canvas ->
            canvas.drawLine(PAD, dividerY, WIDTH_PX - PAD, dividerY, stroke(c.border, 2f))
            var fy = footerTop
            drawLayout(canvas, footerTitle, PAD, fy)
            fy += footerTitle.height + 2f
            drawLayout(canvas, footerTagline, PAD, fy)
            fy += footerTagline.height + 2f
            drawLayout(canvas, footerHint, PAD, fy)
        }
        y = footerTop + footerTitle.height + 2f + footerTagline.height + 2f + footerHint.height + PAD

        val height = ceil(y).toInt()
        val bitmap = Bitmap.createBitmap(WIDTH_PX, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(c.background)
        ops.forEach { it(canvas) }
        return bitmap
    }

    private fun loadTypeface(context: Context, isRtl: Boolean): Typeface {
        val res = if (isRtl) R.font.vazirmatn else R.font.inter
        return runCatching { ResourcesCompat.getFont(context, res) }.getOrNull() ?: Typeface.DEFAULT
    }

    private fun paint(typeface: Typeface, size: Float, color: Int): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = size
            this.color = color
        }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }

    private fun stroke(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        this.color = color
    }

    private fun layout(
        text: String,
        paint: TextPaint,
        width: Float,
        isRtl: Boolean,
        alignment: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL,
        maxLines: Int = 1
    ): StaticLayout {
        val w = width.toInt().coerceAtLeast(1)
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, w)
            .setAlignment(alignment)
            .setTextDirection(if (isRtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR)
            .setIncludePad(false)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
    }

    private fun drawLayout(canvas: Canvas, layout: StaticLayout, left: Float, top: Float) {
        canvas.save()
        canvas.translate(left, top)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawLogo(
        canvas: Canvas,
        logo: Drawable?,
        left: Float,
        top: Float,
        size: Float,
        c: Colors,
        appName: String
    ) {
        val rect = RectF(left, top, left + size, top + size)
        if (logo != null) {
            val saved = canvas.save()
            val drawn = try {
                val path = Path().apply { addRoundRect(rect, size * 0.28f, size * 0.28f, Path.Direction.CW) }
                canvas.clipPath(path)
                logo.setBounds(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
                logo.draw(canvas)
                true
            } catch (e: RuntimeException) {
                false
            } finally {
                canvas.restoreToCount(saved)
            }
            if (drawn) return
        }
        canvas.drawRoundRect(rect, size * 0.28f, size * 0.28f, fill(c.accent))
        val initial = appName.firstOrNull()?.toString().orEmpty()
        val p = paint(Typeface.DEFAULT_BOLD, size * 0.5f, 0xFFFFFFFF.toInt()).apply { textAlign = Paint.Align.CENTER }
        canvas.drawText(initial, rect.centerX(), rect.centerY() - (p.descent() + p.ascent()) / 2f, p)
    }
}
