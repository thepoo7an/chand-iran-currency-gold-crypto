package ir.thepoo7an.chand.sourcemonitor

import ir.thepoo7an.chand.network.BitpinMarketService
import ir.thepoo7an.chand.network.FiatCrossRates
import ir.thepoo7an.chand.network.ForeignFxCrossRateService
import ir.thepoo7an.chand.network.MarketPriceMapper
import ir.thepoo7an.chand.network.MarketPriceMapper.ExchangeQuote
import ir.thepoo7an.chand.network.NobitexMarketService
import ir.thepoo7an.chand.network.ProviderParsing
import ir.thepoo7an.chand.network.UdfSeries
import ir.thepoo7an.chand.network.WallexMarketService
import java.util.Locale
import kotlin.math.abs

/**
 * Shape and sanity checks for every price source the app reads, run through the app's **real** parsers.
 *
 * Shared by two callers so they can never drift apart:
 * - [ir.thepoo7an.chand.RecordedProviderFixturesTest] runs them on responses recorded from the live
 *   endpoints (`src/test/resources/fixtures/<provider>/<name>_20261206.json`) on every CI run;
 * - [ir.thepoo7an.chand.LiveSourceMonitorTest] runs them on the live endpoints themselves, only when
 *   `LIVE_SOURCE_CHECK=true` (the scheduled `.github/workflows/source-monitor.yml`).
 *
 * A check returns the list of problems it found (empty = healthy) and, for USDT/Toman sources, the
 * USDT price in Toman so the caller can compare sources with each other ([usdtDivergence]).
 */
object SourceChecks {

    data class Result(
        val problems: List<String>,
        /** USDT price in Toman when this source publishes one (for the cross-source divergence check). */
        val usdtToman: Double? = null,
        /** EUR per USD when this is a cross-rate table (for the mirror-vs-mirror divergence check). */
        val eurPerUsd: Double? = null,
        val summary: String = ""
    ) {
        val ok: Boolean get() = problems.isEmpty()
    }

    /** One live endpoint and the check its body goes through. */
    data class Endpoint(
        val id: String,
        val provider: String,
        val url: String,
        val check: (raw: String, nowMillis: Long) -> Result
    )

    /** The crypto assets the app lists (CryptoPriceMapper.SUPPORTED_CRYPTOS). */
    val CORE_CRYPTO: List<String> = MarketPriceMapper.SUPPORTED_CRYPTOS.map { it.id.uppercase(Locale.US) }

    /** Gold is derived from tokenised gold × USD; at least one of these must quote in USDT. */
    val GOLD_TOKENS: List<String> = listOf("PAXG", "XAUT")

    /** ISO codes of the fiats derived from the foreign cross rates (USD itself never is). */
    val FX_CODES: Set<String> = MarketPriceMapper.SUPPORTED_FIATS
        .map { it.fxCode.ifBlank { it.symbol }.uppercase(Locale.US) }
        .filter { it != "USD" }
        .toSet()

    /**
     * Plausible USDT price in **Toman**. Deliberately wide (the rate was ~300,000 in Dec 2026): its job is
     * to catch a Rial/Toman mix-up (×10) or a garbage value, not to judge the market. Raise the ceiling if
     * the Toman ever gets there.
     */
    const val USDT_TOMAN_MIN = 20_000.0
    const val USDT_TOMAN_MAX = 2_000_000.0

    /** Two sources whose USDT/Toman differ from the median by more than this are a real problem. */
    const val USDT_DIVERGENCE_PCT = 3.0

    /** The two cross-rate mirrors serve the same dataset; EUR/USD further apart than this means one broke. */
    const val FX_MIRROR_DIVERGENCE_PCT = 3.0

    private const val HOUR_MILLIS = 60L * 60L * 1000L
    private const val DAY_MILLIS = 24L * HOUR_MILLIS

    // ------------------------------------------------------------------ live endpoints

