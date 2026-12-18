package ir.thepoo7an.chand.debug

import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.network.BitpinMarketService
import ir.thepoo7an.chand.network.ForeignFxCrossRateService
import ir.thepoo7an.chand.network.NetworkConfig
import ir.thepoo7an.chand.network.NetworkOutcome
import ir.thepoo7an.chand.network.NobitexMarketService
import ir.thepoo7an.chand.network.ProviderHealth
import ir.thepoo7an.chand.network.TgjuMarketService
import ir.thepoo7an.chand.network.WallexMarketService
import ir.thepoo7an.chand.network.traffic.NetworkFailureReason
import ir.thepoo7an.chand.network.traffic.TrafficContext
import ir.thepoo7an.chand.network.traffic.TrafficOperationKind
import ir.thepoo7an.chand.network.traffic.TrafficOrigin
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

/**
 * Debug-only: ask **every** provider once, in isolation, and write down what came back.
 *
 * Why this exists. The app's own traffic can never answer "is this provider healthy?" for a provider that is
 * only reachable as a fallback: `MarketRemoteDataSource` calls Bitpin candles and Nobitex history only after
 * Wallex already failed, so a 65-hour field report saw both of them 100 % failed — *always* during a
 * connectivity outage — and that number says nothing about the endpoint. The only way to sample them under a
 * healthy network is to ask them on purpose, which is what this probe does.
 *
 * What it is not:
 * - **Not a price path.** It never feeds the UI, the cache or the snapshot: each request goes through
 *   `NetworkConfig.executeGetWithRetry` with **one attempt, no provider cooldown and no health bookkeeping**,
 *   and only the shape of the answer (did it arrive, what status, how many bytes, which failure family) is
 *   kept. No body, no price and no field of any payload is stored.
 * - **Not in a release build.** It lives in `app/src/debug/`, is triggered by an `adb` broadcast that only the
 *   shell can send (`android.permission.DUMP`), and writes under `filesDir/debug-export/`.
 * - **Not the live config's target.** Every target is built from the `DEFAULT_*` constants in `src/main`, i.e.
 *   the endpoint the provider documents, never the signed config's override. The question is whether the
 *   provider answers at all; if the live config points at a mirror, the difference between the two answers is
 *   itself the finding.
 *
 * Each target gets a hard 20 s ceiling, so a black-holed host cannot hold the probe open forever.
 */
object ProviderProbe {

    /** One endpoint the probe visits. [label] is what the report shows; nothing else identifies it. */
    data class Target(val providerId: String, val label: String, val url: String)

    /** What one visit produced. Counts and classifications only — never a byte of the payload. */
    @Serializable
    data class Result(
        val providerId: String,
        val label: String,
        /** `SUCCESS`, `HTTP_ERROR`, `IO_FAILURE` or `TIMEOUT` (the probe's own ceiling). */
        val outcome: String,
        /** The HTTP status when a response arrived, else `null`. */
        val statusCode: Int? = null,
        /** Body bytes as parsed by the transport; `0` when nothing arrived. */
        val bodyBytes: Int = 0,
        /** Execution time of the single request, in milliseconds. */
        val durationMillis: Long = 0L,
        /** Failure family (`UNKNOWN_HOST`, `READ_TIMEOUT`, …), or `NONE`. */
        val failureReason: String = NetworkFailureReason.NONE.name,
        /** Exception simple name when a failure carried one. */
        val failureClass: String? = null,
        /** Whether the body starts (after whitespace) with `{` or `[` — a shape check, not a parse. */
        val looksLikeJson: Boolean = false
    )

