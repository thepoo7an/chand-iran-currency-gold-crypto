package ir.thepoo7an.chand.ui.strings

import ir.thepoo7an.chand.network.ProviderFailureKind

/** Strings for the sources sheet's "not answering right now" section; the defaults are English. */
data class SourceOutageStrings(
    val title: String = "Not answering right now",
    val hint: String = "Prices from these providers may be older; the last valid price is kept.",
    val lastSuccessLabel: String = "Last success",
    val neverSucceeded: String = "not recorded",
    val pausedUntilLabel: String = "Retry after",
    val blocked: String = "Access refused (HTTP 403/451)",
    val rateLimited: String = "Rate limited (HTTP 429)",
    val unreachable: String = "Unreachable (possibly filtered)",
    val offline: String = "No internet connection",
    val timeout: String = "Timed out",
    val serverError: String = "Server error",
    val malformed: String = "Unusable response",
    val empty: String = "No price published",
    val unknown: String = "Unknown error"
) {
    fun reason(kind: ProviderFailureKind): String = when (kind) {
        ProviderFailureKind.BLOCKED -> blocked
        ProviderFailureKind.RATE_LIMITED -> rateLimited
        ProviderFailureKind.UNREACHABLE -> unreachable
        ProviderFailureKind.OFFLINE -> offline
        ProviderFailureKind.TIMEOUT -> timeout
        ProviderFailureKind.HTTP_5XX -> serverError
        ProviderFailureKind.MALFORMED -> malformed
        ProviderFailureKind.EMPTY -> empty
        ProviderFailureKind.UNKNOWN -> unknown
    }
}

/** Strings for the USD/USDT spread section; the defaults are English. */
data class SpreadStrings(
    val title: String = "Free-market dollar vs USDT",
    val hint: String = "From prices this phone recorded, only when both rates were fresh.",
    val latestLabel: String = "Latest",
    val lowLabel: String = "Low",
    val highLabel: String = "High",
    val collecting: String = "Collecting data"
)

/**
 * Strings for fiat rows derived from the dollar and the daily global cross rate (owner exception
 * 2026-12-06). Kept out of [ChandStrings] on purpose: its synthetic default-arguments constructor is at
 * the JVM's 255-slot limit, so this group is chosen by language directly.
 */
data class DerivedFxStrings(
    val label: String = "Derived: USD × global rate",
    val explanation: String = "Calculated from the free-market dollar (USDT median of Wallex, Bitpin and Nobitex) " +
        "and the daily global exchange rate. Tehran's cash market price for this currency may differ."
) {
    companion object {
        val EN = DerivedFxStrings()
        val FA = DerivedFxStrings(
            label = "محاسبه‌شده از دلار و نرخ جهانی",
            explanation = "محاسبه‌شده از دلار بازار آزاد (میانهٔ تتر والکس، بیت‌پین و نوبیتکس) و نرخ جهانی روزانهٔ ارز؛ " +
                "قیمت بازار نقدی تهران برای این ارز ممکن است متفاوت باشد."
        )

        fun forLanguage(isFa: Boolean): DerivedFxStrings = if (isFa) FA else EN
    }
}

/**
 * Strings of the live-notice notification (announcements the operator publishes in the signed live config).
 * Kept out of [ChandStrings] for the same reason as [DerivedFxStrings]: its constructor is at the JVM's
 * 255-slot limit. The notice's own title and body always come from the config, never from here.
 */
data class LiveNoticeStrings(
    val channelName: String = "Nerkhnama announcements",
    val channelDescription: String = "Occasional messages from the app's maintainers: source changes and " +
        "requests for feedback. One message per announcement, never advertising."
) {
    companion object {
        val EN = LiveNoticeStrings()
        val FA = LiveNoticeStrings(
            channelName = "اطلاعیه‌های نرخ‌نما",
            channelDescription = "پیام‌های گاه‌به‌گاه سازندگان برنامه: تغییر منبع و درخواست بازخورد. " +
                "برای هر اطلاعیه فقط یک پیام، بدون هیچ تبلیغ."
        )

        fun forLanguage(isFa: Boolean): LiveNoticeStrings = if (isFa) FA else EN
    }
}

/**
 * Strings of the data saver (proposal 16): the Settings section, the indicator and the held-back chart.
 * Kept out of [ChandStrings] for the same reason as [DerivedFxStrings] (its constructor is at the JVM's
 * 255-slot limit), so it is chosen by language directly.
 */