    fun liveEndpoints(nowMillis: Long): List<Endpoint> {
        val toSec = nowMillis / 1000L
        val fromSec = toSec - 86_400L
        val statsUrl = NobitexMarketService.DEFAULT_STATS_URL +
            "?srcCurrency=" + NobitexMarketService.STATS_SOURCE_CURRENCIES.joinToString(",") +
            "&dstCurrency=" + NobitexMarketService.STATS_DESTINATION_CURRENCIES.joinToString(",")
        val latest = ForeignFxCrossRateService.LATEST
        return listOf(
            Endpoint("wallex-markets", "Wallex", WallexMarketService.DEFAULT_MARKETS_URL, this::checkWallexMarkets),
            Endpoint(
                "wallex-udf", "Wallex",
                "${WallexMarketService.DEFAULT_UDF_URL}?symbol=USDTTMN&resolution=60&from=$fromSec&to=$toSec",
                this::checkWallexUdf
            ),
            Endpoint("bitpin-tickers", "Bitpin", BitpinMarketService.DEFAULT_TICKERS_URL, this::checkBitpinTickers),
            Endpoint(
                "bitpin-candles", "Bitpin",
                "${BitpinMarketService.DEFAULT_CANDLES_URL}?symbol=USDT_IRT&from=$fromSec&to=$toSec&res=1h",
                this::checkBitpinCandles
            ),
            Endpoint("nobitex-stats", "Nobitex", statsUrl, this::checkNobitexStats),
            Endpoint(
                "nobitex-orderbook", "Nobitex",
                NobitexMarketService.DEFAULT_ORDERBOOK_URL_PREFIX + NobitexMarketService.USDT_IRT_SYMBOL,
                this::checkNobitexOrderbook
            ),
            Endpoint(
                "nobitex-udf", "Nobitex",
                "${NobitexMarketService.DEFAULT_UDF_URL}?symbol=USDTIRT&resolution=60&from=$fromSec&to=$toSec",
                this::checkNobitexUdf
            ),
            Endpoint(
                "globalfx-jsdelivr", ForeignFxCrossRateService.PROVIDER_PRIMARY,
                ForeignFxCrossRateService.PRIMARY_URL_TEMPLATE.replace("{date}", latest),
                this::checkGlobalFx
            ),
            Endpoint(
                "globalfx-pages", ForeignFxCrossRateService.PROVIDER_FALLBACK,
                ForeignFxCrossRateService.FALLBACK_URL_TEMPLATE.replace("{date}", latest),
                this::checkGlobalFx
            )
        )
    }

    // ------------------------------------------------------------------ quote listings

    fun checkWallexMarkets(raw: String, nowMillis: Long): Result =
        checkQuoteListing(
            WallexMarketService.parseQuotesPayload(raw, nowMillis, responseAtMillis = nowMillis),
            nowMillis,
            requireOwnTimestamp = false
        )

    fun checkBitpinTickers(raw: String, nowMillis: Long): Result =
        checkQuoteListing(BitpinMarketService.parseQuotesPayload(raw, nowMillis), nowMillis, requireOwnTimestamp = true)

    fun checkNobitexStats(raw: String, nowMillis: Long): Result {
        val quotes = NobitexMarketService.parseMarketStatsPayload(raw, responseAtMillis = nowMillis)
        val base = checkQuoteListing(quotes, nowMillis, requireOwnTimestamp = false)
        // Every requested currency must come back: one unknown code fails the whole request upstream.
        val missing = NobitexMarketService.STATS_SOURCE_CURRENCIES
            .map { it.uppercase(Locale.US) }
            .filter { quotes[it]?.priceToman?.takeIf { p -> p > 0.0 } == null }
        val extra = if (missing.isEmpty()) emptyList() else listOf("no Rial price for requested ${missing.joinToString()}")
        return base.copy(problems = (base.problems + extra).distinct())
    }

