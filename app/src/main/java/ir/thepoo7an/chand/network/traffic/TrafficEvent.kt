package ir.thepoo7an.chand.network.traffic

/** One app-level decision counter: what happened, not how many bytes moved. */
enum class TrafficCounter {
    /** A chart series was served from the on-disk cache inside its TTL. */
    HISTORY_CACHE_HIT,

    /** A chart series had to be fetched. */
    HISTORY_CACHE_MISS,

    /** The sparkline/extras cache answered without a request. */
    LIVE_EXTRAS_MEMO_HIT,

    /** The sparkline/extras cache had to fetch. */
    LIVE_EXTRAS_MEMO_MISS,

    /** This caller started the shared request. */
    DEDUPE_LEADER,

    /** This caller joined a request that was already running. */
    DEDUPE_WAITER,

    /** A widget sync reached the network. */
    WIDGET_SYNC_EXECUTED,

    /** A widget sync was skipped (offline, inside the gap, or the snapshot was still fresh). */
    WIDGET_SYNC_SKIPPED,

    /** A market cycle ran. */
    SNAPSHOT_REFRESH_EXECUTED,

    /** A caller did not refresh because the persisted snapshot was still inside the soft TTL. */
    SNAPSHOT_FRESH_SKIPPED,

    /**
     * One redirect hop the **updater** followed by hand.
     *
     * The updater's transport runs with `followRedirects(false)` and resolves each hop itself, validating the
     * host and the scheme every time, which means one hop is one *call*: `redirectHops` on a call record can
     * only ever be 0 on that path. This counter is where that activity shows up instead, so a report can tell
     * "the release lookup was redirected" from "it was not" without guessing from URLs.
     */
    UPDATE_REDIRECT_HOP,

    /**
     * A request skipped because the **connection** was already known to be down in this refresh cycle.
     *
     * The provider was never contacted: several other providers had just failed at DNS in the same cycle and
     * nothing had succeeded (see `ProviderHealthRegistry.isNetworkDownThisCycle`). Before this counter existed
     * those requests were not skipped at all - each one spent its whole attempt ladder during the minutes when
     * the device had no usable DNS.
     */
    NETWORK_DOWN_SKIPPED,

    /**
     * A payload the provider confirmed as unchanged (`304 Not Modified`), served from what this process had
     * already validated instead of downloading it again.
     *
     * This is the byte saving that leaves no trace in the byte columns: the call happened, cost headers, and
     * moved no body. `Wallex /v1/markets` alone was 45.8 MB decoded in the 65-hour report, so a report needs a
     * way to say "the provider said yes, nothing new" rather than inferring it from a zero-byte call.
     */
    CONDITIONAL_NOT_MODIFIED
}

/**
 * Everything the measurement produces.
 *
 * The three kinds are deliberately separate types rather than one counter soup: a call is a network fact, an
 * operation is an app decision that may contain many calls, and a counter is a decision that moved no bytes
 * at all (a cache hit, a skipped sync). Adding them together would be meaningless, so they never are.
 */
sealed interface TrafficEvent {
    data class Call(val sample: NetworkTrafficSample) : TrafficEvent
    data class Operation(val record: TrafficOperationSample) : TrafficEvent
    data class Counter(val counter: TrafficCounter, val origin: TrafficOrigin?) : TrafficEvent
}

/** Receives every measured fact. Implementations must be fast and must never throw. */
fun interface TrafficEventSink {
    fun onEvent(event: TrafficEvent)
}
