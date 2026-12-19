package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.network.traffic.NetworkTrafficRecorder
import ir.thepoo7an.chand.network.traffic.TrafficContext
import ir.thepoo7an.chand.network.traffic.TrafficCounter
import java.util.concurrent.ConcurrentHashMap

/**
 * Short-lived memory of the slow-moving inputs of a live refresh (24h sparkline candles),
 * so a foreground refresh every 15-30 s re-fetches only the **quotes**.
 *
 * Why it is safe: none of these inputs is a price shown as live. The 24h sparklines are hourly candles of the
 * same instrument.
 *
 * Reliability (the background -> resume chart bug): an empty answer used to be remembered for two minutes and
 * then *replaced* the series the screen was showing, so one failed refresh right after a resume (radio still
 * waking up, a request cut by the refresh budget) wiped the charts until the next good fetch. Now:
 * - a value is remembered only when it carries something ([ttlEmptyMillis] defaults to 0, so an empty or
 *   failed answer is asked again next refresh);
 * - when a fetch comes back empty, the last non-empty value of that key is returned instead while it is
 *   younger than [keepLastGoodMillis]: a failure never replaces good data with nothing;
 * - a cancelled call is not remembered at all.
 *
 * The memo lives in memory only (one per [MarketRemoteDataSource]); a new process starts empty, which is why
 * the row sparklines are also rebuilt from the persisted on-device samples (see `PriceSampleStore`). The one
 * caller that always starts a new process - the 15-minute widget sync - therefore [seed]s its memo from the
 * snapshot it just loaded instead of paying for the same three 24h series again.
 */
class LiveExtrasMemo(private val clock: () -> Long = { System.currentTimeMillis() }) {

    private class Entry(val value: Any?, val storedAtMillis: Long, val ttlMillis: Long)

    private val entries = ConcurrentHashMap<String, Entry>()
    private val lastGood = ConcurrentHashMap<String, Entry>()

    /**
     * The remembered value of [key] while it is younger than its TTL; otherwise [fetch] runs and its result is
     * remembered for [ttlMillis] (or [ttlEmptyMillis] when [isEmpty] says it carries nothing). A TTL of 0 means
     * "do not remember". An empty result falls back to the last non-empty one younger than [keepLastGoodMillis].
     * Concurrent callers for the same key may both fetch; the later result wins.
     */
    suspend fun <T> getOrFetch(
        key: String,
        ttlMillis: Long,
        ttlEmptyMillis: Long = 0L,
        keepLastGoodMillis: Long = 0L,
        isEmpty: (T) -> Boolean,
        fetch: suspend () -> T
    ): T {
        val now = clock()
        entries[key]?.let { entry ->
            val age = now - entry.storedAtMillis
            if (age in 0L until entry.ttlMillis) {
                NetworkTrafficRecorder.count(TrafficCounter.LIVE_EXTRAS_MEMO_HIT, TrafficContext.origin())
                @Suppress("UNCHECKED_CAST")
                return entry.value as T
            }
            entries.remove(key, entry)
        }
        NetworkTrafficRecorder.count(TrafficCounter.LIVE_EXTRAS_MEMO_MISS, TrafficContext.origin())
        val value = fetch()
        val empty = isEmpty(value)
        if (!empty) {
            lastGood[key] = Entry(value, clock(), keepLastGoodMillis)
        } else if (keepLastGoodMillis > 0L) {
            lastGood[key]?.let { good ->
                val age = clock() - good.storedAtMillis
                if (age in 0L until keepLastGoodMillis) {
                    // Served from memory: no request, so it counts as a hit even though the fetch ran.
                    NetworkTrafficRecorder.count(TrafficCounter.LIVE_EXTRAS_MEMO_HIT, TrafficContext.origin())
                    @Suppress("UNCHECKED_CAST")
                    return good.value as T
                }
            }
        }
        val ttl = if (empty) ttlEmptyMillis else ttlMillis
        if (ttl > 0L) {
            entries[key] = Entry(value, clock(), ttl)
        } else {
            entries.remove(key)
        }
        return value
    }

    /**
     * Remembers [value] for [ttlMillis] **without fetching it**, so a fresh process can be handed what the
     * persisted snapshot already contains.
     *
     * This is the widget's case: the sync runs in a new process every 15 minutes, so its memo is born empty and
     * every sparkline is a miss - 159 misses and zero hits in the 65-hour report, which is the whole reason the
     * widget path kept re-fetching three 24h series it was already storing in the snapshot. Seeding counts as a
     * hit because memory really did serve it; the source of that value is the snapshot, never a fabricated one.
     *
     * The value is also written to the last-good slot, so the existing rule still holds: an empty fetch later in
     * the same process cannot replace a good series with nothing.
     */
    fun seed(key: String, value: Any?, ttlMillis: Long) {
        if (ttlMillis <= 0L) return
        entries[key] = Entry(value, clock(), ttlMillis)
        lastGood[key] = Entry(value, clock(), KEEP_LAST_GOOD_MILLIS)
    }

    fun clear() {
        entries.clear()
        lastGood.clear()
    }

    /** Keys currently remembered (expired entries included until they are next read); for tests. */
    internal fun keys(): Set<String> = entries.keys.toSet()

    companion object {
        /** Hourly 24h sparklines. */
        const val SPARKLINE_TTL_MILLIS: Long = 5L * 60L * 1000L

        /**
         * The key [MarketRemoteDataSource] remembers the [symbol] sparkline under for [configVersion].
         *
         * One function instead of the string being built in two places: the widget seeds a memo keyed exactly
         * like this, and a prefix that drifts would turn every seeded "hit" back into a network fetch.
         */
        fun sparklineKey(configVersion: Int, symbol: String): String = "cfg$configVersion|spark-$symbol"

        /** How long the last non-empty sparkline/table stays usable while fresh fetches come back empty. */
        const val KEEP_LAST_GOOD_MILLIS: Long = 6L * 60L * 60L * 1000L
    }
}