    /**
     * Common rules for a Toman/USDT listing: non-empty, every listed crypto has a positive price, USDT has a
     * plausible Toman price, at least one gold token has a plausible USD price, and (where the provider
     * publishes one) the USDT quote's own timestamp parses to a recent instant.
     */
    private fun checkQuoteListing(
        quotes: Map<String, ExchangeQuote>,
        nowMillis: Long,
        requireOwnTimestamp: Boolean
    ): Result {
        if (quotes.isEmpty()) return Result(listOf("parser returned no quotes (format change or empty payload)"))
        val problems = mutableListOf<String>()
        for (sym in CORE_CRYPTO) {
            val q = quotes[sym]
            val toman = q?.priceToman?.takeIf { it.isFinite() && it > 0.0 }
            val usd = q?.priceUsd?.takeIf { it.isFinite() && it > 0.0 }
            if (toman == null && usd == null) problems += "$sym missing or non-positive"
        }
        val usdt = quotes["USDT"]?.priceToman
        if (usdt == null || !usdt.isFinite()) {
            problems += "no USDT/Toman price"
        } else if (usdt !in USDT_TOMAN_MIN..USDT_TOMAN_MAX) {
            problems += "USDT/Toman ${fmt(usdt)} outside plausible ${fmt(USDT_TOMAN_MIN)}..${fmt(USDT_TOMAN_MAX)} (Rial/Toman mix-up?)"
        }
        val btcUsd = quotes["BTC"]?.priceUsd
        if (btcUsd != null && btcUsd !in 1_000.0..10_000_000.0) problems += "BTC/USDT ${fmt(btcUsd)} implausible"
        val goldUsd = GOLD_TOKENS.mapNotNull { quotes[it]?.priceUsd }.filter { it.isFinite() && it in 500.0..50_000.0 }
        if (goldUsd.isEmpty()) problems += "no plausible PAXG/XAUT USDT price (gold is derived from it)"
        val ts = quotes["USDT"]?.timestampMillis ?: 0L
        if (requireOwnTimestamp && ts <= 0L) {
            problems += "USDT quote timestamp missing or unparseable"
        }
        if (ts > 0L && (ts < nowMillis - 2 * DAY_MILLIS || ts > nowMillis + HOUR_MILLIS)) {
            problems += "USDT quote timestamp $ts is not recent (now $nowMillis)"
        }
        return Result(
            problems = problems,
            usdtToman = usdt?.takeIf { it.isFinite() && it in USDT_TOMAN_MIN..USDT_TOMAN_MAX },
            summary = "quotes=${quotes.size}, USDT=${usdt?.let { fmt(it) } ?: "-"} Toman"
        )
    }

    // ------------------------------------------------------------------ Nobitex order book

    fun checkNobitexOrderbook(raw: String, nowMillis: Long): Result {
        val parsed = NobitexMarketService.parseOrderbookPayload(raw, nowMillis)
            ?: return Result(listOf("order book parsed to nothing (status != ok, or no lastTradePrice)"))
        val (toman, ts) = parsed
        val problems = mutableListOf<String>()
        if (toman !in USDT_TOMAN_MIN..USDT_TOMAN_MAX) problems += "USDT/Toman ${fmt(toman)} implausible"
        if (ts <= 0L) {
            problems += "lastUpdate missing"
        } else if (ts < nowMillis - DAY_MILLIS || ts > nowMillis + HOUR_MILLIS) {
            problems += "lastUpdate $ts is not recent (now $nowMillis)"
        }
        return Result(
            problems = problems,
            usdtToman = toman.takeIf { it in USDT_TOMAN_MIN..USDT_TOMAN_MAX },
            summary = "USDT=${fmt(toman)} Toman"
        )
    }

    // ------------------------------------------------------------------ chart history

    fun checkWallexUdf(raw: String, nowMillis: Long): Result =
        checkSeries(
            ProviderParsing.parseUdfSeries(raw, divisor = 1.0, barSeconds = 3_600L, fetchedAtSec = nowMillis / 1000L),
            nowMillis
        )

    fun checkNobitexUdf(raw: String, nowMillis: Long): Result =
        checkSeries(
            ProviderParsing.parseUdfSeries(
                raw,
                divisor = NobitexMarketService.RIALS_PER_TOMAN,
                barSeconds = 3_600L,
                fetchedAtSec = nowMillis / 1000L
            ),
            nowMillis
        )

    fun checkBitpinCandles(raw: String, nowMillis: Long): Result =
        checkSeries(
            BitpinMarketService.parseCandlesSeries(
                raw,
                expectedResolution = "1h",
                barSeconds = 3_600L,
                fetchedAtSec = nowMillis / 1000L
            ),
            nowMillis
        )

