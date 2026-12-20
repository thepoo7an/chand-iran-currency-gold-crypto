package ir.thepoo7an.chand.alerts

import ir.thepoo7an.chand.ui.strings.NumberFormatters

/**
 * How fresh the last background alert check actually is, plus the sentence that says so out loud.
 *
 * Why this exists: the alerts screen used to promise "checked every 15 minutes", while the check is a
 * WorkManager periodic job with no `SCHEDULE_EXACT_ALARM` - 15 minutes is the *floor*, and Android is free to
 * defer it for Doze, battery saving or an OEM's idea of housekeeping. A user who is told "every 15 minutes" and
 * then misses a fast move blames the alert; a user who sees "last check: 40 minutes ago" understands what
 * happened. This object owns both halves so they can be tested without a device.
 */
object AlertCheckRecency {

    /** WorkManager's minimum periodic interval; [PriceAlertScheduler] cannot schedule anything shorter. */
    const val BACKGROUND_INTERVAL_MINUTES: Int = 15

    /** A last-check timestamp further in the future than this is treated as a broken clock, not as evidence. */
    private const val FUTURE_TOLERANCE_MILLIS: Long = 5L * 60L * 1000L

    private const val MINUTE_MILLIS: Long = 60L * 1000L
    private const val HOUR_MINUTES: Long = 60L
    private const val DAY_MINUTES: Long = 24L * 60L

    data class Summary(
        /** "Last check: 12 minutes ago" - null until a live background check has actually run. */
        val lastCheckLabel: String?,
        /** The sentence under the title: the interval is a floor, not a promise. */
        val disclosure: String
    )

    fun summarize(
        nowMillis: Long,
        lastCheckAtMillis: Long,
        isFa: Boolean,
        dataSaverMayStretch: Boolean,
        usePersianDigits: Boolean = isFa
    ): Summary = Summary(
        lastCheckLabel = relativeLabel(nowMillis, lastCheckAtMillis, isFa, usePersianDigits),
        disclosure = disclosureText(isFa, dataSaverMayStretch, usePersianDigits)
    )

    /**
     * Relative age of the last live check. Returns null when no check has run yet (0), or when the stored
     * timestamp is implausibly far in the future - a clock change must not produce "last check: -3 hours ago".
     */
    fun relativeLabel(
        nowMillis: Long,
        lastCheckAtMillis: Long,
        isFa: Boolean,
        usePersianDigits: Boolean = isFa
    ): String? {
        if (lastCheckAtMillis <= 0L) return null
        val deltaMillis = nowMillis - lastCheckAtMillis
        if (deltaMillis < -FUTURE_TOLERANCE_MILLIS) return null

        val minutes = (deltaMillis.takeIf { it > 0L } ?: 0L) / MINUTE_MILLIS
        val body = when {
            minutes < 1L -> if (isFa) "همین حالا" else "just now"
            minutes < HOUR_MINUTES -> if (isFa) "$minutes دقیقه پیش" else "$minutes min ago"
            minutes < DAY_MINUTES -> {
                val hours = minutes / HOUR_MINUTES
                if (isFa) "$hours ساعت پیش" else "$hours h ago"
            }
            else -> {
                val days = minutes / DAY_MINUTES
                if (isFa) "$days روز پیش" else "$days d ago"
            }
        }
        val prefix = if (isFa) "آخرین بررسی: " else "Last check: "
        return prefix + NumberFormatters.applyDigits(body, usePersianDigits)
    }

    fun disclosureText(
        isFa: Boolean,
        dataSaverMayStretch: Boolean,
        usePersianDigits: Boolean = isFa
    ): String {
        val base = if (isFa) {
            "بررسی پس‌زمینه تقریبی است: کوتاه‌ترین فاصله $BACKGROUND_INTERVAL_MINUTES دقیقه است و اندروید برای " +
                "صرفه‌جویی باتری ممکن است دیرتر اجرا کند؛ این هشدارها لحظه‌ای نیستند."
        } else {
            "Background checks are best-effort: $BACKGROUND_INTERVAL_MINUTES minutes is the floor and Android " +
                "may defer them to save battery, so alerts are not real-time."
        }
        val saver = if (!dataSaverMayStretch) {
            ""
        } else if (isFa) {
            " صرفه‌جویی داده فعال است، پس روی شبکهٔ همراه فاصلهٔ بررسی‌ها تا یک ساعت هم می‌رسد."
        } else {
            " Data saver is on, so checks can stretch to an hour on mobile data."
        }
        return NumberFormatters.applyDigits(base + saver, usePersianDigits)
    }
}
