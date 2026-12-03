package ir.thepoo7an.chand.network

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.CandidateExclusionReason
import ir.thepoo7an.chand.model.CandidateStatus
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.SourceCandidateRecord

/**
 * Cryptocurrency price mapping (USDT cross-exchange median and non-USDT TMN/USDT consensus).
 *
 * For a non-USDT asset the Toman price and the dollar price are decided separately:
 * - Toman: Wallex TMN (primary), Bitpin IRT, Nobitex Rial ÷ 10, and Binance USDT × USDT/Toman when
 *   Binance answered. A dollar price derived from a Toman quote is never counted as a Toman input.
 * - Dollar: the USDT pairs of Nobitex, Bitpin, Wallex (and Binance when reachable), see
 *   [resolveCryptoUsd]. Binance is optional everywhere: the app works fully without it.
 */
internal object CryptoPriceMapper {

    val SUPPORTED_CRYPTOS: List<MarketPriceMapper.CryptoSpec> = listOf(
        MarketPriceMapper.CryptoSpec("USDT", "تتر", "Tether", "₮", 0xFF26A17B),
        MarketPriceMapper.CryptoSpec("BTC", "بیت‌کوین", "Bitcoin", "₿", 0xFFF7931A),
        MarketPriceMapper.CryptoSpec("ETH", "اتریوم", "Ethereum", "Ξ", 0xFF627EEA),
        MarketPriceMapper.CryptoSpec("TON", "تون‌کوین", "Toncoin", "◆", 0xFF0098EA),
        MarketPriceMapper.CryptoSpec("SOL", "سولانا", "Solana", "◎", 0xFF9945FF),
        MarketPriceMapper.CryptoSpec("BNB", "بایننس‌کوین", "BNB", "◈", 0xFFF3BA2F),
        MarketPriceMapper.CryptoSpec("XRP", "ریپل", "XRP", "✕", 0xFF38BDF8),
        MarketPriceMapper.CryptoSpec("DOGE", "دوج‌کوین", "Dogecoin", "Ð", 0xFFC2A633)
    )

