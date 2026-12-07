package ir.thepoo7an.chand.data

/**
 * One cache-first rule shared by the in-app feed and the five widgets.
 *
 * The persisted snapshot is always the first thing rendered; the network is only a *revalidation*
 * step. A snapshot younger than [SOFT_TTL_MS] counts as fresh, so revalidating it would be wasted
 * work: Android kills backgrounded processes aggressively, which means a quick "switch away and
 * back" used to re-run a full multi-provider fetch for data that was seconds old.
 *
 * A snapshot that is older than the soft TTL is served immediately and revalidated in the
 * background, which is exactly the stale-while-revalidate contract the UI and widgets expect.
 *
 * Note the two distinct entry points: [isFresh] takes a snapshot timestamp, [isAgeFresh] takes an
 * already computed age. They are deliberately *not* overloads of one another — two `Long`
 * parameters would silently bind the timestamp to the age argument.
 */
object SnapshotPolicy {

    /** Age under which a snapshot is served without asking the providers again. */
    const val SOFT_TTL_MS = 30_000L

    /**
     * Age of a snapshot fetched at [updatedAtMillis], evaluated at [nowMillis].
     *
     * Returns [Long.MAX_VALUE] — "never fresh" — for a missing timestamp and for a timestamp in
     * the future (a device clock that jumped backwards must not pin a snapshot as fresh forever).
     */
    fun ageMillis(updatedAtMillis: Long, nowMillis: Long): Long = when {
        updatedAtMillis <= 0L -> Long.MAX_VALUE
        nowMillis < updatedAtMillis -> Long.MAX_VALUE
        else -> nowMillis - updatedAtMillis
    }

    /** True when a snapshot of this age may be served without revalidating. */
    fun isAgeFresh(ageMillis: Long, softTtlMillis: Long = SOFT_TTL_MS): Boolean =
        ageMillis >= 0L && ageMillis < softTtlMillis

    /** True when the snapshot fetched at [updatedAtMillis] may be served without revalidating. */
    fun isFresh(
        updatedAtMillis: Long,
        nowMillis: Long,
        softTtlMillis: Long = SOFT_TTL_MS
    ): Boolean = isAgeFresh(ageMillis(updatedAtMillis, nowMillis), softTtlMillis)

    /** True when the network must be asked again; a missing snapshot always needs a fetch. */
    fun shouldRevalidate(
        updatedAtMillis: Long?,
        nowMillis: Long,
        softTtlMillis: Long = SOFT_TTL_MS
    ): Boolean {
        val updatedAt = updatedAtMillis ?: return true
        return !isFresh(updatedAt, nowMillis, softTtlMillis)
    }

    /**
     * Whether a background widget sync should go to the network now.
     *
     * Two independent brakes, both of them about battery and mobile data rather than correctness:
     *
     * 1. [force] always wins. A user action (the widget refresh button, "re-add the widget", an app
     *    upgrade) must never be swallowed by a throttle.
     * 2. Otherwise the network is only touched when the persisted snapshot is older than
     *    [softTtlMillis] **and** the last successful sync is at least [minGapMillis] in the past.
     *
     * The snapshot brake is the important one: the platform fires `APPWIDGET_UPDATE` once per provider,
     * so the five registered providers produce up to five broadcasts within the same second, and a
     * screen-on or a capability change can arrive right after a sync that already refreshed everything.
     * Before this rule every one of those started a full multi-provider cycle for data that was seconds
     * old.
     *
     * [lastSyncElapsedMillis] is `SystemClock.elapsedRealtime()`-based and `0` when this process has
     * not synced yet; a non-monotonic pair (the device rebooted between two reads) is read as "no gap"
     * so a fresh process always gets through.
     */
    fun shouldRunWidgetSync(
        force: Boolean,
        lastSyncElapsedMillis: Long,
        nowElapsedMillis: Long,
        minGapMillis: Long,
        snapshotUpdatedAtMillis: Long?,
        nowMillis: Long,
        softTtlMillis: Long = SOFT_TTL_MS
    ): Boolean {
        if (force) return true
        val hasRecentSync = lastSyncElapsedMillis > 0L && nowElapsedMillis >= lastSyncElapsedMillis
        if (hasRecentSync && (nowElapsedMillis - lastSyncElapsedMillis) < minGapMillis) return false
        return shouldRevalidate(snapshotUpdatedAtMillis, nowMillis, softTtlMillis)
    }
}

/**
 * When the foreground auto-refresh fires first after the screen comes back.
 *
 * The loop used to sleep a whole interval before its first refresh, so returning to the app after a few
 * minutes in the background showed those minutes-old prices for up to another 15-60 s. Now the first
 * refresh is due one interval after the prices on screen were fetched: at once when they are already older
 * than that, and never sooner than [MIN_FIRST_DELAY_MS] (the resume itself, a fresh cold start that is
 * still loading, or a refresh that just finished). Later refreshes keep the plain interval.
 */
object AutoRefreshPolicy {

    /** Lets the resume settle (and an in-flight startup refresh land) before the first poll. */
    const val MIN_FIRST_DELAY_MS = 500L

    /**
     * Delay before the first refresh of a loop with [intervalMillis], for prices fetched at
     * [lastUpdatedMillis] (`null` or `0` = nothing on screen yet), evaluated at [nowMillis].
     */
    fun firstDelayMillis(intervalMillis: Long, lastUpdatedMillis: Long?, nowMillis: Long): Long {
        if (intervalMillis <= 0L) return 0L
        val age = SnapshotPolicy.ageMillis(lastUpdatedMillis ?: 0L, nowMillis)
        if (age == Long.MAX_VALUE) return MIN_FIRST_DELAY_MS.coerceAtMost(intervalMillis)
        return (intervalMillis - age).coerceIn(MIN_FIRST_DELAY_MS.coerceAtMost(intervalMillis), intervalMillis)
    }
}
