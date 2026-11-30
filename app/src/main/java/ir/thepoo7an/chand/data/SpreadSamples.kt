package ir.thepoo7an.chand.data

import ir.thepoo7an.chand.model.CandidateStatus
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.abs

/**
 * One USD/USDT pair observed by this device in a single refresh. Both prices are the published
 * Toman prices of that refresh; nothing here is interpolated or back-filled.
 */
@Serializable
data class SpreadSample(
    val timestampMillis: Long,
    val usdToman: Double,
    val usdtToman: Double
) {
    /** How far the free-market dollar sits above (+) or below (-) USDT, in percent of USDT. */
    val spreadPercent: Double
        get() = (usdToman - usdtToman) / usdtToman * 100.0
}

data class SpreadPoint(val timestampMillis: Long, val spreadPercent: Double)

/**
 * What the detail sheet shows for one range. [hasEnoughData] false means "still collecting": the
 * range (min/max/chart) must not be drawn, only [latest] when one exists.
 */
data class SpreadSummary(
    val range: TimeRange,
    val points: List<SpreadPoint>,
    val hasEnoughData: Boolean,
    val latest: SpreadPoint?,
    val minPercent: Double?,
    val maxPercent: Double?
)

object SpreadSamplePolicy {
    const val USD_ID = "USD"
    const val USDT_ID = "USDT"
    private const val TGJU_SOURCE = "TGJU"

    /** A spread outside ±50% is a unit or parsing error, not a market. */
    const val MAX_ABS_SPREAD_PERCENT = 50.0

    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR

    /** About a year, plus slack so the 1Y range is full on its last day. */
    const val RETENTION_MILLIS = 370 * DAY
    private const val FUTURE_TOLERANCE_MILLIS = 5 * MINUTE

    /**
     * Thinning by age. Each bucket keeps its newest real sample; no value is averaged or invented.
     * Upper bound is roughly 576 + 792 + 1340 samples.
     */
    private fun bucketSizeFor(ageMillis: Long): Long = when {
        ageMillis <= 2 * DAY -> 5 * MINUTE
        ageMillis <= 35 * DAY -> HOUR
        else -> 6 * HOUR
    }

    /** Fewest points a range needs before its min/max and chart are shown. */
    fun minPointsFor(range: TimeRange): Int = when (range) {
        TimeRange.H24 -> 12
        TimeRange.D7 -> 24
        TimeRange.M1 -> 20
        TimeRange.Y1 -> 20
    }

    /** The points must also span at least this share of the range. */
    const val MIN_COVERAGE_FRACTION = 0.25

    /**
     * The pair to record from one live refresh, or null when it must not be recorded. Recorded only
     * when both sides are fresh quotes from this refresh, neither side is disputed, and the dollar
     * came from TGJU itself (not the USDT fallback, which would make the spread zero by construction).
     */
    fun pairFrom(assets: List<MarketAsset>, timestampMillis: Long): SpreadSample? {
        if (timestampMillis <= 0L) return null
        val usd = assets.firstOrNull { it.id == USD_ID } ?: return null
        val usdt = assets.firstOrNull { it.id == USDT_ID } ?: return null
        if (!isFreshQuote(usd) || !isFreshQuote(usdt)) return null
        if (usd.isCalculatedPrice || !usdCameFromTgju(usd)) return null
        val sample = SpreadSample(timestampMillis, usd.priceToman, usdt.priceToman)
        if (!sample.spreadPercent.isFinite() || abs(sample.spreadPercent) > MAX_ABS_SPREAD_PERCENT) return null
        return sample
    }

    private fun isFreshQuote(asset: MarketAsset): Boolean =
        asset.freshness == DataFreshness.LIVE &&
            asset.servedFromCacheAtMillis == 0L &&
            !asset.disputed &&
            asset.priceToman.isFinite() &&
            asset.priceToman > 0.0