    fun mapCryptoAsset(
        spec: MarketPriceMapper.CryptoSpec,
        usdtToman: Double,
        usdtChangePct: Double,
        wallex: MarketPriceMapper.ExchangeQuote?,
        bitpin: MarketPriceMapper.ExchangeQuote?,
        binance: MarketPriceMapper.ExchangeQuote?,
        nobitexUsdtToman: Double?,
        sparkInput: List<Double>,
        nowMillis: Long,
        usdtBasisFreshness: DataFreshness = DataFreshness.LIVE,
        usdtSourceTimestampMillis: Long = 0L,
        nobitexTimestampMillis: Long = 0L,
        wallexFailed: Boolean = false,
        bitpinFailed: Boolean = false,
        binanceFailed: Boolean = false,
        nobitexFailed: Boolean = false,
        usdtBasisSourceLabel: String = "",
        usdtBasisIsCalculated: Boolean = false,
        usdtBasisCandidates: List<SourceCandidateRecord> = emptyList(),
        /** Nobitex `/market/stats` quote for this asset (Toman and USDT sides), `null` when absent. */
        nobitex: MarketPriceMapper.ExchangeQuote? = null,
        nobitexStatsFailed: Boolean = false,
        /**
         * Each exchange's own USDT/Toman rate (`"Wallex"`, `"Bitpin"`, `"Nobitex"`), used only for the
         * last-resort calculated dollar price `ASSET/TMN ÷ USDT/TMN` of that same exchange.
         */
        usdtTomanBySource: Map<String, Double> = emptyMap()
    ): MarketAsset? {
        if (spec.id == "USDT") {
            val wallexValid = wallex?.priceToman?.takeIf { it.isFinite() && it > 1_000.0 }
            val bitpinValid = bitpin?.priceToman?.takeIf { it.isFinite() && it > 1_000.0 }
            val nobitexValid = nobitexUsdtToman?.takeIf { it.isFinite() && it > 1_000.0 }

            val usdtCandidates = buildList {
                when {
                    wallexValid != null -> add(
                        MarketPriceMapper.PriceCandidate(
                            sourceName = "Wallex",
                            price = wallexValid,
                            isPrimary = true,
                            timestampMillis = wallex.timestampMillis.coerceAtLeast(0L),
                            changePct = wallex.changePct,
                            highToman = wallex.highToman,
                            lowToman = wallex.lowToman
                        )
                    )
                    wallex?.priceToman != null -> add(
                        MarketPriceMapper.PriceCandidate(
                            sourceName = "Wallex",
                            price = wallex.priceToman,
                            isPrimary = false,
                            timestampMillis = wallex.timestampMillis.coerceAtLeast(0L),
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
                    bitpinValid != null -> add(
                        MarketPriceMapper.PriceCandidate(
                            sourceName = "Bitpin",
                            price = bitpinValid,
                            isPrimary = wallexValid == null,
                            timestampMillis = bitpin.timestampMillis.coerceAtLeast(0L),
                            changePct = bitpin.changePct,
                            highToman = bitpin.highToman,
                            lowToman = bitpin.lowToman
                        )
                    )
                    bitpin?.priceToman != null -> add(
                        MarketPriceMapper.PriceCandidate(
                            sourceName = "Bitpin",
                            price = bitpin.priceToman,
                            isPrimary = false,
                            timestampMillis = bitpin.timestampMillis.coerceAtLeast(0L),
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
                    nobitexValid != null -> add(
                        MarketPriceMapper.PriceCandidate(
                            sourceName = "Nobitex",
                            price = nobitexValid,
                            isPrimary = wallexValid == null && bitpinValid == null,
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

            val consensus = MarketValidationHelpers.validateCrossSourcePrices(
                candidates = usdtCandidates,
                thresholdPct = MarketValidationConfig.effectiveCryptoDisagreementThresholdPct(),
                nowMillis = nowMillis,
                staleMaxAgeMillis = MarketValidationConfig.effectiveCryptoLiveMaxAgeMillis()
            )

            val priceToman = consensus?.price ?: usdtToman.takeIf { it.isFinite() && it > 0.0 } ?: return null
            val changePct = usdtChangePct
            val changeToman = priceToman * (changePct / 100.0)
            val source = consensus?.sourceAttributionLabel
                ?: usdtBasisSourceLabel.ifBlank { "Cached" }
            val isCalculatedPrice = consensus?.isCalculated ?: usdtBasisIsCalculated
            val candidateRecords = consensus?.candidateRecords ?: usdtBasisCandidates

            val sourceTs = consensus?.sourceTimestampMillis ?: usdtSourceTimestampMillis.coerceAtLeast(0L)
            val directFreshness = if (consensus != null) {
                MarketValidationHelpers.deriveFreshness(
                    category = AssetCategory.CRYPTO,
                    fetchedThisRefresh = true,
                    hasUsableValue = true,
                    isCachedSource = false,
                    sourceTimestampMillis = sourceTs,
                    nowMillis = nowMillis
                )
            } else {
                usdtBasisFreshness
            }
            val freshness = DataFreshness.stalest(directFreshness, usdtBasisFreshness)

            val spark = if (sparkInput.size >= 4) {
                MarketValidationHelpers.scaleSeriesToCurrent(sparkInput, priceToman)
            } else {
                emptyList()
            }

            return MarketAsset(
                id = spec.id,
                symbol = spec.id,
                nameFa = spec.nameFa,
                nameEn = spec.nameEn,
                category = AssetCategory.CRYPTO,
                badgeText = spec.badge,
                accentHex = spec.accentHex,
                priceToman = priceToman,
                priceUsd = 1.0,
                change24hPercent = changePct,
                change24hToman = changeToman,
                high24hToman = consensus?.selectedCandidate?.highToman,
                low24hToman = consensus?.selectedCandidate?.lowToman,
                sparkline = spark,
                sourceLabel = source,
                updatedAtMillis = nowMillis,
                freshness = freshness,
                sourceTimestampMillis = sourceTs,
                fetchedAtMillis = nowMillis,
                disputed = consensus?.disputed == true,
                singleSource = consensus?.singleSource ?: true,
                isCalculatedPrice = isCalculatedPrice,
                candidates = candidateRecords
            )
        }

        val usdResolution = resolveCryptoUsd(
            nobitex = nobitex,
            bitpin = bitpin,
            wallex = wallex,
            binance = binance,
            usdtTomanBySource = usdtTomanBySource,
            nowMillis = nowMillis
        )
        val priceUsd = usdResolution?.priceUsd
        val wallexValid = wallex?.priceToman?.takeIf { it.isFinite() && it > 0.0 }
        val bitpinValid = bitpin?.priceToman?.takeIf { it.isFinite() && it > 0.0 }
        val nobitexValid = nobitex?.priceToman?.takeIf { it.isFinite() && it > 0.0 }
        val binanceValidUsd = binance?.priceUsd?.takeIf { it.isFinite() && it > 0.0 }
        val safeUsdtTs = usdtSourceTimestampMillis.coerceAtLeast(0L)

        val candidates = buildList {
            when {
                wallexValid != null -> add(
                    MarketPriceMapper.PriceCandidate(
                        sourceName = "Wallex",
                        price = wallexValid,
                        isPrimary = true,
                        timestampMillis = wallex.timestampMillis.coerceAtLeast(0L),
                        changePct = wallex.changePct,
                        highToman = wallex.highToman,
                        lowToman = wallex.lowToman
                    )
                )
                wallex?.priceToman != null -> add(
                    MarketPriceMapper.PriceCandidate(
                        sourceName = "Wallex",
                        price = wallex.priceToman,
                        isPrimary = false,
                        timestampMillis = wallex.timestampMillis.coerceAtLeast(0L),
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
                bitpinValid != null -> add(
                    MarketPriceMapper.PriceCandidate(
                        sourceName = "Bitpin",
                        price = bitpinValid,
                        isPrimary = wallexValid == null,
                        timestampMillis = bitpin.timestampMillis.coerceAtLeast(0L),
                        changePct = bitpin.changePct,
                        highToman = bitpin.highToman,
                        lowToman = bitpin.lowToman
                    )
                )
                bitpin?.priceToman != null -> add(
                    MarketPriceMapper.PriceCandidate(
                        sourceName = "Bitpin",
                        price = bitpin.priceToman,
                        isPrimary = false,
                        timestampMillis = bitpin.timestampMillis.coerceAtLeast(0L),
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

            // Nobitex's own Rial market (from /market/stats). Listed only when Nobitex was asked and either
            // answered for this asset or failed as a whole: an asset Nobitex does not list (TON) gets no row.
            when {
                nobitex != null && nobitexValid != null -> add(
                    MarketPriceMapper.PriceCandidate(
                        sourceName = "Nobitex",
                        price = nobitexValid,
                        isPrimary = wallexValid == null && bitpinValid == null,
                        timestampMillis = nobitex.timestampMillis.coerceAtLeast(0L),
                        changePct = nobitex.changePct,
                        highToman = nobitex.highToman,
                        lowToman = nobitex.lowToman
                    )
                )
                nobitexStatsFailed -> add(
                    MarketPriceMapper.PriceCandidate(
                        sourceName = "Nobitex",
                        price = 0.0,
                        isPrimary = false,
                        unavailabilityReason = CandidateExclusionReason.PROVIDER_FAILURE
                    )
                )
            }

            when {
                binanceValidUsd != null && usdtToman > 0.0 -> {
                    val binanceTs = binance.timestampMillis.coerceAtLeast(0L)
                    val combinedTs = if (binanceTs > 0L && safeUsdtTs > 0L) minOf(binanceTs, safeUsdtTs) else 0L
                    add(
                        MarketPriceMapper.PriceCandidate(
                            sourceName = "Binance",
                            price = binanceValidUsd * usdtToman,
                            isPrimary = wallexValid == null && bitpinValid == null && nobitexValid == null,
                            timestampMillis = combinedTs,
                            changePct = binance.changePct,
                            highToman = binance.highUsd?.takeIf { it > 0.0 }?.let { it * usdtToman },
                            lowToman = binance.lowUsd?.takeIf { it > 0.0 }?.let { it * usdtToman }
                        )
                    )
                }
                binance?.priceUsd != null -> add(
                    MarketPriceMapper.PriceCandidate(
                        sourceName = "Binance",
                        price = binance.priceUsd,
                        isPrimary = false,
                        timestampMillis = binance.timestampMillis.coerceAtLeast(0L),
                        unavailabilityReason = CandidateExclusionReason.INVALID
                    )
                )
                else -> add(
                    MarketPriceMapper.PriceCandidate(
                        sourceName = "Binance",
                        price = 0.0,
                        isPrimary = false,
                        unavailabilityReason = if (binanceFailed) {
                            CandidateExclusionReason.PROVIDER_FAILURE
                        } else {
                            CandidateExclusionReason.MISSING_DATA
                        }
                    )
                )
            }
        }

        val consensus = MarketValidationHelpers.validateCrossSourcePrices(
            candidates = candidates,
            thresholdPct = MarketValidationConfig.effectiveCryptoDisagreementThresholdPct(),
            nowMillis = nowMillis,
            staleMaxAgeMillis = MarketValidationConfig.effectiveCryptoLiveMaxAgeMillis()
        ) ?: return null

        val priceToman = consensus.price
        // The 24h change is the dollar (USDT-pair) change of the source the dollar price came from. The
        // Toman-side change also carries the USDT/Toman move, so it is never used as a stand-in: with no
        // USDT side the change is reported as unavailable instead.
        val usdChangePct = usdResolution?.changePct
        val changePct = usdChangePct ?: 0.0
        val changeToman = priceToman * (changePct / 100.0)

        val usesDerivedBinance = "Binance" in consensus.acceptedSources
        val directFreshness = MarketValidationHelpers.deriveFreshness(
            category = AssetCategory.CRYPTO,
            fetchedThisRefresh = true,
            hasUsableValue = true,
            isCachedSource = false,
            sourceTimestampMillis = consensus.sourceTimestampMillis,
            nowMillis = nowMillis
        )
        val freshness = if (usesDerivedBinance) {
            DataFreshness.stalest(directFreshness, usdtBasisFreshness)
        } else {
            directFreshness
        }

        val source = if (usesDerivedBinance && usdtBasisIsCalculated && !consensus.isCalculated && consensus.singleSource && usdtBasisSourceLabel.isNotBlank()) {
            "Binance * $usdtBasisSourceLabel"
        } else {
            consensus.sourceAttributionLabel
        }
        val isCalculatedPrice = consensus.isCalculated || (usesDerivedBinance && usdtBasisIsCalculated)
        val highToman = consensus.selectedCandidate.highToman?.takeIf { it > 0.0 }
        val lowToman = consensus.selectedCandidate.lowToman?.takeIf { it > 0.0 }

        val spark = if (sparkInput.size >= 4) {
            MarketValidationHelpers.scaleSeriesToCurrent(sparkInput, priceToman)
        } else {
            emptyList()
        }

        return MarketAsset(
            id = spec.id,
            symbol = spec.id,
            nameFa = spec.nameFa,
            nameEn = spec.nameEn,
            category = AssetCategory.CRYPTO,
            badgeText = spec.badge,
            accentHex = spec.accentHex,
            priceToman = priceToman,
            priceUsd = priceUsd,
            change24hPercent = changePct,
            change24hToman = changeToman,
            high24hToman = highToman,
            low24hToman = lowToman,
            sparkline = spark,
            sourceLabel = source,
            updatedAtMillis = nowMillis,
            freshness = freshness,
            sourceTimestampMillis = consensus.sourceTimestampMillis,
            fetchedAtMillis = nowMillis,
            disputed = consensus.disputed,
            singleSource = consensus.singleSource,
            isCalculatedPrice = isCalculatedPrice,
            candidates = consensus.candidateRecords,
            isChange24hAvailable = usdChangePct != null,
            change24hUsd = if (usdChangePct != null && priceUsd != null) priceUsd * usdChangePct / 100.0 else null,
            high24hUsd = usdResolution?.highUsd,
            low24hUsd = usdResolution?.lowUsd,
            usdPriceSourceLabel = usdResolution?.sourceLabel.orEmpty()
        )
    }

    /**
     * The dollar price of a crypto asset, decided independently of its Toman price.
     *
     * 1. **USDT pairs** (Nobitex, Bitpin, Wallex, plus Binance when it answered) go through the same
     *    cross-source rule as every other price ([MarketValidationHelpers.validateCrossSourcePrices] with
     *    `cryptoDisagreementThresholdPct`): one source is taken as is, two agreeing sources are averaged
     *    and two disagreeing ones fall back to the primary, three or more give the median of the inliers.
     *    The primary is the first available of Nobitex, Bitpin, Wallex, Binance.
     *    The 24h change and high/low are the USDT-side values of the selected source (or of the first
     *    accepted source that published them).
     * 2. Only when **no** USDT pair is available: each exchange's own `ASSET/TMN ÷ USDT/TMN`, through the
     *    same rule, labelled `Calculated USD (…)`. It carries no change and no high/low, because a Toman
     *    change would also contain the USDT/Toman move.
     *
     * `null` when neither path produced a price.
     */
    internal fun resolveCryptoUsd(
        nobitex: MarketPriceMapper.ExchangeQuote?,
        bitpin: MarketPriceMapper.ExchangeQuote?,
        wallex: MarketPriceMapper.ExchangeQuote?,
        binance: MarketPriceMapper.ExchangeQuote?,
        usdtTomanBySource: Map<String, Double>,
        nowMillis: Long
    ): CryptoUsdResolution? {
        val bySource = linkedMapOf(
            "Nobitex" to nobitex,
            "Bitpin" to bitpin,
            "Wallex" to wallex,
            "Binance" to binance
        )
        val direct = bySource.entries.mapNotNull { (name, quote) ->
            val q = quote ?: return@mapNotNull null
            val usd = q.priceUsd?.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
            Triple(name, q, usd)
        }
        if (direct.isNotEmpty()) {
            val consensus = MarketValidationHelpers.validateCrossSourcePrices(
                candidates = direct.mapIndexed { index, (name, quote, usd) ->
                    MarketPriceMapper.PriceCandidate(
                        sourceName = name,
                        price = usd,
                        isPrimary = index == 0,
                        timestampMillis = quote.timestampMillis.coerceAtLeast(0L)
                    )
                },
                thresholdPct = MarketValidationConfig.effectiveCryptoDisagreementThresholdPct(),
                nowMillis = nowMillis,
                staleMaxAgeMillis = MarketValidationConfig.effectiveCryptoLiveMaxAgeMillis()
            )
            if (consensus != null) {
                val ordered = listOf(consensus.selectedCandidate.sourceName) +
                    consensus.acceptedSources.filter { it != consensus.selectedCandidate.sourceName }
                val changeSource = ordered.firstOrNull { name -> bySource[name]?.usdSideChangePct() != null }
                val rangeSource = ordered.firstOrNull { name ->
                    val q = bySource[name]
                    (q?.highUsd ?: 0.0) > 0.0 && (q?.lowUsd ?: 0.0) > 0.0
                }
                val rangeQuote = rangeSource?.let { bySource[it] }
                return CryptoUsdResolution(
                    priceUsd = consensus.price,
                    changePct = changeSource?.let { bySource[it]?.usdSideChangePct() },
                    highUsd = rangeQuote?.highUsd?.let { maxOf(it, consensus.price) },
                    lowUsd = rangeQuote?.lowUsd?.let { minOf(it, consensus.price) },
                    sourceLabel = consensus.sourceAttributionLabel,
                    isCalculated = consensus.isCalculated,
                    isDerivedFromToman = false,
                    disputed = consensus.disputed
                )
            }
        }

        val derived = listOf("Nobitex" to nobitex, "Bitpin" to bitpin, "Wallex" to wallex).mapNotNull { (name, quote) ->
            val q = quote ?: return@mapNotNull null
            val toman = q.priceToman?.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
            val usdtToman = usdtTomanBySource[name]?.takeIf { it.isFinite() && it > 1_000.0 } ?: return@mapNotNull null
            Triple(name, q, toman / usdtToman)
        }
        if (derived.isEmpty()) return null
        val derivedConsensus = MarketValidationHelpers.validateCrossSourcePrices(
            candidates = derived.mapIndexed { index, (name, quote, usd) ->
                MarketPriceMapper.PriceCandidate(
                    sourceName = name,
                    price = usd,
                    isPrimary = index == 0,
                    timestampMillis = quote.timestampMillis.coerceAtLeast(0L)
                )
            },
            thresholdPct = MarketValidationConfig.effectiveCryptoDisagreementThresholdPct(),
            nowMillis = nowMillis,
            staleMaxAgeMillis = MarketValidationConfig.effectiveCryptoLiveMaxAgeMillis()
        ) ?: return null
        return CryptoUsdResolution(
            priceUsd = derivedConsensus.price,
            changePct = null,
            highUsd = null,
            lowUsd = null,
            sourceLabel = "$CALCULATED_USD_LABEL_PREFIX${derivedConsensus.acceptedSources.joinToString("+")})",
            isCalculated = true,
            isDerivedFromToman = true,
            disputed = derivedConsensus.disputed
        )
    }

    /** Prefix of the attribution of a dollar price derived as `ASSET/TMN ÷ USDT/TMN`. */
    const val CALCULATED_USD_LABEL_PREFIX = "Calculated USD ("

    /** How [resolveCryptoUsd] arrived at a crypto asset's dollar price. */
    internal data class CryptoUsdResolution(
        val priceUsd: Double,
        /** USDT-side 24h change in percent; `null` = not available (never the Toman-side change). */
        val changePct: Double?,
        val highUsd: Double?,
        val lowUsd: Double?,
        val sourceLabel: String,
        val isCalculated: Boolean,
        /** `true` for the last-resort `ASSET/TMN ÷ USDT/TMN` price. */
        val isDerivedFromToman: Boolean,
        val disputed: Boolean
    )

    /** The USDT-pair 24h change: published explicitly, or the only change a USD-only quote carries. */
    private fun MarketPriceMapper.ExchangeQuote.usdSideChangePct(): Double? =
        usdChangePct?.takeIf { it.isFinite() }
            ?: changePct.takeIf { priceToman == null && priceUsd != null && it.isFinite() }

    /**
     * The row kept for a crypto asset no provider priced in this refresh (TON when Binance is unreachable:
     * no Iranian exchange lists a live TON market). The last valid price is shown as `CACHED` when the
     * snapshot has one; otherwise the row is `UNAVAILABLE` with a zero price, which the feed, the detail
     * sheet and the widgets already render as "—". The asset never silently disappears from the list.
     */
    fun unavailableCryptoAsset(
        spec: MarketPriceMapper.CryptoSpec,
        cached: MarketAsset?,
        nowMillis: Long,
        failedSources: List<String> = emptyList()
    ): MarketAsset {
        val records = failedSources.map { name ->
            SourceCandidateRecord(
                sourceName = name,
                priceToman = null,
                rawPrice = null,
                sourceTimestampMillis = 0L,
                fetchedAtMillis = 0L,
                isPrimary = false,
                status = CandidateStatus.REJECTED,
                exclusionReason = CandidateExclusionReason.PROVIDER_FAILURE
            )
        }
        val usableCached = cached
            ?.takeIf { it.category == AssetCategory.CRYPTO && it.priceToman.isFinite() && it.priceToman > 0.0 }
            ?.takeIf { it.freshness != DataFreshness.UNAVAILABLE }
        if (usableCached != null) {
            return usableCached.copy(freshness = DataFreshness.CACHED)
        }
        return MarketAsset(
            id = spec.id,
            symbol = spec.id,
            nameFa = spec.nameFa,
            nameEn = spec.nameEn,
            category = AssetCategory.CRYPTO,
            badgeText = spec.badge,
            accentHex = spec.accentHex,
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
            isCalculatedPrice = false,
            candidates = records,
            isChange24hAvailable = false
        )
    }

}

