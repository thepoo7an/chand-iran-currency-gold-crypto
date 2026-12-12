package ir.thepoo7an.chand.ui.components

import ir.thepoo7an.chand.model.CandidateExclusionReason
import ir.thepoo7an.chand.model.CandidateStatus
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.SourceCandidateRecord
import ir.thepoo7an.chand.network.MarketValidationConfig
import ir.thepoo7an.chand.network.ObservationKind
import ir.thepoo7an.chand.network.PriceEvidence
import ir.thepoo7an.chand.network.ProviderHealthRecord
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters

enum class SourceBreakdownStatus {
    INCLUDED,
    REJECTED,
    DELAYED,
    UNAVAILABLE,
    INVALID
}

data class SourceBreakdownRow(
    val sourceName: String,
    val isPrimary: Boolean,
    val reportedPriceToman: Double?,
    val reportedPriceText: String,
    val unitCurrencyText: String,
    val rawQuoteText: String?,
    val sourceTimestampMillis: Long,
    val hasValidTimestamp: Boolean,
    val timestampText: String,
    /** What the provider actually published for its observation time, verbatim. */
    val rawSourceTimestamp: String,
    val rawSourceTimestampText: String?,
    /** The judgement behind [timestampText]: observed, date-only, unknown, future or stale. */
    val observationKind: ObservationKind,
    val fetchedAtMillis: Long,
    val hasValidFetchedAt: Boolean,
    val fetchedAtText: String,
    val status: SourceBreakdownStatus,
    val statusLabel: String,
    val contributedToFinal: Boolean,
    val contributionLabel: String,
    /** Why this provider is in (or out of) the final price, in the user's language. */
    val contributionReasonText: String?,
    val exclusionReason: CandidateExclusionReason?,
    val exclusionReasonText: String?
)

data class MarketSourceBreakdownModel(
    val assetId: String,
    val symbol: String,
    val displayName: String,
    val mainPriceToman: Double,
    val mainPriceText: String,
    val mainCardPriceText: String,
    val unitCurrencyText: String,
    val isCalculatedPrice: Boolean,
    val priceKindLabel: String,
    val sourceAttributionLabel: String,
    /**
     * The status of the quotes that produced the main price — not of the fetch that delivered them. A
     * price backed by a stale, date-only or timestamp-less quote is [DataFreshness.DELAYED] here even
     * when the request itself just succeeded.
     */
    val freshness: DataFreshness,
    val freshnessLabel: String,
    /** True when this price was painted from the stored snapshot instead of a revalidated fetch. */
    val servedFromCache: Boolean,
    val servedFromCacheAtText: String?,
    /** "Which sources were used, and which of them could not state when they observed the price." */
    val evidenceSummaryText: String?,
    val lastSuccessfulUpdateMillis: Long,
    val lastSuccessfulUpdateText: String,
    val hasLastSuccessfulUpdate: Boolean,
    val disputed: Boolean,
    val rows: List<SourceBreakdownRow>
)

object MarketSourceBreakdownBuilder {

