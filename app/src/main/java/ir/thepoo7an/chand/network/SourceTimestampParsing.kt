package ir.thepoo7an.chand.network

/**
 * Rules for reading a provider's **observation** time.
 *
 * The distinction matters: a calendar date is not a timestamp. Feeding `2026-11-28` through a lenient
 * date parser yields midnight, which then renders as "observed at 00:00" and makes a day-old quote look
 * like it was observed today at midnight. Providers publish dates and timestamps interchangeably, so the
 * shape of the payload decides what we are allowed to claim: [isDateOnly] marks the values that must be
 * reported as "date only" (or unknown), never silently upgraded to an instant.
 *
 * Fetch time is a different fact entirely and is never derived here.
 */
object SourceTimestampParsing {

    private val DATE_ONLY_PATTERNS = listOf(
        // 2026-11-28 / 2026/11/28 / 2026.11.28 and the Jalali equivalents (1405/09/07)
        Regex("^\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}$"),
        // 2026-11 / 2026/11 - month precision
        Regex("^\\d{4}[-/.]\\d{1,2}$"),
        // 2026 - year precision
        Regex("^\\d{4}$")
    )

    /**
     * True when [raw] describes a calendar date without a time of day, including the Jalali dates
     * Iranian providers publish (`1405/09/07`). A blank value is *not* date-only: it is unknown.
     */
    fun isDateOnly(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        val normalised = buildString(trimmed.length) {
            for (ch in trimmed) {
                append(
                    when (ch) {
                        in '۰'..'۹' -> '0' + (ch - '۰')
                        in '٠'..'٩' -> '0' + (ch - '٠')
                        else -> ch
                    }
                )
            }
        }
        return DATE_ONLY_PATTERNS.any { it.matches(normalised) }
    }

    /**
     * True when [raw] carries a time of day (an explicit clock time or an ISO-8601 instant), i.e. the
     * value may be treated as an observation instant rather than a calendar date.
     */
    fun hasTimeOfDay(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || isDateOnly(trimmed)) return false
        return Regex("\\d{1,2}:\\d{2}").containsMatchIn(trimmed) ||
            Regex("[Tt]\\d{1,2}").containsMatchIn(trimmed)
    }
}
