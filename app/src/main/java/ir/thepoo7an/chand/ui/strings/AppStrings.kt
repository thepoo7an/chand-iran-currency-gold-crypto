package ir.thepoo7an.chand.ui.strings

import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.network.ProviderFailureKind
import ir.thepoo7an.chand.network.ProviderParsing
import ir.thepoo7an.chand.network.UpdateErrorReason
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

data class ChandStrings(
    val appTitle: String,
    val marketTab: String,
    val converterTab: String,
    val liveBadge: String,
    val delayedBadge: String,
    val cachedBadge: String,
    val unavailableBadge: String,
    val disputedLabel: String,
    val singleSourceLabel: String,
    val updating: String,
    val delayedBanner: String,
    val offlineCachedBanner: String,
    val offlineReferenceBanner: String,
    val searchPlaceholder: String,
    val pinnedSectionTitle: String,
    val allMarketsTitle: String,
    val emptySearchTitle: String,
    val emptySearchSubtitle: String,
    val emptyPinnedTitle: String,
    val emptyPinnedSubtitle: String,
    val tomanUnit: String,
    val usdUnit: String,
    val high24h: String,
    val low24h: String,
    val sourceLabel: String,
    val intrinsicEstimateLabel: String,
    val bubbleEstimateLabel: String,
    val convertThisAsset: String,
    val pinAsset: String,
    val unpinAsset: String,
    val converterTitle: String,
    val fromLabel: String,
    val toLabel: String,
    val swapLabel: String,
    val quickEquivalentTitle: String,
    val selectAssetTitle: String,
    val settingsTitle: String,
    val themeSection: String,
    val themeLight: String,
    val themeDark: String,
    val themeAmoled: String,
    val languageSection: String,
    val langPersian: String,
    val langEnglish: String,
    val persianDigitsLabel: String,
    val layoutSection: String,
    val layoutGrid: String,
    val layoutList: String,
    val watchlistTitle: String,
    val watchlistSubtitle: String,
    val autoRefreshSection: String,
    val manualRefreshOnly: String,
    val secondsUnit: String,
    val retryLabel: String,
    val lastUpdatePrefix: String,
    val ratePerOnePrefix: String,
    val categoryAll: String,
    val categoryPinned: String,
    val categoryFiat: String,
    val categoryGold: String,
    val categoryCrypto: String,
    val categoryOil: String,
    val tomanAssetName: String,
    val chartInteractiveHint: String,
    val widgetSection: String,
    val widgetTranslucentLabel: String,
    val widgetOpacityLabel: String,
    val widgetHeroAssetLabel: String,
    val widgetPreviewTitle: String,
    val widgetLockPreviewTitle: String,
    val rangeHighLabel: String,
    val rangeLowLabel: String,
    val historyUnavailable: String,
    val updateSection: String,
    val currentVersionLabel: String,
    val checkUpdatesButton: String,
    val checkingUpdatesLabel: String,
    val upToDateLabel: String,
    val updateAvailableTitle: String,
    val downloadUpdateButton: String,
    val viewReleaseButton: String,
    val githubRepoLabel: String,
    val githubRepoPlaceholder: String,
    val updateRepoMissingHint: String,
    val updateCheckErrorLabel: String,
    val laterButton: String,
    val updateCatalogTitle: String,
    val changelogTitle: String,
    val changelogEmptyFallback: String,
    val newVersionLabel: String,
    val downloadingUpdateLabel: String,
    val downloadCompleteLabel: String,
    val installUpdateButton: String,
    val grantInstallPermissionButton: String,
    val installPermissionHint: String,
    val cancelDownloadButton: String,
    val downloadFailedLabel: String,
    val retryDownloadButton: String,
    val openUpdateCatalogButton: String,
    val openInBrowserFallback: String,
    val publishedAtPrefix: String,
    val networkUnavailableBanner: String,
    val liveConfigSection: String,
    val liveConfigSubtitle: String,
    val liveConfigSyncButton: String,
    val liveConfigSyncingLabel: String,
    val liveConfigResetButton: String,
    val liveConfigBuiltInLabel: String,
    val liveConfigVersionPrefix: String,
    val liveConfigLastSyncPrefix: String,
    val liveConfigUrlLabel: String,
    val liveConfigUrlPlaceholder: String,
    val liveConfigSyncedToast: String,
    val liveConfigNoRemoteLabel: String,
    val liveConfigIncompatibleLabel: String,
    val liveConfigErrorLabel: String,
    val liveConfigChangesTitle: String,
    val liveConfigOverridesActiveLabel: String,
    val liveConfigDefaultSummary: String,
    val chartsDisabledNotice: String,
    val updateErrorNetwork: String,
    val updateErrorInvalidUrl: String,
    val updateErrorHttpsFailed: String,
    val updateErrorChecksumMismatch: String,
    val updateErrorMetadataInvalid: String,
    val updateErrorCorruptedApk: String,
    val updateErrorWrongPackage: String,
    val updateErrorOlderVersion: String,
    val updateErrorUnexpectedSigner: String,
    val updateErrorInsufficientStorage: String,
    val updateErrorUnreasonableSize: String,
    val updateErrorIncompleteDownload: String,
    val updateErrorInstallFailed: String,
    val sourceBreakdownTitle: String,
    val sourceBreakdownSubtitle: String,
    val calculatedMainPriceLabel: String,
    val primaryMainPriceLabel: String,
    val lastSuccessfulUpdateLabel: String,
    val configuredSourcesCountPrefix: String,
    val sourceTimestampLabel: String,
    val sourceTimestampUnavailable: String,
    val sourceTimestampUnknown: String,
    val sourceTimestampDateOnly: String,
    val sourceTimestampFuture: String,
    val sourceRawTimestampLabel: String,
    val sourceServedFromSnapshotLabel: String,
    val sourceEvidenceUsedPrefix: String,
    val sourceEvidenceWithoutTimestampSuffix: String,
    val sourceEvidenceStaleSuffix: String,
    val contributionReasonFresh: String,
    val contributionReasonStale: String,
    val contributionReasonDateOnly: String,
    val contributionReasonFuture: String,
    val contributionReasonUnknownTime: String,
    val sourceContributedYes: String,
    val sourceContributedNo: String,
    val sourcePrimaryTag: String,
    val sourceRawQuotePrefix: String,
    val sourceUnitCurrencyToman: String,
    val sourceStatusIncluded: String,
    val sourceStatusRejected: String,
    val sourceStatusDelayed: String,
    val sourceStatusUnavailable: String,
    val sourceStatusInvalid: String,
    val exclusionReasonValidationFailure: String,
    val exclusionReasonDisagreement: String,
    val exclusionReasonStale: String,
    val exclusionReasonInvalid: String,
    val exclusionReasonMissingData: String,
    val exclusionReasonProviderFailure: String,
    val sourceNoRecordsNotice: String,
    val sourceTapHint: String,
    val usdPerBarrelUnit: String,
    val usdPerBarrelShortUnit: String,
    val oilTomanEstimatePrefix: String,
    val change24hUnavailable: String,
    val sourceUnitCurrencyUsdPerBarrel: String,
    val chartModeLine: String,
    val chartModeBar: String,
    val chartPointsSuffix: String,
    val chartGapDetectedNotice: String,
    val periodChangeLabel: String,
    val change24hLabel: String,
    /**
     * Label for a change measured from the start of the drawn range to the point the user is scrubbing.
     * Deliberately not "24h change": the series' first sample is not the exchange's 24h open.
     */
    val chartPointChangeLabel: String,
    val supportDevCardTitle: String,
    val supportDevCardSubtitle: String,
    val supportDevOpenRepo: String,
    val supportCardToggleLabel: String,
    val lockScreenPreAndroid12Notice: String,
    val alertsTitle: String,
    val alertsSubtitle: String,
    val alertsEmptyTitle: String,
    val alertsEmptySubtitle: String,
    val addAlertButton: String,
    val createAlertTitle: String,
    val editAlertTitle: String,
    val alertUpperBoundLabel: String,
    val alertLowerBoundLabel: String,
    val alertBoundHint: String,
    val alertInvalidBoundsError: String,
    val alertEnabledLabel: String,
    val alertRearmButton: String,
    val alertArmedStatus: String,
    val alertTriggeredStatus: String,
    val alertUpperShort: String,
    val alertLowerShort: String,
    val alertTestButton: String,
    val alertTestSentNotice: String,
    val alertTestFailedNotice: String,
    val alertEnableNotificationsAction: String,
    val backAction: String,
    val liveConfigSignatureErrorLabel: String,
    val alertNotificationsDisabledBanner: String,
    val alertSaveButton: String,
    val alertDeleteButton: String,
    val setPriceAlertButton: String,
    val alertNotificationChannelName: String,
    val alertNotificationChannelDesc: String,
    val alertNotificationUpperText: String,
    val alertNotificationLowerText: String,
    val alertTestNotificationTitle: String,
    val alertTestNotificationBody: String,
    val comparisonSectionTitle: String,
    val comparisonSectionSubtitle: String,
    val comparisonDivergenceTag: String,
    val fetchedAtTimestampLabel: String,
    val comparisonVsPrefix: String,
    val freshnessPrefix: String,
    val freshnessJustNow: String,
    val freshnessMinutesAgoSuffix: String,
    val freshnessHoursAgoSuffix: String,
    val freshnessDaysAgoSuffix: String,
    /** Badge shown when a gold/coin quote fails the XAU-derived unit benchmark. */
    val checkUnitLabel: String = "Check unit",
    /** Prefix of the functional freshness line, e.g. "Last sync: 09:37". */
    val lastSyncPrefix: String = "Last sync",
    /** Compact provider count shown in the feed, e.g. "Sources: 4". */
    val sourcesLabel: String = "Sources",
    val sourcesSheetTitle: String = "Data sources",
    val sourcesSheetSubtitle: String = "Every provider behind this feed, when it was last fetched, and what it feeds.",
    val sourcesAssetsLabel: String = "Feeds",
    val sourcesSheetEmpty: String = "No provider reported a price yet.",
    /** Content description of the info button that opens the sources sheet. */
    val sourcesInfoAction: String = "Show data sources",
    /** Separator between asset names inside one provider row. */
    val sourcesListSeparator: String = ", ",
    /** Label for a dollar-pegged stablecoin, e.g. "$1 = peg" / «ثابت $۱». */
    val stablecoinPegLabel: String = "\$1 = peg",
    /** One-word marker for a quote that is not fresh, used by the widgets instead of a clock. */
    val staleShortLabel: String = "stale",
    /**
     * The sources sheet's "not answering right now" section. Grouped in one value on purpose: ChandStrings
     * already sits near the JVM's 255-slot limit for its synthetic default-arguments constructor, so new
     * strings must not be added as individual parameters.
     */
    val outage: SourceOutageStrings = SourceOutageStrings(),
    /** USD/USDT spread section of the USD and USDT detail sheets (grouped for the same reason). */
    val spread: SpreadStrings = SpreadStrings()
) {
    /** Why a provider is listed under [SourceOutageStrings.title]. */
    fun outageReason(kind: ProviderFailureKind): String = outage.reason(kind)

    /** "+3" suffix for a provider row that feeds more assets than the row can list. */
    fun sourcesMoreCount(count: Int): String = "+" + count
    fun categoryLabel(category: AssetCategory): String = when (category) {
        AssetCategory.ALL -> categoryAll
        AssetCategory.PINNED -> categoryPinned
        AssetCategory.FIAT -> categoryFiat
        AssetCategory.GOLD -> categoryGold
        AssetCategory.CRYPTO -> categoryCrypto
        AssetCategory.OIL -> categoryOil
    }

    fun updateErrorMessage(reason: UpdateErrorReason): String = when (reason) {
        UpdateErrorReason.NETWORK_FAILURE -> updateErrorNetwork
        UpdateErrorReason.INVALID_URL -> updateErrorInvalidUrl
        UpdateErrorReason.HTTPS_VALIDATION_FAILED -> updateErrorHttpsFailed
        UpdateErrorReason.CHECKSUM_MISMATCH -> updateErrorChecksumMismatch
        UpdateErrorReason.METADATA_INVALID -> updateErrorMetadataInvalid
        UpdateErrorReason.CORRUPTED_APK -> updateErrorCorruptedApk
        UpdateErrorReason.WRONG_PACKAGE_NAME -> updateErrorWrongPackage
        UpdateErrorReason.OLDER_OR_EQUAL_VERSION -> updateErrorOlderVersion
        UpdateErrorReason.UNEXPECTED_SIGNER -> updateErrorUnexpectedSigner
        UpdateErrorReason.INSUFFICIENT_STORAGE -> updateErrorInsufficientStorage
        UpdateErrorReason.UNREASONABLE_FILE_SIZE -> updateErrorUnreasonableSize
        UpdateErrorReason.INCOMPLETE_DOWNLOAD -> updateErrorIncompleteDownload
        UpdateErrorReason.INSTALL_FAILED -> updateErrorInstallFailed
    }
}

