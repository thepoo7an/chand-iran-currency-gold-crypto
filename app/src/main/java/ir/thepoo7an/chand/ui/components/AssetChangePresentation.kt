package ir.thepoo7an.chand.ui.components

import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.TimeRange
import ir.thepoo7an.chand.ui.strings.NumberFormatters

/**
 * What the shown change is measured from.
 *
 * The card and the detail sheet both used to show a "24h change", but they measured two different
 * things: the card printed the provider's own published 24h change, while the sheet recomputed a
 * change from the chart series (first sample → last sample) whenever that series happened to span six
 * hours or more. The same USD snapshot therefore read `-1.9%` on the card and `+2.6%` in the sheet -
 * two honest numbers, one label, no way for a user to tell them apart.
 */
enum class ChangeBasis {
    /** The provider's own 24h change (`change24hPercent`/`change24hToman`): the card's number. */
    PUBLISHED_24H,

    /** First → last observation of the selected chart range (7D / 1M / 1Y). */
    CHART_RANGE,

    /** First observation of the shown range → the point the user is scrubbing. */
    CHART_POINT
}

/**
 * One change value, ready to be printed.
 *
 * @param amount the change in the asset's display unit (Toman, or USD per barrel for oil)
 * @param percent the same change as a percentage of [ChangeBasis]'s starting point
 * @param isAvailable whether the source published any change at all; `false` must never print `0`
 * @param basis what the change is measured from - the UI labels every basis that is not the 24h change
 */
data class AssetChange(
    val amount: Double,
    val percent: Double,
    val isAvailable: Boolean,
    val basis: ChangeBasis
) {
    /** True when the number is a period/scrub change rather than the provider's published 24h change. */
    val isPeriodChange: Boolean get() = basis != ChangeBasis.PUBLISHED_24H
}

/**
 * Single source of truth for "which change does this screen show, and from what".
 *
 * The rule is one line long on purpose: **the 24h figure always comes from the provider** (the card and
 * the detail sheet print the same string), and a chart-derived change is only used where the user
 * actually asked for another period or is scrubbing a point, in which case the label says so.
 */
object AssetChangePresentation {

    /**
     * The provider's published 24h change.
     *
     * Oil is quoted in USD, so its change is `change24hUsd`; every other asset reports Toman. A provider
     * that published no change at all sets `isChange24hAvailable = false`, which turns into
     * [AssetChange.isAvailable] = false instead of a `0` that reads as "did not move".
     */
    fun published24h(asset: MarketAsset): AssetChange = AssetChange(
        amount = if (asset.isUsdPerBarrel) asset.change24hUsd ?: 0.0 else asset.change24hToman,
        percent = asset.change24hPercent,
        isAvailable = asset.isChange24hAvailable,
        basis = ChangeBasis.PUBLISHED_24H
    )

    /** A change measured between two points of the drawn series. */
    fun fromChart(openPrice: Double?, targetPrice: Double?, basis: ChangeBasis): AssetChange {
        val open = openPrice?.takeIf { it.isFinite() && it > 0.0 }
        val target = targetPrice?.takeIf { it.isFinite() && it > 0.0 }
        if (open == null || target == null) {
            return AssetChange(amount = 0.0, percent = 0.0, isAvailable = false, basis = basis)
        }
        val delta = target - open
        return AssetChange(
            amount = delta,
            percent = (delta / open) * 100.0,
            isAvailable = true,
            basis = basis
        )
    }

    /**
     * The change the detail sheet shows for [asset] while [selectedRange] is open.
     *
     * 24 hours with no scrub → [published24h], i.e. exactly the card's number, even when a chart series
     * exists. Any other range, or a scrubbed point, → the series measurement, tagged with a
     * [ChangeBasis] the UI labels with the range it belongs to.
     */
    fun forDetailSheet(
        asset: MarketAsset,
        selectedRange: TimeRange,
        hasSufficientHistory: Boolean,
        isScrubbing: Boolean,
        chartOpenPrice: Double?,
        chartTargetPrice: Double?
    ): AssetChange {
        val usesChart = hasSufficientHistory && (isScrubbing || selectedRange != TimeRange.H24)
        if (!usesChart) return published24h(asset)
        val basis = when {
            selectedRange == TimeRange.H24 -> ChangeBasis.CHART_POINT
            else -> ChangeBasis.CHART_RANGE
        }
        return fromChart(chartOpenPrice, chartTargetPrice, basis)
    }

    /**
     * The one string both the card chip and the sheet badge print: `↓ 5.4K • -1.9%` in Toman, or the
     * USD form for oil. `null` when there is no change to show - the caller prints its own
     * "unavailable" wording instead of a zero.
     */
    fun badgeText(asset: MarketAsset, change: AssetChange, usePersianDigits: Boolean): String? {
        if (!change.isAvailable) return null
        return if (asset.isUsdPerBarrel) {
            NumberFormatters.formatUsdDeltaWithArrow(
                changeUsd = change.amount,
                changePct = change.percent,
                usePersianDigits = usePersianDigits
            )
        } else {
            NumberFormatters.formatDeltaWithArrow(
                changeToman = change.amount,
                changePct = change.percent,
                usePersianDigits = usePersianDigits
            )
        }
    }
}