    /**
     * The endpoints, built from the same documented constants the app ships, **deliberately ignoring the live
     * config's overrides**: the question here is whether the provider's own documented endpoint answers, not
     * what a signed config happens to point at today.
     */
    fun targets(nowSec: Long = System.currentTimeMillis() / 1000L): List<Target> {
        val from24h = nowSec - TimeRange.H24.lookbackSeconds
        // `latest` is the only date token the FX templates accept besides an explicit ISO date.
        val day = "latest"
        return listOf(
            Target(ProviderHealth.WALLEX, "wallex/markets", WallexMarketService.DEFAULT_MARKETS_URL),
            // The widget sparkline's own request: H24 resolution is `60` on Wallex, and `BTCTMN` is the pair
            // the sparkline actually asks for, so a failure here means the endpoint, not a bad symbol.
            Target(
                ProviderHealth.WALLEX,
                "wallex/udf/history",
                "${WallexMarketService.DEFAULT_UDF_URL}?symbol=BTCTMN&resolution=${TimeRange.H24.nobitexResolution}" +
                    "&from=$from24h&to=$nowSec"
            ),
            Target(ProviderHealth.BITPIN, "bitpin/tickers", BitpinMarketService.DEFAULT_TICKERS_URL),
            // Bitpin's H24 candle resolution is `1h` (see `BitpinMarketService.candleResolution`).
            Target(
                ProviderHealth.BITPIN,
                "bitpin/candles",
                "${BitpinMarketService.DEFAULT_CANDLES_URL}?symbol=BTC_IRT&from=$from24h&to=$nowSec&res=1h"
            ),
            Target(
                ProviderHealth.NOBITEX,
                "nobitex/stats",
                "${NobitexMarketService.DEFAULT_STATS_URL}?srcCurrency=" +
                    "${NobitexMarketService.STATS_SOURCE_CURRENCIES.joinToString(",")}&dstCurrency=" +
                    NobitexMarketService.STATS_DESTINATION_CURRENCIES.joinToString(",")
            ),
            Target(
                ProviderHealth.NOBITEX,
                "nobitex/orderbook",
                NobitexMarketService.DEFAULT_ORDERBOOK_URL_PREFIX + NobitexMarketService.USDT_IRT_SYMBOL
            ),
            Target(
                ProviderHealth.NOBITEX,
                "nobitex/udf/history",
                "${NobitexMarketService.DEFAULT_UDF_URL}?symbol=BTCIRT&resolution=${TimeRange.H24.nobitexResolution}" +
                    "&from=$from24h&to=$nowSec"
            ),
            Target(
                ProviderHealth.TGJU,
                "tgju/ajax",
                TgjuMarketService.DEFAULT_AJAX_URL.replace("{ts}", nowSec.toString())
            ),
            // One coin slug is enough: all five are the same endpoint shape on the same host.
            Target(
                ProviderHealth.TGJU,
                "tgju/summary-table/sekeke",
                TgjuMarketService.DEFAULT_TABLE_URL_TEMPLATE
                    .replace("{slug}", "sekeke")
                    .replace("{length}", "2")
                    .replace("{ts}", nowSec.toString())
            ),
            Target(
                ForeignFxCrossRateService.PROVIDER_PRIMARY,
                "fx/jsdelivr",
                ForeignFxCrossRateService.PRIMARY_URL_TEMPLATE.replace("{date}", day)
            ),
            Target(
                ForeignFxCrossRateService.PROVIDER_FALLBACK,
                "fx/pages.dev",
                ForeignFxCrossRateService.FALLBACK_URL_TEMPLATE.replace("{date}", day)
            )
        )
    }

    /**
     * Visits every target once, sequentially (never in parallel: a burst would be measured as contention, and
     * a filtered host would slow its neighbours down). Every call is attributed to
     * [TrafficOrigin.PROVIDER_PROBE] and to a single [TrafficOperationKind.PROVIDER_PROBE] operation, so the
     * run is one traceable unit in the ledger even though the results file is what a human reads.
     */
    suspend fun run(
        nowSec: Long = System.currentTimeMillis() / 1000L,
        perTargetTimeoutMillis: Long = TARGET_TIMEOUT_MILLIS
    ): List<Result> = TrafficContext.withOperation(
        kind = TrafficOperationKind.PROVIDER_PROBE,
        origin = TrafficOrigin.PROVIDER_PROBE
    ) { _ ->
        targets(nowSec).map { target -> visit(target, perTargetTimeoutMillis) }
    }

    /** One target, one attempt, bounded in time; the result is a description, never a payload. */
    private suspend fun visit(target: Target, timeoutMillis: Long): Result {
        val started = System.nanoTime()
        val outcome = withTimeoutOrNull(timeoutMillis) {
            NetworkConfig.executeGetWithRetry(
                url = target.url,
                // One attempt: the probe measures the endpoint, not the retry ladder.
                maxAttempts = 1,
                // No provider id and no health registry: a probe must never arm a cooldown or move a metric
                // that the real refresh pipeline depends on.
                providerId = null,
                health = null
            )
        }
        val durationMillis = (System.nanoTime() - started).coerceAtLeast(0L) / 1_000_000L
        return when (outcome) {
            null -> Result(
                providerId = target.providerId,
                label = target.label,
                outcome = "TIMEOUT",
                durationMillis = durationMillis,
                // No exception was classified: the probe's own ceiling fired. `NONE` says exactly that,
                // `failureClass` names the ceiling so the record is not mistaken for an OkHttp call timeout.
                failureReason = NetworkFailureReason.NONE.name,
                failureClass = "ProbeTimeout"
            )
            is NetworkOutcome.Success -> Result(
                providerId = target.providerId,
                label = target.label,
                outcome = "SUCCESS",
                statusCode = 200,
                bodyBytes = outcome.data.length,
                durationMillis = durationMillis,
                looksLikeJson = looksLikeJson(outcome.data)
            )
            is NetworkOutcome.HttpError -> Result(
                providerId = target.providerId,
                label = target.label,
                outcome = "HTTP_ERROR",
                statusCode = outcome.code,
                durationMillis = durationMillis
            )
            is NetworkOutcome.Failure -> Result(
                providerId = target.providerId,
                label = target.label,
                outcome = "IO_FAILURE",
                durationMillis = durationMillis,
                failureReason = NetworkFailureReason.classify(outcome.cause).name,
                failureClass = NetworkFailureReason.classNameOf(outcome.cause)
            )
        }
    }

    /** A shape check only: first non-space character. The payload itself is never kept. */
    internal fun looksLikeJson(body: String): Boolean {
        val first = body.firstOrNull { !it.isWhitespace() } ?: return false
        return first == '{' || first == '['
    }

    /** Ceiling per target. The slowest profile is 15 s; this also covers TLS and the redirect-free path. */
    const val TARGET_TIMEOUT_MILLIS: Long = 20_000L
}
