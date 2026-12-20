package ir.thepoo7an.chand.ui.strings

/**
 * Bilingual string groups for Portfolio, Smart Alerts, Per-Instance Widget Configuration, and
 * Day-1/Category settings. Kept outside [ChandStrings] so its synthetic default-arguments
 * constructor never exceeds the JVM 255-slot parameter limit.
 */
data class PortfolioStrings(
    val title: String = "My Portfolio",
    val subtitle: String = "Stored strictly on this device",
    val totalValueLabel: String = "Total Portfolio Value",
    val approxUsdPrefix: String = "≈",
    val change24hLabel: String = "24H Change",
    val changeUnavailableLabel: String = "24H change unavailable",
    val breakdownTitle: String = "Allocation",
    val holdingsTitle: String = "Holdings",
    val addHoldingButton: String = "Add Asset",
    val editHoldingTitle: String = "Edit Holding",
    val selectAssetLabel: String = "Asset",
    val quantityLabel: String = "Quantity / Amount",
    val quantityHint: String = "e.g. 12.5 or 1500",
    val invalidQuantityError: String = "Enter a valid positive quantity.",
    val noteLabel: String = "Note (optional)",
    val notePlaceholder: String = "e.g. Bank vault or wallet",
    val saveHoldingButton: String = "Save Holding",
    val deleteHoldingButton: String = "Remove",
    val emptyTitle: String = "No holdings added yet",
    val emptySubtitle: String = "Track your USD, gold grams, coins, or crypto offline on your phone to see live Toman & USD value.",
    val addToPortfolioAction: String = "Add to Portfolio",
    val unitPricePrefix: String = "Unit:",
    val unpricedBadge: String = "No live quote",
    val assetsCountSuffix: String = "assets"
) {
    companion object {
        val EN = PortfolioStrings()
        val FA = PortfolioStrings(
            title = "دارایی‌های من",
            subtitle = "ذخیره‌سازی کاملاً آفلاین روی همین گوشی",
            totalValueLabel = "ارزش کل سبد دارایی",
            approxUsdPrefix = "معادل",
            change24hLabel = "تغییر ۲۴ ساعته",
            changeUnavailableLabel = "تغییر ۲۴ساعت ناموجود",
            breakdownTitle = "ترکیب دارایی‌ها",
            holdingsTitle = "فهرست دارایی‌ها",
            addHoldingButton = "افزودن دارایی",
            editHoldingTitle = "ویرایش دارایی",
            selectAssetLabel = "انتخاب دارایی",
            quantityLabel = "تعداد یا مقدار",
            quantityHint = "مثلاً ۱۲.۵ یا ۱۵۰۰",
            invalidQuantityError = "لطفاً مقدار عددی معتبر و مثبت وارد کنید.",
            noteLabel = "یادداشت (اختیاری)",
            notePlaceholder = "مثلاً کیف پول یا صندوق",
            saveHoldingButton = "ذخیره در سبد",
            deleteHoldingButton = "حذف",
            emptyTitle = "هنوز دارایی‌ای ثبت نشده است",
            emptySubtitle = "مقدار دلار، طلا، سکه یا رمزارز خود را به‌صورت محلی ثبت کنید تا ارزش لحظه‌ای به تومان و دلار را ببینید.",
            addToPortfolioAction = "افزودن به سبد دارایی",
            unitPricePrefix = "فی:",
            unpricedBadge = "نرخ در دسترس نیست",
            assetsCountSuffix = "دارایی"
        )

        fun forLanguage(isFa: Boolean): PortfolioStrings = if (isFa) FA else EN
    }
}