data class DataSaverStrings(
    val sectionTitle: String = "Data saver",
    val optionOff: String = "Off",
    val optionAutomatic: String = "Automatic",
    val optionAlways: String = "Always",
    val hint: String = "Automatic saves data on mobile data and other metered networks, or while Android's Data Saver " +
        "is on. While saving, widgets and price alerts refresh at most once an hour in the background and 1M/1Y " +
        "charts load only when you tap. A manual refresh always works.",
    /** Short marker shown next to the last-update time while the saver is active. */
    val indicator: String = "Data saver",
    /** The held-back long-range chart. */
    val chartDeferred: String = "Data saver is on: this chart loads when you ask.",
    val loadChart: String = "Load chart"
) {
    fun optionLabel(mode: ir.thepoo7an.chand.network.DataSaverMode): String = when (mode) {
        ir.thepoo7an.chand.network.DataSaverMode.OFF -> optionOff
        ir.thepoo7an.chand.network.DataSaverMode.AUTOMATIC -> optionAutomatic
        ir.thepoo7an.chand.network.DataSaverMode.ALWAYS -> optionAlways
    }

    companion object {
        val EN = DataSaverStrings()
        val FA = DataSaverStrings(
            sectionTitle = "صرفه‌جویی در مصرف داده",
            optionOff = "خاموش",
            optionAutomatic = "خودکار",
            optionAlways = "همیشه",
            hint = "حالت خودکار روی اینترنت همراه و دیگر شبکه‌های حجمی، یا وقتی صرفه‌جویی داده اندروید روشن است، " +
                "فعال می‌شود. در این حالت ویجت‌ها و هشدارهای قیمت در پس‌زمینه حداکثر ساعتی یک بار به‌روز می‌شوند " +
                "و نمودارهای ۱ ماه و ۱ سال فقط با لمس شما بارگیری می‌شوند. به‌روزرسانی دستی همیشه کار می‌کند.",
            indicator = "صرفه‌جویی داده",
            chartDeferred = "صرفه‌جویی داده روشن است: این نمودار با درخواست شما بارگیری می‌شود.",
            loadChart = "بارگیری نمودار"
        )

        fun forLanguage(isFa: Boolean): DataSaverStrings = if (isFa) FA else EN
    }
}

/**
 * Strings for the shareable price card (an image for family groups). Kept out of [ChandStrings] for the
 * same reason as [DerivedFxStrings]: its synthetic default-arguments constructor is at the JVM's 255-slot
 * limit, so this group is chosen by language directly.
 */
data class ShareCardStrings(
    /** Content description / label of the share buttons. */
    val shareAction: String = "Share prices as image",
    val chooserTitle: String = "Share price card",
    /** Line under the app name on the card. */
    val cardSubtitle: String = "Iran market prices",
    /** "14:15 Tehran time": [timePrefix] + time + [timeSuffix]. */
    val timePrefix: String = "",
    val timeSuffix: String = "Tehran time",
    /** Label in front of the time each price was received, e.g. "Price at 14:10". */
    val priceAtPrefix: String = "Price at",
    val sourcePrefix: String = "Source:",
    /** Shown once on the card when any row is not fresh. */
    val staleNotice: String = "Some prices are not fresh; each price shows when it was received.",
    /** "+3 more in the app" when the selection is longer than the card. */
    val moreRowsSuffix: String = "more in the app",
    val footerTagline: String = "Free, open-source, ad-free",
    /** Footer hint in front of the GitHub repository name (github builds). */
    val footerRepoPrefix: String = "Source & download on GitHub:",
    /** Footer hint for store builds, which must not point to another download channel. */
    val footerStoreHint: String = "Live Toman rates for currency, gold and crypto",
    val nothingToShare: String = "No price with a known time to share yet",
    val shareFailed: String = "Could not create the price image"
) {
    companion object {
        val EN = ShareCardStrings()
        val FA = ShareCardStrings(
            shareAction = "اشتراک‌گذاری تصویر قیمت‌ها",
            chooserTitle = "اشتراک‌گذاری کارت قیمت",
            cardSubtitle = "قیمت‌های بازار ایران",
            timePrefix = "ساعت",
            timeSuffix = "به وقت تهران",
            priceAtPrefix = "قیمت ساعت",
            sourcePrefix = "منبع:",
            staleNotice = "برخی قیمت‌ها تازه نیستند؛ زمان دریافت هر قیمت کنار آن آمده است.",
            moreRowsSuffix = "دارایی دیگر در برنامه",
            footerTagline = "رایگان، متن‌باز و بدون تبلیغات",
            footerRepoPrefix = "کد و دانلود در گیت‌هاب:",
            footerStoreHint = "نرخ لحظه‌ای ارز، طلا و رمزارز به تومان",
            nothingToShare = "هنوز قیمتی با زمان مشخص برای اشتراک‌گذاری نیست",
            shareFailed = "ساخت تصویر قیمت‌ها ممکن نشد"
        )

        fun forLanguage(isFa: Boolean): ShareCardStrings = if (isFa) FA else EN
    }
}