    fun build(
        asset: MarketAsset,
        isFa: Boolean,
        usePersianDigits: Boolean,
        strings: ChandStrings,
        referenceNowMillis: Long = System.currentTimeMillis(),
        /**
         * The persisted provider health of the current cycle. A row that exists *because* its provider did
         * not answer (`PROVIDER_FAILURE`) uses it to say **why** — timed out, blocked, 5xx, unusable body —
         * instead of the generic "no provider response".
         */
        providerHealth: List<ProviderHealthRecord> = emptyList()
    ): MarketSourceBreakdownModel {
        val isOilUsd = asset.isUsdPerBarrel
        val isMainUnavailable = asset.freshness == DataFreshness.UNAVAILABLE || !asset.hasUsablePrimaryPrice
        val mainPriceText = when {
            isMainUnavailable -> "—"
            isOilUsd -> NumberFormatters.formatUsd(asset.priceUsd ?: 0.0, usePersianDigits)
            else -> NumberFormatters.formatToman(asset.priceToman, usePersianDigits)
        }
        val mainCardPriceText = when {
            isMainUnavailable -> "—"
            isOilUsd -> NumberFormatters.formatUsd(asset.priceUsd ?: 0.0, usePersianDigits)
            else -> NumberFormatters.formatCardPrice(asset.priceToman, usePersianDigits)
        }

        val lastUpdatedMillis = asset.updatedAtMillis.takeIf { it > 0L }
            ?: asset.fetchedAtMillis.takeIf { it > 0L }
            ?: 0L
        val hasLastUpdate = lastUpdatedMillis > 0L &&
            lastUpdatedMillis <= referenceNowMillis + MarketValidationConfig.FUTURE_TIMESTAMP_REJECT_TOLERANCE_MILLIS
        val lastUpdateText = if (hasLastUpdate) {
            NumberFormatters.formatJalaliDateTime(lastUpdatedMillis, usePersianDigits)
        } else {
            strings.sourceTimestampUnavailable
        }

        val maxAgeMillis = MarketValidationConfig.liveMaxAgeMillisFor(asset.category)
        // The headline status comes from the quotes themselves, so it can never say "fresh" for a price
        // built out of a stale or timestamp-less quote, and it never reports the cache state as freshness.
        val evidence = PriceEvidence.derive(
            asset = asset,
            nowMillis = referenceNowMillis,
            maxAgeMillis = maxAgeMillis
        )

        val freshnessLabel = when (evidence.status) {
            DataFreshness.LIVE -> strings.liveBadge
            DataFreshness.DELAYED -> strings.delayedBadge
            DataFreshness.CACHED -> strings.cachedBadge
            DataFreshness.UNAVAILABLE -> strings.unavailableBadge
        }

        val effectiveCandidates: List<SourceCandidateRecord> = PriceEvidence.effectiveCandidates(asset)

        val rows = effectiveCandidates.mapIndexed { index, candidate ->
            index to mapRow(
                asset = asset,
                candidate = candidate,
                maxAgeMillis = maxAgeMillis,
                usePersianDigits = usePersianDigits,
                strings = strings,
                referenceNowMillis = referenceNowMillis,
                providerHealth = providerHealth
            )
        }.sortedWith(
            compareBy<Pair<Int, SourceBreakdownRow>>(
                { (_, row) -> !row.contributedToFinal },
                { (_, row) ->
                    when (row.status) {
                        SourceBreakdownStatus.INCLUDED -> 0
                        SourceBreakdownStatus.DELAYED -> 1
                        SourceBreakdownStatus.REJECTED -> 2
                        SourceBreakdownStatus.INVALID -> 3
                        SourceBreakdownStatus.UNAVAILABLE -> 4
                    }
                },
                { (_, row) -> !row.isPrimary },
                { (index, _) -> index }
            )
        ).map { it.second }

        return MarketSourceBreakdownModel(
            assetId = asset.id,
            symbol = asset.symbol,
            displayName = if (isFa) asset.nameFa else asset.nameEn,
            mainPriceToman = if (isOilUsd) (asset.priceUsd ?: 0.0) else asset.priceToman,
            mainPriceText = mainPriceText,
            mainCardPriceText = mainCardPriceText,
            unitCurrencyText = if (isOilUsd) strings.sourceUnitCurrencyUsdPerBarrel else strings.sourceUnitCurrencyToman,
            isCalculatedPrice = asset.isCalculatedPrice,
            priceKindLabel = if (asset.isCalculatedPrice) {
                strings.calculatedMainPriceLabel
            } else {
                strings.primaryMainPriceLabel
            },
            sourceAttributionLabel = asset.sourceLabel.ifBlank { strings.unavailableBadge },
            freshness = evidence.status,
            freshnessLabel = freshnessLabel,
            servedFromCache = evidence.servedFromCache,
            servedFromCacheAtText = if (evidence.servedFromCache) {
                NumberFormatters.formatJalaliDateTime(evidence.servedFromCacheAtMillis, usePersianDigits)
            } else {
                null
            },
            evidenceSummaryText = evidenceSummary(evidence.sourcesWithUnknownTime.size +
                evidence.sourcesWithDateOnlyTime.size, evidence.sourcesStale.size, rows, usePersianDigits, strings),
            lastSuccessfulUpdateMillis = lastUpdatedMillis,
            lastSuccessfulUpdateText = lastUpdateText,
            hasLastSuccessfulUpdate = hasLastUpdate,
            disputed = asset.disputed,
            rows = rows
        )
    }

    /**
     * "No provider response · Timed out" for a row whose provider is known to be down.
     *
     * The reason comes from the same `ProviderFailureKind` wording the sources sheet's outage section uses,
     * so the two never disagree. It is only used when the provider's **latest** event is that failure: an old
     * refusal followed by a success would otherwise explain a row with a failure that is already over.
     */
    private fun providerFailureText(
        sourceName: String,
        providerHealth: List<ProviderHealthRecord>,
        strings: ChandStrings
    ): String {
        val kind = healthForSource(sourceName, providerHealth)
            ?.takeIf { it.lastFailureAtMillis >= it.lastSuccessAtMillis }
            ?.lastFailureKind
            ?: return strings.exclusionReasonProviderFailure
        return "${strings.exclusionReasonProviderFailure} · ${strings.outageReason(kind)}"
    }

