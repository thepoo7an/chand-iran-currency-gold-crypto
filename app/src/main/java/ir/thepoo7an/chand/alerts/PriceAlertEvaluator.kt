package ir.thepoo7an.chand.alerts

import ir.thepoo7an.chand.data.SpreadSamplePolicy
import ir.thepoo7an.chand.model.AlertEvaluationOutcome
import ir.thepoo7an.chand.model.AlertRuleType
import ir.thepoo7an.chand.model.AlertTriggerMatch
import ir.thepoo7an.chand.model.DataFreshness
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.PriceAlert
import kotlin.math.abs

/**
 * Pure threshold evaluator implementing once-per-crossing hysteresis across three rule modes:
 * - [AlertRuleType.PRICE_BOUNDS]: fires when price reaches/crosses an upper or lower Toman target.
 * - [AlertRuleType.CHANGE_PERCENT_24H]: fires when live 24h percentage change reaches `+/- threshold%`.
 * - [AlertRuleType.USDT_USD_SPREAD]: fires when live free-market USD vs. USDT spread reaches `+/- threshold%`.
 * - [AlertRuleType.PROFIT_LOSS_PERCENT]: fires when the position is `+/- threshold%` away from the average buy
 *   price of that asset ([averageBuyPrices]); without a recorded cost basis it stays armed and silent.
 *
 * Skips UNAVAILABLE, CACHED, or non-finite quotes without losing armed state.
 */
object PriceAlertEvaluator {

    fun evaluate(
        alerts: List<PriceAlert>,
        assets: List<MarketAsset>,
        nowMillis: Long = System.currentTimeMillis(),
        /**
         * Average buy price per asset, weighted by quantity, from the user's holdings. An asset that is missing
         * here simply cannot fire a [AlertRuleType.PROFIT_LOSS_PERCENT] alert.
         */
        averageBuyPrices: Map<String, Double> = emptyMap()
    ): AlertEvaluationOutcome {
        if (alerts.isEmpty() || assets.isEmpty()) {
            return AlertEvaluationOutcome(updatedAlerts = alerts, triggeredMatches = emptyList())
        }

        val assetsById = assets.associateBy { it.id }
        val updated = ArrayList<PriceAlert>(alerts.size)
        val matches = mutableListOf<AlertTriggerMatch>()

        for (alert in alerts) {
            if (!alert.isEnabled || !alert.hasValidBounds) {
                updated.add(alert)
                continue
            }

            when (alert.ruleType) {
                AlertRuleType.PRICE_BOUNDS -> evaluatePriceBounds(
                    alert = alert,
                    asset = assetsById[alert.assetId],
                    nowMillis = nowMillis,
                    updated = updated,
                    matches = matches
                )
                AlertRuleType.CHANGE_PERCENT_24H -> evaluateChangePercent24h(
                    alert = alert,
                    asset = assetsById[alert.assetId],
                    nowMillis = nowMillis,
                    updated = updated,
                    matches = matches
                )
                AlertRuleType.USDT_USD_SPREAD -> evaluateUsdUsdtSpread(
                    alert = alert,
                    usd = assetsById[SpreadSamplePolicy.USD_ID],
                    usdt = assetsById[SpreadSamplePolicy.USDT_ID],
                    nowMillis = nowMillis,
                    updated = updated,
                    matches = matches
                )
                AlertRuleType.PROFIT_LOSS_PERCENT -> evaluateProfitLoss(
                    alert = alert,
                    asset = assetsById[alert.assetId],
                    averageBuyPriceToman = averageBuyPrices[alert.assetId],
                    nowMillis = nowMillis,
                    updated = updated,
                    matches = matches
                )
            }
        }

        return AlertEvaluationOutcome(
            updatedAlerts = updated,
            triggeredMatches = matches
        )
    }

