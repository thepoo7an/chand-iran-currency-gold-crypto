<div align="center">

<img src="docs/store-listing/icon-512.png" width="104" height="104" alt="لوگوی نرخ‌نما (Nerkhnama)" />

# نرخ‌نما (Nerkhnama)

**نرخ دلار، ارزها، طلا، سکه، نفت خام و رمزارزها به تومان؛ بدون تبلیغات و با منبع مشخص برای هر قیمت**
<br/>
ساخته‌شده با **Kotlin**، **Jetpack Compose** و **Jetpack Glance** • تم مشکی **AMOLED** • تقویم **شمسی** • ۵ ویجت (صفحه اصلی و صفحه قفل)

<p>
  <a href="https://github.com/thepoo7an/chand-iran-currency-gold-crypto/releases/latest">
    <img src="https://img.shields.io/github/v/release/thepoo7an/chand-iran-currency-gold-crypto?style=for-the-badge&color=10B981&label=%D8%A2%D8%AE%D8%B1%DB%8C%D9%86%20%D9%86%D8%B3%D8%AE%D9%87%20APK" alt="Latest Release" />
  </a>
  <a href="https://github.com/thepoo7an/chand-iran-currency-gold-crypto/releases">
    <img src="https://img.shields.io/github/downloads/thepoo7an/chand-iran-currency-gold-crypto/total?style=for-the-badge&color=3B82F6&label=%D8%AA%D8%B9%D8%AF%D8%A7%D8%AF%20%D8%AF%D8%A7%D9%86%D9%84%D9%88%D8%AF" alt="Total Downloads" />
  </a>
  <a href="https://github.com/thepoo7an/chand-iran-currency-gold-crypto/stargazers">
    <img src="https://img.shields.io/github/stars/thepoo7an/chand-iran-currency-gold-crypto?style=for-the-badge&color=F59E0B&label=%D8%B3%D8%AA%D8%A7%D8%B1%D9%87%E2%80%8C%D9%87%D8%A7" alt="GitHub Stars" />
  </a>
</p>

<p>
  <img src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024--36)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android API 24-36" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose%20%2B%20Glance-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin & Jetpack Compose" />
  <img src="https://img.shields.io/badge/%D8%AA%D8%A8%D9%84%DB%8C%D8%BA%D8%A7%D8%AA%20%D9%88%20%D8%B1%D8%AF%DB%8C%D8%A7%D8%A8-%D9%86%D8%AF%D8%A7%D8%B1%D8%AF-10B981?style=flat-square" alt="No ads, no trackers" />
  <img src="https://img.shields.io/badge/License-MIT-blue?style=flat-square" alt="MIT License" />
  <a href=".github/workflows/ci.yml">
    <img src=".github/workflows/ci.yml/badge.svg" alt="Android CI" />
  </a>
  <a href=".github/workflows/release-apk.yml">
    <img src=".github/workflows/release-apk.yml/badge.svg" alt="Release APKs" />
  </a>
</p>

