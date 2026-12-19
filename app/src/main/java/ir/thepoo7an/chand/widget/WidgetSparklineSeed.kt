package ir.thepoo7an.chand.widget

import ir.thepoo7an.chand.model.CachedMarketSnapshot

/**
 * Which 24h sparklines a widget sync may take from the persisted snapshot instead of fetching them again.
 *
 * Why this exists (65-hour 1.7.1 report): a widget sync runs in a **fresh process** every 15 minutes, so the
 * in-memory memo of slow extras is born empty. The report's widget row was 0 hits / 159 misses, and those
 * misses cost 190 Wallex UDF, 33 Bitpin candle and 33 Nobitex UDF calls - the largest call families in the
 * whole report - to redraw a sparkline that the snapshot it had just loaded already contained.
 *
 * The rule here is deliberately timid, because a sparkline is *visible* even if it is decorative:
 * - only a snapshot younger than [MAX_AGE_MILLIS] may seed anything, so a phone that has not refreshed since
 *   yesterday still fetches a real series instead of drawing a day-old one;
 * - only a non-empty series is seeded, because an empty sparkline is not data ([LiveExtrasMemo] would have
 *   asked again anyway);
 * - the seeding is a *reuse*, not a fabrication: the numbers come from the same snapshot the widget is about
 *   to repaint, so nothing on screen claims a freshness it does not have - the widget's timestamp label keeps
 *   coming from the snapshot's `updatedAtMillis`, not from the sparkline.
 *
 * Nothing here decides a price: `MarketPriceMapper` derives the 24h change and the sparkline from this series,
 * exactly as it does after a memo hit in the foreground, and the quote itself is always fetched live.
 */
object WidgetSparklineSeed {

    /**
     * How old a persisted snapshot may be before its sparklines stop being good enough to reuse.
     *
     * One hour is four widget cycles: it covers the ordinary case (the same app refreshing every 15 minutes,
     * so the snapshot is minutes old) and stops reusing series from a stale device. The series it saves are
     * hourly candles, so an hour is also the bar's own resolution: reusing a series that is younger than one
     * bar costs no visual accuracy at all.
     */
    const val MAX_AGE_MILLIS: Long = 60L * 60L * 1000L

    /** The three symbols whose sparklines a widget cycle can reuse; the rest are built from candles elsewhere. */
    val SYMBOLS: List<String> = listOf("USDT", "BTC", "ETH")

    /**
     * Symbol to series for [cached], or an empty map when nothing may be reused: a snapshot with no timestamp,
     * an old one, or assets whose series are empty. Pure, so the decision is testable without Android.
     */
    fun plan(cached: CachedMarketSnapshot?, nowMillis: Long): Map<String, List<Double>> {
        if (cached == null || cached.updatedAtMillis <= 0L) return emptyMap()
        val age = nowMillis - cached.updatedAtMillis
        if (age < 0L || age > MAX_AGE_MILLIS) return emptyMap()
        val byId = cached.assets.associateBy { it.id }
        return buildMap {
            for (symbol in SYMBOLS) {
                val series = byId[symbol]?.sparkline?.takeIf { it.size >= MIN_POINTS } ?: continue
                put(symbol, series)
            }
        }
    }

    /**
     * Fewer than this and the mapper would treat the series as unusable anyway; two points are a line, not a
     * sparkline, and seeding one would only hide a real fetch behind a worse drawing.
     */
    const val MIN_POINTS: Int = 3
}