val FaStrings = ChandStrings(
    appTitle = "نرخ‌نما",
    marketTab = "بازار",
    converterTab = "مبدل",
    liveBadge = "زنده",
    delayedBadge = "با تأخیر",
    cachedBadge = "ذخیره‌شده",
    unavailableBadge = "ناموجود",
    disputedLabel = "اختلاف منبع",
    singleSourceLabel = "تک‌منبع",
    updating = "بروزرسانی...",
    delayedBanner = "برخی نرخ‌ها با تأخیر منبع دریافت شده‌اند",
    offlineCachedBanner = "حالت آفلاین — نمایش آخرین نرخ ذخیره شده",
    offlineReferenceBanner = "حالت آفلاین — نرخ مرجع پایه (برای نرخ لحظه‌ای آنلاین شوید)",
    searchPlaceholder = "جستجوی دلار، یورو، طلا، بیت‌کوین...",
    pinnedSectionTitle = "برگزیده‌ها",
    allMarketsTitle = "همه نرخ‌ها",
    emptySearchTitle = "موردی پیدا نشد",
    emptySearchSubtitle = "نام فارسی، انگلیسی یا نماد ارز دیگری را امتحان کنید.",
    emptyPinnedTitle = "هیچ ارزی پین نشده است",
    emptyPinnedSubtitle = "با دکمه + ارزهای مورد علاقه خود را انتخاب کنید.",
    tomanUnit = "تومان",
    usdUnit = "دلار",
    high24h = "سقف ۲۴ساعت",
    low24h = "کف ۲۴ساعت",
    sourceLabel = "منبع",
    intrinsicEstimateLabel = "ارزش ذاتی (تخمین)",
    bubbleEstimateLabel = "حباب سکه (تخمین)",
    convertThisAsset = "تبدیل این دارایی",
    pinAsset = "سنجاق کردن",
    unpinAsset = "حذف سنجاق",
    converterTitle = "مبدل سریع",
    fromLabel = "مبدا",
    toLabel = "مقصد",
    swapLabel = "جابه‌جایی مبدا و مقصد",
    quickEquivalentTitle = "معادل لحظه‌ای در سایر بازارها",
    selectAssetTitle = "انتخاب ارز یا دارایی",
    settingsTitle = "ظاهر و تنظیمات",
    themeSection = "تم نمایش",
    themeLight = "روشن",
    themeDark = "تیره",
    themeAmoled = "مشکی AMOLED",
    languageSection = "زبان برنامه",
    langPersian = "فارسی (راست‌چین)",
    langEnglish = "English (LTR)",
    persianDigitsLabel = "نمایش ارقام فارسی (۱۲۳)",
    layoutSection = "نحوه نمایش کارت‌ها",
    layoutGrid = "کارت دوتایی",
    layoutList = "لیست ردیفی",
    watchlistTitle = "مدیریت کارت‌های برگزیده",
    watchlistSubtitle = "ارزهایی را که می‌خواهید در صفحه اصلی و ویجت‌ها نمایش داده شوند انتخاب کنید.",
    autoRefreshSection = "بروزرسانی خودکار",
    manualRefreshOnly = "دستی",
    secondsUnit = "ثانیه",
    retryLabel = "تلاش مجدد",
    lastUpdatePrefix = "بروزرسانی:",
    ratePerOnePrefix = "هر ۱ واحد =",
    categoryAll = "همه",
    categoryPinned = "پین‌شده",
    categoryFiat = "ارزها",
    categoryGold = "طلا و سکه",
    categoryCrypto = "رمزارز",
    categoryOil = "نفت خام",
    tomanAssetName = "تومان ایران",
    chartInteractiveHint = "برای مشاهده قیمت دقیق روی نمودار بکشید",
    widgetSection = "ویجت صفحه اصلی",
    widgetTranslucentLabel = "حالت نیمه‌شفاف (Translucent)",
    widgetOpacityLabel = "شفافیت شیشه‌ای ویجت",
    widgetHeroAssetLabel = "دارایی اصلی ویجت ۱×۱",
    widgetPreviewTitle = "پیش‌نمایش ویجت 2×1 (دلار، یورو، طلا)",
    widgetLockPreviewTitle = "پیش‌نمایش ویجت لاک‌اسکرین (بدون پس‌زمینه)",
    rangeHighLabel = "سقف بازه",
    rangeLowLabel = "کف بازه",
    historyUnavailable = "تاریخچه واقعی در دسترس نیست",
    updateSection = "بروزرسانی برنامه",
    currentVersionLabel = "نسخه فعلی",
    checkUpdatesButton = "بررسی نسخه جدید",
    checkingUpdatesLabel = "در حال بررسی...",
    upToDateLabel = "برنامه به آخرین نسخه بروز است",
    updateAvailableTitle = "نسخه جدید آماده دانلود است",
    downloadUpdateButton = "دانلود و نصب آپدیت",
    viewReleaseButton = "صفحه انتشار گیت‌هاب",
    githubRepoLabel = "مخزن گیت‌هاب (owner/repo)",
    githubRepoPlaceholder = "thepoo7an/chand-iran-currency-gold-crypto",
    updateRepoMissingHint = "نام مخزن گیت‌هاب را برای بررسی نسخه جدید وارد کنید.",
    updateCheckErrorLabel = "خطا در بررسی نسخه جدید",
    laterButton = "بعداً",
    updateCatalogTitle = "کاتالوگ بروزرسانی",
    changelogTitle = "تغییرات نسخه جدید",
    changelogEmptyFallback = "جزئیات کامل تغییرات این نسخه در صفحهٔ انتشار آن در دسترس است.",
    newVersionLabel = "نسخه جدید",
    downloadingUpdateLabel = "در حال دانلود فایل نصب داخل برنامه...",
    downloadCompleteLabel = "دانلود کامل شد و آماده نصب است",
    installUpdateButton = "نصب نسخه جدید",
    grantInstallPermissionButton = "اجازه نصب از این برنامه",
    installPermissionHint = "برای نصب مستقیم، گزینه «اجازه نصب از این منبع» را در تنظیمات گوشی فعال کنید.",
    cancelDownloadButton = "لغو دانلود",
    downloadFailedLabel = "خطا در دانلود فایل بروزرسانی",
    retryDownloadButton = "تلاش مجدد دانلود",
    openUpdateCatalogButton = "مشاهده کاتالوگ تغییرات و آپدیت",
    openInBrowserFallback = "دانلود از مرورگر",
    publishedAtPrefix = "انتشار:",
    networkUnavailableBanner = "اتصال اینترنت برقرار نیست و نرخ ذخیره‌شده‌ای وجود ندارد",
    liveConfigSection = "بروزرسانی آنلاین قوانین و منابع (بدون نصب APK)",
    liveConfigSubtitle = "دریافت خودکار آدرس سرورها، ارزهای جدید، آستانه اعتبارسنجی و اصلاحات فوری بدون دانلود نسخه جدید",
    liveConfigSyncButton = "همگام‌سازی آنلاین",
    liveConfigSyncingLabel = "در حال دریافت...",
    liveConfigResetButton = "بازگشت به تنظیم پایه",
    liveConfigBuiltInLabel = "تنظیمات پایه داخلی فعال است",
    liveConfigVersionPrefix = "نسخه پیکربندی آنلاین:",
    liveConfigLastSyncPrefix = "آخرین همگام‌سازی:",
    liveConfigUrlLabel = "آدرس مستقیم پیکربندی آنلاین (HTTPS اختیاری)",
    liveConfigUrlPlaceholder = "خالی = دریافت خودکار از مخزن گیت‌هاب / CDN",
    liveConfigSyncedToast = "اصلاحات و تنظیمات آنلاین با موفقیت اعمال شد",
    liveConfigNoRemoteLabel = "فایل پیکربندی آنلاین در مخزن پیدا نشد — تنظیم پایه فعال است",
    liveConfigIncompatibleLabel = "این پیکربندی آنلاین برای نسخه جدیدتر برنامه است",
    liveConfigErrorLabel = "خطا در دریافت تنظیمات آنلاین",
    liveConfigChangesTitle = "تغییرات اعمال‌شده روی این نسخه",
    liveConfigOverridesActiveLabel = "قانون فعال",
    liveConfigDefaultSummary = "تنظیمات لحظه‌ای منابع و دارایی‌ها به‌روز است",
    chartsDisabledNotice = "نمایش نمودار تاریخی موقتاً توسط تنظیمات آنلاین غیرفعال شده است",
    updateErrorNetwork = "خطای شبکه هنگام دریافت بروزرسانی. اتصال اینترنت را بررسی و دوباره تلاش کنید.",
    updateErrorInvalidUrl = "نشانی دانلود بروزرسانی نامعتبر یا از دامنه غیرمطمئن است.",
    updateErrorHttpsFailed = "ارتباط امن HTTPS برقرار نشد یا تغییر مسیر ناامن به HTTP شناسایی شد.",
    updateErrorChecksumMismatch = "عدم تطابق اثر انگشت SHA-256 فایل؛ بسته دانلودشده ممکن است دستکاری شده باشد.",
    updateErrorMetadataInvalid = "اطلاعات امنیتی و هش انتشار ناقص یا نامعتبر است؛ دانلود مستقیم انجام نشد.",
    updateErrorCorruptedApk = "فایل APK دانلودشده آسیب دیده یا ساختار معتبری ندارد.",
    updateErrorWrongPackage = "شناسه بسته فایل دانلودشده با شناسه برنامه نرخ‌نما (ir.thepoo7an.chand) مطابقت ندارد.",
    updateErrorOlderVersion = "نسخه فایل دانلودشده جدیدتر از نسخه فعلی نیست و نصب مسدود شد.",
    updateErrorUnexpectedSigner = "امضای دیجیتال فایل با گواهی رسمی انتشار مطابقت ندارد.",
    updateErrorInsufficientStorage = "فضای ذخیره‌سازی دستگاه برای دانلود و بررسی بسته بروزرسانی کافی نیست.",
    updateErrorUnreasonableSize = "حجم فایل بروزرسانی خارج از محدوده مجاز و غیرعادی است.",
    updateErrorIncompleteDownload = "دانلود فایل بروزرسانی ناقص یا خالی است. لطفاً دوباره تلاش کنید.",
    updateErrorInstallFailed = "باز کردن نصب‌کننده اندروید با خطا مواجه شد.",
    sourceBreakdownTitle = "جزئیات منابع نرخ بازار",
    sourceBreakdownSubtitle = "نرخ‌های گزارش‌شده از منابع فعال و وضعیت مشارکت در قیمت نهایی",
    calculatedMainPriceLabel = "قیمت نهایی محاسبه‌شده",
    primaryMainPriceLabel = "قیمت نهایی نمایش‌داده‌شده",
    lastSuccessfulUpdateLabel = "آخرین بروزرسانی موفق",
    configuredSourcesCountPrefix = "منابع پیکربندی‌شده:",
    sourceTimestampLabel = "زمان منبع",
    sourceTimestampUnavailable = "زمان منبع در دسترس نیست",
    sourceTimestampUnknown = "نامعلوم (منبع زمان مشاهده منتشر نکرده)",
    sourceTimestampDateOnly = "فقط تاریخ (ساعتی منتشر نشده)",
    sourceTimestampFuture = "نامعتبر (در آینده)",
    sourceRawTimestampLabel = "مقدار خام منبع:",
    sourceServedFromSnapshotLabel = "نمایش از آخرین اسنپ‌شات",
    sourceEvidenceUsedPrefix = "منابع موثر:",
    sourceEvidenceWithoutTimestampSuffix = "بدون زمان مشاهده",
    sourceEvidenceStaleSuffix = "کهنه",
    contributionReasonFresh = "در قیمت نهایی استفاده شد؛ مشاهدهٔ منبع تازه است",
    contributionReasonStale = "در قیمت نهایی استفاده شد؛ اما مشاهدهٔ منبع کهنه است",
    contributionReasonDateOnly = "در قیمت نهایی استفاده شد؛ منبع فقط تاریخ منتشر کرده است",
    contributionReasonFuture = "در قیمت نهایی استفاده شد؛ زمان منبع معتبر نیست",
    contributionReasonUnknownTime = "در قیمت نهایی استفاده شد؛ زمان مشاهده نامعلوم است",
    sourceContributedYes = "موثر در قیمت نهایی",
    sourceContributedNo = "بدون اثر در قیمت نهایی",
    sourcePrimaryTag = "منبع اصلی",
    sourceRawQuotePrefix = "نرخ پایه:",
    sourceUnitCurrencyToman = "تومان (TMN)",
    sourceStatusIncluded = "پذیرفته‌شده",
    sourceStatusRejected = "ردشده",
    sourceStatusDelayed = "با تأخیر",
    sourceStatusUnavailable = "ناموجود",
    sourceStatusInvalid = "نامعتبر",
    exclusionReasonValidationFailure = "عدم عبور از اعتبارسنجی",
    exclusionReasonDisagreement = "اختلاف بیش از حد مجاز با سایر منابع",
    exclusionReasonStale = "داده قدیمی و منقضی (تأخیر منبع)",
    exclusionReasonInvalid = "پاسخ نامعتبر یا خارج از محدوده مجاز",
    exclusionReasonMissingData = "عدم وجود داده برای این دارایی",
    exclusionReasonProviderFailure = "عدم پاسخگویی ارائه‌دهنده",
    sourceNoRecordsNotice = "جزئیات منابع برای این نرخ پایه آفلاین در دسترس نیست.",
    sourceTapHint = "مشاهده منابع",
    usdPerBarrelUnit = "دلار / بشکه",
    usdPerBarrelShortUnit = "USD/bbl",
    oilTomanEstimatePrefix = "تخمین بر اساس دلار:",
    change24hUnavailable = "تغییر ۲۴ساعت ناموجود",
    sourceUnitCurrencyUsdPerBarrel = "دلار / بشکه (USD/bbl)",
    chartModeLine = "خطی",
    chartModeBar = "میله‌ای",
    chartPointsSuffix = "نقطه",
    chartGapDetectedNotice = "وقفه داده",
    periodChangeLabel = "تغییر بازه",
    change24hLabel = "تغییر ۲۴ساعت",
    chartPointChangeLabel = "تغییر تا این نقطه",
    supportDevCardTitle = "حمایت از توسعه متن‌باز",
    supportDevCardSubtitle = "نرخ‌نما همیشه رایگان و بدون تبلیغات است. با ستاره در گیت‌هاب از توسعه پروژه حمایت کنید.",
    supportDevOpenRepo = "مشاهده مخزن گیت‌هاب",
    supportCardToggleLabel = "نمایش کارت حمایت از توسعه در صفحه بازار",
    lockScreenPreAndroid12Notice = "ویجت صفحه قفل نیازمند اندروید ۱۲ به بالا (API 31+) است. در این دستگاه این ویجت روی صفحه اصلی قرار می‌گیرد.",
    alertsTitle = "هشدارهای قیمت",
    alertsSubtitle = "بررسی پس‌زمینه هر ۱۵ دقیقه هنگام اتصال اینترنت بدون دسترسی اضافه",
    alertsEmptyTitle = "هشداری ثبت نشده است",
    alertsEmptySubtitle = "برای دلار، طلا، سکه یا رمزارز حد بالا یا پایین تومانی تعریف کنید.",
    addAlertButton = "افزودن هشدار",
    createAlertTitle = "ایجاد هشدار قیمت",
    editAlertTitle = "ویرایش هشدار قیمت",
    alertUpperBoundLabel = "حد بالای قیمت (تومان)",
    alertLowerBoundLabel = "حد پایین قیمت (تومان)",
    alertBoundHint = "حداقل یکی از دو حد بالا یا پایین را به تومان وارد کنید.",
    alertInvalidBoundsError = "لطفاً مبلغ معتبر وارد کنید (حد بالا باید بیشتر از حد پایین باشد).",
    alertEnabledLabel = "فعال",
    alertRearmButton = "فعال‌سازی مجدد",
    alertArmedStatus = "در حال پایش",
    alertTriggeredStatus = "اعلام‌شده",
    alertUpperShort = "بالا:",
    alertLowerShort = "پایین:",
    alertTestButton = "تست هشدار",
    alertTestSentNotice = "اعلان آزمایشی ارسال شد",
    alertTestFailedNotice = "اعلان ارسال نشد؛ ابتدا اجازه اعلان را برای برنامه فعال کنید.",
    alertEnableNotificationsAction = "فعال‌سازی اعلان‌ها",
    backAction = "بازگشت",
    liveConfigSignatureErrorLabel = "امضای پیکربندی معتبر نیست؛ به‌روزرسانی رد شد و تنظیمات قبلی حفظ می‌شود.",
    alertNotificationsDisabledBanner = "اعلان‌های برنامه در تنظیمات اندروید غیرفعال است؛ برای دریافت هشدار در پس‌زمینه آن را فعال کنید.",
    alertSaveButton = "ذخیره هشدار",
    alertDeleteButton = "حذف هشدار",
    setPriceAlertButton = "تنظیم هشدار قیمت",
    alertNotificationChannelName = "هشدارهای قیمت نرخ‌نما",
    alertNotificationChannelDesc = "اعلان عبور قیمت دارایی‌ها از آستانه‌های انتخاب‌شده",
    alertNotificationUpperText = "به حد بالای تعیین‌شده رسید",
    alertNotificationLowerText = "به حد پایین تعیین‌شده رسید",
    alertTestNotificationTitle = "تست هشدار قیمت نرخ‌نما",
    alertTestNotificationBody = "اعلان‌های هشدار قیمت به‌درستی پیکربندی شده‌اند.",
    comparisonSectionTitle = "مقایسه چندمنبعی نرخ‌ها",
    comparisonSectionSubtitle = "نمایش اختلاف لحظه‌ای بین منابع معتبر بازار آزاد روی کارت‌ها",
    comparisonDivergenceTag = "اختلاف > ۰.۵٪",
    fetchedAtTimestampLabel = "زمان دریافت",
    comparisonVsPrefix = "نسبت به",
    freshnessPrefix = "بروزرسانی:",
    freshnessJustNow = "هم‌اکنون",
    freshnessMinutesAgoSuffix = "دقیقه پیش",
    freshnessHoursAgoSuffix = "ساعت پیش",
    freshnessDaysAgoSuffix = "روز پیش",
    checkUnitLabel = "بازبینی واحد",
    lastSyncPrefix = "آخرین همگام‌سازی",
    sourcesLabel = "منابع",
    sourcesSheetTitle = "منابع داده",
    sourcesSheetSubtitle = "هر ارائه‌دهنده‌ای که این فهرست را می‌سازد، زمان آخرین دریافت و دارایی‌هایی که تغذیه می‌کند.",
    sourcesAssetsLabel = "دارایی‌ها",
    sourcesSheetEmpty = "هنوز هیچ منبعی قیمتی ارسال نکرده است.",
    sourcesInfoAction = "نمایش منابع داده",
    sourcesListSeparator = "، ",
    stablecoinPegLabel = "ثابت \$۱",
    staleShortLabel = "کهنه",
    outage = SourceOutageStrings(
        title = "منابعی که الان پاسخ نمی‌دهند",
        hint = "قیمت این منابع ممکن است قدیمی‌تر باشد؛ آخرین قیمت معتبر نگه داشته می‌شود.",
        lastSuccessLabel = "آخرین پاسخ موفق",
        neverSucceeded = "ثبت نشده",
        pausedUntilLabel = "تلاش دوباره بعد از",
        blocked = "دسترسی رد شد (HTTP 403/451)",
        rateLimited = "محدودیت تعداد درخواست (HTTP 429)",
        unreachable = "در دسترس نیست (احتمالاً فیلتر)",
        offline = "اتصال اینترنت برقرار نیست",
        timeout = "زمان پاسخ تمام شد",
        serverError = "خطای سرور",
        malformed = "پاسخ قابل استفاده نبود",
        empty = "قیمتی منتشر نشد",
        unknown = "خطای نامشخص"
    ),
    spread = SpreadStrings(
        title = "فاصله دلار آزاد و تتر",
        hint = "از قیمت‌هایی که همین گوشی ثبت کرده؛ فقط وقتی هر دو نرخ تازه بوده‌اند.",
        latestLabel = "آخرین",
        lowLabel = "کمترین",
        highLabel = "بیشترین",
        collecting = "در حال جمع‌آوری داده"
    )
)