data class SmartAlertStrings(
    val ruleTypeLabel: String = "Alert Rule",
    val rulePriceBounds: String = "Target Price",
    val ruleChange24h: String = "24H % Move",
    val ruleUsdUsdtSpread: String = "USD–USDT Spread",
    val ruleProfitLoss: String = "P&L vs. Buy",
    val changePercentLabel: String = "24H Move Threshold (%)",
    val changePercentHint: String = "Fires when 24h change reaches +threshold% or -threshold%.",
    val spreadPercentLabel: String = "USD vs. USDT Spread Threshold (%)",
    val spreadPercentHint: String = "Fires when live dollar-Tether gap reaches ±threshold%.",
    val plPercentLabel: String = "Profit / Loss Threshold (%)",
    val plPercentHint: String = "Fires when this holding is ±threshold% away from its average buy price in the portfolio. Needs a recorded average buy price.",
    val invalidPercentError: String = "Enter a valid positive percentage threshold.",
    val change24hShort: String = "24H move:",
    val spreadShort: String = "USD/USDT spread:",
    val plShort: String = "P&L vs. buy:",
    val spreadAlertAssetTitle: String = "USD / USDT Spread",
    val change24hReachedNotificationPrefix: String = "24H move crossed",
    val spreadReachedNotificationPrefix: String = "USD/USDT spread crossed",
    val plReachedNotificationPrefix: String = "P&L vs. average buy crossed"
) {
    companion object {
        val EN = SmartAlertStrings()
        val FA = SmartAlertStrings(
            ruleTypeLabel = "نوع هشدار",
            rulePriceBounds = "قیمت هدف",
            ruleChange24h = "نوسان ۲۴ساعته ٪",
            ruleUsdUsdtSpread = "فاصله دلار و تتر",
            ruleProfitLoss = "سود/زیان نسبت به خرید",
            changePercentLabel = "آستانه نوسان ۲۴ ساعته (درصد)",
            changePercentHint = "وقتی تغییر ۲۴ ساعته به مثبت یا منفی این درصد برسد اعلان ارسال می‌شود.",
            spreadPercentLabel = "آستانه اختلاف دلار آزاد و تتر (درصد)",
            spreadPercentHint = "وقتی اختلاف لحظه‌ای دلار و تتر به ±این درصد برسد اعلان ارسال می‌شود.",
            plPercentLabel = "آستانه سود یا زیان (درصد)",
            plPercentHint = "وقتی این دارایی به اندازهٔ مثبت یا منفی این درصد از میانگین قیمت خرید شما در سبد فاصله بگیرد اعلان ارسال می‌شود؛ برای کار کردن این هشدار، میانگین قیمت خرید باید در سبد ثبت شده باشد.",
            invalidPercentError = "لطفاً درصد معتبر و مثبت وارد کنید.",
            change24hShort = "نوسان ۲۴ساعت:",
            spreadShort = "فاصله دلار/تتر:",
            plShort = "سود/زیان نسبت به خرید:",
            spreadAlertAssetTitle = "فاصله دلار و تتر",
            change24hReachedNotificationPrefix = "نوسان ۲۴ساعت عبور کرد از",
            spreadReachedNotificationPrefix = "فاصله دلار و تتر عبور کرد از",
            plReachedNotificationPrefix = "سود/زیان نسبت به میانگین خرید عبور کرد از"
        )

        fun forLanguage(isFa: Boolean): SmartAlertStrings = if (isFa) FA else EN
    }
}

data class WidgetConfigStrings(
    val title: String = "Configure Widget",
    val subtitle: String = "Choose the assets shown on this specific widget instance.",
    val saveButton: String = "Save Widget",
    val useGlobalDefaultsButton: String = "Use Global Defaults",
    val singleHint: String = "Tap one asset to display on this widget.",
    val multiHint: String = "Select up to {max} assets in order of appearance.",
    val instanceSummaryTitle: String = "Active Widget Instances",
    val instanceDefaultTag: String = "Default",
    val instanceCustomTag: String = "Custom",
    val configureInstanceAction: String = "Customize"
) {
    companion object {
        val EN = WidgetConfigStrings()
        val FA = WidgetConfigStrings(
            title = "تنظیم دارایی‌های ویجت",
            subtitle = "ارزها یا دارایی‌های نمایشی این ویجت مشخص را انتخاب کنید.",
            saveButton = "ذخیره ویجت",
            useGlobalDefaultsButton = "استفاده از پیش‌فرض کلی",
            singleHint = "یک دارایی برای نمایش در این ویجت انتخاب کنید.",
            multiHint = "حداکثر {max} دارایی را به ترتیب نمایش انتخاب کنید.",
            instanceSummaryTitle = "ویجت‌های فعال روی صفحه",
            instanceDefaultTag = "پیش‌فرض",
            instanceCustomTag = "سفارشی",
            configureInstanceAction = "تنظیم"
        )

        fun forLanguage(isFa: Boolean): WidgetConfigStrings = if (isFa) FA else EN
    }
}

data class MarketBehaviorStrings(
    val hideUnpricedCategoriesLabel: String = "Hide categories without live feed (e.g. Crude Oil)",
    val dayOne24hHintTitle: String = "Day-1 24H recording",
    val dayOne24hHintBody: String = "24H intraday points are recorded locally on your phone for this asset as you refresh. Switch to 7D, 1M, or 1Y above for market archive history.",
    val detailPanePromptTitle: String = "Market Details & Charts",
    val detailPanePromptSubtitle: String = "Tap any currency, gold, or crypto card to inspect live sources, historical charts, and converter actions."
) {
    companion object {
        val EN = MarketBehaviorStrings()
        val FA = MarketBehaviorStrings(
            hideUnpricedCategoriesLabel = "مخفی کردن دسته‌های بدون نرخ زنده (مثل نفت خام)",
            dayOne24hHintTitle = "ثبت محلی نمودار ۲۴ ساعته",
            dayOne24hHintBody = "نقاط ۲۴ ساعته این دارایی هم‌زمان با بروزرسانی‌ها روی گوشی شما ثبت می‌شود. برای مشاهده سابقه کامل، بازه‌های ۷ روز، ۱ ماه یا ۱ سال را انتخاب کنید.",
            detailPanePromptTitle = "جزئیات و نمودار دارایی",
            detailPanePromptSubtitle = "روی هر کارت ارز، طلا یا رمزارز بزنید تا منابع، نمودار تاریخی و ابزار تبدیل را اینجا ببینید."
        )

        fun forLanguage(isFa: Boolean): MarketBehaviorStrings = if (isFa) FA else EN
    }
}
