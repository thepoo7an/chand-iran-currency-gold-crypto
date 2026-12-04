package ir.thepoo7an.chand.network

import java.util.concurrent.ConcurrentHashMap

/**
 * Short-lived memory of the slow-moving inputs of a live refresh (sparklines, daily tables, FX rates), so a
 * foreground refresh every 15-30 s re-fetches only the **quotes**.
 *
 * Why it is safe: none of these inputs is a price shown as live.
 * - The 24h sparklines are hourly candles that are rescaled to the current price before they are drawn
 *   ([MarketValidationHelpers.scaleSeriesToCurrent]); a candle closes once an hour.
 * - The TGJU tables (`price_dollar_rl`, `geram18`) are daily closes.
 * - The FX rates (Frankfurter = ECB reference, open.er-api, currency-api) are published once a day, and every
 *   candidate keeps its own source timestamp, so a remembered rate is never presented as newer than it is.
 *
 * Why it lowers latency: a refresh publishes only after its extras finish (or hit the extras budget), and
 * on an Iranian IP the foreign FX hosts can cost the whole foreign grace every cycle because they are not
 * tracked by the provider cooldown. An empty answer is remembered for [ttlEmptyMillis] for exactly that
 * reason - a filtered host is not asked again on every refresh - and a cancelled or failed call is not
 * remembered at all.
 *
 * The memo lives in memory only (one per [MarketRemoteDataSource]); a new process starts empty.
 */
class LiveExtrasMemo(private val clock: () -> Long = { System.currentTimeMillis() }) {

    private class Entry(val value: Any?, val storedAtMillis: Long, val ttlMillis: Long)

    private val entries = ConcurrentHashMap<String, Entry>()

    /**
     * The remembered value of [key] while it is younger than its TTL; otherwise [fetch] runs and its result is
     * remembered for [ttlMillis] (or [ttlEmptyMillis] when [isEmpty] says it carries nothing). A TTL of 0 means
     * "do not remember". Concurrent callers for the same key may both fetch; the later result wins.
     */
    suspend fun <T> getOrFetch(
        key: String,
        ttlMillis: Long,
        ttlEmptyMillis: Long = 0L,
        isEmpty: (T) -> Boolean,
        fetch: suspend () -> T
    ): T {
        val now = clock()
        entries[key]?.let { entry ->
            val age = now - entry.storedAtMillis
            if (age in 0L until entry.ttlMillis) {
                @Suppress("UNCHECKED_CAST")
                return entry.value as T
            }
            entries.remove(key, entry)
        }
        val value = fetch()
        val ttl = if (isEmpty(value)) ttlEmptyMillis else ttlMillis
        if (ttl > 0L) {
            entries[key] = Entry(value, clock(), ttl)
        } else {
            entries.remove(key)
        }
        return value
    }

    fun clear() = entries.clear()

    /** Keys currently remembered (expired entries included until they are next read); for tests. */
    internal fun keys(): Set<String> = entries.keys.toSet()

    companion object {
        /** Hourly 24h sparklines and TGJU daily tables. */
        const val SPARKLINE_TTL_MILLIS: Long = 5L * 60L * 1000L

        /** Daily FX reference rates (and the currency-api XAU) of the live FX snapshot. */
        const val FX_SNAPSHOT_TTL_MILLIS: Long = 10L * 60L * 1000L

        /** Seven daily FX closes behind the fiat sparklines. */
        const val FX_HISTORY_TTL_MILLIS: Long = 30L * 60L * 1000L

        /** An empty answer (filtered or down host): asked again after this long, not on every refresh. */
        const val EMPTY_TTL_MILLIS: Long = 2L * 60L * 1000L
    }
}
