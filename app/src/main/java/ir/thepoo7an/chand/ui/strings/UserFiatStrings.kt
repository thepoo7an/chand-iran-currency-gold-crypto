package ir.thepoo7an.chand.ui.strings

/**
 * Strings for searching and adding currencies in the watchlist sheet. Kept apart from [ChandStrings]
 * (which is at its JVM constructor-slot limit) and from the settings groups.
 *
 * Persian values use Persian letters and digits only; no mixed-script labels.
 */
internal data class UserFiatStrings(
    val addCurrencyHeader: String,
    val addCurrencyAction: String
) {
    companion object {
        val EN = UserFiatStrings(
            addCurrencyHeader = "Add a currency",
            addCurrencyAction = "Add to my list"
        )
        val FA = UserFiatStrings(
            addCurrencyHeader = "افزودن ارز",
            addCurrencyAction = "افزودن به فهرست من"
        )

        fun forLanguage(isFa: Boolean): UserFiatStrings = if (isFa) FA else EN
    }
}