val EnStrings = ChandStrings(
    appTitle = "Nerkhnama",
    marketTab = "Markets",
    converterTab = "Converter",
    liveBadge = "LIVE",
    delayedBadge = "DELAYED",
    cachedBadge = "CACHED",
    unavailableBadge = "N/A",
    disputedLabel = "Disputed",
    singleSourceLabel = "1 Source",
    updating = "Updating...",
    delayedBanner = "Delayed quotes — source timestamps are older than threshold",
    offlineCachedBanner = "Offline — showing last cached rates",
    offlineReferenceBanner = "Offline — baseline reference rates (connect to sync live)",
    searchPlaceholder = "Search USD, EUR, Gold, Bitcoin...",
    pinnedSectionTitle = "Pinned",
    allMarketsTitle = "All Rates",
    emptySearchTitle = "No matching assets",
    emptySearchSubtitle = "Try searching another currency name or ticker.",
    emptyPinnedTitle = "No pinned assets yet",
    emptyPinnedSubtitle = "Tap + to pin your favorite currencies to the grid.",
    tomanUnit = "TMN",
    usdUnit = "USD",
    high24h = "24h High",
    low24h = "24h Low",
    sourceLabel = "Source",
    intrinsicEstimateLabel = "Intrinsic (est.)",
    bubbleEstimateLabel = "Bubble (est.)",
    convertThisAsset = "Convert Asset",
    pinAsset = "Pin to Top",
    unpinAsset = "Unpin",
    converterTitle = "Quick Converter",
    fromLabel = "From",
    toLabel = "To",
    swapLabel = "Swap currencies",
    quickEquivalentTitle = "Live Equivalents",
    selectAssetTitle = "Choose Currency or Asset",
    settingsTitle = "Appearance & Settings",
    themeSection = "Theme",
    themeLight = "Light",
    themeDark = "Dark",
    themeAmoled = "AMOLED",
    languageSection = "Language",
    langPersian = "فارسی (RTL)",
    langEnglish = "English (LTR)",
    persianDigitsLabel = "Persian Digits (۱۲۳)",
    layoutSection = "Card Layout",
    layoutGrid = "2-Column Grid",
    layoutList = "List View",
    watchlistTitle = "Customize Watchlist",
    watchlistSubtitle = "Choose which currencies & assets stay pinned on your home grid and widgets.",
    autoRefreshSection = "Auto Refresh",
    manualRefreshOnly = "Manual",
    secondsUnit = "s",
    retryLabel = "Retry",
    lastUpdatePrefix = "Updated:",
    ratePerOnePrefix = "1 unit =",
    categoryAll = "All",
    categoryPinned = "Pinned",
    categoryFiat = "Currencies",
    categoryGold = "Gold & Coin",
    categoryCrypto = "Crypto",
    categoryOil = "Crude Oil",
    tomanAssetName = "Iranian Toman",
    chartInteractiveHint = "Drag across the chart to inspect price points",
    widgetSection = "Home Screen Widgets",
    widgetTranslucentLabel = "Translucent Glass Style",
    widgetOpacityLabel = "Glass Opacity",
    widgetHeroAssetLabel = "1×1 Hero Widget Asset",
    widgetPreviewTitle = "2×1 Compact Preview (USD • EUR • GOLD)",
    widgetLockPreviewTitle = "Lock Screen Widget Preview (No Background)",
    rangeHighLabel = "Range High",
    rangeLowLabel = "Range Low",
    historyUnavailable = "Real history unavailable offline",
    updateSection = "App Updates",
    currentVersionLabel = "Current Version",
    checkUpdatesButton = "Check for Updates",
    checkingUpdatesLabel = "Checking...",
    upToDateLabel = "You are on the latest version",
    updateAvailableTitle = "New Update Available",
    downloadUpdateButton = "Download & Install",
    viewReleaseButton = "Release Page",
    githubRepoLabel = "GitHub Repository (owner/repo)",
    githubRepoPlaceholder = "thepoo7an/chand-iran-currency-gold-crypto",
    updateRepoMissingHint = "Enter your GitHub repository (owner/repo) to check releases.",
    updateCheckErrorLabel = "Could not check GitHub Releases",
    laterButton = "Later",
    updateCatalogTitle = "Update Catalog",
    changelogTitle = "What's New in This Version",
    changelogEmptyFallback = "The full change list for this release is on its release page.",
    newVersionLabel = "New Version",
    downloadingUpdateLabel = "Downloading update inside app...",
    downloadCompleteLabel = "Download complete — ready to install",
    installUpdateButton = "Install Update",
    grantInstallPermissionButton = "Allow App Installs",
    installPermissionHint = "Enable \"Install unknown apps\" in Android settings to finish installing.",
    cancelDownloadButton = "Cancel",
    downloadFailedLabel = "Could not download update package",
    retryDownloadButton = "Retry Download",
    openUpdateCatalogButton = "View Changelog & Update",
    openInBrowserFallback = "Download in Browser",
    publishedAtPrefix = "Published:",
    networkUnavailableBanner = "No internet connection and no cached rates available",
    liveConfigSection = "Online Live Patch & Rules (No APK Install)",
    liveConfigSubtitle = "Apply API mirror fixes, new currencies, validation thresholds, and feature flags live without downloading a new APK",
    liveConfigSyncButton = "Sync Online Rules",
    liveConfigSyncingLabel = "Syncing...",
    liveConfigResetButton = "Reset Built-in",
    liveConfigBuiltInLabel = "Using built-in default rules",
    liveConfigVersionPrefix = "Live Config v",
    liveConfigLastSyncPrefix = "Last synced:",
    liveConfigUrlLabel = "Custom Live Config URL (Optional HTTPS)",
    liveConfigUrlPlaceholder = "Blank = auto-fetch from GitHub / jsDelivr CDN",
    liveConfigSyncedToast = "Online rules applied cleanly to current version",
    liveConfigNoRemoteLabel = "No remote chand-live-config.json published yet — using built-in rules",
    liveConfigIncompatibleLabel = "Remote config targets a newer app version",
    liveConfigErrorLabel = "Could not fetch online configuration",
    liveConfigChangesTitle = "Live Changes Applied Now",
    liveConfigOverridesActiveLabel = "active rule(s)",
    liveConfigDefaultSummary = "Online endpoints and market rules are up to date",
    chartsDisabledNotice = "Historical charts are temporarily paused via online configuration",
    updateErrorNetwork = "Network error while fetching update. Check your connection and retry.",
    updateErrorInvalidUrl = "Invalid or untrusted update download URL.",
    updateErrorHttpsFailed = "HTTPS verification failed or an insecure HTTP redirect downgrade was blocked.",
    updateErrorChecksumMismatch = "SHA-256 checksum mismatch — downloaded APK does not match trusted release metadata.",
    updateErrorMetadataInvalid = "Release verification metadata is missing, incomplete, or inconsistent.",
    updateErrorCorruptedApk = "Downloaded APK archive is corrupted or structurally invalid.",
    updateErrorWrongPackage = "APK package name does not match ir.thepoo7an.chand.",
    updateErrorOlderVersion = "APK version code is not newer than the currently installed build.",
    updateErrorUnexpectedSigner = "APK signing certificate does not match the trusted production release key.",
    updateErrorInsufficientStorage = "Insufficient device storage available to download and verify the update.",
    updateErrorUnreasonableSize = "Update APK size is outside allowed safety bounds.",
    updateErrorIncompleteDownload = "Downloaded APK was empty or incomplete. Please retry.",
    updateErrorInstallFailed = "Could not launch the Android package installer.",
    sourceBreakdownTitle = "Market Source Breakdown",
    sourceBreakdownSubtitle = "Reported prices, source timestamps, and inclusion status across active providers",
    calculatedMainPriceLabel = "Calculated Main Price",
    primaryMainPriceLabel = "Displayed Main Price",
    lastSuccessfulUpdateLabel = "Last Successful Update",
    configuredSourcesCountPrefix = "Configured Sources:",
    sourceTimestampLabel = "Source Timestamp",
    sourceTimestampUnavailable = "Source timestamp unavailable",
    sourceTimestampUnknown = "Unknown (the provider published no observation time)",
    sourceTimestampDateOnly = "Date only (no time published)",
    sourceTimestampFuture = "Invalid (in the future)",
    sourceRawTimestampLabel = "Raw source value:",
    sourceServedFromSnapshotLabel = "Served from the stored snapshot",
    sourceEvidenceUsedPrefix = "Sources used:",
    sourceEvidenceWithoutTimestampSuffix = "without an observation time",
    sourceEvidenceStaleSuffix = "stale",
    contributionReasonFresh = "Used in the final price; the provider's observation is fresh",
    contributionReasonStale = "Used in the final price, but the provider's observation is stale",
    contributionReasonDateOnly = "Used in the final price; the provider published a date only",
    contributionReasonFuture = "Used in the final price; the provider's time is not trustworthy",
    contributionReasonUnknownTime = "Used in the final price; the observation time is unknown",
    sourceContributedYes = "Contributed to final price",
    sourceContributedNo = "Did not contribute to final price",
    sourcePrimaryTag = "Primary",
    sourceRawQuotePrefix = "Raw quote:",
    sourceUnitCurrencyToman = "Toman (TMN)",
    sourceStatusIncluded = "INCLUDED",
    sourceStatusRejected = "REJECTED",
    sourceStatusDelayed = "DELAYED",
    sourceStatusUnavailable = "UNAVAILABLE",
    sourceStatusInvalid = "INVALID",
    exclusionReasonValidationFailure = "Validation failure",
    exclusionReasonDisagreement = "Excessive disagreement",
    exclusionReasonStale = "Stale data",
    exclusionReasonInvalid = "Invalid response",
    exclusionReasonMissingData = "Missing data",
    exclusionReasonProviderFailure = "No provider response",
    sourceNoRecordsNotice = "Per-source details are unavailable for offline reference baseline rates.",
    sourceTapHint = "View sources",
    usdPerBarrelUnit = "USD / barrel",
    usdPerBarrelShortUnit = "USD/bbl",
    oilTomanEstimatePrefix = "Est. via USD/TMN:",
    change24hUnavailable = "24h chg N/A",
    sourceUnitCurrencyUsdPerBarrel = "USD / barrel",
    chartModeLine = "Line",
    chartModeBar = "Bar",
    chartPointsSuffix = "pts",
    chartGapDetectedNotice = "Data gap",
    periodChangeLabel = "Period Change",
    change24hLabel = "24h Change",
    chartPointChangeLabel = "Change to this point",
    supportDevCardTitle = "Support Development",
    supportDevCardSubtitle = "Nerkhnama is 100% open-source with zero ads or trackers. Star the repository on GitHub.",
    supportDevOpenRepo = "Open GitHub Repo",
    supportCardToggleLabel = "Show \"Support development\" card on Market feed",
    lockScreenPreAndroid12Notice = "Lock-screen (keyguard) widgets require Android 12+ (API 31+). On this OS version, the widget installs on your Home screen.",
    alertsTitle = "Price Alerts",
    alertsSubtitle = "Checked every 15 min on network connection while active alerts exist",
    alertsEmptyTitle = "No price alerts yet",
    alertsEmptySubtitle = "Set an upper or lower Toman target for USD, Gold, Coins, or Crypto.",
    addAlertButton = "Add Alert",
    createAlertTitle = "New Price Alert",
    editAlertTitle = "Edit Price Alert",
    alertUpperBoundLabel = "Upper Target (TMN)",
    alertLowerBoundLabel = "Lower Target (TMN)",
    alertBoundHint = "Enter an upper target, a lower target, or both in Toman.",
    alertInvalidBoundsError = "Enter positive Toman thresholds (upper must exceed lower).",
    alertEnabledLabel = "Enabled",
    alertRearmButton = "Re-arm",
    alertArmedStatus = "Monitoring",
    alertTriggeredStatus = "Triggered",
    alertUpperShort = "Above:",
    alertLowerShort = "Below:",
    alertTestButton = "Test alert",
    alertTestSentNotice = "Test alert notification sent",
    alertTestFailedNotice = "Notification was not delivered — allow notifications for Nerkhnama first.",
    alertEnableNotificationsAction = "Enable notifications",
    backAction = "Back",
    liveConfigSignatureErrorLabel = "Config signature is invalid — the update was rejected and the previous config kept.",
    alertNotificationsDisabledBanner = "Notifications are disabled for Nerkhnama in Android settings; enable them to receive background alerts.",
    alertSaveButton = "Save Alert",
    alertDeleteButton = "Delete",
    setPriceAlertButton = "Set Price Alert",
    alertNotificationChannelName = "Nerkhnama Price Alerts",
    alertNotificationChannelDesc = "Notifies when tracked market rates cross your target bounds",
    alertNotificationUpperText = "Crossed above target",
    alertNotificationLowerText = "Crossed below target",
    alertTestNotificationTitle = "Nerkhnama Test Alert",
    alertTestNotificationBody = "Price alert notifications are working on this device.",
    comparisonSectionTitle = "Multi-Source Price Comparison",
    comparisonSectionSubtitle = "Show subtle live spread badges across Tehran providers & benchmarks",
    comparisonDivergenceTag = "Spread > 0.5%",
    fetchedAtTimestampLabel = "Fetched At",
    comparisonVsPrefix = "vs",
    freshnessPrefix = "Updated",
    freshnessJustNow = "just now",
    freshnessMinutesAgoSuffix = "m ago",
    freshnessHoursAgoSuffix = "h ago",
    freshnessDaysAgoSuffix = "d ago",
    checkUnitLabel = "Check unit",
    lastSyncPrefix = "Last sync",
    sourcesLabel = "Sources",
    sourcesSheetTitle = "Data sources",
    sourcesSheetSubtitle = "Every provider behind this feed, when it was last fetched, and what it feeds.",
    sourcesAssetsLabel = "Feeds",
    sourcesSheetEmpty = "No provider reported a price yet.",
    sourcesInfoAction = "Show data sources",
    sourcesListSeparator = ", ",
    stablecoinPegLabel = "\$1 = peg",
    staleShortLabel = "stale",
    outage = SourceOutageStrings(),
    spread = SpreadStrings()
)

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