[⬇️ دانلود APK](#download) • [📸 تصاویر](#screenshots) • [✨ امکانات](#features) • [🛡 امنیت و دسترسی‌ها](#security) • [🛠 ساخت از سورس](#build) • [🇬🇧 English Summary](#english-summary)

<br/>

<img src="docs/store-listing/feature-graphic-1-1280x720.png" width="100%" alt="بنر معرفی نرخ‌نما — نرخ ارز، طلا، سکه و رمزارز" />

</div>

---

## چرا نرخ‌نما؟

- **رایگان، متن‌باز و بدون تبلیغات:** هیچ SDK تبلیغاتی، آنالیتیکس یا SDK فروشگاهی در وابستگی‌های پروژه نیست.
- **منبع هر قیمت معلوم است:** برای هر دارایی می‌بینید کدام منابع پذیرفته یا رد شده‌اند، منبع چه زمانی نرخ را اعلام کرده و برنامه چه زمانی آن را دریافت کرده است.
- **اول حافظه، بعد شبکه (Cache-First):** برنامه و ویجت‌ها آخرین نرخ ذخیره‌شده را فوراً نشان می‌دهند و فقط وقتی آن نرخ قدیمی‌تر از ۳۰ ثانیه باشد، در پس‌زمینه دوباره از منابع می‌پرسند.
- **قابل راستی‌آزمایی:** پیکربندی زنده با امضای `ECDSA P-256` بررسی می‌شود و به‌روزرسان داخلی (فقط در نسخهٔ گیت‌هاب) تنها APKی را نصب می‌کند که هش `SHA-256`، حجم، `versionCode` و گواهی امضایش درست باشد.

---

<a id="download"></a>
## ⬇️ دانلود و نسخه‌های توزیع

نرخ‌نما در دو نسخهٔ توزیع (product flavor) ساخته می‌شود. هر دو یک برنامه‌اند: `applicationId` یکسان (`ir.thepoo7an.chand`)، کلید امضای یکسان و طرح `versionCode` یکسان؛ پس روی یک گوشی فقط یکی از آن‌ها نصب می‌شود و جابه‌جایی بین آن‌ها (با `versionCode` برابر یا بالاتر) داده‌ها را حفظ می‌کند.

| نسخه | محل انتشار | به‌روزرسانی |
| :--- | :--- | :--- |
| **`github`** (پیش‌فرض) | [GitHub Releases](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/releases/latest) | به‌روزرسان داخلی امضاشده: **تنظیمات ← بررسی نسخه جدید** |
| **`store`** | کافه‌بازار و مایکت (بارگذاری دستی) | به‌عهدهٔ فروشگاه؛ به‌روزرسان داخلی خاموش است |

فایل‌های GitHub Releases همگی نسخهٔ `github` هستند؛ APK نسخهٔ `store` در GitHub Releases منتشر نمی‌شود. روند ساخت و بارگذاری نسخهٔ فروشگاهی در [`docs/store-distribution.md`](docs/store-distribution.md) آمده است.

| فایل در Release | مناسب برای |
| :--- | :--- |
| `Nerkhnama-arm64-v8a-release.apk` *(پیشنهادی)* | بیشتر گوشی‌های امروزی (پردازندهٔ ۶۴ بیتی ARM) |
| `Nerkhnama-armeabi-v7a-release.apk` | گوشی‌های ۳۲ بیتی ARM |
| `Nerkhnama-universal-release.apk` | وقتی معماری گوشی را نمی‌دانید |

> به‌روزرسان داخلی خودش فایل متناسب با معماری گوشی (`Build.SUPPORTED_ABIS`) را انتخاب می‌کند و اگر پیدا نکند سراغ `universal` می‌رود.

> **نام فایل‌ها بعد از تغییر نام برند:** نسخه‌های جدید با پیشوند `Nerkhnama-` و نسخه‌های قدیمی‌تر با `Chand-*` منتشر شده‌اند؛ به‌روزرسان داخلی هر دو پیشوند را می‌پذیرد. شناسهٔ بسته (`ir.thepoo7an.chand`) و کلید امضا عمداً تغییر نکرده‌اند تا نصب‌های قبلی مثل همیشه به‌روز شوند. نام فایل متادیتا (`chand-update-metadata.json`) هم بخشی از پروتکل به‌روزرسانی است و عمداً تغییر نکرده.

---

<a id="screenshots"></a>
## 📸 تصاویر برنامه

تصاویر زیر در تم مشکی **AMOLED** گرفته شده‌اند:

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/store-listing/screenshots/01-market-bento-amoled.png" width="240" alt="نمای اصلی بازار Bento AMOLED در نرخ‌نما" />
      <br/>
      <b>نمای اصلی بازار (Bento)</b>
      <br/>
      <sub>نرخ، اسپارک‌لاین، شاخص تازگی و مقایسهٔ منابع</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/store-listing/screenshots/02-asset-chart-jalali.png" width="240" alt="نمودار تعاملی تاریخچه با تقویم جلالی" />
      <br/>
      <b>نمودار تاریخچه با تقویم شمسی</b>
      <br/>
      <sub>خطی یا میله‌ای در بازه‌های ۲۴ساعت، ۷روز، ۱ماه و ۱سال</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/store-listing/screenshots/03-source-breakdown.png" width="240" alt="جزئیات منابع نرخ بازار و زمان منبع" />
      <br/>
      <b>جزئیات منابع هر دارایی</b>
      <br/>
      <sub>زمان منبع جدا از زمان دریافت، و دلیل رد هر نرخ</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/store-listing/screenshots/04-price-alerts.png" width="240" alt="مدیریت هشدارهای قیمت در نرخ‌نما" />
      <br/>
      <b>هشدار عبور از حد قیمت</b>
      <br/>
      <sub>سقف و کف تومانی، بررسی خودکار هر ۳۰ دقیقه در پس‌زمینه</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/store-listing/screenshots/05-currency-converter.png" width="240" alt="مبدل ارز، طلا، سکه و رمزارز" />
      <br/>
      <b>مبدل ارز، طلا و رمزارز</b>
      <br/>
      <sub>تبدیل به تومان با معادل دلار، یورو، طلای ۱۸ و بیت‌کوین</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/store-listing/screenshots/06-widgets-and-lockscreen.png" width="240" alt="ویجت‌های صفحه اصلی و ویجت شفاف صفحه قفل" />
      <br/>
      <b>۵ ویجت</b>
      <br/>
      <sub>۲×۲ تک‌نرخی، ۲×۱، ۴×۲ برگزیده‌ها، ۲×۲ رمزارز و ویجت شفاف صفحه قفل</sub>
    </td>
  </tr>
</table>

<div align="center">
  <img src="docs/store-listing/feature-graphic-2-1280x720.png" width="100%" alt="ویجت‌های شیشه‌ای و هشدارهای قیمت نرخ‌نما" />
</div>

---

<a id="features"></a>
## ✨ امکانات

### 📊 ۱. ۳۲ دارایی در ۴ دسته
| دسته | تعداد | دارایی‌ها (نماد) | واحد و منبع |
| :--- | :---: | :--- | :--- |
| **ارزها** | **۱۳** | دلار آمریکا (`USD`)، یورو (`EUR`)، درهم امارات (`AED`)، پوند (`GBP`)، دینار کویت (`KWD`)، لیر ترکیه (`TRY`)، دلار کانادا (`CAD`)، فرانک سوئیس (`CHF`)، یوان چین (`CNY`)، دلار استرالیا (`AUD`)، ین ژاپن (`JPY`)، ریال عربستان (`SAR`)، دینار عراق (`IQD`) | تومان • دلار آزاد از `TGJU` (و اگر در دسترس نباشد، میانهٔ تتر در `Wallex`/`Bitpin`/`Nobitex`)؛ سایر ارزها از `TGJU` یا نرخ متقاطع `Frankfurter (ECB)`/`Currency-API`/`Open-ER` × دلار |
| **طلا و سکه** | **۹** | طلای ۱۸ عیار (`GRAM`)، طلای ۲۴ عیار (`GRAM24`)، مثقال (`MESGHAL`)، سکه امامی (`SEKE`)، بهار آزادی (`BAHAR`)، نیم‌سکه (`HALF`)، ربع‌سکه (`QUARTER`)، سکه گرمی (`GERAMI`)، انس جهانی (`XAU`) | تومان • انس از `Gold-API`، `Binance` (PAXG)، `Currency-API` و `TGJU`؛ طلا و سکه از `TGJU` (طلای ۱۸ و ۲۴ عیار و مثقال در نبود آن، از انس × دلار). قیمت طلا و سکه با معیار `XAU × USD` مقایسه می‌شود و در انحراف بیش از ۲۰٪ برچسب «بازبینی واحد» می‌گیرد |
| **نفت خام** | **۲** | برنت (`BRENT`) و وست تگزاس (`WTI`) | دلار به ازای هر بشکه (`USD/bbl`) از `Yahoo Finance`، `CNBC` و در صورت تنظیم کلید، `EIA`؛ معادل تومانی تخمینی فقط وقتی نرخ معتبر دلار موجود باشد |
| **رمزارزها** | **۸** | تتر (`USDT`، با برچسب `ثابت $۱`)، بیت‌کوین (`BTC`)، اتریوم (`ETH`)، تون‌کوین (`TON`)، سولانا (`SOL`)، `BNB`، ریپل (`XRP`)، دوج‌کوین (`DOGE`) | تومان • تتر از `Wallex`، `Bitpin` و `Nobitex`؛ بقیه از `Wallex`، `Bitpin` و قیمت دلاری `Binance` × تتر |

### 🔍 ۲. منابع، اختلاف قیمت و تازگی داده
- **منابع:** `TGJU`، `Wallex`، `Bitpin`، `Nobitex`، `Binance`، `Frankfurter (ECB)`، `Currency-API`، `Open-ER`، `Gold-API`، `Yahoo Finance`، `CNBC`، `EIA` (اختیاری) و `CoinGecko` (فقط برای تاریخچهٔ رمزارز، وقتی داده‌های `Binance` کافی نباشد).
- **اجماع بین منابع:** با سه منبع یا بیشتر، میانهٔ قیمت‌ها نمایش داده می‌شود و منابعی که بیش از **۳٪** با میانه فاصله دارند کنار گذاشته می‌شوند. اگر دقیقاً **دو** منبع فعال باشند و بیش از ۳٪ با میانگین خود فاصله داشته باشند، نرخ منبع اصلی نمایش داده می‌شود و دارایی برچسب `disputed` می‌گیرد؛ همین برچسب وقتی هم که از سه منبع یا بیشتر کمتر از دو منبع هم‌نظر بمانند زده می‌شود. آستانهٔ ۳٪ برای ارز و رمزارز از پیکربندی زنده قابل تغییر است.
- **نشان مقایسه روی کارت:** برای دلار، تتر، یورو و طلای ۱۸ عیار (قابل انتخاب در تنظیمات) اختلاف دو منبع به تومان نشان داده می‌شود (مثلاً `Wallex +۳۰۰ نسبت به TGJU`) و اگر اختلاف بیش از `۰.۵٪` باشد، نشان پررنگ می‌شود. این نشان فقط نمایشی است و قیمت را تغییر نمی‌دهد.
- **جزئیات منابع هر دارایی:** فهرست منابع پذیرفته‌شده و ردشده، **زمان اعلام منبع**، **زمان دریافت** و دلیل رد (کهنه، نامعتبر، اختلاف زیاد، نبود داده، خطای منبع).
- **منابعی که الان پاسخ نمی‌دهند:** برگهٔ منابع داده بخشی دارد که منابع از کار افتاده را با علت (رد دسترسی `HTTP 403/451`، در دسترس نبودن، اتمام زمان، خطای سرور و…) و زمان آخرین پاسخ موفق نشان می‌دهد. منبعی که با `403/451` دسترسی را رد کند تا **۳۰ دقیقه** کنار گذاشته می‌شود و منبعی که سه دور پیاپی در دسترس نباشد ۱۰ دقیقه؛ تازه‌سازی دستی برای هر منبعِ در حال انتظار یک بار این وقفه را نادیده می‌گیرد (حداکثر یک بار در دقیقه).
- **شاخص تازگی:** سن داده با رنگ نشان داده می‌شود (`<= ۳۰ دقیقه` عادی، `> ۳۰ دقیقه` کهربایی، `> ۲ ساعت` قرمز) روی کارت‌ها و ویجت‌ها.

### 📈 ۳. نمودار و تاریخچه
- **۴ بازه و ۲ حالت:** `۲۴ ساعت`، `۷ روز`، `۱ ماه` و `۱ سال`، به‌صورت **خطی** یا **میله‌ای**، با لمس روی نقاط و نمایش تاریخ و ساعت **شمسی**.
- **دلار، ارزها و طلا در بازهٔ ۲۴ ساعت:** `TGJU` تاریخچهٔ درون‌روزی دلار ندارد، پس پایهٔ تومانی این نمودارها کندل‌های تتر/تومان `Wallex` یا `Nobitex` است. منبع نمودار صادقانه با برچسب «`USDT (Wallex)`» یا «`USDT (Nobitex)`» نوشته می‌شود و قیمت زندهٔ دلار آزاد به انتهای این سری چسبانده نمی‌شود. در بازه‌های چندروزه جدول روزانهٔ `TGJU` استفاده می‌شود.
- **پاک‌سازی (`HistoryNormalizer`):** فقط جهش‌های تک‌نقطه‌ای که بلافاصله برمی‌گردند حذف می‌شوند و جهش‌های پایدار بازار می‌مانند؛ در سری‌های کمتر از ۵ نقطه تشخیص گپ انجام نمی‌شود. اگر داده کهنه یا ناکافی باشد، اسپارک‌لاین و درصد تغییر پنهان می‌شوند تا `0.0%` گمراه‌کننده نمایش داده نشود.
- **فاصلهٔ دلار آزاد و تتر:** برگهٔ جزئیات `USD` و `USDT` بخشی برای درصد فاصلهٔ دلار آزاد و تتر دارد. این نمونه‌ها **فقط روی همین گوشی** و از تازه‌سازی‌هایی ثبت می‌شوند که هر دو نرخ تازه، بدون `disputed` و دلار مستقیماً از `TGJU` بوده باشد؛ تا داده کافی جمع نشده، «در حال جمع‌آوری داده» نمایش داده می‌شود.

### 🔔 ۴. هشدار قیمت (WorkManager)
- تعیین حد بالا و/یا پایین تومانی برای هر دارایی؛ ذخیره فقط روی گوشی (`DataStore`).
- بررسی هر **۳۰ دقیقه** در پس‌زمینه (با اینترنت) و همچنین بعد از هر دریافت موفق نرخ.
- هر عبور از حد فقط یک اعلان می‌دهد (**Hysteresis**) و وقتی قیمت به داخل محدوده برگردد، هشدار دوباره فعال می‌شود؛ فعال‌سازی دستی و **اعلان آزمایشی** هم در صفحهٔ هشدارها هست.

### 🧩 ۵. پنج ویجت Jetpack Glance
1. **تک‌نرخی (پیش‌فرض `۲×۲`):** دارایی از تنظیمات انتخاب می‌شود (پیش‌فرض دلار) و اندازهٔ متن با `SizeMode.Exact` از اندازهٔ واقعی ویجت محاسبه می‌شود.
2. **`۲×۱`:** دلار، یورو و طلای ۱۸ عیار.
3. **برگزیده‌ها `۴×۲`:** سه دارایی غیررمزارزی از برگزیده‌ها (به‌جز دلار) با تغییر روزانه و سن داده؛ اگر کمتر از سه باشند، با یورو، پوند، درهم، دلار یا طلای ۱۸ عیار تکمیل می‌شود.
4. **رمزارز `۲×۲`:** `BTC`، `ETH` و `USDT`.
5. **صفحهٔ قفل (شفاف، الهام‌گرفته از Nothing OS):** دلار به‌همراه دو دارایی دیگر، بدون پس‌زمینه. در اندروید ۱۲ به بالا (`API 31+`) با دستهٔ `keyguard` هم اعلام می‌شود تا صفحه‌قفل‌هایی که ویجت می‌پذیرند آن را نشان دهند؛ در نسخه‌های قبلی فقط ویجت صفحه اصلی است.

> **پس‌زمینهٔ شیشه‌ای:** برای چهار ویجت صفحه اصلی قابل خاموش‌کردن است و شفافیت آن `۵۰٪`، `۷۰٪` (پیش‌فرض) یا `۸۵٪` است.

> **به‌روزرسانی ویجت‌ها:** با برگشت اتصال اینترنت (`NetworkCallback`) ویجت‌ها تازه می‌شوند و یک کار دوره‌ای `WorkManager` هر ۳۰ دقیقه آن‌ها را به‌روز می‌کند.

### 🎨 ۶. ظاهر، مبدل و تنظیمات
- **۳ تم:** مشکی **AMOLED** (پیش‌فرض)، تیره و روشن.
- **نمای Bento دو ستونه یا فهرست فشرده**، پین‌کردن دارایی‌ها و جست‌وجو.
- **تازه‌سازی خودکار** هر ۱۵، ۳۰ یا ۶۰ ثانیه وقتی برنامه باز است، یا فقط دستی.
- **مبدل:** صفحه‌کلید عددی با دکمهٔ `000`، مقادیر آماده و نمایش معادل در دلار، یورو، طلای ۱۸ عیار و بیت‌کوین.
- **زبان و ارقام جدا از هم:** فارسی راست‌چین یا انگلیسی چپ‌چین، و ارقام فارسی (`۱۲۳`) یا لاتین (`123`).
- **کارت حمایت از پروژه:** به‌طور پیش‌فرض پنهان است و از تنظیمات فعال می‌شود.

---

<a id="security"></a>
## 🛡 امنیت، حریم خصوصی و دسترسی‌ها

نرخ‌نما به موقعیت مکانی، دوربین، مخاطبین، حافظه یا تلفن دسترسی ندارد. دسترسی‌های مانیفست در دو نسخه:

| دسترسی | `github` | `store` | کاربرد |
| :--- | :---: | :---: | :--- |
| `INTERNET` | ✅ | ✅ | دریافت نرخ‌ها و پیکربندی زنده؛ در نسخهٔ `github` بررسی نسخهٔ جدید |
| `ACCESS_NETWORK_STATE` | ✅ | ✅ | تشخیص برگشت اینترنت برای تازه‌سازی ویجت‌ها و پرهیز از درخواست بی‌نتیجه در حالت آفلاین |
| `POST_NOTIFICATIONS` *(اندروید ۱۳+)* | ✅ | ✅ | اعلان هشدار قیمت؛ اجازه از کاربر پرسیده می‌شود |
| `REQUEST_INSTALL_PACKAGES` | ✅ | — | نصب APK به‌روزرسانی از تنظیمات برنامه |

در نسخهٔ `store` دسترسی `REQUEST_INSTALL_PACKAGES` و `FileProvider` به‌روزرسان در [`app/src/store/AndroidManifest.xml`](app/src/store/AndroidManifest.xml) حذف می‌شوند و CI در هر اجرا بررسی می‌کند که APK فروشگاهی این دسترسی را نداشته باشد و APK گیت‌هاب آن را داشته باشد.

### لایه‌های امنیتی
- **امضای پیکربندی زنده (`chand-live-config.json`):** هر تغییر آدرس منابع یا آستانه‌ها باید با کلید `ECDSA P-256` امضا شده و منقضی نشده باشد؛ آدرس‌های غیر `https` و IPهای خصوصی رد می‌شوند و پس از ۳ تازه‌سازی ناموفق پیاپی، برنامه به پیکربندی داخلی برمی‌گردد. هر دو نسخه این پیکربندی را می‌خوانند.
- **به‌روزرسان داخلی (فقط نسخهٔ `github`):** دانلود فقط از دامنه‌های مجاز گیت‌هاب با HTTPS، تطبیق اجباری هش `SHA-256` و حجم فایل با `chand-update-metadata.json`، بررسی `packageName` و بزرگ‌تر بودن `versionCode`، و تطبیق اثرانگشت گواهی امضا با `EXPECTED_RELEASE_CERT_SHA256`. فایل نامعتبر بلافاصله حذف می‌شود.

جزئیات بیشتر در [`SECURITY.md`](SECURITY.md) و [`docs/live-config.md`](docs/live-config.md).

---

<a id="build"></a>
## 🛠 ساخت از سورس

### پیش‌نیازها
- **JDK 21** (Temurin / OpenJDK)
- **Android SDK** (`compileSdk 36`، `minSdk 24`، `targetSdk 36`)
- Gradle Wrapper داخل مخزن (`./gradlew`، نسخهٔ ۹.۳.۱)؛ نصب جداگانهٔ Gradle لازم نیست.

### دستورات
```bash
# تست‌های واحد و Robolectric
./gradlew :app:testGithubDebugUnitTest

# APK دیباگ (نسخهٔ github، پیش‌فرض Android Studio)
./gradlew :app:assembleGithubDebug
./gradlew :app:assembleStoreDebug

# APKهای انتشار نسخهٔ github با تفکیک معماری (universal + arm64-v8a + armeabi-v7a)
KEYSTORE_PATH=/path/to/your-upload-key.jks \
STORE_PASSWORD=your_store_password \
KEY_PASSWORD=your_key_password \
CERT_SHA256=<your_release_cert_sha256> \
./gradlew :app:assembleGithubRelease -PenableAbiSplits=true

# یک APK برای کافه‌بازار و مایکت (همان متغیرهای امضا)
./gradlew :app:assembleStoreRelease -PversionCode=<versionCode> -PversionName=<versionName>
```

### سیاست انتشار (Publish policy)
انتشار در GitHub Releases **دستی و صریح** است و هیچ merge یا push عادی‌ای نسخهٔ عمومی نمی‌سازد یا بازنویسی نمی‌کند. منطق آن در `scripts/resolve-publish-policy.sh` است و با `bash scripts/test-publish-policy.sh` (در CI روی هر PR) تست می‌شود. فقط نسخهٔ `github` منتشر می‌شود.

| رویداد | نتیجه |
|---|---|
| push به یک شاخه (از جمله `main` / `master`) و هر رویداد دیگر | **فقط build**: APKها و `chand-update-metadata.json` به‌عنوان artifact همان اجرا (۳۰ روز) ذخیره می‌شوند و چیزی منتشر نمی‌شود |
| push تگ `v*` | **انتشار رسمی** |
| Run workflow با `publish=true` و `channel=official` (فقط از `main`/`master` یا تگ `v*`) | **انتشار رسمی** |
| Run workflow با `publish=true` و `channel=test` | **pre-release تستی** با کلید موقت (تگ `test-build-<run>`) |

پیش‌نیازهای انتشار رسمی (اگر یکی نباشد، job شکست می‌خورد و چیزی منتشر نمی‌شود):
- هر سه secret امضا: `KEYSTORE_BASE64`، `STORE_PASSWORD`، `KEY_PASSWORD` (بدون fallback به کلید موقت)
- متغیر مخزن `CERT_SHA256`: اثرانگشت SHA-256 گواهی امضا، نرمال‌شده به **۶۴ کاراکتر hex کوچک**؛ اگر خالی، بدشکل یا ناهمخوان باشد انتشار متوقف می‌شود
- سبز بودن تست‌ها، بررسی `zipalign`، تطبیق اثرانگشت امضاکننده و گارد `versionCode`/امضا نسبت به آخرین ریلیز

> کانال `test` فقط وقتی مجاز است که secretهای امضا تنظیم نشده باشند؛ در غیر این صورت `channel=test` رد می‌شود تا نسخهٔ عمومی با کلید موقت ساخته نشود.

> **برای فورک‌ها:** `app/build.gradle.kts` مقدار `CERT_SHA256` را به‌عنوان `EXPECTED_RELEASE_CERT_SHA256` داخل APK قرار می‌دهد. در بیلد شخصی، آن را برابر اثرانگشت گواهی خودتان بگذارید؛ وگرنه به‌روزرسان داخلی به‌خاطر ناهمخوانی امضا متوقف می‌شود.

### پشتهٔ فنی
- **زبان و هم‌زمانی:** Kotlin، Coroutines و StateFlow
- **رابط کاربری و ویجت:** Jetpack Compose، Material 3، Navigation Compose (مسیرهای type-safe)، Jetpack Glance
- **شبکه و سریال‌سازی:** Retrofit، OkHttp، Moshi (KSP codegen)، Kotlinx Serialization
- **ذخیره‌سازی و پس‌زمینه:** Jetpack DataStore Preferences (`chand_prefs`)، WorkManager
- **تست و CI:** JUnit 4، Robolectric، Compose UI Test، GitHub Actions (`ci.yml` و `release-apk.yml`)

### اسناد مخزن
- [`CHANGELOG.md`](CHANGELOG.md) — فهرست تغییرات
- [`SECURITY.md`](SECURITY.md) — سیاست امنیت و گزارش آسیب‌پذیری
- [`docs/live-config.md`](docs/live-config.md) — ساختار و امضای پیکربندی زنده
- [`docs/provider-split.md`](docs/provider-split.md) — جداسازی سرویس‌دهنده‌های بازار
- [`docs/store-distribution.md`](docs/store-distribution.md) — نسخه‌های `github` و `store` و روند انتشار در کافه‌بازار و مایکت
- [`docs/store-listing/README.md`](docs/store-listing/README.md) — متن و تصاویر صفحهٔ فروشگاه برای کافه‌بازار و مایکت

---

## ⭐ حمایت و مشارکت

اگر **نرخ‌نما** به کارتان می‌آید، با یک **ستاره (⭐)** کمک کنید دیگران هم پیدایش کنند.

- گزارش باگ یا پیشنهاد ارز/ویژگی: **[ثبت Issue](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/issues/new/choose)**
- مشارکت در کد یا مستندات: Pull Request همراه با تست، با رعایت قواعد حریم خصوصی پروژه

---

<a id="english-summary"></a>
<details>
<summary><b>🇬🇧 English Overview & Build Quickstart (Click to expand)</b></summary>

<br/>

**Nerkhnama (نرخ‌نما)** (`ir.thepoo7an.chand`) is a free, open-source, ad-free Android app built with Kotlin, Jetpack Compose, Material 3 and Jetpack Glance. It tracks **Iranian Toman (TMN)** market rates for **32 assets**:
- **13 currencies** (`USD`, `EUR`, `AED`, `GBP`, `KWD`, `TRY`, `CAD`, `CHF`, `CNY`, `AUD`, `JPY`, `SAR`, `IQD`)
- **9 gold & coin assets** (`GRAM` 18K, `GRAM24`, `MESGHAL`, `SEKE`, `BAHAR`, `HALF`, `QUARTER`, `GERAMI`, `XAU`), cross-checked against `XAU × USD` and labelled "check unit" above a 20% deviation
- **2 crude oil benchmarks** (`BRENT`, `WTI` in `USD/bbl`; estimated TMN only when a valid USD rate exists)
- **8 cryptocurrencies** (`USDT` with a `$1 = peg` label, `BTC`, `ETH`, `TON`, `SOL`, `BNB`, `XRP`, `DOGE`)

### Distribution flavors
- **`github`** (default): published on GitHub Releases; signed in-app updater; declares `REQUEST_INSTALL_PACKAGES`.
- **`store`** (Cafe Bazaar / Myket, uploaded manually): self-update off; `REQUEST_INSTALL_PACKAGES` and the updater `FileProvider` are removed (`app/src/store/AndroidManifest.xml`). The store APK is not published on GitHub Releases. Same `applicationId`, signing key and versionCode scheme as `github`. See [`docs/store-distribution.md`](docs/store-distribution.md).

### Key points
- **Sources:** `TGJU`, `Wallex`, `Bitpin`, `Nobitex`, `Binance`, `Frankfurter (ECB)`, `Currency-API`, `Open-ER`, `Gold-API`, `Yahoo Finance`, `CNBC`, optional `EIA`, and `CoinGecko` (crypto history fallback only).
- **Consensus:** with 3+ sources the median is used and sources more than **3%** from it are dropped; with exactly **2** active sources more than 3% from their mean (or fewer than 2 agreeing out of 3+), the primary source is shown and the asset is marked `disputed`. Separately, the card comparison badge (USD, USDT, EUR, 18K gold) is highlighted above a 0.5% spread.
- **Provider health:** the sources sheet lists providers that are "not answering right now" with the reason. A provider answering `403/451` is paused for 30 minutes (3 unreachable cycles in a row: 10 minutes); a manual refresh retries each paused provider once (at most once a minute).
- **Freshness & cache-first:** per-asset age (`<= 30m` normal, `> 30m` amber, `> 2h` red); the cached snapshot renders first and is revalidated only when older than 30 seconds.
- **Charts:** `24H` / `7D` / `1M` / `1Y`, line or bar, Jalali dates. On 24H, USD/FX/gold charts use a USDT/Toman base labelled `USDT (Wallex)` / `USDT (Nobitex)`, and the live dollar price is not appended. The USD/USDT detail sheets show a USD–USDT spread recorded on this device only, from paired fresh snapshots.
- **Price alerts:** local upper/lower TMN bounds, checked every 30 minutes in the background and after each successful refresh, with once-per-crossing hysteresis and a test notification.
- **5 Glance widgets:** `2×2` hero (asset chosen in settings), `2×1` USD/EUR/gold, `4×2` watchlist (three pinned non-crypto assets), `2×2` crypto, and a transparent lock-screen widget (also declared for `keyguard` on API 31+). Home-screen widgets support glass backgrounds at `50%` / `70%` / `85%`.
- **Security:** `ECDSA P-256`-signed `chand-live-config.json` with expiry and rollback after 3 failed refreshes; the `github` updater enforces a GitHub HTTPS host allowlist, `SHA-256`, size, `packageName`, a newer `versionCode` and the pinned `EXPECTED_RELEASE_CERT_SHA256`.

### Build
```bash
./gradlew :app:testGithubDebugUnitTest
./gradlew :app:assembleGithubDebug
./gradlew :app:assembleGithubRelease -PenableAbiSplits=true
./gradlew :app:assembleStoreRelease
```
Requires JDK 21, Android SDK 36 (`minSdk 24`), Gradle wrapper 9.3.1.

### Optional build properties
- `EIA_API_KEY` / `-PeiaApiKey=...` — enables the U.S. EIA Brent/WTI source.
- `LIVE_CONFIG_PUBLIC_KEYS` / `-PliveConfigPublicKeys=...` — overrides the `gradle/live-config-keys.properties` trust store for forks.
- Release secrets (`KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`) and the `CERT_SHA256` variable drive `.github/workflows/release-apk.yml`.

Licensed under the **[MIT License](LICENSE)**.

</details>

<div align="center">
  <sub>منتشرشده تحت مجوز <a href="LICENSE">MIT License</a> • ساخته‌شده با ❤️ برای جامعه متن‌باز ایران</sub>
</div>
