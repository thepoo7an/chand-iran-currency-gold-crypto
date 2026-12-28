package ir.thepoo7an.chand.ui.strings

/**
 * Labels of the settings sheet's section navigator and of the About section. Kept out of
 * [ChandStrings] for the same JVM slot-limit reason as the other groups; chosen by language.
 */
data class SettingsNavStrings(
    val appearanceTab: String = "Appearance",
    val appearanceHint: String = "Layout, theme, language and digits",
    val marketTab: String = "Market",
    val marketHint: String = "Refresh rate, data saver and comparisons",
    val widgetTab: String = "Widget",
    val widgetHint: String = "Look and pinned asset of the home-screen widget",
    val updatesTab: String = "Updates",
    val updatesHint: String = "Version checks and live configuration",
    val aboutTab: String = "About",
    val aboutHint: String = "Version, source code and links",
    val appName: String = "Nerkhnama",
    val tagline: String = "Iranian market prices, without ads or trackers",
    val versionLabel: String = "Version",
    val buildLabel: String = "Build",
    val channelLabel: String = "Distribution",
    val channelGithub: String = "GitHub release",
    val channelStore: String = "App store",
    val linksTitle: String = "Links",
    val repoTitle: String = "Source code",
    val repoSubtitle: String = "Full source, under the MIT license",
    val releasesTitle: String = "Releases and changelog",
    val releasesSubtitle: String = "Notes for every version and its APK",
    val issuesTitle: String = "Report a problem",
    val issuesSubtitle: String = "Open a bug or suggestion on GitHub",
    val securityTitle: String = "Security",
    val securitySubtitle: String = "Report a vulnerability privately",
    val contributingTitle: String = "Contributing",
    val contributingSubtitle: String = "How to propose a change",
    val licenseTitle: String = "License",
    val licenseSubtitle: String = "MIT: use, change and share freely",
    val madeBy: String = "Made by Pooyan Karimi",
    val openAction: String = "Open in browser"
) {
    companion object {
        val EN = SettingsNavStrings()
        val FA = SettingsNavStrings(
            appearanceTab = "ظاهر",
            appearanceHint = "چیدمان، تم، زبان و نوع رقم‌ها",
            marketTab = "بازار",
            marketHint = "بازهٔ به‌روزرسانی، صرفه‌جویی داده و مقایسه",
            widgetTab = "ویجت",
            widgetHint = "ظاهر و دارایی سنجاق‌شدهٔ ویجت صفحهٔ اصلی",
            updatesTab = "به‌روزرسانی",
            updatesHint = "بررسی نسخه و پیکربندی زنده",
            aboutTab = "درباره",
            aboutHint = "نسخه، کد منبع و پیوندها",
            appName = "نرخ‌نما",
            tagline = "قیمت بازار ایران، بدون تبلیغ و بدون ردیاب",
            versionLabel = "نسخه",
            buildLabel = "ساخت",
            channelLabel = "کانال انتشار",
            channelGithub = "انتشار در گیت‌هاب",
            channelStore = "فروشگاه برنامه",
            linksTitle = "پیوندها",
            repoTitle = "کد منبع",
            repoSubtitle = "کد کامل، زیر مجوز MIT",
            releasesTitle = "نسخه‌ها و تغییرات",
            releasesSubtitle = "یادداشت هر نسخه و فایل APK آن",
            issuesTitle = "گزارش مشکل",
            issuesSubtitle = "باگ یا پیشنهاد را در گیت‌هاب ثبت کنید",
            securityTitle = "امنیت",
            securitySubtitle = "گزارش آسیب‌پذیری به‌صورت خصوصی",
            contributingTitle = "مشارکت",
            contributingSubtitle = "راهنمای پیشنهاد تغییر",
            licenseTitle = "مجوز",
            licenseSubtitle = "MIT: استفاده، تغییر و اشتراک‌گذاری آزاد",
            madeBy = "ساخته‌شده توسط پویان کریمی",
            openAction = "باز کردن در مرورگر"
        )

        fun forLanguage(isFa: Boolean): SettingsNavStrings = if (isFa) FA else EN
    }
}
