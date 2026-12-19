package ir.thepoo7an.chand.data

import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.PortfolioHolding
import ir.thepoo7an.chand.ui.viewmodel.MarketViewModel

data class PortfolioHoldingValuation(
    val holding: PortfolioHolding,
    val asset: MarketAsset?,
    val unitPriceToman: Double,
    val totalValueToman: Double,
    val totalValueUsd: Double?,
    val change24hToman: Double?,
    val change24hPercent: Double?,
    val isPriced: Boolean,
    val costBasisToman: Double? = null,
    val profitLossToman: Double? = null,
    val profitLossPercent: Double? = null
)

data class PortfolioCategoryBreakdown(
    val category: AssetCategory,
    val totalToman: Double,
    val sharePercent: Double
)

data class PortfolioSummary(
    val items: List<PortfolioHoldingValuation>,
    val totalToman: Double,
    val totalUsd: Double?,
    val change24hToman: Double?,
    val change24hPercent: Double?,
    val hasCompleteChange24h: Boolean,
    val pricedCount: Int,
    val unpricedCount: Int,
    val categories: List<PortfolioCategoryBreakdown>,
    val totalCostBasisToman: Double? = null,
    val totalProfitLossToman: Double? = null,
    val totalProfitLossPercent: Double? = null,
    val costBasisCount: Int = 0
)

/**
 * Pure portfolio valuation engine computing live Toman/USD totals, 24h P&L, cost-basis P&L,
 * and category allocation from on-device [PortfolioHolding] records and current [MarketAsset] prices.
 */
object PortfolioValuation {

