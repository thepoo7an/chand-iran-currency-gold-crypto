package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.CandidateStatus
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.SourceCandidateRecord

/**
 * How a provider's *own observation time* was obtained. This is deliberately not the same question as
 * "when did we fetch it" and not the same question as "is the number usable":
 *
 * - [OBSERVED] the provider published a complete timestamp that parses,
 * - [DATE_ONLY] the provider published a calendar date (no time of day), so no instant is claimed,
 * - [UNKNOWN] nothing usable was published,
 * - [FUTURE] the value is beyond the tolerated clock skew and cannot be trusted,
 * - [STALE] a real observation that is older than the category's live window.
 */
enum class ObservationKind {
    OBSERVED,
    DATE_ONLY,
    UNKNOWN,
    FUTURE,
    STALE;

    /** Only a complete, in-window, parsed timestamp counts as proof of freshness. */
    val isVerified: Boolean
        get() = this == OBSERVED
}

/**
 * One contributing provider, judged by the evidence it actually published.
 */
data class SourceObservation(
    val sourceName: String,
    val kind: ObservationKind,
    val timestampMillis: Long,
    val ageMillis: Long?,
    val rawTimestamp: String = ""
) {
    val hasKnownTime: Boolean
        get() = timestampMillis > 0L
}

/**
 * The freshness verdict for a final price, derived from **the quotes that produced it** rather than
 * from how the price reached the screen.
 *
 * [status] answers "how good is this number": a price whose inputs include an unknown, date-only,
 * future or stale observation is [DataFreshness.DELAYED] even if we re-fetched it a second ago. It is
 * never [DataFreshness.LIVE] on the strength of a fetch, and it is never [DataFreshness.CACHED] — that
 * describes *serving* and is reported separately through [servedFromCacheAtMillis].
 */
data class FinalPriceEvidence(
    val status: DataFreshness,
    val contributing: List<SourceObservation>,
    val sourcesWithUnknownTime: List<String>,
    val sourcesWithDateOnlyTime: List<String>,
    val sourcesStale: List<String>,
    val newestObservationMillis: Long,
    val oldestObservationMillis: Long,
    val servedFromCacheAtMillis: Long
) {
    val contributingNames: List<String>
        get() = contributing.map { it.sourceName }

    val hasVerifiedObservation: Boolean
        get() = contributing.any { it.kind.isVerified }

    val servedFromCache: Boolean
        get() = servedFromCacheAtMillis > 0L

    companion object {
        val EMPTY = FinalPriceEvidence(
            status = DataFreshness.UNAVAILABLE,
            contributing = emptyList(),
            sourcesWithUnknownTime = emptyList(),
            sourcesWithDateOnlyTime = emptyList(),
            sourcesStale = emptyList(),
            newestObservationMillis = 0L,
            oldestObservationMillis = 0L,
            servedFromCacheAtMillis = 0L
        )
    }
}

/**
 * Builds [FinalPriceEvidence] from an asset's candidate records.
 *
 * Understood by all callers: **inclusion in the final price does not require a timestamp** (a provider
 * that never publishes observation times is still the only price we have), but inclusion never upgrades
 * the headline status. Unknown, date-only, future and stale observations degrade the verdict to
 * [DataFreshness.DELAYED] and are named so the breakdown can say which provider is responsible.
 */
object PriceEvidence {

    fun derive(
        asset: MarketAsset,
        nowMillis: Long,
        maxAgeMillis: Long,
        servedFromCacheAtMillis: Long = asset.servedFromCacheAtMillis
    ): FinalPriceEvidence {
        // A snapshot persisted before candidate records existed carries no per-source evidence. There is
        // nothing to judge, so the verdict it was stored with is repeated instead of being invented from a
        // timestamp that may simply predate the field.
        if (asset.candidates.isEmpty()) {
            return legacyEvidence(asset, servedFromCacheAtMillis)
        }

        val records = effectiveCandidates(asset)
        val contributing = records.filter { it.status == CandidateStatus.INCLUDED && hasUsablePrice(asset, it) }

        if (contributing.isEmpty()) {
            return FinalPriceEvidence.EMPTY.copy(servedFromCacheAtMillis = servedFromCacheAtMillis)
        }

        val observations = contributing.map { record ->
            val kind = classify(record, nowMillis, maxAgeMillis)
            SourceObservation(
                sourceName = record.sourceName,
                kind = kind,
                timestampMillis = record.sourceTimestampMillis.coerceAtLeast(0L),
                ageMillis = record.sourceTimestampMillis
                    .takeIf { it > 0L && it <= nowMillis }
                    ?.let { nowMillis - it },
                rawTimestamp = record.sourceTimestampRaw
            )
        }

        val known = observations.filter { it.hasKnownTime }
        val quotesAreFresh = observations.all { it.kind == ObservationKind.OBSERVED }
        val status = when {
            observations.isEmpty() -> DataFreshness.UNAVAILABLE
            // LIVE is a claim about *now*, so it also requires that this refresh actually revalidated
            // the price: a snapshot is never upgraded to LIVE by the age of its quotes alone.
            quotesAreFresh && servedFromCacheAtMillis <= 0L -> DataFreshness.LIVE
            else -> DataFreshness.DELAYED
        }

        return FinalPriceEvidence(
            status = status,
            contributing = observations,
            sourcesWithUnknownTime = observations
                .filter { it.kind == ObservationKind.UNKNOWN || it.kind == ObservationKind.FUTURE }
                .map { it.sourceName },
            sourcesWithDateOnlyTime = observations
                .filter { it.kind == ObservationKind.DATE_ONLY }
                .map { it.sourceName },
            sourcesStale = observations
                .filter { it.kind == ObservationKind.STALE }
                .map { it.sourceName },
            newestObservationMillis = known.maxOfOrNull { it.timestampMillis } ?: 0L,
            oldestObservationMillis = known.minOfOrNull { it.timestampMillis } ?: 0L,
            servedFromCacheAtMillis = servedFromCacheAtMillis
        )
    }

