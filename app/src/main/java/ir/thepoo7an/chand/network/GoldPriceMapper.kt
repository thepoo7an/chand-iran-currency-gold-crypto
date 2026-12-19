package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.CandidateExclusionReason
import ir.thepoo7an.chand.model.CandidateStatus
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.SourceCandidateRecord

/**
 * Gold spot (XAU), domestic benchmark gold (18K / 24K / Mesghal), and CBI physical coin mapping.
 */
internal object GoldPriceMapper {

    /** Attribution of a domestic gold-token quote, e.g. `PAXG (Nobitex)`; a token, not spot gold. */
    fun domesticTokenSourceName(token: String, exchange: String): String = "$token ($exchange)"

    val SUPPORTED_GOLDS: List<MarketPriceMapper.GoldSpec> = listOf(
        MarketPriceMapper.GoldSpec("GOLD_18K", "GRAM", "طلای ۱۸ عیار", "18K Gold", "✨"),
        MarketPriceMapper.GoldSpec("GOLD_24K", "GRAM24", "طلای ۲۴ عیار", "24K Gold", "✨"),
        MarketPriceMapper.GoldSpec("GOLD_MESGHAL", "MESGHAL", "مثقال طلا", "Gold Mesghal", "⚖️"),
        MarketPriceMapper.GoldSpec("COIN_EMAMI", "SEKE", "سکه امامی", "Emami Coin", "🪙"),
        MarketPriceMapper.GoldSpec("COIN_BAHAR", "BAHAR", "سکه بهار آزادی", "Bahar Azadi", "🪙"),
        MarketPriceMapper.GoldSpec("COIN_HALF", "HALF", "نیم سکه", "1/2 Azadi", "🥇"),
        MarketPriceMapper.GoldSpec("COIN_QUARTER", "QUARTER", "ربع سکه", "1/4 Azadi", "🏅"),
        MarketPriceMapper.GoldSpec("COIN_GERAMI", "GERAMI", "سکه گرمی", "Gerami Coin", "🟡"),
        MarketPriceMapper.GoldSpec("XAU_OZ", "XAU", "انس جهانی طلا", "Gold Ounce", "🏆")
    )

