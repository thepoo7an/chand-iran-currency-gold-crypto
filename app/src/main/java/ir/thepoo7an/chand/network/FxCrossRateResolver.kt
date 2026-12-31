package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.MarketAsset
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * The daily USD cross rates the fiats without an Iranian source are derived from (owner exception
 * 2026-12-06; see [ForeignFxCrossRateService]): which codes to ask for, the newest table known without the
 * network, one table per refresh, and the dated tables a chart needs.
 *
 * It was ~150 lines inside `MarketRemoteDataSource`, next to the quote parsing and the per-asset dispatch,
 * where nothing about it was specific to that class: the only thing it shares with the rest is the HTTP
 * service. Keeping the process-wide dated-table memo here means a chart reopened for another fiat does not
 * refetch a day that is already known.
 */
internal class FxCrossRateResolver(
    private val fxApi: ForeignFxCrossRateService
) {

    /** The newest cross-rate table this instance downloaded (the snapshot keeps it across processes). */
    @Volatile
    private var lastFxTable: FxRateTable? = null

    /** Every fiat code the app may derive (built-ins + live-config extras), so one dated file serves all. */
    fun allFxCodes(): Set<String> {
        val cfg = UserCurrencyRegistry.withUserFiats(LiveConfigRegistry.currentConfig())
        return buildSet {
            MarketPriceMapper.SUPPORTED_FIATS.forEach {
                add((cfg.assetOverrides.firstOrNull { o -> o.id == it.id }?.fxCode ?: it.fxCode).uppercase())
            }
            cfg.extraAssets.filter { it.category == AssetCategory.FIAT }
                .forEach { add((it.fxCode ?: it.symbol).uppercase()) }
        }
    }

    /** The cross-rate code of a derived fiat: a live-config override, the built-in table, or its symbol. */
    fun codeFor(asset: MarketAsset): String {
        val cfg = UserCurrencyRegistry.withUserFiats(LiveConfigRegistry.currentConfig())
        cfg.assetOverrides.firstOrNull { it.id == asset.id }?.fxCode?.let { return it.uppercase() }
        MarketPriceMapper.SUPPORTED_FIATS.firstOrNull { it.id == asset.id }?.let { return it.fxCode.uppercase() }
        cfg.extraAssets.firstOrNull { it.id == asset.id }?.fxCode?.let { return it.uppercase() }
        return asset.symbol.uppercase()
    }

    /** The newest table known without the network: this instance's memo or the stored snapshot. */
    fun bestKnown(
        codeById: Map<String, String>,
        cachedAssetsById: Map<String, MarketAsset>,
        nowMillis: Long
    ): FxRateTable? {
        val memo = lastFxTable?.takeIf { nowMillis - it.dateMillis <= FiatCrossRates.MAX_CACHED_RATE_AGE_MILLIS }
        val stored = FiatCrossRates.tableFromCachedAssets(cachedAssetsById, codeById, nowMillis)
        return listOfNotNull(memo, stored).maxWithOrNull(compareBy<FxRateTable>({ it.date }, { it.fetchedAtMillis }))
    }

    /**
     * Cross rates for this refresh: the known table while it is younger than
     * [FiatCrossRates.REFRESH_INTERVAL_MILLIS]; otherwise the primary mirror, then the fallback
     * ([ForeignFxCrossRateService.fetchUsdTable]); when both fail, the known table (any age up to
     * [FiatCrossRates.MAX_CACHED_RATE_AGE_MILLIS]). The previous day's table is attached for the 24h change.
     */
    suspend fun resolve(
        codeById: Map<String, String>,
        known: FxRateTable?,
        nowMillis: Long,
        catalogCodes: Set<String> = emptySet()
    ): FxRateTable? {
        val wanted = codeById.values.map { it.uppercase() }.toSet()
        if (wanted.isEmpty()) return known
        // A known table covers this refresh when it has half of the fiats it is asked for and every currency
        // the user added. The catalog is only fetched alongside; it does not decide whether a refetch happens.
        val userCodes = UserCurrencyRegistry.codes()
        val covers = known != null &&
            wanted.count { it in known.unitsPerUsd } * 2 >= wanted.size &&
            userCodes.all { it in known.unitsPerUsd }
        if (covers && FiatCrossRates.isFreshEnough(known, nowMillis)) return known
        val fetchCodes = wanted + catalogCodes.map { it.uppercase() }
        val latest = fxApi.fetchUsdTable(ForeignFxCrossRateService.LATEST, fetchCodes) ?: return known
        val latestDay = FiatCrossRates.epochDayOf(latest.date) ?: return known
        val prevDate = FiatCrossRates.dateOfEpochDay(latestDay - 1L)
        val previous = when {
            known != null && known.date == latest.date && known.previous?.date == prevDate -> known.previous
            known != null && known.date == prevDate -> known.copy(previous = null)
            else -> fxApi.fetchUsdTable(prevDate, wanted, tracked = false)
        }
        val table = latest.copy(previous = previous)
        lastFxTable = table
        return table
    }

    /** The table a chart can be derived from: the fresh memo when it has this code, else today's file. */
    suspend fun latestFor(code: String, wanted: Set<String>, nowMillis: Long): FxRateTable? =
        lastFxTable?.takeIf { FiatCrossRates.isFreshEnough(it, nowMillis) && code in it.unitsPerUsd }
            ?: fxApi.fetchUsdTable(ForeignFxCrossRateService.LATEST, wanted, tracked = false)

    /**
     * One table per requested UTC day, at most [HISTORY_FX_PARALLELISM] requests at a time, each day fetched
     * once per process ([DATED_FX_CACHE]). A day that fails is `null` in the result, not an exception: a chart
     * with a gap in it is better than no chart.
     */
    suspend fun datedTables(days: List<Long>, wanted: Set<String>): List<FxRateTable?> {
        val semaphore = Semaphore(HISTORY_FX_PARALLELISM)
        return coroutineScope {
            days.map { day ->
                async {
                    val date = FiatCrossRates.dateOfEpochDay(day)
                    DATED_FX_CACHE[date]?.let { return@async it }
                    semaphore.withPermit {
                        fxApi.fetchUsdTable(date, wanted, tracked = false)
                    }?.also { table -> rememberDated(table) }
                }
            }.awaitAll()
        }
    }

    private companion object {
        private const val HISTORY_FX_PARALLELISM = 6
        private const val MAX_DATED_FX_ENTRIES = 400

        /** Past days never change: a fetched dated table is kept for the life of the process. */
        private val DATED_FX_CACHE = java.util.concurrent.ConcurrentHashMap<String, FxRateTable>()

        private fun rememberDated(table: FxRateTable) {
            if (DATED_FX_CACHE.size >= MAX_DATED_FX_ENTRIES) DATED_FX_CACHE.clear()
            DATED_FX_CACHE[table.date] = table
        }
    }
}
