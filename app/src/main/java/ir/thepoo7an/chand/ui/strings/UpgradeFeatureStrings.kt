package ir.thepoo7an.chand.ui.strings

/**
 * Bilingual strings for Portfolio cost basis/P&L, Local Backup export/import,
 * Alert Quiet Hours & Snooze, and Chart Asset Comparison.
 */
data class UpgradeFeatureStrings(
    // Portfolio P&L
    val avgBuyPriceLabel: String = "Avg. Buy Price (TMN, optional)",
    val avgBuyPriceHint: String = "Leave blank if you only want live value",
    val costBasisPnlLabel: String = "Total P&L",
    val boughtAtPrefix: String = "Avg buy:",
    // Local backup
    val backupSectionTitle: String = "Local Backup",
    val exportJsonButton: String = "Export JSON",
    val exportCsvButton: String = "CSV",
    val importJsonButton: String = "Import JSON",
    val backupExportedNotice: String = "Backup saved to device.",
    val backupImportedNotice: String = "Imported {holdings} holdings and {alerts} alerts.",
    val backupErrorNotice: String = "Could not read or save backup file.",
    // Quiet hours & snooze
    val quietHoursTitle: String = "Quiet Hours (Tehran)",
    val quietHoursRangePrefix: String = "Silent from",
    val quietHoursTo: String = "to",
    val quietStartMinus: String = "Start −1h",
    val quietStartPlus: String = "Start +1h",
    val quietEndPlus: String = "End +1h",
    val snoozeLabel: String = "Snooze alerts",
    val snooze1h: String = "1h",
    val snooze4h: String = "4h",
    val snooze24h: String = "24h",
    val snoozeResume: String = "Resume",
    val snoozedActivePrefix: String = "Snoozed until",
    // Chart comparison
    val compareLabel: String = "Compare",
    val compareOffLabel: String = "Off",
    val compareLoadingLabel: String = "Loading comparison…",
    val compareUnavailableLabel: String = "No overlapping history for this asset",
    val compareSpreadLabel: String = "Gap"
) {
    companion object {
        val EN = UpgradeFeatureStrings()
        val FA = UpgradeFeatureStrings(
            avgBuyPriceLabel = "میانگین قیمت خرید (تومان، اختیاری)",
            avgBuyPriceHint = "برای نمایش فقط ارزش فعلی خالی بگذارید",
            costBasisPnlLabel = "سود / زیان کل",
            boughtAtPrefix = "خرید:",
            backupSectionTitle = "پشتیبان‌گیری محلی",
            exportJsonButton = "خروجی JSON",
            exportCsvButton = "CSV",
            importJsonButton = "ورودی JSON",
            backupExportedNotice = "فایل پشتیبان با موفقیت ذخیره شد.",
            backupImportedNotice = "{holdings} دارایی و {alerts} هشدار بازیابی شد.",
            backupErrorNotice = "خواندن یا ذخیرهٔ فایل پشتیبان ممکن نشد.",
            quietHoursTitle = "ساعات سکوت (تهران)",
            quietHoursRangePrefix = "بی‌صدا از",
            quietHoursTo = "تا",
            quietStartMinus = "شروع −۱س",
            quietStartPlus = "شروع +۱س",
            quietEndPlus = "پایان +۱س",
            snoozeLabel = "تعویق اعلان‌ها",
            snooze1h = "۱ ساعت",
            snooze4h = "۴ ساعت",
            snooze24h = "۲۴ ساعت",
            snoozeResume = "فعال‌سازی",
            snoozedActivePrefix = "بی‌صدا تا",
            compareLabel = "مقایسه",
            compareOffLabel = "خاموش",
            compareLoadingLabel = "در حال بارگذاری مقایسه…",
            compareUnavailableLabel = "تاریخچهٔ هم‌زمان برای مقایسه موجود نیست",
            compareSpreadLabel = "اختلاف"
        )

        fun forLanguage(isFa: Boolean): UpgradeFeatureStrings = if (isFa) FA else EN
    }
}