    /**
     * The health record of the provider behind [sourceName], when one is tracked.
     *
     * A candidate's `sourceName` is the provider's own label (`"Wallex"`, `"Wallex (USDT)"`, `"Nobitex"`), and
     * [ProviderHealthRecord.providerId] is exactly that label, so a failed provider is matched by id — never
     * by guessing a provider out of free-form row text.
     */
    private fun healthForSource(
        sourceName: String,
        providerHealth: List<ProviderHealthRecord>
    ): ProviderHealthRecord? {
        val name = sourceName.trim()
        if (name.isEmpty() || providerHealth.isEmpty()) return null
        return providerHealth.firstOrNull { record ->
            val id = record.providerId.trim()
            id.isNotEmpty() && name.startsWith(id, ignoreCase = true) &&
                (name.length == id.length || !name[id.length].isLetterOrDigit())
        }
    }

    private fun evidenceSummary(
        unverifiedTimeCount: Int,
        staleCount: Int,
        rows: List<SourceBreakdownRow>,
        usePersianDigits: Boolean,
        strings: ChandStrings
    ): String? {
        val contributing = rows.count { it.contributedToFinal }
        if (rows.isEmpty()) return null
        val used = NumberFormatters.applyDigits(contributing.toString(), usePersianDigits)
        val total = NumberFormatters.applyDigits(rows.size.toString(), usePersianDigits)
        val parts = mutableListOf("${strings.sourceEvidenceUsedPrefix} $used/$total")
        if (unverifiedTimeCount > 0) {
            val count = NumberFormatters.applyDigits(unverifiedTimeCount.toString(), usePersianDigits)
            parts += "$count ${strings.sourceEvidenceWithoutTimestampSuffix}"
        }
        if (staleCount > 0) {
            val count = NumberFormatters.applyDigits(staleCount.toString(), usePersianDigits)
            parts += "$count ${strings.sourceEvidenceStaleSuffix}"
        }
        return parts.joinToString(" • ")
    }