    private fun evaluatePriceBounds(
        alert: PriceAlert,
        asset: MarketAsset?,
        nowMillis: Long,
        updated: MutableList<PriceAlert>,
        matches: MutableList<AlertTriggerMatch>
    ) {
        if (asset == null ||
            asset.freshness == DataFreshness.UNAVAILABLE ||
            !asset.priceToman.isFinite() ||
            asset.priceToman <= 0.0
        ) {
            updated.add(alert)
            return
        }

        val price = asset.priceToman
        val upper = alert.upperBoundToman?.takeIf { it.isFinite() && it > 0.0 }
        val lower = alert.lowerBoundToman?.takeIf { it.isFinite() && it > 0.0 }

        var nextTriggeredUpper = alert.triggeredUpper
        var nextTriggeredLower = alert.triggeredLower
        var firedUpper = false
        var firedLower = false

        if (upper != null) {
            if (price >= upper) {
                if (!alert.triggeredUpper) {
                    firedUpper = true
                    nextTriggeredUpper = true
                }
            } else {
                nextTriggeredUpper = false
            }
        }

        if (lower != null) {
            if (price <= lower) {
                if (!alert.triggeredLower) {
                    firedLower = true
                    nextTriggeredLower = true
                }
            } else {
                nextTriggeredLower = false
            }
        }

        val nextAlert = alert.copy(
            triggeredUpper = nextTriggeredUpper,
            triggeredLower = nextTriggeredLower,
            lastTriggeredAtMillis = if (firedUpper || firedLower) nowMillis else alert.lastTriggeredAtMillis
        )
        updated.add(nextAlert)

        if (firedUpper || firedLower) {
            matches.add(
                AlertTriggerMatch(
                    alert = nextAlert,
                    matchedUpper = firedUpper,
                    matchedLower = firedLower,
                    currentPriceToman = price
                )
            )
        }
    }

    private fun evaluateChangePercent24h(
        alert: PriceAlert,
        asset: MarketAsset?,
        nowMillis: Long,
        updated: MutableList<PriceAlert>,
        matches: MutableList<AlertTriggerMatch>
    ) {
        val threshold = alert.changePercentThreshold?.takeIf { it.isFinite() && it > 0.0 }
        if (threshold == null ||
            asset == null ||
            asset.freshness == DataFreshness.UNAVAILABLE ||
            asset.freshness == DataFreshness.CACHED ||
            !asset.isChange24hAvailable ||
            !asset.change24hPercent.isFinite() ||
            !asset.hasUsablePrimaryPrice
        ) {
            updated.add(alert)
            return
        }

        val changePct = asset.change24hPercent
        val (nextTriggeredUpper, nextTriggeredLower, firedUpper, firedLower) = evaluateSignedThreshold(
            value = changePct,
            threshold = threshold,
            wasTriggeredUpper = alert.triggeredUpper,
            wasTriggeredLower = alert.triggeredLower
        )

        val nextAlert = alert.copy(
            triggeredUpper = nextTriggeredUpper,
            triggeredLower = nextTriggeredLower,
            lastTriggeredAtMillis = if (firedUpper || firedLower) nowMillis else alert.lastTriggeredAtMillis
        )
        updated.add(nextAlert)

        if (firedUpper || firedLower) {
            matches.add(
                AlertTriggerMatch(
                    alert = nextAlert,
                    matchedUpper = firedUpper,
                    matchedLower = firedLower,
                    currentPriceToman = asset.primaryPriceValue,
                    matchedValuePercent = changePct
                )
            )
        }
    }

    private fun evaluateUsdUsdtSpread(
        alert: PriceAlert,
        usd: MarketAsset?,
        usdt: MarketAsset?,
        nowMillis: Long,
        updated: MutableList<PriceAlert>,
        matches: MutableList<AlertTriggerMatch>
    ) {
        val threshold = alert.spreadPercentThreshold?.takeIf { it.isFinite() && it > 0.0 }
        if (threshold == null ||
            usd == null ||
            usdt == null ||
            !isSpreadQuoteUsable(usd) ||
            !isSpreadQuoteUsable(usdt) ||
            usd.isCalculatedPrice
        ) {
            updated.add(alert)
            return
        }

        val spreadPct = (usd.priceToman - usdt.priceToman) / usdt.priceToman * 100.0
        if (!spreadPct.isFinite() || abs(spreadPct) > SpreadSamplePolicy.MAX_ABS_SPREAD_PERCENT) {
            updated.add(alert)
            return
        }

        val (nextTriggeredUpper, nextTriggeredLower, firedUpper, firedLower) = evaluateSignedThreshold(
            value = spreadPct,
            threshold = threshold,
            wasTriggeredUpper = alert.triggeredUpper,
            wasTriggeredLower = alert.triggeredLower
        )

        val nextAlert = alert.copy(
            triggeredUpper = nextTriggeredUpper,
            triggeredLower = nextTriggeredLower,
            lastTriggeredAtMillis = if (firedUpper || firedLower) nowMillis else alert.lastTriggeredAtMillis
        )
        updated.add(nextAlert)

        if (firedUpper || firedLower) {
            matches.add(
                AlertTriggerMatch(
                    alert = nextAlert,
                    matchedUpper = firedUpper,
                    matchedLower = firedLower,
                    currentPriceToman = usd.priceToman - usdt.priceToman,
                    matchedValuePercent = spreadPct
                )
            )
        }
    }

