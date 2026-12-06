package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.CandidateExclusionReason
import ir.thepoo7an.chand.model.CandidateStatus
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.SourceCandidateRecord
import kotlin.math.abs

/**
 * Free-market USD anchor resolution and global fiat currency price mapping.
 */
internal object FiatPriceMapper {

    val SUPPORTED_FIATS: List<MarketPriceMapper.FiatSpec> = listOf(
        MarketPriceMapper.FiatSpec("EUR", "EUR", "یورو", "Euro", "🇪🇺", 0xFF3B82F6, "EUR"),
        MarketPriceMapper.FiatSpec("AED", "AED", "درهم امارات", "UAE Dirham", "🇦🇪", 0xFF14B8A6, "AED"),
        MarketPriceMapper.FiatSpec("GBP", "GBP", "پوند انگلیس", "British Pound", "🇬🇧", 0xFF6366F1, "GBP"),
        MarketPriceMapper.FiatSpec("KWD", "KWD", "دینار کویت", "Kuwaiti Dinar", "🇰🇼", 0xFF059669, "KWD"),
        MarketPriceMapper.FiatSpec("TRY", "TRY", "لیر ترکیه", "Turkish Lira", "🇹🇷", 0xFFEF4444, "TRY"),
        MarketPriceMapper.FiatSpec("CAD", "CAD", "دلار کانادا", "Canadian Dollar", "🇨🇦", 0xFFF43F5E, "CAD"),
        MarketPriceMapper.FiatSpec("CHF", "CHF", "فرانک سوئیس", "Swiss Franc", "🇨🇭", 0xFFEC4899, "CHF"),
        MarketPriceMapper.FiatSpec("CNY", "CNY", "یوان چین", "Chinese Yuan", "🇨🇳", 0xFFF59E0B, "CNY"),
        MarketPriceMapper.FiatSpec("AUD", "AUD", "دلار استرالیا", "Australian Dollar", "🇦🇺", 0xFF06B6D4, "AUD"),
        MarketPriceMapper.FiatSpec("JPY", "JPY", "ین ژاپن", "Japanese Yen", "🇯🇵", 0xFFFB7185, "JPY"),
        MarketPriceMapper.FiatSpec("SAR", "SAR", "ریال عربستان", "Saudi Riyal", "🇸🇦", 0xFF22C55E, "SAR"),
        MarketPriceMapper.FiatSpec("IQD", "IQD", "دینار عراق", "Iraqi Dinar", "🇮🇶", 0xFF84CC16, "IQD"),
        MarketPriceMapper.FiatSpec("AFN", "AFN", "افغانی افغانستان", "Afghan Afghani", "🇦🇫", 0xFFA855F7, "AFN")
    )

    fun computeUsdtMedianToman(
        wallexUsdtToman: Double?,
        bitpinUsdtToman: Double?,
        nobitexUsdtToman: Double?
    ): Double? {
        val candidates = listOfNotNull(
            wallexUsdtToman?.takeIf { it > 1_000.0 }?.let {
                MarketPriceMapper.PriceCandidate("Wallex", it, isPrimary = true)
            },
            bitpinUsdtToman?.takeIf { it > 1_000.0 }?.let {
                MarketPriceMapper.PriceCandidate("Bitpin", it, isPrimary = false)
            },
            nobitexUsdtToman?.takeIf { it > 1_000.0 }?.let {
                MarketPriceMapper.PriceCandidate("Nobitex", it, isPrimary = false)
            }
        )
        return MarketValidationHelpers.validateCrossSourcePrices(
            candidates = candidates,
            thresholdPct = MarketValidationConfig.effectiveCryptoDisagreementThresholdPct()
        )?.price
    }