    private fun mapRow(
        asset: MarketAsset,
        candidate: SourceCandidateRecord,
        maxAgeMillis: Long,
        usePersianDigits: Boolean,
        strings: ChandStrings,
        referenceNowMillis: Long,
        providerHealth: List<ProviderHealthRecord>
    ): SourceBreakdownRow {
        val isOilUsd = asset.isUsdPerBarrel
        val validPriceToman = candidate.priceToman?.takeIf { it.isFinite() && it > 0.0 }
        val validPriceUsdBbl = if (isOilUsd) candidate.rawPrice?.takeIf { it.isFinite() && it > 0.0 } else null
        val reportedPriceText = when {
            isOilUsd -> validPriceUsdBbl?.let { NumberFormatters.formatUsd(it, usePersianDigits) } ?: "—"
            else -> validPriceToman?.let { NumberFormatters.formatToman(it, usePersianDigits) } ?: "—"
        }

        val observationKind = PriceEvidence.classify(candidate, referenceNowMillis, maxAgeMillis)
        val hasValidTimestamp = candidate.sourceTimestampMillis > 0L &&
            observationKind != ObservationKind.FUTURE
        val timestampText = when (observationKind) {
            ObservationKind.OBSERVED, ObservationKind.STALE ->
                NumberFormatters.formatJalaliDateTime(candidate.sourceTimestampMillis, usePersianDigits)
            ObservationKind.DATE_ONLY -> strings.sourceTimestampDateOnly
            ObservationKind.FUTURE -> strings.sourceTimestampFuture
            ObservationKind.UNKNOWN -> strings.sourceTimestampUnknown
        }

        val fetchedTs = candidate.fetchedAtMillis
        val isFutureFetchTs = fetchedTs > referenceNowMillis + MarketValidationConfig.FUTURE_TIMESTAMP_REJECT_TOLERANCE_MILLIS
        val hasValidFetchedAt = fetchedTs > 0L && !isFutureFetchTs
        val fetchedAtText = if (hasValidFetchedAt) {
            NumberFormatters.formatJalaliDateTime(fetchedTs, usePersianDigits)
        } else {
            strings.sourceTimestampUnavailable
        }

        val assetIsUnavailable = asset.freshness == DataFreshness.UNAVAILABLE || !asset.hasUsablePrimaryPrice
        val hasReportedPrimaryPrice = if (isOilUsd) validPriceUsdBbl != null else validPriceToman != null

        val status: SourceBreakdownStatus
        val contributed: Boolean
        val exclusionText: String?
        val contributionReasonText: String?

        if (candidate.status == CandidateStatus.INCLUDED && !assetIsUnavailable && hasReportedPrimaryPrice) {
            contributed = true
            status = if (observationKind == ObservationKind.OBSERVED) {
                SourceBreakdownStatus.INCLUDED
            } else {
                SourceBreakdownStatus.DELAYED
            }
            exclusionText = null
            contributionReasonText = when (observationKind) {
                ObservationKind.OBSERVED -> strings.contributionReasonFresh
                ObservationKind.STALE -> strings.contributionReasonStale
                ObservationKind.DATE_ONLY -> strings.contributionReasonDateOnly
                ObservationKind.FUTURE -> strings.contributionReasonFuture
                ObservationKind.UNKNOWN -> strings.contributionReasonUnknownTime
            }
        } else if (candidate.status == CandidateStatus.INCLUDED) {
            contributed = false
            status = SourceBreakdownStatus.UNAVAILABLE
            exclusionText = strings.exclusionReasonMissingData
            contributionReasonText = strings.exclusionReasonMissingData
        } else {
            contributed = false
            status = when (candidate.exclusionReason) {
                CandidateExclusionReason.INVALID -> SourceBreakdownStatus.INVALID
                CandidateExclusionReason.MISSING_DATA,
                CandidateExclusionReason.PROVIDER_FAILURE -> SourceBreakdownStatus.UNAVAILABLE
                CandidateExclusionReason.STALE,
                CandidateExclusionReason.EXCESSIVE_DISAGREEMENT,
                null -> SourceBreakdownStatus.REJECTED
            }
            exclusionText = when (candidate.exclusionReason) {
                CandidateExclusionReason.EXCESSIVE_DISAGREEMENT -> strings.exclusionReasonDisagreement
                CandidateExclusionReason.STALE -> strings.exclusionReasonStale
                CandidateExclusionReason.INVALID -> strings.exclusionReasonInvalid
                CandidateExclusionReason.MISSING_DATA -> strings.exclusionReasonMissingData
                CandidateExclusionReason.PROVIDER_FAILURE -> providerFailureText(
                    sourceName = candidate.sourceName,
                    providerHealth = providerHealth,
                    strings = strings
                )
                null -> strings.exclusionReasonValidationFailure
            }
            contributionReasonText = exclusionText
        }

        val statusLabel = when (status) {
            SourceBreakdownStatus.INCLUDED -> strings.sourceStatusIncluded
            SourceBreakdownStatus.REJECTED -> strings.sourceStatusRejected
            SourceBreakdownStatus.DELAYED -> strings.sourceStatusDelayed
            SourceBreakdownStatus.UNAVAILABLE -> strings.sourceStatusUnavailable
            SourceBreakdownStatus.INVALID -> strings.sourceStatusInvalid
        }

        val unitCurrencyText = when {
            validPriceToman != null -> strings.sourceUnitCurrencyToman
            candidate.rawPrice != null && candidate.detail.startsWith("xauUsd=") -> "USD / oz"
            candidate.rawPrice != null && candidate.detail.startsWith("fx=") -> "FX / USD"
            else -> strings.sourceUnitCurrencyToman
        }

        val rawQuoteText = if (isOilUsd) {
            validPriceToman?.let { tmn ->
                "${strings.oilTomanEstimatePrefix} ${NumberFormatters.formatToman(tmn, usePersianDigits)} ${strings.tomanUnit}"
            }
        } else {
            candidate.rawPrice
                ?.takeIf { it.isFinite() && it > 0.0 }
                ?.let { raw ->
                    when {
                        candidate.detail.startsWith("xauUsd=") ->
                            "${strings.sourceRawQuotePrefix} ${NumberFormatters.formatUsd(raw, usePersianDigits)}/oz"
                        candidate.detail.startsWith("fx=") ->
                            "${strings.sourceRawQuotePrefix} ${NumberFormatters.formatConverterAmount(raw, usePersianDigits)} ${asset.symbol}/USD"
                        else -> null
                    }
                }
        }

        val rawTimestamp = candidate.sourceTimestampRaw.trim()
        return SourceBreakdownRow(
            sourceName = candidate.sourceName,
            isPrimary = candidate.isPrimary,
            reportedPriceToman = validPriceToman,
            reportedPriceText = reportedPriceText,
            unitCurrencyText = unitCurrencyText,
            rawQuoteText = rawQuoteText,
            sourceTimestampMillis = candidate.sourceTimestampMillis.coerceAtLeast(0L),
            hasValidTimestamp = hasValidTimestamp,
            timestampText = timestampText,
            rawSourceTimestamp = rawTimestamp,
            rawSourceTimestampText = rawTimestamp.takeIf { it.isNotEmpty() }
                ?.let { "${strings.sourceRawTimestampLabel} $it" },
            observationKind = observationKind,
            fetchedAtMillis = fetchedTs.coerceAtLeast(0L),
            hasValidFetchedAt = hasValidFetchedAt,
            fetchedAtText = fetchedAtText,
            status = status,
            statusLabel = statusLabel,
            contributedToFinal = contributed,
            contributionLabel = if (contributed) strings.sourceContributedYes else strings.sourceContributedNo,
            contributionReasonText = contributionReasonText,
            exclusionReason = candidate.exclusionReason,
            exclusionReasonText = exclusionText
        )
    }
}
