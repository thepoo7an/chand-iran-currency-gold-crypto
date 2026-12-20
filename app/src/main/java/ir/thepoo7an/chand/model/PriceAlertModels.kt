package ir.thepoo7an.chand.model

import kotlinx.serialization.Serializable

@Serializable
enum class AlertDirection {
    ABOVE,
    BELOW,
    BOTH
}

@Serializable
enum class AlertRuleType {
    PRICE_BOUNDS,
    CHANGE_PERCENT_24H,
    USDT_USD_SPREAD,

    /**
     * Profit or loss of the user's own position, measured against the average buy price recorded on the
     * holding, not against yesterday's price. A position with no recorded cost basis cannot fire this rule
     * (see `PriceAlertEvaluator`) - the alert stays armed and silent rather than guessing a purchase price.
     */
    PROFIT_LOSS_PERCENT
}

@Serializable
data class PriceAlert(
    val id: String,
    val assetId: String,
    val upperBoundToman: Double? = null,
    val lowerBoundToman: Double? = null,
    val isEnabled: Boolean = true,
    val triggeredUpper: Boolean = false,
    val triggeredLower: Boolean = false,
    val lastTriggeredAtMillis: Long = 0L,
    val createdAtMillis: Long = 0L,
    val ruleType: AlertRuleType = AlertRuleType.PRICE_BOUNDS,
    val changePercentThreshold: Double? = null,
    val spreadPercentThreshold: Double? = null,
    /**
     * Magnitude of the profit/loss band for [AlertRuleType.PROFIT_LOSS_PERCENT]: the alert fires at
     * `+threshold%` profit and at `-threshold%` loss, once per crossing of each side. Gains and losses share
     * one number on purpose - a stop-loss and a take-profit target are two different alerts, not one dial.
     */
    val plPercentThreshold: Double? = null
) {
    val hasValidBounds: Boolean
        get() = when (ruleType) {
            AlertRuleType.PRICE_BOUNDS -> {
                val upperOk = upperBoundToman == null || (upperBoundToman.isFinite() && upperBoundToman > 0.0)
                val lowerOk = lowerBoundToman == null || (lowerBoundToman.isFinite() && lowerBoundToman > 0.0)
                val hasAtLeastOne = (upperBoundToman != null && upperBoundToman > 0.0) ||
                    (lowerBoundToman != null && lowerBoundToman > 0.0)
                val orderOk = if (upperBoundToman != null && lowerBoundToman != null) {
                    upperBoundToman > lowerBoundToman
                } else {
                    true
                }
                upperOk && lowerOk && hasAtLeastOne && orderOk
            }
            AlertRuleType.CHANGE_PERCENT_24H ->
                changePercentThreshold != null && changePercentThreshold.isFinite() &&
                    changePercentThreshold > 0.0 && changePercentThreshold <= 500.0
            AlertRuleType.USDT_USD_SPREAD ->
                spreadPercentThreshold != null && spreadPercentThreshold.isFinite() &&
                    spreadPercentThreshold > 0.0 && spreadPercentThreshold <= 100.0
            AlertRuleType.PROFIT_LOSS_PERCENT ->
                plPercentThreshold != null && plPercentThreshold.isFinite() &&
                    plPercentThreshold > 0.0 && plPercentThreshold <= 500.0
        }

    val direction: AlertDirection
        get() = when {
            upperBoundToman != null && lowerBoundToman != null -> AlertDirection.BOTH
            upperBoundToman != null -> AlertDirection.ABOVE
            else -> AlertDirection.BELOW
        }

    val isTriggered: Boolean
        get() = triggeredUpper || triggeredLower
}

data class AlertTriggerMatch(
    val alert: PriceAlert,
    val matchedUpper: Boolean,
    val matchedLower: Boolean,
    val currentPriceToman: Double,
    val matchedValuePercent: Double? = null
)

data class AlertEvaluationOutcome(
    val updatedAlerts: List<PriceAlert>,
    val triggeredMatches: List<AlertTriggerMatch>
)
