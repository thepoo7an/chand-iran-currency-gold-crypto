package ir.thepoo7an.chand.ui.strings

/**
 * Strings for the gold purchase calculator. Kept out of [ChandStrings] because that constructor is at
 * the JVM's 255-slot limit; the group is chosen by language, like [UpgradeFeatureStrings].
 */
data class GoldCalculatorStrings(
    val entryDescription: String = "Gold purchase calculator",
    val title: String = "Gold purchase calculator",
    val weightLabel: String = "Weight (grams)",
    val karatLabel: String = "Karat",
    val karat18: String = "18K",
    val karat24: String = "24K",
    val wageLabel: String = "Wage per gram (Toman)",
    val profitLabel: String = "Profit (%)",
    val taxLabel: String = "Tax (%)",
    val optionalHint: String = "Optional. Leave blank for 0.",
    val goldValueLabel: String = "Gold value",
    val wageTotalLabel: String = "Wage",
    val profitTotalLabel: String = "Profit",
    val taxTotalLabel: String = "Tax",
    val totalLabel: String = "Total to pay",
    val tomanUnit: String = "Toman",
    val enterWeight: String = "Enter a weight between 0 and 100,000 grams.",
    val noPrice: String = "No price for this karat yet.",
    val disclaimer: String = "Based on the latest market quote for the selected karat. " +
        "The shop's actual price may differ; tax rates depend on the product.",
    val presetsLabel: String = "Quick weight",
    val perGramLabel: String = "All-in price per gram",
    val breakdownLabel: String = "Where the money goes",
    val staleBasis: String = "The market price for this karat is not live right now; the total may be out of date.",
    val invalidPercent: String = "Wage cannot be negative and profit and tax must be between 0 and 100.",
    val copyAction: String = "Copy total",
    val copyBreakdownAction: String = "Copy breakdown",
    val copiedMessage: String = "Copied",
    val closeAction: String = "Close",
    val clearAction: String = "Clear"
) {
    companion object {
        val EN = GoldCalculatorStrings()
        val FA = GoldCalculatorStrings(
            entryDescription = "ماشین‌حساب خرید طلا",
            title = "ماشین‌حساب خرید طلا",
            weightLabel = "وزن (گرم)",
            karatLabel = "عیار",
            karat18 = "۱۸ عیار",
            karat24 = "۲۴ عیار",
            wageLabel = "اجرت هر گرم (تومان)",
            profitLabel = "سود (٪)",
            taxLabel = "مالیات (٪)",
            optionalHint = "اختیاری؛ خالی بماند یعنی صفر.",
            goldValueLabel = "ارزش طلا",
            wageTotalLabel = "اجرت",
            profitTotalLabel = "سود",
            taxTotalLabel = "مالیات",
            totalLabel = "قیمت نهایی",
            tomanUnit = "تومان",
            enterWeight = "وزن را بین ۰ و ۱۰۰٬۰۰۰ گرم وارد کنید.",
            noPrice = "قیمت این عیار هنوز در دسترس نیست.",
            disclaimer = "بر اساس آخرین نرخ بازار برای عیار انتخابی محاسبه شده است. " +
                "قیمت واقعی مغازه ممکن است فرق کند و نرخ مالیات به کالا بستگی دارد.",
            presetsLabel = "وزن سریع",
            perGramLabel = "قیمت تمام‌شدهٔ هر گرم",
            breakdownLabel = "سهم هر بخش از قیمت",
            staleBasis = "نرخ بازار این عیار همین حالا زنده نیست؛ جمع کل ممکن است قدیمی باشد.",
            invalidPercent = "اجرت نمی‌تواند منفی باشد و سود و مالیات باید بین ۰ و ۱۰۰ باشند.",
            copyAction = "کپی قیمت نهایی",
            copyBreakdownAction = "کپی ریز فاکتور",
            copiedMessage = "کپی شد",
            closeAction = "بستن",
            clearAction = "پاک کردن"
        )

        fun forLanguage(isFa: Boolean): GoldCalculatorStrings = if (isFa) FA else EN
    }
}