    fun resolveFreeMarketUsd(
        wallexUsdt: MarketPriceMapper.ExchangeQuote?,
        bitpinUsdt: MarketPriceMapper.ExchangeQuote?,
        nobitexUsdtToman: Double?,
        usdtSpark: List<Double>,
        lastKnownUsdToman: Double?,
        nowMillis: Long = System.currentTimeMillis(),
        nobitexTimestampMillis: Long = 0L,
        cachedUsdTimestampMillis: Long = 0L,
        wallexFailed: Boolean = false,
        bitpinFailed: Boolean = false,
        nobitexFailed: Boolean = false
    ): MarketPriceMapper.ResolvedUsdRate {
        val wallexValidPrice = wallexUsdt?.priceToman?.takeIf { it.isFinite() && it > 1_000.0 }
        val bitpinValidPrice = bitpinUsdt?.priceToman?.takeIf { it.isFinite() && it > 1_000.0 }
        val nobitexValidPrice = nobitexUsdtToman?.takeIf { it.isFinite() && it > 1_000.0 }

        val usdtCandidates = buildList {
            when {
                wallexValidPrice != null -> add(
                    MarketPriceMapper.PriceCandidate(
                        sourceName = "Wallex",
                        price = wallexValidPrice,
                        isPrimary = true,
                        timestampMillis = wallexUsdt.timestampMillis.coerceAtLeast(0L),
                        changePct = wallexUsdt.changePct
                    )
                )
                wallexUsdt?.priceToman != null -> add(
                    MarketPriceMapper.PriceCandidate(
                        sourceName = "Wallex",
                        price = wallexUsdt.priceToman,
                        isPrimary = false,
                        timestampMillis = wallexUsdt.timestampMillis.coerceAtLeast(0L),
                        unavailabilityReason = CandidateExclusionReason.INVALID
                    )
                )
                else -> add(
                    MarketPriceMapper.PriceCandidate(
                        sourceName = "Wallex",
                        price = 0.0,
                        isPrimary = false,
                        unavailabilityReason = if (wallexFailed) {
                            CandidateExclusionReason.PROVIDER_FAILURE
                        } else {
                            CandidateExclusionReason.MISSING_DATA
                        }
                    )
                )
            }

            when {
                bitpinValidPrice != null -> add(
                    MarketPriceMapper.PriceCandidate(
                        sourceName = "Bitpin",
                        price = bitpinValidPrice,
                        isPrimary = wallexValidPrice == null,
                        timestampMillis = bitpinUsdt.timestampMillis.coerceAtLeast(0L),
                        changePct = bitpinUsdt.changePct
                    )
                )
                bitpinUsdt?.priceToman != null -> add(
                    MarketPriceMapper.PriceCandidate(
                        sourceName = "Bitpin",
                        price = bitpinUsdt.priceToman,
                        isPrimary = false,
                        timestampMillis = bitpinUsdt.timestampMillis.coerceAtLeast(0L),
                        unavailabilityReason = CandidateExclusionReason.INVALID
                    )
                )
                else -> add(
                    MarketPriceMapper.PriceCandidate(
                        sourceName = "Bitpin",
                        price = 0.0,
                        isPrimary = false,
                        unavailabilityReason = if (bitpinFailed) {
                            CandidateExclusionReason.PROVIDER_FAILURE
                        } else {
                            CandidateExclusionReason.MISSING_DATA
                        }
                    )
                )
            }

            when {
                nobitexValidPrice != null -> add(
                    MarketPriceMapper.PriceCandidate(
                        sourceName = "Nobitex",
                        price = nobitexValidPrice,
                        isPrimary = wallexValidPrice == null && bitpinValidPrice == null,
                        timestampMillis = nobitexTimestampMillis.coerceAtLeast(0L)
                    )
                )
                nobitexUsdtToman != null -> add(
                    MarketPriceMapper.PriceCandidate(
                        sourceName = "Nobitex",
                        price = nobitexUsdtToman,
                        isPrimary = false,
                        timestampMillis = nobitexTimestampMillis.coerceAtLeast(0L),
                        unavailabilityReason = CandidateExclusionReason.INVALID
                    )
                )
                else -> add(
                    MarketPriceMapper.PriceCandidate(
                        sourceName = "Nobitex",
                        price = 0.0,
                        isPrimary = false,
                        unavailabilityReason = if (nobitexFailed) {
                            CandidateExclusionReason.PROVIDER_FAILURE
                        } else {
                            CandidateExclusionReason.MISSING_DATA
                        }
                    )
                )
            }
        }

        val usdtConsensus = MarketValidationHelpers.validateCrossSourcePrices(
            candidates = usdtCandidates,
            thresholdPct = MarketValidationConfig.effectiveCryptoDisagreementThresholdPct(),
            nowMillis = nowMillis,
            staleMaxAgeMillis = MarketValidationConfig.effectiveCryptoLiveMaxAgeMillis()
        )

        val anchorUsd = lastKnownUsdToman?.takeIf { it.isFinite() && it > 1_000.0 }
            ?: MarketPriceMapper.DEFAULT_OFFLINE_USD_TOMAN

        val usdtToman = usdtConsensus?.price ?: anchorUsd
        val usdtChangePct = wallexUsdt?.changePct?.takeIf { abs(it) > 0.001 }
            ?: bitpinUsdt?.changePct?.takeIf { abs(it) > 0.001 }
            ?: MarketValidationHelpers.computeSeriesChangePct(usdtSpark)
            ?: 0.0

        val usdtTs = if (usdtConsensus != null) {
            usdtConsensus.sourceTimestampMillis
        } else {
            cachedUsdTimestampMillis.coerceAtLeast(0L)
        }

        val usdtFreshness = when {
            usdtConsensus != null -> MarketValidationHelpers.deriveFreshness(
                category = AssetCategory.CRYPTO,
                fetchedThisRefresh = true,
                hasUsableValue = true,
                isCachedSource = false,
                sourceTimestampMillis = usdtTs,
                nowMillis = nowMillis
            )
            lastKnownUsdToman != null && lastKnownUsdToman > 1_000.0 -> DataFreshness.CACHED
            else -> DataFreshness.UNAVAILABLE
        }

        val usdtSourceLabel = when {
            usdtConsensus != null -> usdtConsensus.sourceAttributionLabel
            lastKnownUsdToman != null && lastKnownUsdToman > 1_000.0 -> "Cached USD Anchor"
            else -> "Offline Reference"
        }

        val usdToman: Double
        val basis: TomanRateBasis
        val sourceLabel: String
        val usdFreshness: DataFreshness
        val usdTs: Long
        var usdDisputed = false
        var usdSingleSource = false
        val usdIsCalculated: Boolean
        val usdCandidates: List<SourceCandidateRecord>

        when {
            usdtConsensus != null -> {
                usdToman = usdtConsensus.price
                basis = TomanRateBasis.USDT_FREE_MARKET_MEDIAN
                sourceLabel = if (usdtConsensus.isCalculated) {
                    "${usdtConsensus.sourceAttributionLabel} (Free)"
                } else {
                    "${usdtConsensus.sourceAttributionLabel} (USDT Free)"
                }
                usdTs = usdtConsensus.sourceTimestampMillis
                usdFreshness = MarketValidationHelpers.deriveFreshness(
                    category = AssetCategory.FIAT,
                    fetchedThisRefresh = true,
                    hasUsableValue = true,
                    isCachedSource = false,
                    sourceTimestampMillis = usdTs,
                    nowMillis = nowMillis
                )
                usdDisputed = usdtConsensus.disputed
                usdSingleSource = usdtConsensus.singleSource
                usdIsCalculated = usdtConsensus.isCalculated
                usdCandidates = usdtConsensus.candidateRecords
            }
            lastKnownUsdToman != null && lastKnownUsdToman > 1_000.0 -> {
                usdToman = lastKnownUsdToman
                basis = TomanRateBasis.CACHED_USD_ANCHOR
                sourceLabel = "Cached USD Anchor"
                usdTs = cachedUsdTimestampMillis.coerceAtLeast(0L)
                usdFreshness = DataFreshness.CACHED
                usdSingleSource = true
                usdIsCalculated = false
                usdCandidates = buildList {
                    usdtCandidates.forEach { cand ->
                        add(
                            SourceCandidateRecord(
                                sourceName = cand.sourceName,
                                priceToman = cand.price.takeIf { it.isFinite() && it > 0.0 },
                                rawPrice = cand.price.takeIf { it.isFinite() && it > 0.0 },
                                sourceTimestampMillis = cand.timestampMillis.coerceAtLeast(0L),
                                sourceTimestampRaw = cand.rawTimestamp,
                                isPrimary = false,
                                status = CandidateStatus.REJECTED,
                                exclusionReason = cand.unavailabilityReason ?: CandidateExclusionReason.MISSING_DATA
                            )
                        )
                    }
                    add(
                        SourceCandidateRecord(
                            sourceName = "Cached USD Anchor",
                            priceToman = lastKnownUsdToman,
                            rawPrice = lastKnownUsdToman,
                            sourceTimestampMillis = usdTs,
                            isPrimary = true,
                            status = CandidateStatus.INCLUDED,
                            exclusionReason = null
                        )
                    )
                }
            }
            else -> {
                usdToman = MarketPriceMapper.DEFAULT_OFFLINE_USD_TOMAN
                basis = TomanRateBasis.OFFLINE_REFERENCE
                sourceLabel = "Offline Reference"
                usdTs = 0L
                usdFreshness = DataFreshness.UNAVAILABLE
                usdSingleSource = true
                usdIsCalculated = false
                usdCandidates = usdtCandidates.map { cand ->
                    SourceCandidateRecord(
                        sourceName = cand.sourceName,
                        priceToman = null,
                        rawPrice = null,
                        sourceTimestampMillis = 0L,
                        isPrimary = false,
                        status = CandidateStatus.REJECTED,
                        exclusionReason = cand.unavailabilityReason ?: CandidateExclusionReason.MISSING_DATA
                    )
                }
            }
        }

        val usdChangePct = usdtChangePct
        val usdChangeToman = usdToman * usdChangePct / 100.0

        return MarketPriceMapper.ResolvedUsdRate(
            usdToman = usdToman,
            usdtToman = usdtToman,
            usdChangePct = usdChangePct,
            usdChangeToman = usdChangeToman,
            usdtChangePct = usdtChangePct,
            rateBasis = basis,
            usdSourceLabel = sourceLabel,
            usdFreshness = usdFreshness,
            usdtFreshness = usdtFreshness,
            usdSourceTimestampMillis = usdTs,
            usdtSourceTimestampMillis = usdtTs,
            usdDisputed = usdDisputed,
            usdSingleSource = usdSingleSource,
            usdtDisputed = usdtConsensus?.disputed ?: false,
            usdtSingleSource = usdtConsensus?.singleSource ?: (basis != TomanRateBasis.OFFLINE_REFERENCE),
            usdIsCalculated = usdIsCalculated,
            usdtIsCalculated = usdtConsensus?.isCalculated == true,
            usdtSourceLabel = usdtSourceLabel,
            usdCandidates = usdCandidates,
            usdtCandidates = usdtConsensus?.candidateRecords.orEmpty()
        )
    }

