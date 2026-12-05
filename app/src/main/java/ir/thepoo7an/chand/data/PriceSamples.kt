package ir.thepoo7an.chand.data

import ir.thepoo7an.chand.model.AssetHistoryPoint
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * One price this device saw for one asset: the price a live refresh published, stamped with the **source's**
 * observation time (TGJU's `ts`, an exchange's trade time), never the fetch time. Prices are in the asset's
 * primary unit (Toman; USD per barrel for oil). Nothing here is interpolated or back-filled.
 */
@Serializable
data class PriceSample(
    val timestampSec: Long,
    val price: Double
)

/** The persisted file: samples per asset id. */
@Serializable
data class PriceSampleFile(
    val samples: Map<String, List<PriceSample>> = emptyMap()
)

object PriceSamplePolicy {
    /** Kept a little longer than 24 hours so the 24H chart is full at its left edge. */
    const val RETENTION_SEC: Long = 26L * 3600L

    /** At most one sample per asset per bucket (the first one seen in it). */
    const val BUCKET_SEC: Long = 5L * 60L

    private const val FUTURE_TOLERANCE_SEC: Long = 5L * 60L

    /** Fewest samples before they are drawn as a row sparkline. */
    const val MIN_SPARKLINE_SAMPLES = 2

    /**
     * The samples one live refresh contributes: every asset with a fresh price from this refresh (not served
     * from the snapshot, not disputed, not unavailable) and a known source observation time.
     */
    fun samplesFrom(assets: List<MarketAsset>): Map<String, PriceSample> = buildMap {
        assets.forEach { asset ->
            if (asset.servedFromCacheAtMillis != 0L || asset.disputed) return@forEach
            if (asset.freshness != DataFreshness.LIVE && asset.freshness != DataFreshness.DELAYED) return@forEach
            val tsSec = asset.sourceTimestampMillis / 1000L
            if (tsSec <= 0L) return@forEach
            val price = asset.primaryPriceValue
            if (!price.isFinite() || price <= 0.0) return@forEach
            put(asset.id, PriceSample(tsSec, price))
        }
    }

    /**
     * Adds [incoming] to [existing]: a sample is added only when its observation time is new for that asset
     * and its bucket holds no sample yet. Expired, future and invalid samples are dropped. Sorted by time.
     */
    fun merge(
        existing: Map<String, List<PriceSample>>,
        incoming: Map<String, PriceSample>,
        nowSec: Long
    ): Map<String, List<PriceSample>> {
        val ids = existing.keys + incoming.keys
        return ids.associateWith { id ->
            val list = existing[id].orEmpty().toMutableList()
            incoming[id]?.let { sample ->
                val bucket = Math.floorDiv(sample.timestampSec, BUCKET_SEC)
                val clash = list.any { it.timestampSec == sample.timestampSec || Math.floorDiv(it.timestampSec, BUCKET_SEC) == bucket }
                if (!clash) list.add(sample)
            }
            compact(list, nowSec)
        }.filterValues { it.isNotEmpty() }
    }

    fun compact(samples: List<PriceSample>, nowSec: Long): List<PriceSample> =
        samples
            .filter { s ->
                s.timestampSec > nowSec - RETENTION_SEC &&
                    s.timestampSec <= nowSec + FUTURE_TOLERANCE_SEC &&
                    s.price.isFinite() && s.price > 0.0
            }
            .distinctBy { it.timestampSec }
            .sortedBy { it.timestampSec }

    /** The samples of [assetId] within the last [windowSec], as chart points. */
    fun pointsFor(
        samples: Map<String, List<PriceSample>>,
        assetId: String,
        nowSec: Long,
        windowSec: Long = 24L * 3600L
    ): List<AssetHistoryPoint> =
        samples[assetId].orEmpty()
            .filter { it.timestampSec >= nowSec - windowSec && it.timestampSec <= nowSec + FUTURE_TOLERANCE_SEC }
            .map { AssetHistoryPoint(it.timestampSec, it.price) }

    /**
     * Fills each asset's empty sparkline from its own recorded samples (last 24 hours). A sparkline a source
     * delivered (same-instrument candles) is kept. When neither exists, the sparkline the previous snapshot
     * showed for that asset is kept, so a refresh that could not fetch a series never blanks the row.
     */
    fun withSparklines(
        assets: List<MarketAsset>,
        samples: Map<String, List<PriceSample>>,
        previousById: Map<String, MarketAsset>,
        nowSec: Long
    ): List<MarketAsset> = assets.map { asset ->
        if (asset.sparkline.size >= 2) return@map asset
        val recorded = pointsFor(samples, asset.id, nowSec).map { it.priceToman }
        when {
            recorded.size >= MIN_SPARKLINE_SAMPLES -> asset.copy(sparkline = recorded)
            (previousById[asset.id]?.sparkline?.size ?: 0) >= 2 -> asset.copy(sparkline = previousById.getValue(asset.id).sparkline)
            else -> asset
        }
    }