    /** A 24h USDT/Toman hourly series: a few points, plausible closes, the newest within two days. */
    private fun checkSeries(series: UdfSeries, nowMillis: Long): Result {
        val points = series.points
        if (points.size < 3) return Result(listOf("history has ${points.size} usable points (expected >= 3)"))
        val problems = mutableListOf<String>()
        val last = points.last()
        if (last.priceToman !in USDT_TOMAN_MIN..USDT_TOMAN_MAX) problems += "last close ${fmt(last.priceToman)} implausible"
        val lastMillis = last.timestampSec * 1000L
        if (lastMillis < nowMillis - 2 * DAY_MILLIS || lastMillis > nowMillis + HOUR_MILLIS) {
            problems += "newest bar ${last.timestampSec} is not recent (now ${nowMillis / 1000L})"
        }
        if (points.zipWithNext().any { (a, b) -> b.timestampSec < a.timestampSec }) problems += "bars out of order"
        return Result(problems, summary = "points=${points.size}, last=${fmt(last.priceToman)} Toman")
    }

    // ------------------------------------------------------------------ foreign cross rates

    /**
     * The daily USD table: parses, carries every fiat the app derives, its date is real and recent, and the
     * pegged currencies (AED 3.6725, SAR 3.75) sit on their pegs - a cheap proof the numbers mean
     * "units per USD" and not the inverse.
     */
    fun checkGlobalFx(raw: String, nowMillis: Long): Result {
        val table = FiatCrossRates.parseUsdTable(raw, FX_CODES, providerId = "monitor", fetchedAtMillis = nowMillis)
            ?: return Result(listOf("cross-rate table parsed to nothing (no date, no usd object, or no wanted rate)"))
        val problems = mutableListOf<String>()
        val missing = FX_CODES.filter { it !in table.unitsPerUsd }
        if (missing.isNotEmpty()) problems += "missing cross rates for ${missing.sorted().joinToString()}"
        val dateMillis = table.dateMillis
        if (dateMillis <= 0L) {
            problems += "date '${table.date}' does not parse"
        } else {
            if (nowMillis - dateMillis > FiatCrossRates.MAX_FRESH_RATE_AGE_MILLIS) {
                problems += "table date ${table.date} is older than ${FiatCrossRates.MAX_FRESH_RATE_AGE_MILLIS / DAY_MILLIS} days"
            }
            if (dateMillis > nowMillis + DAY_MILLIS) problems += "table date ${table.date} is in the future"
        }
        table.unitsPerUsd["AED"]?.let { if (it !in 3.6..3.75) problems += "AED/USD ${it} off its 3.6725 peg" }
        table.unitsPerUsd["SAR"]?.let { if (it !in 3.7..3.8) problems += "SAR/USD ${it} off its 3.75 peg" }
        val eur = table.unitsPerUsd["EUR"]
        if (eur != null && eur !in 0.5..1.5) problems += "EUR/USD ${eur} implausible"
        return Result(problems, eurPerUsd = eur, summary = "date=${table.date}, rates=${table.unitsPerUsd.size}")
    }

    // ------------------------------------------------------------------ cross-source comparisons

    /**
     * Sources whose USDT/Toman deviates from the median of all sources by more than [thresholdPct].
     * Needs at least two prices; returns `label -> deviation %` for the outliers.
     */
    fun usdtDivergence(pricesBySource: Map<String, Double>, thresholdPct: Double = USDT_DIVERGENCE_PCT): Map<String, Double> {
        if (pricesBySource.size < 2) return emptyMap()
        val sorted = pricesBySource.values.sorted()
        val median = if (sorted.size % 2 == 1) {
            sorted[sorted.size / 2]
        } else {
            (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
        }
        if (median <= 0.0) return emptyMap()
        return pricesBySource
            .mapValues { (_, p) -> (p - median) / median * 100.0 }
            .filterValues { abs(it) > thresholdPct }
    }

    /** Percent difference between the two mirrors' EUR/USD, or `null` when either is missing. */
    fun fxMirrorDivergencePct(a: Double?, b: Double?): Double? {
        if (a == null || b == null || a <= 0.0 || b <= 0.0) return null
        return abs(a - b) / minOf(a, b) * 100.0
    }

    fun fmt(v: Double): String = String.format(Locale.US, "%,.2f", v)
}