/**
 * Strings of the in-app privacy block (settings sheet). Kept out of [ChandStrings] for the same reason
 * as [DerivedFxStrings]: its synthetic default-arguments constructor is at the JVM's 255-slot limit.
 *
 * The policy text itself is deliberately not here: the row opens the `PRIVACY.md` / `PRIVACY.en.md`
 * committed in the repository root, so the app can never show a stale copy of the policy.
 */
data class PrivacyStrings(
    val sectionTitle: String = "Privacy & data",
    val policyTitle: String = "Privacy policy",
    val policySubtitle: String = "What stays on your device, what leaves it, and how to delete all of it. " +
        "No ads, no trackers.",
    /** Content description / action label of the row that opens the policy in a browser. */
    val policyOpen: String = "Open the privacy policy in your browser",
    val openFailed: String = "No browser found to open the privacy policy",
    val repoTitle: String = "Source code",
    val repoSubtitle: String = "Source, releases and changelog on GitHub.",
    /** Content description / action label of the row that opens the repository in a browser. */
    val repoOpen: String = "Open the repository in your browser",
    val repoOpenFailed: String = "No browser found to open the repository"
) {
    companion object {
        val EN = PrivacyStrings()
        val FA = PrivacyStrings(
            sectionTitle = "حریم خصوصی و داده‌ها",
            policyTitle = "سیاست حریم خصوصی",
            policySubtitle = "چه چیزی روی گوشی می‌ماند، چه چیزی خارج می‌شود و چطور همه را پاک کنید. " +
                "بدون تبلیغ، بدون ردیاب.",
            policyOpen = "باز کردن سیاست حریم خصوصی در مرورگر",
            openFailed = "مرورگری برای باز کردن سیاست حریم خصوصی پیدا نشد",
            repoTitle = "کد منبع پروژه",
            repoSubtitle = "کد، ریلیزها و چنج‌لاگ در گیت‌هاب.",
            repoOpen = "باز کردن مخزن پروژه در مرورگر",
            repoOpenFailed = "مرورگری برای باز کردن مخزن پیدا نشد"
        )

        fun forLanguage(isFa: Boolean): PrivacyStrings = if (isFa) FA else EN
    }
}

/**
 * Strings of the "last crash report" block in the settings sheet. Kept out of [ChandStrings] for the same
 * reason as [DerivedFxStrings]: its synthetic default-arguments constructor is at the JVM's 255-slot limit.
 */
data class CrashReportStrings(
    val sectionTitle: String = "Last crash report",
    val hint: String = "Kept on this phone only - nothing is sent anywhere. Copy it if you want to report " +
        "the bug.",
    val copyAction: String = "Copy crash text",
    val clearAction: String = "Delete",
    val copied: String = "Crash text copied",
    val showPreviewAction: String = "View text",
    val hidePreviewAction: String = "Hide text"
) {
    companion object {
        val EN = CrashReportStrings()
        val FA = CrashReportStrings(
            sectionTitle = "گزارش آخرین خطا",
            hint = "فقط روی همین گوشی ذخیره شده و هیچ‌جا فرستاده نمی‌شود. اگر می‌خواهید خطا را گزارش کنید، " +
                "متنش را کپی کنید.",
            copyAction = "کپی متن خطا",
            clearAction = "پاک کردن",
            copied = "متن خطا کپی شد",
            showPreviewAction = "مشاهده متن",
            hidePreviewAction = "بستن متن"
        )

        fun forLanguage(isFa: Boolean): CrashReportStrings = if (isFa) FA else EN
    }
}
