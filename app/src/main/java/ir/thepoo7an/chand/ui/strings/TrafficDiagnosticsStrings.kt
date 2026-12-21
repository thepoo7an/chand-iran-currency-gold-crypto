package ir.thepoo7an.chand.ui.strings

/**
 * The words of the "diagnostics and network usage" section, in both languages.
 *
 * Its own little class, the same shape as [DataSaverStrings]: a settings section that arrives later than the
 * main [ChandStrings] table does not need to touch that table's two thousand lines, and the two language
 * variants stay side by side where they can be compared.
 *
 * The wording carries three deliberate promises, because this section asks a user to hand over data:
 * what the report contains, what it never contains, and that nothing leaves the device unless they choose a
 * share target themselves.
 */
data class TrafficDiagnosticsStrings(
    val sectionTitle: String,
    val statusLabel: String,
    val statusRecording: String,
    val statusOff: String,
    val recordsLabel: String,
    val windowLabel: String,
    val windowEmpty: String,
    val lastWriteLabel: String,
    val lastWriteNever: String,
    val failuresLabel: String,
    val failuresNone: String,
    val lostLabel: String,
    val explanation: String,
    val notStored: String,
    val exportButton: String,
    val exporting: String,
    val exportFailed: String,
    val noShareTarget: String,
    val deleteButton: String,
    val deleteConfirmTitle: String,
    val deleteConfirmMessage: String,
    val deleteConfirm: String,
    val deleteCancel: String,
    val deleteDone: String,
    val shareSubject: String,
    val emptyHint: String,
    val malformedLabel: String,
    /** A shard (or the whole directory) the app could not read: the numbers are lower bounds. */
    val incompleteReadLabel: String,
    /** Spoken/written after a successful export that was built from an incomplete read. */
    val partialReportNotice: String,
    val deleteIncomplete: String,
    /** Share this device's own price samples (26h, one row per recorded price) as a CSV. */
    val samplesExportButton: String = "Share price samples (CSV)",
    val samplesExportHint: String = "One row per price this device recorded for the last 26 hours: asset id, " +
        "source timestamp, UTC time and price. Built on this device and shared only when you pick an app.",
    val samplesExportEmpty: String = "There are no recorded price samples yet; the app records one every few " +
        "minutes while it is open."
) {
    /** "3 shards" / "3 شارد", so the count is expressed in the same unit in both languages. */
    fun shards(count: Int): String =
        if (this == FA) "$count شارد" else if (count == 1) "1 shard" else "$count shards"
    companion object {

        val EN = TrafficDiagnosticsStrings(
            sectionTitle = "Diagnostics & network usage",
            statusLabel = "Status",
            statusRecording = "Recording on this device",
            statusOff = "Not recording",
            recordsLabel = "Stored records",
            windowLabel = "Covered period",
            windowEmpty = "Nothing stored yet",
            lastWriteLabel = "Last successful write",
            lastWriteNever = "Not in this run",
            failuresLabel = "Write failures",
            failuresNone = "None in this run",
            lostLabel = "Records lost",
            explanation = "The report is a ZIP built on this device: your ledger records (host, cleaned " +
                "path, byte counts, timings, origins), the ledger's counters, a summary and a readme. " +
                "It is shared only when you pick an app in the share sheet.",
            notStored = "Never included: URLs and query strings, headers, cookies, tokens or API keys, " +
                "request and response bodies, account details.",
            exportButton = "Build report & share",
            exporting = "Preparing the report…",
            exportFailed = "The report could not be built. Please try again.",
            noShareTarget = "No app is available to share the report with.",
            deleteButton = "Delete local data",
            deleteConfirmTitle = "Delete local data?",
            deleteConfirmMessage = "Removes the stored traffic records and every report this app " +
                "generated. This cannot be undone.",
            deleteConfirm = "Delete",
            deleteCancel = "Cancel",
            deleteDone = "Local data deleted.",
            shareSubject = "Nerkhnama network diagnostics",
            emptyHint = "Use the app normally for a few days; the report becomes more useful as the " +
                "ledger fills up. It keeps at most seven days.",
            malformedLabel = "Unreadable lines (excluded)",
            incompleteReadLabel = "Part of the ledger could not be read",
            partialReportNotice = "The report is incomplete: part of the ledger could not be read, so its " +
                "numbers are lower bounds. The manifest and summary say so.",
            deleteIncomplete = "Not everything could be deleted. Some files remain on the device."
        )

        val FA = TrafficDiagnosticsStrings(
            sectionTitle = "گزارش عیب‌یابی و مصرف شبکه",
            statusLabel = "وضعیت",
            statusRecording = "روی همین دستگاه در حال ثبت است",
            statusOff = "در حال ثبت نیست",
            recordsLabel = "رکوردهای ذخیره‌شده",
            windowLabel = "بازهٔ زمانی موجود",
            windowEmpty = "هنوز چیزی ذخیره نشده",
            lastWriteLabel = "آخرین ثبت موفق",
            lastWriteNever = "در این اجرا ثبت نشده",
            failuresLabel = "خطاهای نوشتن",
            failuresNone = "در این اجرا خطایی نبوده",
            lostLabel = "رکوردهای ازدست‌رفته",
            explanation = "گزارش یک فایل ZIP است که روی همین دستگاه ساخته می‌شود: رکوردهای دفتر " +
                "(میزبان، مسیر پاک‌سازی‌شده، حجم بایت، زمان‌ها، مبدأ)، شمارنده‌های دفتر، یک خلاصه و یک " +
                "فایل توضیح. فقط وقتی به اشتراک گذاشته می‌شود که خودتان در صفحهٔ اشتراک‌گذاری برنامه‌ای " +
                "را انتخاب کنید.",
            notStored = "هرگز در گزارش نمی‌آید: نشانی و query string، هدرها، کوکی‌ها، توکن و کلید API، " +
                "بدنهٔ درخواست و پاسخ، اطلاعات حساب.",
            exportButton = "ساخت گزارش و اشتراک‌گذاری",
            exporting = "در حال ساخت گزارش…",
            exportFailed = "ساخت گزارش ممکن نشد. دوباره تلاش کنید.",
            noShareTarget = "برنامه‌ای برای اشتراک‌گذاری گزارش پیدا نشد.",
            deleteButton = "حذف اطلاعات محلی",
            deleteConfirmTitle = "اطلاعات محلی حذف شود؟",
            deleteConfirmMessage = "رکوردهای ذخیره‌شدهٔ ترافیک و همهٔ گزارش‌های ساخته‌شده پاک می‌شوند. " +
                "این کار برگشت‌پذیر نیست.",
            deleteConfirm = "حذف",
            deleteCancel = "انصراف",
            deleteDone = "اطلاعات محلی حذف شد.",
            shareSubject = "گزارش عیب‌یابی شبکهٔ نرخ‌نما",
            emptyHint = "چند روز از برنامه به‌طور معمول استفاده کنید؛ هرچه دفتر پرتر شود گزارش " +
                "سودمندتر است. حداکثر هفت روز نگه داشته می‌شود.",
            malformedLabel = "خطوط ناخوانا (کنار گذاشته شد)",
            incompleteReadLabel = "بخشی از دفتر خوانده نشد",
            partialReportNotice = "گزارش ناقص است: بخشی از دفتر خوانده نشد و عددهای آن کف هستند. " +
                "این موضوع در manifest و summary هم نوشته شده است.",
            deleteIncomplete = "حذف کامل انجام نشد؛ چند فایل روی دستگاه باقی ماند.",
            samplesExportButton = "خروجی CSV نمونه‌های قیمت",
            samplesExportHint = "برای هر قیمتی که این دستگاه در ۲۶ ساعت گذشته ثبت کرده یک ردیف: شناسهٔ دارایی، " +
                "زمان منبع، زمان UTC و قیمت. فقط روی همین دستگاه ساخته می‌شود و تنها با انتخاب شما به برنامهٔ " +
                "دیگری می‌رود.",
            samplesExportEmpty = "هنوز نمونهٔ قیمتی ثبت نشده؛ برنامه وقتی باز است هر چند دقیقه یکی ثبت می‌کند."
        )

        fun forLanguage(isFa: Boolean): TrafficDiagnosticsStrings = if (isFa) FA else EN
    }
}
