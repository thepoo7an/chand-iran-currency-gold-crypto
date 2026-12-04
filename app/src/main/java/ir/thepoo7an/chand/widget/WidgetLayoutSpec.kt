package ir.thepoo7an.chand.widget

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp

/** Which of the three redesigned layouts a list widget draws at a given launcher size. */
enum class WidgetListTier {
    /** Roughly 2x1 or 1xN: one asset, big price, change chip and freshness. */
    HERO,

    /** Roughly 3x2: a compact list of rows (name, change chip, price). */
    LIST,

    /** Roughly 4x2 and larger: badge, name + symbol, a tiny sparkline, price over its change chip. */
    RICH
}

data class WidgetListSpec(
    val tier: WidgetListTier,
    /** Rows that fit under the header at this height (always at least 1). */
    val maxRows: Int,
    val showBadge: Boolean,
    val showSparkline: Boolean
)

/**
 * Pure size selection for the redesigned widgets, shared by the composables and the tests.
 *
 * The thresholds are in dp as Glance reports them through `LocalSize`. A launcher cell is roughly
 * 57–110dp depending on the device, so the tiers are chosen by what fits rather than by cell count.
 */
object WidgetLayoutSpec {

    /** Glance `SizeMode.Responsive` buckets: Glance picks the largest bucket that fits the widget. */
    val SMALL = DpSize(110.dp, 48.dp)
    val MEDIUM = DpSize(150.dp, 110.dp)
    val MEDIUM_TALL = DpSize(150.dp, 170.dp)
    val WIDE = DpSize(240.dp, 110.dp)
    val WIDE_TALL = DpSize(240.dp, 170.dp)
    val LARGE = DpSize(240.dp, 230.dp)
    val XL = DpSize(300.dp, 170.dp)
    val XL_TALL = DpSize(300.dp, 230.dp)

    /**
     * Eight buckets keep the RemoteViews payload small (each bucket is composed once per update) while
     * still giving a 4x2 and a 4x3 placement different row counts.
     */
    val RESPONSIVE_SIZES: Set<DpSize> = setOf(SMALL, MEDIUM, MEDIUM_TALL, WIDE, WIDE_TALL, LARGE, XL, XL_TALL)

    const val HEADER_HEIGHT_DP = 22f
    const val VERTICAL_PADDING_DP = 16f
    const val LIST_ROW_HEIGHT_DP = 24f
    const val RICH_ROW_HEIGHT_DP = 30f
    const val MAX_ROWS = 6

    /** An unspecified or empty size (never sent by a launcher, but cheap to guard) reads as [fallback]. */
    private fun known(size: DpSize, fallback: DpSize): DpSize {
        if (size == DpSize.Unspecified) return fallback
        val w = size.width.value
        val h = size.height.value
        return if (w.isFinite() && h.isFinite() && w > 0f && h > 0f) size else fallback
    }

    fun listSpecFor(size: DpSize): WidgetListSpec {
        val known = known(size, MEDIUM)
        val width = known.width.value
        val height = known.height.value
        if (height < 100f || width < 140f) {
            return WidgetListSpec(WidgetListTier.HERO, maxRows = 1, showBadge = false, showSparkline = false)
        }
        // The rich row is taller, so it only replaces the list once there is height for three of them.
        val rich = width >= 240f && height >= 150f
        val rowHeight = if (rich) RICH_ROW_HEIGHT_DP else LIST_ROW_HEIGHT_DP
        val available = height - HEADER_HEIGHT_DP - VERTICAL_PADDING_DP
        val rows = (available / rowHeight).toInt().coerceIn(1, MAX_ROWS)
        return WidgetListSpec(
            tier = if (rich) WidgetListTier.RICH else WidgetListTier.LIST,
            maxRows = rows,
            showBadge = rich || width >= 200f,
            // A sparkline only earns its space when the row also has room for the price and the chip.
            showSparkline = rich && width >= 260f
        )
    }

    /**
     * Tiles of the 2x1 ticker: one hero price on a narrow strip, then a second and third tile as the
     * strip widens. A taller strip switches to the list layout instead (see [tickerUsesList]).
     */
    fun tickerTileCount(size: DpSize): Int {
        val width = known(size, SMALL).width.value
        return when {
            width < 180f -> 1
            width < 290f -> 2
            else -> 3
        }
    }

    fun tickerUsesList(size: DpSize): Boolean {
        return known(size, SMALL).height.value >= 100f
    }
}
