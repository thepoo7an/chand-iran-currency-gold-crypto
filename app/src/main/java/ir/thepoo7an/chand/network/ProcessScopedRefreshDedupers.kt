package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetHistoryResult

/**
 * The in-flight deduplicators every [MarketRemoteDataSource] in the process shares by default.
 *
 * Why (65-hour 1.7.1 report): these two were **instance** fields, and the widget sync builds a fresh data
 * source every 15 minutes, so a widget refresh could never join a foreground refresh that was already asking
 * the same providers for the same thing - and conversely. The ledger's own numbers show how little joined:
 * `DEDUPE_LEADER` 1076 against `DEDUPE_WAITER` 122, while the fan-out table has 269 Wallex UDF calls and 190
 * of them from the widget. Two refreshes of the same app, seconds apart, paid for the same payloads twice.
 *
 * What is safe about sharing them:
 * - The live-market key ([MarketRemoteDataSource.fetchLiveMarket]) already carries every input that changes
 *   the answer - the fallback USD rate, the size of the cached snapshot and the live-config version - so a
 *   joiner only ever joins a call whose result is the one it asked for.
 * - The history key carries the asset and the range, and a history series is a function of exactly those.
 * - An entry lives only while its call is in flight (it is removed on completion), so sharing cannot serve a
 *   stale answer: it removes duplicate *work*, never a fresh read.
 * - The deduplicator itself only cancels the shared work when *every* waiter has gone, so a cancelled
 *   foreground refresh cannot cancel the widget's copy.
 *
 * Tests and one-off probes that must not be joined pass their own instance to the constructor.
 */
object ProcessScopedRefreshDedupers {
    val liveMarket: InFlightRequestDeduplicator<String, RemoteFetchResult> =
        InFlightRequestDeduplicator()

    val assetHistory: InFlightRequestDeduplicator<String, AssetHistoryResult> =
        InFlightRequestDeduplicator()
}
