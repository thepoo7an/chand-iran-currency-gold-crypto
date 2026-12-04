package ir.thepoo7an.chand.ui.strings

import ir.thepoo7an.chand.model.AppLanguage

/**
 * Strings of the home-screen widgets.
 *
 * Kept out of [ChandStrings] on purpose: that class already sits at the JVM's 255-slot limit for its
 * synthetic default-arguments constructor, so widget strings live in this grouped class instead, with
 * one Persian and one English instance. Templates use `{n}` for the (already digit-converted) number.
 */
data class WidgetStrings(
    val appName: String = "Nerkhnama",
    val tomanUnit: String = "Toman",
    val justNow: String = "just now",
    val minutesAgo: String = "{n} min ago",
    val hoursAgo: String = "{n} h ago",
    val daysAgo: String = "{n} d ago",
    /** One-word marker for a price that is older than a live quote may be. */
    val staleMarker: String = "Stale",
    /** Marker for a quote its source publishes with a delay. */
    val delayedMarker: String = "Delayed",
    /** Shown instead of an age when no displayed source has a usable price. */
    val offline: String = "Source unavailable",
    val emptyTitle: String = "No rates yet",
    val tapToLoad: String = "Tap to load",
    val refreshing: String = "Updating…",
    val refreshAction: String = "Refresh rates",
    val trendUp: String = "up",
    val trendDown: String = "down",
    val trendFlat: String = "unchanged",
    val listSeparator: String = ", ",
    /** Short widget labels by asset id; anything missing falls back to the symbol. */
    val shortNames: Map<String, String> = EN_SHORT_NAMES
) {
    fun minutesAgo(n: String): String = minutesAgo.replace("{n}", n)
    fun hoursAgo(n: String): String = hoursAgo.replace("{n}", n)
    fun daysAgo(n: String): String = daysAgo.replace("{n}", n)

    companion object {
        val EN_SHORT_NAMES: Map<String, String> = mapOf(
            "USD" to "Dollar",
            "USDT" to "Tether",
            "EUR" to "Euro",
            "GBP" to "Pound",
            "AED" to "Dirham",
            "AFN" to "Afghani",
            "GOLD_18K" to "Gold 18K",
            "GOLD_24K" to "Gold 24K",
            "GOLD_MESGHAL" to "Mesghal",
            "COIN_EMAMI" to "Emami coin",
            "COIN_BAHAR" to "Bahar coin",
            "COIN_HALF" to "Half coin",
            "COIN_QUARTER" to "Quarter coin",
            "COIN_GERAMI" to "Gram coin",
            "BTC" to "Bitcoin",
            "ETH" to "Ethereum",
            "TON" to "Toncoin",
            "SOL" to "Solana"
        )

        val FA_SHORT_NAMES: Map<String, String> = mapOf(
            "USD" to "دلار",
            "USDT" to "تتر",
            "EUR" to "یورو",
            "GBP" to "پوند",
            "AED" to "درهم",
            "AFN" to "افغانی",
            "GOLD_18K" to "طلای ۱۸",
            "GOLD_24K" to "طلای ۲۴",
            "GOLD_MESGHAL" to "مثقال طلا",
            "COIN_EMAMI" to "سکه امامی",
            "COIN_BAHAR" to "سکه بهار",
            "COIN_HALF" to "نیم‌سکه",
            "COIN_QUARTER" to "ربع‌سکه",
            "COIN_GERAMI" to "سکه گرمی",
            "BTC" to "بیت‌کوین",
            "ETH" to "اتریوم",
            "TON" to "تون‌کوین",
            "SOL" to "سولانا"
        )
    }
}

val EnWidgetStrings = WidgetStrings()

val FaWidgetStrings = WidgetStrings(
    appName = "نرخ‌نما",
    tomanUnit = "تومان",
    justNow = "همین حالا",
    minutesAgo = "{n} دقیقه پیش",
    hoursAgo = "{n} ساعت پیش",
    daysAgo = "{n} روز پیش",
    staleMarker = "قدیمی",
    delayedMarker = "با تأخیر",
    offline = "منبع در دسترس نیست",
    emptyTitle = "هنوز نرخی نیامده",
    tapToLoad = "برای دریافت لمس کنید",
    refreshing = "در حال به‌روزرسانی…",
    refreshAction = "به‌روزرسانی نرخ‌ها",
    trendUp = "افزایش",
    trendDown = "کاهش",
    trendFlat = "بدون تغییر",
    listSeparator = "، ",
    shortNames = WidgetStrings.FA_SHORT_NAMES
)

fun widgetStringsFor(language: AppLanguage): WidgetStrings =
    if (language == AppLanguage.FA) FaWidgetStrings else EnWidgetStrings