    private fun legacyEvidence(asset: MarketAsset, servedFromCacheAtMillis: Long): FinalPriceEvidence {
        val stored = when {
            !asset.hasUsablePrimaryPrice -> DataFreshness.UNAVAILABLE
            asset.freshness == DataFreshness.UNAVAILABLE -> DataFreshness.UNAVAILABLE
            else -> asset.freshness
        }
        val status = if (stored == DataFreshness.LIVE && servedFromCacheAtMillis > 0L) {
            DataFreshness.DELAYED
        } else {
            stored
        }
        val observation = SourceObservation(
            sourceName = asset.sourceLabel.ifBlank { "unknown" },
            kind = if (asset.sourceTimestampMillis > 0L) ObservationKind.STALE else ObservationKind.UNKNOWN,
            timestampMillis = asset.sourceTimestampMillis.coerceAtLeast(0L),
            ageMillis = null
        )
        return FinalPriceEvidence(
            status = status,
            contributing = if (asset.hasUsablePrimaryPrice) listOf(observation) else emptyList(),
            sourcesWithUnknownTime = if (asset.hasUsablePrimaryPrice && asset.sourceTimestampMillis <= 0L) {
                listOf(observation.sourceName)
            } else {
                emptyList()
            },
            sourcesWithDateOnlyTime = emptyList(),
            sourcesStale = emptyList(),
            newestObservationMillis = asset.sourceTimestampMillis.coerceAtLeast(0L),
            oldestObservationMillis = asset.sourceTimestampMillis.coerceAtLeast(0L),
            servedFromCacheAtMillis = servedFromCacheAtMillis
        )
    }

    /**
     * Judges one candidate. A published calendar date never becomes an instant, whatever the parser did
     * with it downstream, so the raw value is checked first.
     */
    fun classify(record: SourceCandidateRecord, nowMillis: Long, maxAgeMillis: Long): ObservationKind {
        if (SourceTimestampParsing.isDateOnly(record.sourceTimestampRaw)) return ObservationKind.DATE_ONLY
        val ts = record.sourceTimestampMillis
        if (ts <= 0L) return ObservationKind.UNKNOWN
        if (ts > nowMillis + MarketValidationConfig.FUTURE_TIMESTAMP_REJECT_TOLERANCE_MILLIS) {
            return ObservationKind.FUTURE
        }
        val age = (nowMillis - ts).coerceAtLeast(0L)
        return if (age > maxAgeMillis) ObservationKind.STALE else ObservationKind.OBSERVED
    }

    /**
     * The candidates of an asset, or a single synthetic record for snapshots persisted before candidate
     * records existed (so an old cache still reports the one source it can name).
     */
    fun effectiveCandidates(asset: MarketAsset): List<SourceCandidateRecord> {
        if (asset.candidates.isNotEmpty()) return asset.candidates
        if (!asset.hasUsablePrimaryPrice) return emptyList()
        // Without a named source there is nothing to attribute, and inventing an "unknown" row would
        // fabricate a provider.
        if (asset.sourceLabel.isBlank()) return emptyList()
        return listOf(
            SourceCandidateRecord(
                sourceName = asset.sourceLabel.ifBlank { "unknown" },
                priceToman = asset.priceToman.takeIf { it > 0.0 },
                rawPrice = if (asset.isUsdPerBarrel) asset.priceUsd else asset.priceToman,
                sourceTimestampMillis = asset.sourceTimestampMillis.coerceAtLeast(0L),
                fetchedAtMillis = asset.fetchedAtMillis.coerceAtLeast(0L),
                isPrimary = true,
                status = CandidateStatus.INCLUDED
            )
        )
    }

    private fun hasUsablePrice(asset: MarketAsset, record: SourceCandidateRecord): Boolean {
        val primary = if (asset.isUsdPerBarrel) record.rawPrice else record.priceToman
        return primary?.let { it.isFinite() && it > 0.0 } == true
    }
}
