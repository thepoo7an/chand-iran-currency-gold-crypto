package ir.thepoo7an.chand.ui.strings

/**
 * Short, deterministic labels for the provider/attribution strings that come out of the network
 * layer.
 *
 * `Calculated Median (Wallex+Bitpin+Nobitex)` is a correct description of how a price was produced,
 * but as a row label it was truncated on a phone. Every long form is therefore mapped to a short form
 * that always fits, in both languages, with the *longest* match winning. A median is called a median
 * (`میانه`), never an average (`میانگین`).
 *
 * Unknown labels are returned trimmed and untouched: inventing a name for a provider we do not know
 * would be worse than showing it as it came.
 */
object ProviderLabels {

    private data class Alias(val long: String, val en: String, val fa: String)

    /** Longest forms first; [short] walks the list in order and returns the first hit. */
    private val ALIASES: List<Alias> = listOf(
        Alias("Calculated Median", "Median", "میانه"),
        // Fiats without an Iranian source, derived from the dollar and the daily global cross rate.
        Alias(DERIVED_FX_LABEL, "Derived: USD × global rate", "محاسبه‌شده از دلار و نرخ جهانی"),
        Alias("Global FX (jsDelivr)", "Global rate (jsDelivr)", "نرخ جهانی (jsDelivr)"),
        Alias("Global FX (Cloudflare)", "Global rate (Cloudflare)", "نرخ جهانی (Cloudflare)"),
        Alias("Free Market (USDT 24/7)", "USDT 24/7", "تتر ۲۴/۷"),
        Alias("Wallex (USDT)", "USDT (Wallex)", "تتر (والکس)"),
        Alias("Bitpin (USDT)", "USDT (Bitpin)", "تتر (بیت‌پین)"),
        Alias("Nobitex (USDT)", "USDT (Nobitex)", "تتر (نوبیتکس)"),
        Alias("Wallex USDT", "USDT (Wallex)", "تتر (والکس)"),
        Alias("Bitpin USDT", "USDT (Bitpin)", "تتر (بیت‌پین)"),
        Alias("Nobitex USDT", "USDT (Nobitex)", "تتر (نوبیتکس)"),
        Alias("Bitpin", "Bitpin", "بیت‌پین"),
        Alias("TGJU", "TGJU", "TGJU (بازار تهران)"),
        Alias("Device", "This device", "ثبت‌شده در دستگاه")
    )

    /**
     * Short label for [raw]; blank stays blank so callers can still test for "no source".
     *
     * Provider labels are built dynamically in the network layer
     * (`"Calculated Median ($names)"`, where `$names` is whatever providers answered), so an exact
     * alias table can never cover them all. Anything that is a calculated median is therefore
     * classified by rule first, which keeps the label fixed for a given class of source: `Median`.
     */
    fun short(raw: String, isFa: Boolean): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        calculatedMedianShort(trimmed, isFa)?.let { return it }
        ALIASES.firstOrNull { it.long.equals(trimmed, ignoreCase = true) }
            ?.let { return if (isFa) it.fa else it.en }
        // A combined label ("PAXG (Nobitex) + USD") names one provider
        // per part; shorten each part so no part (such as the USDT base) disappears from the label.
        if (trimmed.contains(" + ")) {
            return trimmed.split(" + ")
                .map { part -> short(part, isFa) }
                .filter { it.isNotEmpty() }
                .joinToString(" + ")
        }
        val match = ALIASES.firstOrNull { alias ->
            trimmed.equals(alias.long, ignoreCase = true) || trimmed.contains(alias.long, ignoreCase = true)
        }
        if (match != null) return if (isFa) match.fa else match.en
        return trimmed
    }

    /**
     * Short attribution of a crypto asset's **dollar** price (`MarketAsset.usdPriceSourceLabel`):
     * a median/average of exchanges' USDT pairs -> `median` / `میانه`, the last-resort
     * `ASSET/TMN ÷ USDT/TMN` (`Calculated USD (…)`) -> `calculated` / `محاسبه‌ای`, a single provider ->
     * its usual short name. Blank stays blank.
     */
    fun usdSourceShort(raw: String, isFa: Boolean): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return when {
            trimmed.startsWith(CALCULATED_USD_PREFIX, ignoreCase = true) -> if (isFa) "محاسبه‌ای" else "calculated"
            trimmed.startsWith("Calculated Median", ignoreCase = true) ||
                trimmed.startsWith("Calculated Avg", ignoreCase = true) -> if (isFa) "میانه" else "median"
            else -> short(trimmed, isFa)
        }
    }

    /** Must match `FiatCrossRates.DERIVED_SOURCE_LABEL`: the source of every fiat derived from USD × cross rate. */
    const val DERIVED_FX_LABEL = "USD × Global FX"

    /** True for a fiat row (or chart) derived from the dollar and the daily global cross rate. */
    fun isDerivedFx(raw: String): Boolean = raw.trim().equals(DERIVED_FX_LABEL, ignoreCase = true)

    /** Must match `CryptoPriceMapper.CALCULATED_USD_LABEL_PREFIX` (the network layer is internal). */
    const val CALCULATED_USD_PREFIX = "Calculated USD ("

    /** True when [raw] is a calculated-median label, so a caller can assert on it cheaply. */
    fun isCalculatedMedian(raw: String): Boolean =
        raw.trim().startsWith("Calculated Median", ignoreCase = true)

    private fun calculatedMedianShort(raw: String, isFa: Boolean): String? {
        if (!isCalculatedMedian(raw)) return null
        return if (isFa) "میانه" else "Median"
    }

    /**
     * Shortens every provider segment of a `•`-separated summary (`Free Market (USDT) • Wallex • …`)
     * while keeping the order and the separator intact.
     */
    fun shortSummary(summary: String, isFa: Boolean): String =
        summary.split("•")
            .map { segment -> short(segment, isFa) }
            .filter { it.isNotEmpty() }
            .joinToString(" • ")
}