    /**
     * Fires when (price - average buy) / average buy reaches `+/- threshold%`. The upper side is profit and the
     * lower side is loss, with the same once-per-crossing hysteresis as the other percentage rules: a position
     * sitting at +40% with a 20% threshold does not notify every 15 minutes, it notifies when the band is crossed
     * and re-arms only after the number leaves the band again.
     *
     * Requires a live-or-delayed quote and a recorded cost basis. A cached or unavailable quote is skipped
     * without losing armed state, and a holding without an average buy price can never fire - a guessed purchase
     * price would be a wrong number in a money notification.
     */
    private fun evaluateProfitLoss(
        alert: PriceAlert,
        asset: MarketAsset?,
        averageBuyPriceToman: Double?,
        nowMillis: Long,
        updated: MutableList<PriceAlert>,
        matches: MutableList<AlertTriggerMatch>
    ) {
        val threshold = alert.plPercentThreshold?.takeIf { it.isFinite() && it > 0.0 }
        val costBasis = averageBuyPriceToman?.takeIf { it.isFinite() && it > 0.0 }
        if (threshold == null ||
            costBasis == null ||
            asset == null ||
            asset.freshness == DataFreshness.UNAVAILABLE ||
            asset.freshness == DataFreshness.CACHED ||
            !asset.hasUsablePrimaryPrice
        ) {
            updated.add(alert)
            return
        }

        val price = asset.primaryPriceValue
        val plPercent = (price - costBasis) / costBasis * 100.0
        if (!plPercent.isFinite()) {
            updated.add(alert)
            return
        }

        val (nextTriggeredUpper, nextTriggeredLower, firedUpper, firedLower) = evaluateSignedThreshold(
            value = plPercent,
            threshold = threshold,
            wasTriggeredUpper = alert.triggeredUpper,
            wasTriggeredLower = alert.triggeredLower
        )

        val nextAlert = alert.copy(
            triggeredUpper = nextTriggeredUpper,
            triggeredLower = nextTriggeredLower,
            lastTriggeredAtMillis = if (firedUpper || firedLower) nowMillis else alert.lastTriggeredAtMillis
        )
        updated.add(nextAlert)

        if (firedUpper || firedLower) {
            matches.add(
                AlertTriggerMatch(
                    alert = nextAlert,
                    matchedUpper = firedUpper,
                    matchedLower = firedLower,
                    currentPriceToman = price,
                    matchedValuePercent = plPercent
                )
            )
        }
    }

    private fun isSpreadQuoteUsable(asset: MarketAsset): Boolean =
        (asset.freshness == DataFreshness.LIVE || asset.freshness == DataFreshness.DELAYED) &&
            !asset.disputed &&
            asset.priceToman.isFinite() &&
            asset.priceToman > 0.0

    private data class HysteresisStep(
        val nextUpper: Boolean,
        val nextLower: Boolean,
        val firedUpper: Boolean,
        val firedLower: Boolean
    )

    private fun evaluateSignedThreshold(
        value: Double,
        threshold: Double,
        wasTriggeredUpper: Boolean,
        wasTriggeredLower: Boolean
    ): HysteresisStep {
        return when {
            value >= threshold -> HysteresisStep(
                nextUpper = true,
                nextLower = false,
                firedUpper = !wasTriggeredUpper,
                firedLower = false
            )
            value <= -threshold -> HysteresisStep(
                nextUpper = false,
                nextLower = true,
                firedUpper = false,
                firedLower = !wasTriggeredLower
            )
            else -> HysteresisStep(
                nextUpper = false,
                nextLower = false,
                firedUpper = false,
                firedLower = false
            )
        }
    }

    fun rearm(alert: PriceAlert): PriceAlert =
        alert.copy(triggeredUpper = false, triggeredLower = false)
}