    fun mapGoldAssets(
        usdToman: Double,
        usdChangePct: Double,
        usdBasisFreshness: DataFreshness,
        usdSourceTimestampMillis: Long,
        paxgQuote: MarketPriceMapper.ExchangeQuote?,
        cachedAssetsById: Map<String, MarketAsset>,
        nowMillis: Long,
        /**
         * Attribution of [paxgQuote], a gold token traded on an Iranian exchange such as `PAXG (Nobitex)`.
         */
        paxgSourceName: String = ""
    ): List<MarketAsset> {
        val effectivePaxgSource = paxgSourceName.ifBlank { "PAXG (Bitpin/Nobitex)" }
        val allSpotCandidates = mutableListOf<MarketPriceMapper.PriceCandidate>()

        val paxgValid = paxgQuote?.priceUsd?.takeIf { it.isFinite() && it in 1000.0..10_000.0 }
        // 24h change of the gold token itself (USDT pair). Never replaced by the USD/Toman change: that is a
        // different market, so with no token change the change is reported as unavailable.
        val paxgChangePct = paxgQuote
            ?.let { q -> q.usdChangePct ?: q.changePct.takeIf { q.priceToman == null } }
            ?.takeIf { it.isFinite() && paxgValid != null }
        when {
            paxgValid != null -> allSpotCandidates.add(
                MarketPriceMapper.PriceCandidate(
                    sourceName = effectivePaxgSource,
                    price = paxgValid,
                    isPrimary = true,
                    timestampMillis = paxgQuote.timestampMillis.coerceAtLeast(0L),
                    changePct = paxgChangePct ?: 0.0,
                    highToman = paxgQuote.highUsd?.let { it * usdToman },
                    lowToman = paxgQuote.lowUsd?.let { it * usdToman }
                )
            )
            paxgQuote?.priceUsd != null -> allSpotCandidates.add(
                MarketPriceMapper.PriceCandidate(
                    sourceName = effectivePaxgSource,
                    price = paxgQuote.priceUsd,
                    isPrimary = false,
                    timestampMillis = paxgQuote.timestampMillis.coerceAtLeast(0L),
                    unavailabilityReason = CandidateExclusionReason.INVALID
                )
            )
            else -> allSpotCandidates.add(
                MarketPriceMapper.PriceCandidate(
                    sourceName = effectivePaxgSource,
                    price = 0.0,
                    isPrimary = false,
                    unavailabilityReason = CandidateExclusionReason.MISSING_DATA
                )
            )
        }

        val onsConsensus = MarketValidationHelpers.validateCrossSourcePrices(
            candidates = allSpotCandidates,
            thresholdPct = MarketValidationConfig.effectiveFiatDisagreementThresholdPct(),
            nowMillis = nowMillis,
            staleMaxAgeMillis = MarketValidationConfig.effectiveFiatGoldLiveMaxAgeMillis()
        )
        val hasRealOns = onsConsensus != null
        val onsUsd = onsConsensus?.price ?: MarketPriceMapper.DEFAULT_OFFLINE_ONS_USD
        val onsTs = onsConsensus?.sourceTimestampMillis ?: 0L
        val safeUsdTs = usdSourceTimestampMillis.coerceAtLeast(0L)
        val onsRawFreshness = MarketValidationHelpers.deriveFreshness(
            category = AssetCategory.GOLD,
            fetchedThisRefresh = hasRealOns,
            hasUsableValue = hasRealOns,
            isCachedSource = !hasRealOns,
            sourceTimestampMillis = onsTs,
            nowMillis = nowMillis
        )
        val derivedGoldFreshness = DataFreshness.stalest(onsRawFreshness, usdBasisFreshness)
        val derivedGoldTs = if (onsTs > 0L && safeUsdTs > 0L) minOf(onsTs, safeUsdTs) else 0L

        val gram24Theoretical = (onsUsd / MarketValidationConfig.TROY_OUNCE_GRAMS) * usdToman
        val gram18Theoretical = gram24Theoretical * (MarketValidationConfig.GOLD_18K_FINENESS_PER_MILLE / 1000.0)
        val canComputeIntrinsic = hasRealOns && usdToman > 1_000.0 && usdBasisFreshness != DataFreshness.UNAVAILABLE

        val result = ArrayList<MarketAsset>(SUPPORTED_GOLDS.size)

        for (spec in SUPPORTED_GOLDS) {
            val coinSpec = MarketValidationConfig.COIN_SPECS[spec.id]

            if (spec.id == "XAU_OZ") {
                val xauPrice = onsUsd * usdToman
                val xauChangePct = paxgChangePct
                val changePct = xauChangePct ?: 0.0
                val changeToman = xauPrice * changePct / 100.0
                val xauSource = onsConsensus?.sourceAttributionLabel?.let { "$it + USD" }
                    ?: "Offline Reference"
                val xauHigh = paxgQuote?.highUsd
                    ?.takeIf { hasRealOns && it.isFinite() && it > 0.0 }
                    ?.let { maxOf(it, onsUsd) * usdToman }
                val xauLow = paxgQuote?.lowUsd
                    ?.takeIf { hasRealOns && it.isFinite() && it > 0.0 }
                    ?.let { minOf(it, onsUsd) * usdToman }
                val spark = emptyList<Double>()
                val xauCandidateRecords = onsConsensus?.candidateRecords?.map { rec ->
                    rec.copy(
                        priceToman = rec.rawPrice?.let { it * usdToman },
                        detail = rec.rawPrice?.let { "xauUsd=$it" } ?: rec.detail
                    )
                } ?: allSpotCandidates.map { cand ->
                    SourceCandidateRecord(
                        sourceName = cand.sourceName,
                        priceToman = null,
                        rawPrice = cand.price.takeIf { it.isFinite() && it > 0.0 },
                        sourceTimestampMillis = cand.timestampMillis.coerceAtLeast(0L),
                        isPrimary = cand.isPrimary,
                        status = CandidateStatus.REJECTED,
                        exclusionReason = cand.unavailabilityReason ?: CandidateExclusionReason.INVALID
                    )
                }

                result.add(
                    MarketAsset(
                        id = spec.id,
                        symbol = spec.symbol,
                        nameFa = spec.nameFa,
                        nameEn = spec.nameEn,
                        category = AssetCategory.GOLD,
                        badgeText = spec.badge,
                        accentHex = 0xFFF59E0B,
                        priceToman = xauPrice,
                        priceUsd = onsUsd,
                        change24hPercent = changePct,
                        change24hToman = changeToman,
                        high24hToman = xauHigh,
                        low24hToman = xauLow,
                        sparkline = spark,
                        sourceLabel = xauSource,
                        updatedAtMillis = nowMillis,
                        freshness = derivedGoldFreshness,
                        sourceTimestampMillis = derivedGoldTs,
                        fetchedAtMillis = nowMillis,
                        disputed = onsConsensus?.disputed == true,
                        singleSource = onsConsensus?.singleSource ?: true,
                        isCalculatedPrice = onsConsensus?.isCalculated == true,
                        candidates = xauCandidateRecords,
                        isChange24hAvailable = xauChangePct != null
                    )
                )
                continue
            }

            if (coinSpec != null) {
                val intrinsic = if (canComputeIntrinsic) {
                    coinSpec.pureGoldGrams * gram24Theoretical
                } else {
                    cachedAssetsById[spec.id]?.intrinsicValueToman
                }

                val cachedCoin = cachedAssetsById[spec.id]
                    ?.takeIf { it.priceToman > 0.0 && it.freshness != DataFreshness.UNAVAILABLE }
                if (cachedCoin != null) {
                    val bubbleToman = intrinsic?.let { cachedCoin.priceToman - it } ?: cachedCoin.bubbleToman
                    val bubblePct = if (intrinsic != null && intrinsic > 0.0) {
                        ((cachedCoin.priceToman - intrinsic) / intrinsic) * 100.0
                    } else {
                        cachedCoin.bubblePercent
                    }
                    result.add(
                        cachedCoin.copy(
                            freshness = DataFreshness.CACHED,
                            intrinsicValueToman = intrinsic,
                            bubbleToman = bubbleToman,
                            bubblePercent = bubblePct
                        )
                    )
                } else {
                    result.add(
                        MarketAsset(
                            id = spec.id,
                            symbol = spec.symbol,
                            nameFa = spec.nameFa,
                            nameEn = spec.nameEn,
                            category = AssetCategory.GOLD,
                            badgeText = spec.badge,
                            accentHex = 0xFFF59E0B,
                            priceToman = 0.0,
                            priceUsd = null,
                            change24hPercent = 0.0,
                            change24hToman = 0.0,
                            high24hToman = null,
                            low24hToman = null,
                            sparkline = emptyList(),
                            sourceLabel = "Unavailable",
                            updatedAtMillis = nowMillis,
                            freshness = DataFreshness.UNAVAILABLE,
                            sourceTimestampMillis = 0L,
                            fetchedAtMillis = nowMillis,
                            disputed = false,
                            singleSource = false,
                            intrinsicValueToman = intrinsic,
                            bubbleToman = null,
                            bubblePercent = null,
                            isCalculatedPrice = false,
                            candidates = emptyList()
                        )
                    )
                }
                continue
            }

            // Benchmark gold units (18K gram, 24K gram, Mesghal)
            val unitFactorVsXau = when (spec.id) {
                "GOLD_18K" -> (1.0 / MarketValidationConfig.TROY_OUNCE_GRAMS) *
                    (MarketValidationConfig.GOLD_18K_FINENESS_PER_MILLE / 1000.0)
                "GOLD_24K" -> 1.0 / MarketValidationConfig.TROY_OUNCE_GRAMS
                "GOLD_MESGHAL" -> (MarketValidationConfig.MESGHAL_18K_EQUIVALENT_GRAMS /
                    MarketValidationConfig.TROY_OUNCE_GRAMS) *
                    (MarketValidationConfig.GOLD_18K_FINENESS_PER_MILLE / 1000.0)
                else -> (1.0 / MarketValidationConfig.TROY_OUNCE_GRAMS) *
                    (MarketValidationConfig.GOLD_18K_FINENESS_PER_MILLE / 1000.0)
            }
            val fallbackTheoretical = when (spec.id) {
                "GOLD_18K" -> gram18Theoretical
                "GOLD_24K" -> gram24Theoretical
                "GOLD_MESGHAL" -> gram18Theoretical * MarketValidationConfig.MESGHAL_18K_EQUIVALENT_GRAMS
                else -> gram18Theoretical
            }

            val spotConsensus = onsConsensus
            if (hasRealOns && spotConsensus != null && usdToman > 1_000.0) {
                val price = fallbackTheoretical
                // A price derived from XAU × USD/Toman: its change is the ounce's, or unavailable.
                val derivedChangePct = paxgChangePct
                val changePct = derivedChangePct ?: 0.0
                val changeToman = price * changePct / 100.0
                val spark = emptyList<Double>()
                val spotLabel = spotConsensus.sourceAttributionLabel
                val fallbackCandidates = spotConsensus.candidateRecords.map { rec ->
                    rec.copy(
                        priceToman = rec.rawPrice?.let { it * usdToman * unitFactorVsXau },
                        detail = rec.rawPrice?.let { "xauUsd=$it" } ?: rec.detail
                    )
                }
                result.add(
                    MarketAsset(
                        id = spec.id,
                        symbol = spec.symbol,
                        nameFa = spec.nameFa,
                        nameEn = spec.nameEn,
                        category = AssetCategory.GOLD,
                        badgeText = spec.badge,
                        accentHex = 0xFFF59E0B,
                        priceToman = price,
                        priceUsd = price / usdToman,
                        change24hPercent = changePct,
                        change24hToman = changeToman,
                        high24hToman = null,
                        low24hToman = null,
                        sparkline = spark,
                        sourceLabel = "$spotLabel + USD",
                        updatedAtMillis = nowMillis,
                        freshness = derivedGoldFreshness,
                        sourceTimestampMillis = derivedGoldTs,
                        fetchedAtMillis = nowMillis,
                        disputed = onsConsensus.disputed,
                        singleSource = onsConsensus.singleSource,
                        isCalculatedPrice = true,
                        candidates = fallbackCandidates,
                        isChange24hAvailable = derivedChangePct != null
                    )
                )
            } else {
                val cachedGold = cachedAssetsById[spec.id]
                    ?.takeIf { it.priceToman > 0.0 && it.freshness != DataFreshness.UNAVAILABLE }
                if (cachedGold != null) {
                    result.add(cachedGold.copy(freshness = DataFreshness.CACHED))
                } else {
                    result.add(
                        MarketAsset(
                            id = spec.id,
                            symbol = spec.symbol,
                            nameFa = spec.nameFa,
                            nameEn = spec.nameEn,
                            category = AssetCategory.GOLD,
                            badgeText = spec.badge,
                            accentHex = 0xFFF59E0B,
                            priceToman = 0.0,
                            priceUsd = null,
                            change24hPercent = 0.0,
                            change24hToman = 0.0,
                            high24hToman = null,
                            low24hToman = null,
                            sparkline = emptyList(),
                            sourceLabel = "Unavailable",
                            updatedAtMillis = nowMillis,
                            freshness = DataFreshness.UNAVAILABLE,
                            sourceTimestampMillis = 0L,
                            fetchedAtMillis = nowMillis,
                            isCalculatedPrice = false,
                            candidates = emptyList()
                        )
                    )
                }
            }
        }

        return result
    }
}