    /**
     * A fiat row derived from the dollar (owner exception 2026-12-06, see [ForeignFxCrossRateService]):
     * `USD (Toman) / unitsPerUsd`, per one unit. `null` when the table has no usable rate for the
     * currency (missing, broken, or an implausible day-over-day jump); the caller then keeps the cached row.
     *
     * - Freshness: the stalest of the dollar's and the cross rate's ([FiatCrossRates.MAX_FRESH_RATE_AGE_MILLIS]);
     *   a dollar that is itself cached makes the row cached.
     * - Timestamp: the dollar's (the moving part); the cross-rate candidate carries its published day.
     * - Change: the dollar's change combined with the currency's move against the dollar.
     * - Sparkline: the dollar's real free-market USDT curve scaled to this price (the cross rate is a daily value).
     */
    fun mapDerivedFiat(
        spec: MarketPriceMapper.FiatSpec,
        resolvedUsd: MarketPriceMapper.ResolvedUsdRate,
        table: FxRateTable,
        usdSpark: List<Double>,
        nowMillis: Long,
        /** When the dollar price was fetched (the cached anchor's own time when USD is cached). */
        usdFetchedAtMillis: Long = nowMillis
    ): MarketAsset? {
        if (resolvedUsd.rateBasis == TomanRateBasis.OFFLINE_REFERENCE) return null
        val code = spec.fxCode.ifBlank { spec.symbol }.uppercase(java.util.Locale.US)
        val rate = table.unitsPerUsd[code] ?: return null
        val prevRate = table.previous?.unitsPerUsd?.get(code)
        if (!FiatCrossRates.isPlausibleMove(rate, prevRate)) return null
        val units = FiatCrossRates.quoteUnitsFor(code)
        val price = FiatCrossRates.derivedToman(resolvedUsd.usdToman, rate, units) ?: return null
        val changePct = FiatCrossRates.combinedChangePct(resolvedUsd.usdChangePct, rate, prevRate)
        val changeToman = price - price / (1.0 + changePct / 100.0)
        val rateAge = nowMillis - table.dateMillis
        val crossFreshness = if (table.dateMillis > 0L && rateAge <= FiatCrossRates.MAX_FRESH_RATE_AGE_MILLIS) {
            DataFreshness.LIVE
        } else {
            DataFreshness.DELAYED
        }
        val freshness = DataFreshness.stalest(resolvedUsd.usdFreshness, crossFreshness)
        val usdFetchMillis = usdFetchedAtMillis
        val fxRecord = SourceCandidateRecord(
            sourceName = table.providerId,
            priceToman = price,
            rawPrice = rate,
            sourceTimestampMillis = table.dateMillis,
            sourceTimestampRaw = table.date,
            fetchedAtMillis = table.fetchedAtMillis,
            isPrimary = true,
            status = CandidateStatus.INCLUDED,
            exclusionReason = null,
            detail = FiatCrossRates.encodeDetail(rate, prevRate, table.previous?.date)
        )
        val spark = if (resolvedUsd.rateBasis == TomanRateBasis.USDT_FREE_MARKET_MEDIAN) {
            MarketPriceMapper.scaleSeriesToCurrent(usdSpark, price)
        } else {
            emptyList()
        }
        return MarketAsset(
            id = spec.id,
            symbol = spec.symbol,
            nameFa = spec.nameFa,
            nameEn = spec.nameEn,
            category = AssetCategory.FIAT,
            badgeText = spec.badge,
            accentHex = spec.accentHex,
            priceToman = price,
            priceUsd = units / rate,
            change24hPercent = changePct,
            change24hToman = changeToman,
            high24hToman = null,
            low24hToman = null,
            sparkline = spark,
            sourceLabel = FiatCrossRates.DERIVED_SOURCE_LABEL,
            updatedAtMillis = usdFetchMillis,
            freshness = freshness,
            sourceTimestampMillis = resolvedUsd.usdSourceTimestampMillis,
            fetchedAtMillis = usdFetchMillis,
            disputed = resolvedUsd.usdDisputed,
            singleSource = resolvedUsd.usdSingleSource,
            isCalculatedPrice = true,
            candidates = listOf(fxRecord)
        )
    }
}