    fun evaluate(
        holdings: List<PortfolioHolding>,
        assets: List<MarketAsset>
    ): PortfolioSummary {
        if (holdings.isEmpty()) {
            return PortfolioSummary(
                items = emptyList(),
                totalToman = 0.0,
                totalUsd = null,
                change24hToman = null,
                change24hPercent = null,
                hasCompleteChange24h = false,
                pricedCount = 0,
                unpricedCount = 0,
                categories = emptyList()
            )
        }

        val assetsById = assets.associateBy { it.id }
        val usdToman = assetsById["USD"]?.priceToman?.takeIf { it.isFinite() && it > 0.0 }
            ?: assetsById["USDT"]?.priceToman?.takeIf { it.isFinite() && it > 0.0 }

        var totalToman = 0.0
        var pricedDeltaTotalToman = 0.0
        var pricedYesterdayBaseToman = 0.0
        var pricedWithChangeCount = 0
        var pricedCount = 0
        var unpricedCount = 0
        var costBasisSumToman = 0.0
        var costBasisValueSumToman = 0.0
        var costBasisCount = 0
        val categoryTotals = linkedMapOf<AssetCategory, Double>()

        val items = holdings.map { holding ->
            val quantity = holding.quantity.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            val avgBuy = holding.averageBuyPriceToman?.takeIf { it.isFinite() && it > 0.0 }
            if (holding.assetId == MarketViewModel.TOMAN_ASSET_ID) {
                val valueToman = quantity
                val valueUsd = usdToman?.let { valueToman / it }
                if (quantity > 0.0) {
                    pricedCount++
                    totalToman += valueToman
                    categoryTotals[AssetCategory.FIAT] =
                        (categoryTotals[AssetCategory.FIAT] ?: 0.0) + valueToman
                } else {
                    unpricedCount++
                }
                PortfolioHoldingValuation(
                    holding = holding,
                    asset = null,
                    unitPriceToman = 1.0,
                    totalValueToman = valueToman,
                    totalValueUsd = valueUsd,
                    change24hToman = 0.0,
                    change24hPercent = 0.0,
                    isPriced = quantity > 0.0
                )
            } else {
                val asset = assetsById[holding.assetId]
                val unitPrice = asset?.priceToman?.takeIf {
                    it.isFinite() && it > 0.0 && asset.freshness != DataFreshness.UNAVAILABLE
                }
                if (asset == null || unitPrice == null || quantity <= 0.0) {
                    unpricedCount++
                    PortfolioHoldingValuation(
                        holding = holding,
                        asset = asset,
                        unitPriceToman = unitPrice ?: 0.0,
                        totalValueToman = 0.0,
                        totalValueUsd = null,
                        change24hToman = null,
                        change24hPercent = null,
                        isPriced = false
                    )
                } else {
                    val valueToman = quantity * unitPrice
                    val valueUsd = usdToman?.let { valueToman / it }
                    val canUse24h = asset.isChange24hAvailable &&
                        asset.change24hToman.isFinite() &&
                        asset.change24hPercent.isFinite()
                    val itemDeltaToman = if (canUse24h) quantity * asset.change24hToman else null

                    val costBasis = avgBuy?.let { quantity * it }?.takeIf { it.isFinite() && it > 0.0 }
                    val pnlToman = costBasis?.let { valueToman - it }
                    val pnlPct = costBasis?.let { ((valueToman - it) / it) * 100.0 }
                        ?.takeIf { it.isFinite() }

                    if (costBasis != null) {
                        costBasisSumToman += costBasis
                        costBasisValueSumToman += valueToman
                        costBasisCount++
                    }

                    pricedCount++
                    totalToman += valueToman
                    categoryTotals[asset.category] =
                        (categoryTotals[asset.category] ?: 0.0) + valueToman

                    if (itemDeltaToman != null) {
                        val prevVal = valueToman - itemDeltaToman
                        if (prevVal > 0.0 && prevVal.isFinite()) {
                            pricedDeltaTotalToman += itemDeltaToman
                            pricedYesterdayBaseToman += prevVal
                            pricedWithChangeCount++
                        }
                    }

                    PortfolioHoldingValuation(
                        holding = holding,
                        asset = asset,
                        unitPriceToman = unitPrice,
                        totalValueToman = valueToman,
                        totalValueUsd = valueUsd,
                        change24hToman = itemDeltaToman,
                        change24hPercent = if (canUse24h) asset.change24hPercent else null,
                        isPriced = true,
                        costBasisToman = costBasis,
                        profitLossToman = pnlToman,
                        profitLossPercent = pnlPct
                    )
                }
            }
        }.sortedByDescending { it.totalValueToman }

        val totalUsd = if (totalToman > 0.0 && usdToman != null) totalToman / usdToman else null
        val aggregateChangeToman = if (pricedWithChangeCount > 0) pricedDeltaTotalToman else null
        val aggregateChangePercent = if (pricedWithChangeCount > 0 && pricedYesterdayBaseToman > 0.0) {
            (pricedDeltaTotalToman / pricedYesterdayBaseToman) * 100.0
        } else {
            null
        }
        val totalCostBasis = if (costBasisCount > 0 && costBasisSumToman > 0.0) costBasisSumToman else null
        val totalPnlToman = totalCostBasis?.let { costBasisValueSumToman - it }
        val totalPnlPercent = totalCostBasis?.let { ((costBasisValueSumToman - it) / it) * 100.0 }
            ?.takeIf { it.isFinite() }

        val categories = if (totalToman > 0.0) {
            categoryTotals.entries
                .map { (cat, sum) ->
                    PortfolioCategoryBreakdown(
                        category = cat,
                        totalToman = sum,
                        sharePercent = ((sum / totalToman) * 100.0).coerceIn(0.0, 100.0)
                    )
                }
                .sortedByDescending { it.totalToman }
        } else {
            emptyList()
        }

        return PortfolioSummary(
            items = items,
            totalToman = totalToman,
            totalUsd = totalUsd,
            change24hToman = aggregateChangeToman,
            change24hPercent = aggregateChangePercent,
            hasCompleteChange24h = pricedWithChangeCount > 0 && pricedWithChangeCount == pricedCount,
            pricedCount = pricedCount,
            unpricedCount = unpricedCount,
            categories = categories,
            totalCostBasisToman = totalCostBasis,
            totalProfitLossToman = totalPnlToman,
            totalProfitLossPercent = totalPnlPercent,
            costBasisCount = costBasisCount
        )
    }
}