    private fun usdCameFromTgju(usd: MarketAsset): Boolean {
        val primary = usd.candidates.firstOrNull { it.isPrimary && it.status == CandidateStatus.INCLUDED }
            ?: return false
        return primary.sourceName.equals(TGJU_SOURCE, ignoreCase = true)
    }

    /** Drops expired, future and invalid samples, then thins by age. Result is sorted by time. */
    fun compact(samples: List<SpreadSample>, nowMillis: Long): List<SpreadSample> {
        val valid = samples.filter { s ->
            s.timestampMillis > nowMillis - RETENTION_MILLIS &&
                s.timestampMillis <= nowMillis + FUTURE_TOLERANCE_MILLIS &&
                s.usdToman.isFinite() && s.usdToman > 0.0 &&
                s.usdtToman.isFinite() && s.usdtToman > 0.0
        }
        val newestPerBucket = LinkedHashMap<Pair<Long, Long>, SpreadSample>()
        valid.sortedBy { it.timestampMillis }.forEach { s ->
            val size = bucketSizeFor((nowMillis - s.timestampMillis).coerceAtLeast(0L))
            newestPerBucket[size to Math.floorDiv(s.timestampMillis, size)] = s
        }
        return newestPerBucket.values.sortedBy { it.timestampMillis }
    }

    fun summarize(samples: List<SpreadSample>, range: TimeRange, nowMillis: Long): SpreadSummary {
        val rangeMillis = range.lookbackSeconds * 1000L
        val points = samples
            .filter { it.timestampMillis in (nowMillis - rangeMillis)..(nowMillis + FUTURE_TOLERANCE_MILLIS) }
            .sortedBy { it.timestampMillis }
            .map { SpreadPoint(it.timestampMillis, it.spreadPercent) }
        val latest = points.lastOrNull()
        val coverage = if (points.size >= 2) points.last().timestampMillis - points.first().timestampMillis else 0L
        val enough = points.size >= minPointsFor(range) && coverage >= (rangeMillis * MIN_COVERAGE_FRACTION).toLong()
        return SpreadSummary(
            range = range,
            points = if (enough) points else emptyList(),
            hasEnoughData = enough,
            latest = latest,
            minPercent = if (enough) points.minOf { it.spreadPercent } else null,
            maxPercent = if (enough) points.maxOf { it.spreadPercent } else null
        )
    }
}

/** On-device store of [SpreadSample]s, one small JSON file. Failures are logged, never thrown. */
class SpreadSampleStore(
    private val fileProvider: () -> File
) {
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(SpreadSample.serializer())
    private val _samples = MutableStateFlow<List<SpreadSample>>(emptyList())
    val samples: StateFlow<List<SpreadSample>> = _samples.asStateFlow()

    /** Re-reads the file; another process (the widget worker) may have written it. */
    suspend fun reload(nowMillis: Long = System.currentTimeMillis()): List<SpreadSample> = mutex.withLock {
        val loaded = SpreadSamplePolicy.compact(read(), nowMillis)
        _samples.value = loaded
        loaded
    }

    suspend fun record(sample: SpreadSample, nowMillis: Long = System.currentTimeMillis()) = mutex.withLock {
        val updated = SpreadSamplePolicy.compact(read() + sample, nowMillis)
        write(updated)
        _samples.value = updated
    }

    private suspend fun read(): List<SpreadSample> = withContext(Dispatchers.IO) {
        runCatching {
            val file = fileProvider()
            if (!file.exists()) emptyList() else json.decodeFromString(serializer, file.readText())
        }.onFailure { AppLog.w("Could not read spread samples", it) }.getOrDefault(emptyList())
    }

    private suspend fun write(samples: List<SpreadSample>) = withContext(Dispatchers.IO) {
        runCatching {
            val file = fileProvider()
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(serializer, samples))
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText())
                tmp.delete()
            }
        }.onFailure { AppLog.w("Could not write spread samples", it) }
    }
}