    /**
     * A 24H chart series: the source's points plus this device's recorded samples where the source has none
     * (a sample within [MERGE_TOLERANCE_SEC] of a source point is dropped; the source point wins).
     */
    fun mergeIntoHistory(
        sourcePoints: List<AssetHistoryPoint>,
        recorded: List<AssetHistoryPoint>
    ): List<AssetHistoryPoint> {
        if (recorded.isEmpty()) return sourcePoints
        val sourceTimes = sourcePoints.map { it.timestampSec }.sorted()
        val extra = recorded.filter { r ->
            val idx = sourceTimes.binarySearch(r.timestampSec).let { if (it < 0) -it - 1 else it }
            val near = listOfNotNull(sourceTimes.getOrNull(idx), sourceTimes.getOrNull(idx - 1))
            near.none { kotlin.math.abs(it - r.timestampSec) <= MERGE_TOLERANCE_SEC }
        }
        return (sourcePoints + extra).sortedBy { it.timestampSec }
    }

    const val MERGE_TOLERANCE_SEC: Long = 120L
}

/**
 * On-device store of [PriceSample]s, one small JSON file, written atomically (temporary file, flushed, then
 * renamed) and shared by every instance pointing at the same file through one lock, like [SpreadSampleStore].
 * Failures are logged, never thrown.
 */
class PriceSampleStore internal constructor(
    private val fileProvider: () -> File,
    private val renameFile: (from: File, to: File) -> Boolean
) {
    constructor(fileProvider: () -> File) : this(fileProvider, { from, to -> from.renameTo(to) })

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var memory: Map<String, List<PriceSample>>? = null

    /** Everything on disk (compacted). */
    suspend fun load(nowSec: Long = System.currentTimeMillis() / 1000L): Map<String, List<PriceSample>> {
        val file = fileProvider()
        return lockFor(file).withLock {
            val loaded = read(file).mapValues { PriceSamplePolicy.compact(it.value, nowSec) }.filterValues { it.isNotEmpty() }
            memory = loaded
            loaded
        }
    }

    /**
     * Records what [assets] contribute ([PriceSamplePolicy.samplesFrom]) and returns the updated samples.
     * The file is rewritten only when a sample was actually added.
     */
    suspend fun record(
        assets: List<MarketAsset>,
        nowSec: Long = System.currentTimeMillis() / 1000L
    ): Map<String, List<PriceSample>> {
        val file = fileProvider()
        return lockFor(file).withLock {
            val onDisk = read(file)
            val updated = PriceSamplePolicy.merge(onDisk, PriceSamplePolicy.samplesFrom(assets), nowSec)
            val changed = updated != onDisk
            val result = if (!changed || write(file, updated)) updated else onDisk
            memory = result
            result
        }
    }

    /** The last samples this instance read or wrote, `null` before the first [load] / [record]. */
    fun cached(): Map<String, List<PriceSample>>? = memory

    private suspend fun read(file: File): Map<String, List<PriceSample>> = withContext(Dispatchers.IO) {
        runCatching {
            if (!file.exists()) emptyMap() else json.decodeFromString(PriceSampleFile.serializer(), file.readText()).samples
        }.onFailure { AppLog.w("Could not read price samples", it) }.getOrDefault(emptyMap())
    }

    private suspend fun write(file: File, samples: Map<String, List<PriceSample>>): Boolean = withContext(Dispatchers.IO) {
        val target = file.absoluteFile
        val tmp = File(target.parentFile, "${target.name}.tmp")
        runCatching {
            target.parentFile?.mkdirs()
            FileOutputStream(tmp).use { out ->
                out.write(json.encodeToString(PriceSampleFile.serializer(), PriceSampleFile(samples)).toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            if (!renameFile(tmp, target)) throw IOException("Could not move ${tmp.name} over ${target.name}")
            true
        }.getOrElse { t ->
            tmp.delete()
            AppLog.w("Could not write price samples; the previous file was left untouched", t)
            false
        }
    }

    companion object {
        private val locks = ConcurrentHashMap<String, Mutex>()

        internal fun lockFor(file: File): Mutex =
            locks.computeIfAbsent(file.absoluteFile.normalize().path) { Mutex() }
    }
}