fun stringsFor(language: AppLanguage): ChandStrings =
    if (language == AppLanguage.FA) FaStrings else EnStrings

object NumberFormatters {
    private val usSymbols = DecimalFormatSymbols(Locale.US)
    private val integerFmt = DecimalFormat("#,##0", usSymbols)
    private val twoDecimalFmt = DecimalFormat("#,##0.##", usSymbols)
    private val fourDecimalFmt = DecimalFormat("#,##0.####", usSymbols)
    private val eightDecimalFmt = DecimalFormat("#,##0.########", usSymbols)

    fun toPersianDigits(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            sb.append(
                when (ch) {
                    '0' -> '۰'
                    '1' -> '۱'
                    '2' -> '۲'
                    '3' -> '۳'
                    '4' -> '۴'
                    '5' -> '۵'
                    '6' -> '۶'
                    '7' -> '۷'
                    '8' -> '۸'
                    '9' -> '۹'
                    else -> ch
                }
            )
        }
        return sb.toString()
    }

    fun applyDigits(text: String, usePersianDigits: Boolean): String =
        if (usePersianDigits) toPersianDigits(text) else text

    fun formatToman(amount: Double, usePersianDigits: Boolean): String {
        val formatted = when {
            !amount.isFinite() -> "0"
            abs(amount) >= 100.0 -> integerFmt.format(amount)
            abs(amount) >= 1.0 -> twoDecimalFmt.format(amount)
            else -> fourDecimalFmt.format(amount)
        }
        return applyDigits(formatted, usePersianDigits)
    }

    /**
     * High-precision formatter for Converter outputs (supports small fractional crypto units
     * like Toman -> 0.00001425 BTC while keeping clean grouping for large values).
     */
    fun formatConverterAmount(amount: Double, usePersianDigits: Boolean): String {
        val absAmt = abs(amount)
        // At 1M and above the converter obeys the shared price policy; below it keeps the extra
        // precision the converter really needs (0.00001425 BTC is not a rounding error).
        if (amount.isFinite() && absAmt >= 1_000_000.0) return formatPrice(amount, usePersianDigits)
        val formatted = when {
            !amount.isFinite() || absAmt == 0.0 -> "0"
            absAmt >= 100.0 -> integerFmt.format(amount)
            absAmt >= 1.0 -> twoDecimalFmt.format(amount)
            absAmt >= 0.01 -> fourDecimalFmt.format(amount)
            else -> eightDecimalFmt.format(amount)
        }
        return applyDigits(formatted, usePersianDigits)
    }

    /**
     * The single number-formatting policy for **every price surface**: asset cards, list rows,
     * sparkline/chart axis labels, widgets and the converter.
     *
     * - below 1M: the full integer with thousands separators (`292,890`)
     * - 1M and above: compact with at most two decimals (`12.9M`, `255.56M`, `61.25B`)
     *
     * The old card formatter only compacted at 100M, which is why `$292,890` and `255.56M` could sit
     * next to each other on the same screen.
     */
    fun formatPrice(amount: Double, usePersianDigits: Boolean): String {
        if (!amount.isFinite()) return applyDigits("0", usePersianDigits)
        val absAmt = abs(amount)
        val raw = when {
            absAmt >= 1_000_000_000.0 -> "${twoDecimalFmt.format(amount / 1_000_000_000.0)}B"
            absAmt >= 1_000_000.0 -> "${twoDecimalFmt.format(amount / 1_000_000.0)}M"
            absAmt >= 100.0 -> integerFmt.format(amount)
            absAmt >= 1.0 -> twoDecimalFmt.format(amount)
            else -> fourDecimalFmt.format(amount)
        }
        return applyDigits(raw, usePersianDigits)
    }

    /** Backwards-compatible alias: cards and axis labels share [formatPrice] by definition. */
    fun formatCardPrice(amount: Double, usePersianDigits: Boolean): String =
        formatPrice(amount, usePersianDigits)

    /**
     * Compact magnitude without digit conversion, for deltas and axis ticks: `950`, `322.3K`,
     * `12.9M`. Shares the >=1M compaction rule with [formatPrice] so a delta and a price can never
     * disagree about scale.
     */
    fun formatCompactMagnitude(amount: Double): String {
        if (!amount.isFinite()) return "0"
        val absAmt = abs(amount)
        return when {
            absAmt >= 1_000_000_000.0 -> "${twoDecimalFmt.format(amount / 1_000_000_000.0)}B"
            absAmt >= 1_000_000.0 -> "${twoDecimalFmt.format(amount / 1_000_000.0)}M"
            absAmt >= 1_000.0 -> "${twoDecimalFmt.format(amount / 1_000.0)}K"
            absAmt >= 1.0 -> integerFmt.format(amount)
            absAmt > 0.0 -> fourDecimalFmt.format(amount)
            else -> "0"
        }
    }

    /**
     * Delta chip text: the absolute move **and** its percentage, e.g. `↑322.3K • +1.2%`.
     *
     * The absolute part uses the shared compact scale ([formatCompactMagnitude]) so a delta can never
     * be invisible next to a 25.8M price, and the percentage is always signed.
     */
    fun formatDeltaWithArrow(
        changeToman: Double,
        changePct: Double,
        usePersianDigits: Boolean
    ): String {
        val arrow = when {
            changeToman > 0.001 || changePct > 0.005 -> "↑"
            changeToman < -0.001 || changePct < -0.005 -> "↓"
            else -> "• "
        }
        val magnitude = if (abs(changeToman) >= 1.0 && changeToman.isFinite()) {
            formatCompactMagnitude(abs(changeToman))
        } else {
            ""
        }
        val percent = formatSignedPercent(changePct)
        val body = when {
            magnitude.isNotEmpty() -> "$magnitude • $percent"
            else -> percent
        }
        return applyDigits("$arrow$body", usePersianDigits)
    }

    /** Signed percentage with one decimal by default: `+1.2%`, `-0.7%`, `0.0%`. */
    fun formatSignedPercent(change: Double, decimals: Int = 1): String {
        if (!change.isFinite()) return "0.0%"
        val sign = if (change > 0.005) "+" else if (change < -0.005) "-" else ""
        return "$sign${String.format(Locale.US, "%.${decimals}f", abs(change))}%"
    }

    fun formatUsd(amount: Double, usePersianDigits: Boolean): String {
        val formatted = when {
            abs(amount) >= 100.0 -> integerFmt.format(amount)
            abs(amount) >= 1.0 -> twoDecimalFmt.format(amount)
            else -> fourDecimalFmt.format(amount)
        }
        return "$" + applyDigits(formatted, usePersianDigits)
    }

    fun formatUsdDeltaWithArrow(
        changeUsd: Double?,
        changePct: Double,
        usePersianDigits: Boolean
    ): String {
        val arrow = when {
            (changeUsd != null && changeUsd > 0.0001) || changePct > 0.005 -> "↑"
            (changeUsd != null && changeUsd < -0.0001) || changePct < -0.005 -> "↓"
            else -> "• "
        }
        // Oil is quoted in USD per barrel, so its absolute part stays in dollars — but it carries the
        // percentage too, exactly like the Toman chips.
        val magnitude = if (changeUsd != null && changeUsd.isFinite() && abs(changeUsd) >= 0.01) {
            "$${twoDecimalFmt.format(abs(changeUsd))}"
        } else {
            ""
        }
        val percent = formatSignedPercent(changePct)
        val body = if (magnitude.isNotEmpty()) "$magnitude • $percent" else percent
        return applyDigits("$arrow$body", usePersianDigits)
    }

    fun formatPercent(change: Double, usePersianDigits: Boolean): String =
        applyDigits(formatSignedPercent(change, decimals = 2), usePersianDigits)

    fun formatTime(millis: Long, usePersianDigits: Boolean): String {
        if (millis <= 0L) return ""
        return applyDigits(tehranDateFormat("HH:mm").format(Date(millis)), usePersianDigits)
    }

    fun formatJalaliDateTime(millis: Long, usePersianDigits: Boolean): String {
        if (millis <= 0L) return ""
        val cal = tehranCalendar(millis)
        val gy = cal.get(Calendar.YEAR)
        val gm = cal.get(Calendar.MONTH) + 1
        val gd = cal.get(Calendar.DAY_OF_MONTH)
        val (jy, jm, jd) = gregorianToJalali(gy, gm, gd)
        val timeFmt = tehranDateFormat("h:mm a").format(Date(millis))
        val dateStr = "$jm/$jd/$jy, $timeFmt"
        return applyDigits(dateStr, usePersianDigits)
    }

    private fun gregorianToJalali(gy: Int, gm: Int, gd: Int): Triple<Int, Int, Int> {
        val gdm = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        var gy2 = if (gm > 2) gy + 1 else gy
        var days = 355666 + (365 * gy) + ((gy2 + 3) / 4) - ((gy2 + 99) / 100) +
            ((gy2 + 399) / 400) + gd + gdm[gm - 1]
        var jy = -1595 + (33 * (days / 12053))
        days %= 12053
        jy += 4 * (days / 1461)
        days %= 1461
        if (days > 365) {
            jy += (days - 1) / 365
            days = (days - 1) % 365
        }
        val jm = if (days < 186) 1 + (days / 31) else 7 + ((days - 186) / 30)
        val jd = 1 + if (days < 186) (days % 31) else ((days - 186) % 30)
        return Triple(jy, jm, jd)
    }

    fun formatChartDate(timestampSec: Long, usePersianDigits: Boolean, shortTimeOnly: Boolean): String {
        val pattern = if (shortTimeOnly) "HH:mm" else "yyyy/MM/dd"
        return applyDigits(tehranDateFormat(pattern).format(Date(timestampSec * 1000L)), usePersianDigits)
    }

    fun formatChartJalaliDate(
        timestampSec: Long,
        usePersianDigits: Boolean,
        includeTime: Boolean,
        includeYear: Boolean
    ): String {
        if (timestampSec <= 0L) return ""
        val millis = timestampSec * 1000L
        val cal = tehranCalendar(millis)
        val gy = cal.get(Calendar.YEAR)
        val gm = cal.get(Calendar.MONTH) + 1
        val gd = cal.get(Calendar.DAY_OF_MONTH)
        val (jy, jm, jd) = gregorianToJalali(gy, gm, gd)
        val datePart = if (includeYear) "$jm/$jd/$jy" else "$jm/$jd"
        val out = if (includeTime) {
            val timeStr = tehranDateFormat("HH:mm").format(Date(millis))
            if (includeYear) "$datePart $timeStr" else timeStr
        } else {
            datePart
        }
        return applyDigits(out, usePersianDigits)
    }

    private val jalaliMonthNames = arrayOf(
        "فروردین",
        "اردیبهشت",
        "خرداد",
        "تیر",
        "مرداد",
        "شهریور",
        "مهر",
        "آبان",
        "آذر",
        "دی",
        "بهمن",
        "اسفند"
    )

    private fun persianMonthName(monthOneBased: Int): String =
        jalaliMonthNames.getOrElse(monthOneBased - 1) { "" }

    private fun persianWeekdayName(dayOfWeek: Int): String = when (dayOfWeek) {
        Calendar.SATURDAY -> "شنبه"
        Calendar.SUNDAY -> "یکشنبه"
        Calendar.MONDAY -> "دوشنبه"
        Calendar.TUESDAY -> "سه‌شنبه"
        Calendar.WEDNESDAY -> "چهارشنبه"
        Calendar.THURSDAY -> "پنج‌شنبه"
        Calendar.FRIDAY -> "جمعه"
        else -> ""
    }

    /**
     * The market header names the day on Iran's wall clock, not the device's: the prices are Tehran
     * market prices, so a phone set to another zone must still flip the date at Tehran midnight.
     * Iran has had no daylight saving since 2022, so this is the fixed UTC+03:30 offset
     * ([ProviderParsing.TEHRAN_FIXED_OFFSET]).
     */
    private val tehranTimeZone: TimeZone = TimeZone.getTimeZone(ProviderParsing.TEHRAN_FIXED_OFFSET)

    private fun tehranCalendar(millis: Long): Calendar =
        Calendar.getInstance(tehranTimeZone, Locale.US).apply { timeInMillis = millis }

    private fun tehranDateFormat(pattern: String): SimpleDateFormat =
        SimpleDateFormat(pattern, Locale.US).apply { timeZone = tehranTimeZone }

    /**
     * Primary daily calendar date for the top market header, e.g. `"۱۴ آذر"` in Persian
     * or `"Dec 5"` in English.
     */
    fun formatDailyHeaderDate(
        millis: Long,
        language: AppLanguage,
        usePersianDigits: Boolean
    ): String {
        val safeMillis = if (millis > 0L) millis else System.currentTimeMillis()
        val raw = if (language == AppLanguage.FA) {
            val cal = tehranCalendar(safeMillis)
            val gy = cal.get(Calendar.YEAR)
            val gm = cal.get(Calendar.MONTH) + 1
            val gd = cal.get(Calendar.DAY_OF_MONTH)
            val (_, jm, jd) = gregorianToJalali(gy, gm, gd)
            "$jd ${persianMonthName(jm)}"
        } else {
            tehranDateFormat("MMM d").format(Date(safeMillis))
        }
        return applyDigits(raw, usePersianDigits)
    }

    /**
     * Secondary weekday + year subtitle shown beneath the daily date in the market header,
     * e.g. `"شنبه، ۱۴۰۵"` in Persian or `"Saturday, 2026"` in English.
     */
    fun formatDailyHeaderSubtitle(
        millis: Long,
        language: AppLanguage,
        usePersianDigits: Boolean
    ): String {
        val safeMillis = if (millis > 0L) millis else System.currentTimeMillis()
        val raw = if (language == AppLanguage.FA) {
            val cal = tehranCalendar(safeMillis)
            val gy = cal.get(Calendar.YEAR)
            val gm = cal.get(Calendar.MONTH) + 1
            val gd = cal.get(Calendar.DAY_OF_MONTH)
            val (jy, _, _) = gregorianToJalali(gy, gm, gd)
            val weekday = persianWeekdayName(cal.get(Calendar.DAY_OF_WEEK))
            if (weekday.isNotEmpty()) "$weekday، $jy" else jy.toString()
        } else {
            tehranDateFormat("EEEE, yyyy").format(Date(safeMillis))
        }
        return applyDigits(raw, usePersianDigits)
    }

    private val jalaliMonthNamesEn = arrayOf(
        "Farvardin", "Ordibehesht", "Khordad", "Tir", "Mordad", "Shahrivar",
        "Mehr", "Aban", "Azar", "Dey", "Bahman", "Esfand"
    )

    /**
     * Full Jalali date on Tehran's wall clock for the shared price card: `"یکشنبه ۱۵ آذر ۱۴۰۵"` in
     * Persian, `"Sunday, 15 Azar 1405 (Dec 6, 2026)"` in English.
     */
    fun formatShareCardDate(
        millis: Long,
        language: AppLanguage,
        usePersianDigits: Boolean
    ): String {
        val cal = tehranCalendar(millis)
        val (jy, jm, jd) = gregorianToJalali(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
        val raw = if (language == AppLanguage.FA) {
            val weekday = persianWeekdayName(cal.get(Calendar.DAY_OF_WEEK))
            listOf(weekday, "$jd ${persianMonthName(jm)} $jy").filter { it.isNotEmpty() }.joinToString(" ")
        } else {
            val weekday = tehranDateFormat("EEEE").format(Date(millis))
            val month = jalaliMonthNamesEn.getOrElse(jm - 1) { "" }
            "$weekday, $jd $month $jy (${tehranDateFormat("MMM d, yyyy").format(Date(millis))})"
        }
        return applyDigits(raw, usePersianDigits)
    }

    /** Short Jalali day and month on Tehran's wall clock: `"۱۴ آذر"` / `"14 Azar"`. */
    fun formatShareCardDayMonth(
        millis: Long,
        language: AppLanguage,
        usePersianDigits: Boolean
    ): String {
        val cal = tehranCalendar(millis)
        val (_, jm, jd) = gregorianToJalali(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
        val month = if (language == AppLanguage.FA) persianMonthName(jm) else jalaliMonthNamesEn.getOrElse(jm - 1) { "" }
        return applyDigits("$jd $month", usePersianDigits)
    }

    /** True when both instants fall on the same calendar day in Tehran. */
    fun isSameTehranDay(a: Long, b: Long): Boolean {
        val ca = tehranCalendar(a)
        val cb = tehranCalendar(b)
        return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) &&
            ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
    }

    /**
     * Human-friendly label for converter preset chips, especially Toman magnitudes.
     */
    fun formatCompactPresetLabel(
        rawPreset: String,
        language: AppLanguage,
        usePersianDigits: Boolean
    ): String {
        val value = rawPreset.toDoubleOrNull() ?: return applyDigits(rawPreset, usePersianDigits)
        val raw = if (language == AppLanguage.FA) {
            when {
                value >= 1_000_000_000.0 -> "${twoDecimalFmt.format(value / 1_000_000_000.0)} میلیارد"
                value >= 1_000_000.0 -> "${twoDecimalFmt.format(value / 1_000_000.0)} میلیون"
                value >= 10_000.0 -> "${twoDecimalFmt.format(value / 1_000.0)} هزار"
                else -> integerFmt.format(value)
            }
        } else {
            when {
                value >= 1_000_000_000.0 -> "${twoDecimalFmt.format(value / 1_000_000_000.0)}B"
                value >= 1_000_000.0 -> "${twoDecimalFmt.format(value / 1_000_000.0)}M"
                value >= 10_000.0 -> "${twoDecimalFmt.format(value / 1_000.0)}K"
                else -> integerFmt.format(value)
            }
        }
        return applyDigits(raw, usePersianDigits)
    }
}
