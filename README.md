<div align="center">

<img src="docs/store-listing/icon-512.png" width="104" height="104" alt="لوگوی نرخ‌نما (Nerkhnama)" />

# نرخ‌نما (Nerkhnama)

**نرخ دلار، ارزها، طلا، سکه، نفت خام و رمزارزها به تومان؛ بدون تبلیغات، متن‌باز و با منبع شفاف برای هر قیمت**
<br/>
ساخته‌شده با **Kotlin**، **Jetpack Compose** و **Jetpack Glance** • تم مشکی **AMOLED** • تقویم **شمسی** • ۷ ویجت (صفحه اصلی، صفحه قفل و دو اندازهٔ تمام‌عرض)

**فارسی** • [English](README.en.md)

<p>
  <a href="https://github.com/thepoo7an/chand-iran-currency-gold-crypto/releases/latest">
    <img src="https://img.shields.io/github/v/release/thepoo7an/chand-iran-currency-gold-crypto?style=for-the-badge&color=10B981&label=Latest%20APK" alt="آخرین نسخهٔ APK" />
  </a>
  <a href="https://github.com/thepoo7an/chand-iran-currency-gold-crypto/releases">
    <img src="https://img.shields.io/github/downloads/thepoo7an/chand-iran-currency-gold-crypto/total?style=for-the-badge&color=3B82F6&label=Downloads" alt="تعداد دانلودها" />
  </a>
  <a href="https://github.com/thepoo7an/chand-iran-currency-gold-crypto/stargazers">
    <img src="https://img.shields.io/github/stars/thepoo7an/chand-iran-currency-gold-crypto?style=for-the-badge&color=F59E0B&label=Stars" alt="ستاره‌های GitHub" />
  </a>
</p>

<p>
  <img src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024--36)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android API 24-36" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose%20%2B%20Glance-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin & Jetpack Compose" />
  <img src="https://img.shields.io/badge/Ads%20%26%20trackers-None-10B981?style=flat-square" alt="بدون تبلیغات و ردیاب" />
  <img src="https://img.shields.io/badge/License-MIT-blue?style=flat-square" alt="MIT License" />
  <a href="https://github.com/thepoo7an/chand-iran-currency-gold-crypto/actions/workflows/ci.yml">
    <img src="https://github.com/thepoo7an/chand-iran-currency-gold-crypto/actions/workflows/ci.yml/badge.svg" alt="Android CI" />
  </a>
  <a href="https://github.com/thepoo7an/chand-iran-currency-gold-crypto/actions/workflows/codeql.yml">
    <img src="https://github.com/thepoo7an/chand-iran-currency-gold-crypto/actions/workflows/codeql.yml/badge.svg" alt="CodeQL" />
  </a>
  <a href="https://github.com/thepoo7an/chand-iran-currency-gold-crypto/actions/workflows/release-apk.yml">
    <img src="https://github.com/thepoo7an/chand-iran-currency-gold-crypto/actions/workflows/release-apk.yml/badge.svg" alt="Release APKs" />
  </a>
</p>

[⬇️ دانلود APK](#download) • [🆕 تازه‌های اخیر](#whats-new) • [📸 تصاویر برنامه](#screenshots) • [✨ امکانات](#features) • [🛡 امنیت و حریم خصوصی](#security) • [🛠 ساخت از سورس](#build) • [🇬🇧 English](README.en.md)

<br/>

<img src="docs/store-listing/feature-graphic-1-1280x720.png" width="100%" alt="بنر معرفی نرخ‌نما — نرخ ارز، طلا، سکه و رمزارز" />

</div>

---

## چرا نرخ‌نما؟

- **رایگان، متن‌باز و کاملاً بدون تبلیغات:** هیچ SDK تبلیغاتی، آنالیتیکس یا SDK فروشگاهی در وابستگی‌های پروژه وجود ندارد.
- **منبع هر قیمت شفاف است:** برای هر دارایی می‌بینید کدام منابع پذیرفته یا رد شده‌اند، منبع چه زمانی نرخ را منتشر کرده و برنامه چه زمانی آن را دریافت کرده است.
- **طراحی اول ایران (Iran-First):** نرخ‌های زندهٔ دلار، طلا و رمزارزها از صرافی‌های داخلی (`Wallex`، `Bitpin` و `Nobitex`)، سکهٔ فیزیکی از `TGJU` و نرخ جهانی ارزها از `jsDelivr` / Cloudflare Pages می‌آید تا بدون نیاز به فیلترشکن کار کند.
- **اول حافظه، بعد شبکه (Cache-First):** برنامه و ویجت‌ها آخرین نرخ ذخیره‌شده را فوراً نشان می‌دهند و فقط وقتی سن آن از ۳۰ ثانیه گذشت، در پس‌زمینه دوباره از منابع می‌پرسند.
- **بهینه برای باتری و حجم اینترنت:** حالت صرفه‌جویی در مصرف داده، همگام‌سازی ضدتکرار ویجت‌ها و انیمیشن‌های کم‌مصرف باعث می‌شود پس‌زمینهٔ گوشی بیهوده بیدار نشود.
- **قابل راستی‌آزمایی و ممیزی:** پیکربندی زنده با امضای `ECDSA P-256` بررسی می‌شود، به‌روزرسان داخلی تنها APK امضاشده با هش `SHA-256` معتبر را می‌پذیرد، و خودتان می‌توانید مصرف شبکهٔ برنامه را در تنظیمات بررسی کنید.

---

<a id="whats-new"></a>
## 🆕 تازه‌های اخیر

نسخهٔ کد در [`version.txt`](version.txt) ثبت می‌شود؛ نشان دانلود بالا به آخرین APK منتشرشده لینک می‌دهد.

- **بهبودهای پس از `v1.7.3` (`Unreleased`):** مقایسهٔ نمودارها روی بازهٔ هم‌پوشانی واقعی با لمس/کشیدن، بکاپ محلی نسخهٔ ۲ (شامل پین‌ها و ساعات سکوت با پیش‌نمایش و ادغام/جایگزینی)، نمودار آفلاین ۲۴ ساعتهٔ پرتفولیو (با اسکراب و نمایش تعداد دارایی‌های پوشش‌داده‌شده)، میانبر هشدار سود/زیان روی دارایی‌های پرتفولیو و حذف `Moshi`، `KSP` و `Retrofit` برای سبک‌تر شدن پشتهٔ شبکه.
- **هشدار سود/زیان و خروجی CSV (`v1.7.3`):** قاعدهٔ چهارم هشدارها (`PROFIT_LOSS_PERCENT`) نسبت به میانگین قیمت خرید، توضیح صادقانهٔ زمان‌بندی `WorkManager` و زمان آخرین بررسی واقعی، و خروجی `CSV` از نمونه‌های قیمت ثبت‌شده روی دستگاه.
- **گزارش شبکهٔ دقیق‌تر (`v1.7.1`):** گزارش عیب‌یابی اکنون دانلود واقعی APK را از بررسی نسخه جدا می‌کند، پاسخ‌های تغییرمسیر `3xx` را خطا نمی‌شمارد و خانوادهٔ خطاهای شبکه را ثبت می‌کند. خروجی `ZIP` فایل `calls.csv` هم دارد.
- **اعلان اطلاعیه‌های اپراتور (`v1.7.0`):** اطلاعیهٔ تازهٔ امضاشده می‌تواند بدون بازکردن برنامه به‌صورت اعلان محلی برسد؛ بدون Firebase یا سرور اعلان جداگانه.
- **پرتفوی و هشدارهای هوشمند (`v1.6.0`):** پرتفوی محلی با ارزش‌گذاری زنده و سه نوع هشدار (حد تومانی، درصد تغییر ۲۴ساعته و اختلاف دلار آزاد با تتر) اضافه شد. برنت نیز از تابلوی `TGJU` نرخ زنده می‌گیرد.

تاریخچهٔ کامل تغییرات در [`CHANGELOG.md`](CHANGELOG.md) است.

---

<a id="download"></a>
## ⬇️ دانلود و نسخه‌های توزیع

نرخ‌نما در دو نسخهٔ توزیع (product flavor) ساخته می‌شود. هر دو یک برنامه‌اند: `applicationId` یکسان (`ir.thepoo7an.chand`)، کلید امضای یکسان و طرح `versionCode` یکسان؛ پس روی یک گوشی فقط یکی از آن‌ها نصب می‌شود و جابه‌جایی بین آن‌ها (با `versionCode` برابر یا بالاتر) داده‌ها را حفظ می‌کند.

| نسخه | محل انتشار | به‌روزرسانی |
| :--- | :--- | :--- |
| **`github`** (پیش‌فرض) | [GitHub Releases](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/releases/latest) | به‌روزرسان داخلی امضاشده: **تنظیمات ← بررسی نسخه جدید** |
| **`store`** | کافه‌بازار و مایکت (بارگذاری دستی) | به‌عهدهٔ فروشگاه؛ به‌روزرسان داخلی و `REQUEST_INSTALL_PACKAGES` حذف شده‌اند |

فایل‌های GitHub Releases همگی نسخهٔ `github` هستند؛ نسخهٔ `store` در بخش Releases عمومی منتشر نمی‌شود و با کلید امضای انتشار در artifact اختصاصی `nerkhnama-store-release` هر اجرای انتشار تولید می‌شود. جزئیات ساخت و بارگذاری در [`docs/store-distribution.md`](docs/store-distribution.md) آمده است.

| فایل در Release | مناسب برای |
| :--- | :--- |
| `Nerkhnama-arm64-v8a-release.apk` *(پیشنهادی)* | بیشتر گوشی‌های امروزی (پردازندهٔ ۶۴ بیتی ARM) |
| `Nerkhnama-armeabi-v7a-release.apk` | گوشی‌های ۳۲ بیتی ARM |
| `Nerkhnama-universal-release.apk` | وقتی معماری گوشی را نمی‌دانید |

> به‌روزرسان داخلی خودش فایل متناسب با معماری گوشی (`Build.SUPPORTED_ABIS`) را انتخاب می‌کند و اگر پیدا نکند سراغ `universal` می‌رود.

> **نام فایل‌ها بعد از تغییر نام برند:** نسخه‌های جدید با پیشوند `Nerkhnama-` و نسخه‌های قدیمی‌تر با `Chand-*` منتشر شده‌اند؛ به‌روزرسان داخلی هر دو پیشوند را می‌پذیرد. شناسهٔ بسته (`ir.thepoo7an.chand`)، کلید امضا و فایل متادیتا (`chand-update-metadata.json`) برای سازگاری با نصب‌های قبلی عمداً تغییر نکرده‌اند.

---

<a id="screenshots"></a>
## 📸 تصاویر نسخهٔ `1.5.0`

این تصاویر مستقیماً از رابط کاربری و ویجت‌های نسخهٔ **`1.5.0`** در تم مشکی **AMOLED** گرفته شده‌اند و ممکن است با نسخهٔ فعلی تفاوت داشته باشند:

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/store-listing/screenshots/01-market-bento-amoled.png" width="210" alt="نمای اصلی بازار Bento AMOLED با تاریخ روزانه و دسترسی سریع تنظیمات" />
      <br/>
      <b>بازار (Bento AMOLED)</b>
      <br/>
      <sub>تاریخ روزانهٔ تهران، نرخ، اسپارک‌لاین و مقایسهٔ منابع</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/store-listing/screenshots/02-asset-chart-jalali.png" width="210" alt="نمودار تعاملی ۲۴ ساعته با تقویم جلالی و محور دوخطی" />
      <br/>
      <b>نمودار و تقویم شمسی</b>
      <br/>
      <sub>خطی/میله‌ای، محور دوخطی ساعت و تاریخ، بازه‌های ۲۴ساعت تا ۱سال</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/store-listing/screenshots/03-source-breakdown.png" width="210" alt="جزئیات منابع نرخ بازار، زمان اعلام و علت رد" />
      <br/>
      <b>جزئیات منابع هر نرخ</b>
      <br/>
      <sub>نرخ پذیرفته‌شده/ردشده، زمان منبع، زمان دریافت و دلیل رد</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/store-listing/screenshots/04-price-alerts.png" width="210" alt="مدیریت هشدارهای قیمت در پس‌زمینه با WorkManager" />
      <br/>
      <b>هشدار قیمت</b>
      <br/>
      <sub>حد بالا و پایین تومانی با پایش پس‌زمینه (حداقل هر ۱۵ دقیقه، بسته به Doze و صرفه‌جویی باتری)</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="25%">
      <img src="docs/store-listing/screenshots/05-currency-converter.png" width="210" alt="مبدل سریع ارز، طلا و رمزارز با دسترسی تنظیمات" />
      <br/>
      <b>مبدل سریع</b>
      <br/>
      <sub>کیپد اختصاصی با دکمهٔ 000 و معادل هم‌زمان در ۴ بازار</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/store-listing/screenshots/06-widgets-and-lockscreen.png" width="210" alt="پنج ویجت شیشه‌ای صفحه اصلی و ویجت شفاف صفحه قفل" />
      <br/>
      <b>۵ ویجت و صفحه قفل</b>
      <br/>
      <sub>۲×۲ تک‌نرخی و رمزارز، ۲×۱ سریع، ۴×۲ با اسپارک‌لاین و ویجت قفل</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/store-listing/screenshots/07-settings-diagnostics.png" width="210" alt="تنظیمات صرفه‌جویی داده و گزارش عیب‌یابی و مصرف شبکه" />
      <br/>
      <b>صرفه‌جویی و گزارش شبکه</b>
      <br/>
      <sub>کنترل مصرف داده، ثبت محلی ترافیک، خروجی ZIP و حذف تأییدشده</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/store-listing/screenshots/08-share-price-card.png" width="210" alt="کارت تصویری نرخ‌ها برای اشتراک‌گذاری آفلاین" />
      <br/>
      <b>کارت اشتراک‌گذاری</b>
      <br/>
      <sub>ساخت کارت ۱۰۸۰ پیکسلی راست‌چین بدون اینترنت برای پیام‌رسان‌ها</sub>
    </td>
  </tr>
</table>

<div align="center">
  <img src="docs/store-listing/feature-graphic-2-1280x720.png" width="100%" alt="ویجت‌های شیشه‌ای و هشدارهای قیمت نرخ‌نما" />
</div>

---

<a id="features"></a>
## ✨ امکانات

### 📊 ۱. ۳۱ دارایی در ۴ دسته
| دسته | تعداد | دارایی‌ها (نماد) | واحد و منبع |
| :--- | :---: | :--- | :--- |
| **ارزها** | **۱۴** | دلار آمریکا (`USD`)، یورو (`EUR`)، درهم امارات (`AED`)، پوند (`GBP`)، دینار کویت (`KWD`)، لیر ترکیه (`TRY`)، دلار کانادا (`CAD`)، فرانک سوئیس (`CHF`)، یوان چین (`CNY`)، دلار استرالیا (`AUD`)، ین ژاپن (`JPY`)، ریال عربستان (`SAR`)، دینار عراق (`IQD`)، افغانی افغانستان (`AFN`) | تومان • دلار آزاد از میانهٔ نرخ تتر صرافی‌های ایرانی (`Wallex`/`Bitpin`/`Nobitex`) و در نبود آن، نرخ ذخیره‌شده یا مرجع آفلاین؛ سایر ارزها «محاسبه‌شده از دلار و نرخ جهانی»: دلار آزاد ÷ نرخ جهانی روزانهٔ ارز (مجموعهٔ دادهٔ `fawazahmed0/exchange-api` از jsDelivr و در صورت خطا Cloudflare Pages؛ در نبود هر دو، آخرین نرخ ذخیره‌شده) |
| **طلا و سکه** | **۹** | طلای ۱۸ عیار (`GRAM`)، طلای ۲۴ عیار (`GRAM24`)، مثقال (`MESGHAL`)، سکه امامی (`SEKE`)، بهار آزادی (`BAHAR`)، نیم‌سکه (`HALF`)، ربع‌سکه (`QUARTER`)، سکه گرمی (`GERAMI`)، انس جهانی (`XAU`) | تومان • انس جهانی (`XAU`) از توکن طلا در صرافی‌های ایرانی (`PAXG` یا `XAUT` در `Bitpin`/`Nobitex`) × دلار آزاد؛ طلای ۱۸ و ۲۴ عیار و مثقال از `XAU × USD` محاسبه می‌شوند و سکه‌های فیزیکی نرخ **واقعی بازار تهران** را از `TGJU` می‌گیرند (ریال به تومان؛ تنها یک درخواست برای کل تابلوی سکه در هر چرخه)، و فقط در نبود پاسخ با نرخ محاسبه‌شده از `XAU × USD` نمایش داده می‌شوند |
| **نفت خام** | **۱** | برنت (`BRENT`) | دلار به ازای هر بشکه (`USD/bbl`) • از `TGJU`: کلید `oil_brent` در همان تابلوی زندهٔ سکه‌ها (یک درخواست برای هر دو، ریال به تومان تبدیل **نمی‌شود** چون این ردیف دلاری است)؛ درصد و مقدار تغییر روز از خود منبع، معادل تومانی فقط به‌عنوان تخمین از دلار زندهٔ همان لحظه، و در نبود پاسخ `TGJU` نرخ ذخیره‌شده با برچسب `CACHED` و در غیر این صورت `UNAVAILABLE` (`WTI` و سبد اوپک روی تابلو مقدار مرجع روزانه‌اند، نه نرخ زنده، و حذف شده‌اند) |
| **رمزارزها** | **۷** | تتر (`USDT`، با برچسب `ثابت $۱`)، بیت‌کوین (`BTC`)، اتریوم (`ETH`)، سولانا (`SOL`)، `BNB`، ریپل (`XRP`)، دوج‌کوین (`DOGE`) | تومان • از `Wallex`، `Bitpin` و `Nobitex` (جفت‌های تومانی؛ قیمت دلاری از جفت‌های تتری همین صرافی‌ها). تون‌کوین حذف شد، چون در صرافی‌های ایرانی لیست نیست |

### 🔍 ۲. منابع، اجماع، اختلاف قیمت و تازگی داده
- **سیاست منابع (Iran-First):** دلار، طلا و رمزارزها فقط از `Wallex`، `Bitpin` و `Nobitex`؛ **سکه‌های فیزیکی** از `TGJU` (تنها استثنای رسمی برای دسترسی به نرخ واقعی بازار سکه در تهران). برای سایر ارزها (یورو، درهم، پوند و…) که منبع صرافی ایرانی ندارند، نرخ تبدیل جهانی روزانه از `jsDelivr` و در صورت خطا Cloudflare Pages گرفته می‌شود و با برچسب «محاسبه‌شده از دلار و نرخ جهانی» نمایش داده می‌شود. جزئیات کامل در [`docs/iran-first.md`](docs/iran-first.md) و [`docs/provider-split.md`](docs/provider-split.md).
- **اجماع بین منابع:** با سه منبع یا بیشتر، **میانهٔ** قیمت‌ها نمایش داده می‌شود و منابعی که بیش از **۳٪** با میانه فاصله دارند کنار گذاشته می‌شوند. اگر دقیقاً دو منبع فعال بیش از ۳٪ اختلاف داشته باشند (یا کمتر از دو منبع هم‌نظر بمانند)، نرخ منبع اصلی با برچسب `disputed` نمایش داده می‌شود. آستانهٔ ۳٪ برای ارز و رمزارز از پیکربندی زنده قابل تنظیم است.
- **نشان مقایسه روی کارت:** برای دلار، تتر، یورو و طلای ۱۸ عیار (قابل انتخاب در تنظیمات) اختلاف بین منابع فعال به تومان نمایش داده می‌شود (مثلاً `Bitpin +۱۵۰ نسبت به Wallex`) و اگر اختلاف بیش از `۰.۵٪` باشد، نشان پررنگ می‌شود. این نشان فقط نمایشی است و قیمت را تغییر نمی‌دهد.
- **جزئیات منابع و دلیل قطع‌شدن:** برگهٔ جزئیات هر دارایی، منابع پذیرفته‌شده/ردشده، **زمان اعلام منبع**، **زمان دریافت** و علت دقیق خطا یا رد (مانند اتمام زمان، خطای ۵xx، مسدودی `HTTP 403/451` یا اختلاف زیاد) را نشان می‌دهد. منبعی که با `403/451` دسترسی را رد کند تا **۳۰ دقیقه** و منبعی که سه دور پیاپی پاسخ ندهد تا **۱۰ دقیقه** در انتظار می‌ماند؛ تازه‌سازی دستی هر بار این انتظار را (حداکثر یک‌بار در دقیقه) دور می‌زند.
- **شاخص تازگی و معیار واحد طلا:** سن داده با رنگ نشان داده می‌شود (`<= ۳۰ دقیقه` عادی، `> ۳۰ دقیقه` کهربایی، `> ۲ ساعت` قرمز). همچنین نرخ‌های طلا و سکه در برابر نرخ مرجع انس جهانی چک می‌شوند و اختلاف غیرعادی بالای ۲۰٪ با نشان «بازبینی واحد» هشدار داده می‌شود.

### 📈 ۳. نمودار و تاریخچه
- **۴ بازه و ۲ حالت:** `۲۴ ساعت`، `۷ روز`، `۱ ماه` و `۱ سال`، به‌صورت **خطی** یا **میله‌ای**، با لمس روی نقاط، نمایش سرنمودار تاریخ بازه (`۱۳–۱۴ آذر ۱۴۰۵`) و محور دوخطی ساعت + تاریخ **شمسی** به وقت تهران.
- **منبع نمودارها:** رمزارزها و نمودار ۲۴ ساعتهٔ دلار آزاد از کندل‌های `USDT/TMN` در `Wallex` و در نبود آن `Bitpin` یا `Nobitex` استفاده می‌کنند (هر کندل با زمان بسته‌شدن). سایر ارزها از کندل‌های دلار تقسیم بر نرخ جهانی همان روز ساخته می‌شوند.
- **نمودار سکه‌ها و رکوردهای دستگاه:** بازه‌های ۷ روز، ۱ ماه و ۱ سال سکه‌ها از بایگانی روزانهٔ `TGJU` می‌آید (قیمت پایانی ساعت ۱۷ تهران) و بازهٔ ۲۴ ساعت از قیمت‌هایی ساخته می‌شود که خود گوشی در به‌روزرسانی‌های زنده ثبت کرده است (برچسب «ثبت‌شده در دستگاه»). هیچ نقطه‌ای درون‌یابی یا جعل نمی‌شود.
- **سقف، کف و درصد تغییر یکپارچه:** سقف و کف هر بازه واقعاً از بیشترین و کمترین مقدار ثبت‌شدهٔ منبع است. درصد تغییر ۲۴ ساعته در کارت بازار و برگهٔ جزئیات طبق قانون واحد `AssetChangePresentation` همیشه با هم برابر است و هنگام لمس یک نقطه، برچسب «تغییر تا این نقطه» نمایش داده می‌شود.
- **پایداری و پاک‌سازی (`HistoryNormalizer`):** بارگذاری ناموفق یا لغوشده هیچ‌گاه نمودار سالمِ در حال نمایش را پاک نمی‌کند؛ در سری‌های کمتر از ۵ نقطه تشخیص گپ انجام نمی‌شود، فقط جهش‌های تک‌نقطه‌ایِ برگشتی پاک می‌شوند و اسپارک‌لاینِ کهنه پنهان می‌ماند. برگهٔ `USD` و `USDT` همچنین فاصلهٔ درصد دلار آزاد و تتر را بر اساس نمونه‌های سالم روی همین دستگاه می‌سنجد.

### 🔔 ۴. هشدار قیمت (WorkManager)
- چهار نوع قاعده برای هر دارایی: حد بالا/پایین تومانی، درصد تغییر ۲۴ساعته، اختلاف دلار آزاد با تتر، و سود/زیان نسبت به میانگین قیمت خرید؛ تنظیمات فقط روی گوشی (`DataStore`) ذخیره می‌شوند.
- پایش دوره‌ای با `WorkManager` هنگام اتصال اینترنت (کف فاصله **۱۵ دقیقه**؛ اندروید ممکن است به‌خاطر Doze یا صرفه‌جویی باتری دیرتر اجرا کند، و با صرفه‌جویی داده حداکثر ساعتی یک بار) و همچنین بعد از هر دریافت موفق نرخ. صفحهٔ هشدارها سن آخرین بررسی واقعی را نشان می‌دهد.
- هر قاعده با **Hysteresis** فقط یک اعلان برای هر عبور می‌دهد؛ امکان فعال‌سازی دوباره و **اعلان آزمایشی** هم هست.

### 🧩 ۵. هفت ویجت Jetpack Glance
1. **تک‌نرخی (پیش‌فرض `۲×۲`):** دارایی از تنظیمات انتخاب می‌شود (پیش‌فرض دلار) و اندازهٔ فونت خوانای آن با `SizeMode.Exact` و `WidgetHeroMetrics` بر اساس فضای واقعی ویجت و `fontScale` (تا `۱.۳`) بدون بریدگی محاسبه می‌شود.
2. **`۲×۱`:** دلار، تتر و طلای ۱۸ عیار (یا تک‌ردیف واکنش‌گرا).
3. **برگزیده‌ها `۴×۲`:** دارایی‌های برگزیده با تغییر روزانه، مینی‌اسپارک‌لاین و سن داده (برگزیده‌های پیش‌فرض با دلار، تتر، طلای ۱۸ عیار، سکه امامی و بیت‌کوین شروع می‌شوند و با انتخاب خودتان همگام می‌شوند).
4. **رمزارز `۲×۲`:** `BTC`، `ETH` و `USDT`.
5. **صفحهٔ قفل (شفاف، الهام‌گرفته از Nothing OS):** دلار به‌همراه دو دارایی دیگر بدون پس‌زمینه؛ در اندروید ۱۲ به بالا (`API 31+`) با دستهٔ `keyguard` برای نمایش روی صفحه قفل اعلام می‌شود و در نسخه‌های قبل روی صفحه اصلی قابل افزودن است.
6. **نوار تمام‌عرض `۵×۱` (برای صفحه‌های اصلی ۵ ستونه):** سه نرخ در یک ردیف تمام‌عرض. `minWidth` برابر ۳۲۰dp (فرمول پنج خانهٔ اندروید) و `minResizeWidth` صریح، تا لانچرهایی که فقط از `minWidth/minHeight` اندازه می‌گیرند هم آن را درست و قابل‌تغییر اندازه بچینند.
7. **پنل تمام‌عرض `۵×۲` (برای صفحه‌های اصلی ۵ ستونه):** فهرست تا شش دارایی در عرض کامل صفحه.

> **سامسونگ / One UI Home:** این لانچر اندازهٔ ویجت را از `minWidth`/`minHeight` در شبکهٔ خودش (معمولاً ۴ یا ۵ ستون، بسته به مدل و تنظیمات) حساب می‌کند و `targetCellWidth/Height` را اغلب نادیده می‌گیرد؛ اگر `minResizeWidth/Height` هم تعریف نشده باشد، گاهی دستهٔ تغییر اندازه را نشان نمی‌دهد. برای همین هر هفت ویجت حالا کف تغییر اندازهٔ صریح دارند و دو ویجت تمام‌عرض مخصوص شبکه‌های ۵ ستونه اضافه شده است. جزئیات و راهنمای انتخاب در [`docs/widgets.md`](docs/widgets.md).

> **پس‌زمینه و تازه‌سازی کم‌مصرف:** پس‌زمینهٔ شیشه‌ای چهار ویجت صفحه اصلی قابلیت خاموش‌شدن و تنظیم شفافیت (`۵۰٪`، `۷۰٪` پیش‌فرض یا `۸۵٪`) دارد و در حالت غیرشیشه‌ای روی اندروید ۱۲+ با رنگ‌های Material You تصویر زمینه هماهنگ می‌شود. با برگشت اینترنت (`NetworkCallback`) و کار دوره‌ای `WorkManager` هر ۱۵ دقیقه به‌روز می‌شوند و همگام‌سازی‌های پیاپی با فاصلهٔ حداقل ۶۰ ثانیه کنترل می‌شوند تا باتری هدر نرود.

### 🎨 ۶. ظاهر، مبدل، کارت اشتراک‌گذاری و صرفه‌جویی داده
- **هدر جدید و دسترسی سریع:** نمایش تاریخ روزانهٔ شمسی به وقت تهران در بالای بازار، به‌همراه دکمهٔ دایره‌ای **تنظیمات** با دسترسی مستقل در گوشهٔ بالا-چپ صفحات بازار و مبدل.
- **۳ تم و ۲ چیدمان:** مشکی **AMOLED** (پیش‌فرض)، تیره و روشن؛ نمای Bento دو ستونه یا فهرست فشرده، پین‌کردن و جست‌وجو.
- **مبدل سریع:** کیپد عددی با دکمهٔ `000`، مقادیر آماده و نمایش معادل لحظه‌ای در ۴ بازار دیگر (مانند دلار، یورو، طلای ۱۸ عیار و بیت‌کوین).
- **زبان و ارقام مستقل:** فارسی راست‌چین یا انگلیسی چپ‌چین، همراه با انتخاب مجزای ارقام فارسی (`۱۲۳`) یا لاتین (`123`).
- **صرفه‌جویی در مصرف داده:** خاموش، خودکار (پیش‌فرض؛ روی اینترنت همراه و شبکه‌های حجمی یا هنگام روشن‌بودن Data Saver اندروید) یا همیشه. در این حالت بررسی پس‌زمینهٔ ویجت و هشدارها به حداکثر ساعتی یک‌بار محدود می‌شود و نمودارهای ۱ ماه و ۱ سال با لمس کاربر بارگیری می‌شوند.
- **کارت تصویری اشتراک‌گذاری قیمت‌ها:** از دکمهٔ اشتراک بالای بازار (برگزیده‌ها، حداکثر ۸ ردیف) یا داخل برگهٔ هر دارایی، بدون اینترنت یک کارت ۱۰۸۰ پیکسلی با تاریخ شمسی، ساعت تهران، منبع و وضعیت تازگی تولید و به پیام‌رسان‌ها فرستاده می‌شود.
- **پرتفوی شخصی:** ثبت دارایی و مقدار، ارزش‌گذاری با نرخ‌های برنامه، سهم دسته‌ها و تغییر ترکیبی ۲۴ساعته؛ اطلاعات فقط روی گوشی ذخیره می‌شوند.
- **کارت حمایت از پروژه:** به‌صورت پیش‌فرض پنهان است و تنها در صورت تمایل از تنظیمات فعال می‌شود.

### 📡 ۷. گزارش عیب‌یابی و مصرف شبکه
در بخش انتهای **تنظیمات ← گزارش عیب‌یابی و مصرف شبکه** می‌توانید رفتار شبکهٔ خود برنامه را روی گوشی ممیزی کنید:
- **ثبت کاملاً محلی (`TrafficLedger`):** جزئیات هر درخواست (میزبان، مسیر بدون query string، حجم فشرده و بازشدهٔ بدنه، زمان پاسخ، کد وضعیت HTTP، تعداد تلاش، مبدأ، شناسهٔ عملیات و خانوادهٔ خطا) در فایل‌های `JSONL` درون حافظهٔ خصوصی برنامه ذخیره می‌شود (نگهداری حداکثر **۷ روز** یا **۳۲ مگابایت**). تغییرمسیرهای `3xx` موفق‌اند؛ خطای HTTP فقط برای پاسخ‌های `4xx/5xx` ثبت می‌شود.
- **خط قرمز حریم خصوصی:** هرگز نشانی کامل یا `query string`، هدرها (مثل `Authorization`)، کوکی، توکن، کلید API، بدنهٔ درخواست/پاسخ یا اطلاعات حساب ذخیره و صادر نمی‌شود.
- **ساخت گزارش و حذف تأییدشده:** فایل `ZIP` شامل `manifest.json`، `traffic-ledger.jsonl` (تا سقف ۸ مگابایت)، `calls.csv`، `traffic-stats.json`، `summary.json` و `README.txt` است و فقط با انتخاب شما به برنامهٔ دیگری تحویل می‌شود؛ هیچ سروری در میان نیست. دکمهٔ **«حذف اطلاعات محلی»** تمام داده‌ها و آرشیوها را پاک کرده و کامل‌بودن حذف را راستی‌آزمایی می‌کند. جزئیات در [`docs/traffic-ledger.md`](docs/traffic-ledger.md) و [`docs/traffic-ledger-report.md`](docs/traffic-ledger-report.md).

---

<a id="security"></a>
## 🛡 امنیت، حریم خصوصی و دسترسی‌ها

نرخ‌نما به موقعیت مکانی، دوربین، مخاطبین، حافظهٔ عمومی یا تلفن دسترسی ندارد. دسترسی‌های مانیفست در دو نسخه:

| دسترسی | `github` | `store` | کاربرد |
| :--- | :---: | :---: | :--- |
| `INTERNET` | ✅ | ✅ | دریافت نرخ‌ها و پیکربندی زنده؛ در نسخهٔ `github` بررسی نسخهٔ جدید |
| `ACCESS_NETWORK_STATE` | ✅ | ✅ | تشخیص برگشت اینترنت برای تازه‌سازی ویجت‌ها، صرفه‌جویی داده و پرهیز از درخواست آفلاین |
| `POST_NOTIFICATIONS` *(اندروید ۱۳+)* | ✅ | ✅ | اعلان هشدار قیمت؛ اجازه از کاربر پرسیده می‌شود |
| `REQUEST_INSTALL_PACKAGES` | ✅ | — | نصب APK به‌روزرسانی از تنظیمات برنامه |

در نسخهٔ `store` دسترسی `REQUEST_INSTALL_PACKAGES` و `FileProvider` به‌روزرسان در [`app/src/store/AndroidManifest.xml`](app/src/store/AndroidManifest.xml) حذف می‌شوند و CI در هر اجرا بررسی می‌کند که APK فروشگاهی این دسترسی را نداشته باشد و APK گیت‌هاب آن را داشته باشد. هر دو نسخه علاوه بر این دو `FileProvider` غیرصادرشده و بدون نیاز به هیچ مجوز اضافه دارند: `ShareImageFileProvider` (فقط پوشهٔ `cache/share/` برای اشتراک تصویر نرخ) و `TrafficReportFileProvider` (فقط پوشهٔ `cache/traffic-reports/` برای اشتراک فایل ZIP مصرف شبکه).

### لایه‌های امنیتی و بررسی‌های خودکار CI
- **امضای پیکربندی زنده (`chand-live-config.json`):** هر تغییر آدرس منابع یا آستانه‌ها باید با کلید `ECDSA P-256` امضا شده و منقضی نشده باشد؛ آدرس‌های غیر `https` و IPهای خصوصی رد می‌شوند، نسخهٔ انتشار بدون کلید اعتماد معتبر بیلد نمی‌شود (fail-closed) و پس از ۳ تازه‌سازی ناموفق پیاپی برنامه به پیش‌فرض داخلی برمی‌گردد.
- **به‌روزرسان داخلی (فقط نسخهٔ `github`):** دانلود فقط از دامنه‌های مجاز گیت‌هاب با HTTPS، تطبیق اجباری هش `SHA-256` و حجم فایل با `chand-update-metadata.json`، بررسی `packageName` و بزرگ‌تر بودن `versionCode`، و تطبیق اثرانگشت گواهی امضا با `EXPECTED_RELEASE_CERT_SHA256`. فایل نامعتبر بلافاصله حذف می‌شود.
- **اسکن کد، وابستگی‌ها و سلامت منابع:** مخزن مجهز به **CodeQL** (`.github/workflows/codeql.yml`)، **Dependency Review** (`.github/workflows/dependency-review.yml`) و **Source Monitor** هر ۶ ساعت (`.github/workflows/source-monitor.yml`) است.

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
CERT_SHA256="REPLACE_WITH_64_HEX_CHAR_CERT_FINGERPRINT" \
./gradlew :app:assembleGithubRelease -PenableAbiSplits=true

# یک APK برای کافه‌بازار و مایکت (همان متغیرهای امضا)
KEYSTORE_PATH=/path/to/your-upload-key.jks \
STORE_PASSWORD=your_store_password \
KEY_PASSWORD=your_key_password \
CERT_SHA256="REPLACE_WITH_64_HEX_CHAR_CERT_FINGERPRINT" \
./gradlew :app:assembleStoreRelease -PversionCode=123
```

مقادیر نمونهٔ رمز، اثرانگشت و `versionCode` را با مقادیر خودتان جایگزین کنید؛ `versionCode` باید عدد صحیح و برای به‌روزرسانی نصب قبلی بزرگ‌تر از نسخهٔ نصب‌شده باشد.

### نسخه‌گذاری
- **versionName** همان semver داخل [`version.txt`](version.txt) است. بیلد محلی و CI هر دو آن را می‌خوانند و `-PversionName=...` می‌تواند جایگزین آن شود. اگر فرمت `MAJOR.MINOR.PATCH[-prerelease][+build]` معتبر نباشد، `scripts/compute-version.sh` بیلد را متوقف می‌کند.
- **versionCode** در CI از شمارهٔ اجرا به‌علاوهٔ متغیر مخزن `VERSION_CODE_OFFSET` ساخته می‌شود و معیار اندروید برای تشخیص نسخهٔ جدیدتر است؛ `versionName` از `version.txt` می‌آید. انتشار دستی از شاخه با تگ `build-<run>` انجام می‌شود، اما تگ `v*` باید با نسخهٔ داخل فایل یکی باشد؛ بیلد محلی به‌طور پیش‌فرض `1` است (با `-PversionCode=...` تنظیم می‌شود).
- **پیش از هر انتشار برای کاربران، `version.txt` را در یک commit روی `main` بالا ببرید.** تگ `v*` باید با `version.txt` یکی باشد و یادداشت‌های انتشار بالای صفحهٔ Release از `docs/release-highlights/<version>.md` خوانده می‌شوند.

### تنظیمات اختیاری ساخت
- `LIVE_CONFIG_PUBLIC_KEYS` / `-PliveConfigPublicKeys=...` — برای فورک‌ها، کلیدهای عمومی `gradle/live-config-keys.properties` را جایگزین می‌کند.

### سیاست انتشار (Publish policy)
انتشار در GitHub Releases **دستی و صریح** است و هیچ merge یا push عادی‌ای نسخهٔ عمومی نمی‌سازد. منطق آن در `scripts/resolve-publish-policy.sh` است و با `bash scripts/test-publish-policy.sh` در CI تست می‌شود. در اجرای انتشار، علاوه بر فایل‌های `github` در GitHub Releases، نسخهٔ `store` نیز ساخته و به‌عنوان artifact امنِ `nerkhnama-store-release` برای بارگذاری در کافه‌بازار و مایکت ذخیره می‌شود.

| رویداد | نتیجه |
|---|---|
| push به یک شاخه (از جمله `main` / `master`) و هر رویداد دیگر | **فقط build**: APKها و `chand-update-metadata.json` به‌عنوان artifact همان اجرا ذخیره می‌شوند و چیزی منتشر نمی‌شود |
| push تگ `v*` | **انتشار رسمی** |
| Run workflow با `publish=true` و `channel=official` (فقط از `main`/`master` یا تگ `v*`) | **انتشار رسمی** |
| Run workflow با `publish=true` و `channel=prerelease` (فقط از `main`/`master` یا تگ `v*`) | **پیش‌انتشار امضاشده** (`prerelease: true`، تگ `rc-build-<run>`، بدون `chand-update-metadata.json`) — برای تست یک نسخهٔ کاندید پیش از تگ‌زدن؛ `releases/latest` و به‌روزرسان داخل برنامه آن را نمی‌بینند و `version.txt` باید پسوند پیش‌انتشار داشته باشد (مانند `1.8.0-rc.1`) وگرنه اجرا رد می‌شود |
| Run workflow با `publish=true` و `channel=test` | **pre-release تستی** با کلید موقت (تگ `test-build-<run>`) |

پیش‌نیازهای انتشار رسمی (اگر یکی نباشد، job شکست می‌خورد و چیزی منتشر نمی‌شود):
- هر سه secret امضا: `KEYSTORE_BASE64`، `STORE_PASSWORD`، `KEY_PASSWORD` (بدون fallback به کلید موقت)
- متغیر مخزن `CERT_SHA256`: اثرانگشت SHA-256 گواهی امضا، نرمال‌شده به **۶۴ کاراکتر hex کوچک**
- سبز بودن تست‌ها، بررسی `zipalign`، حذف‌شدن دسترسی نصب در نسخهٔ فروشگاه، تطبیق اثرانگشت امضاکننده و گارد `versionCode`/امضا نسبت به آخرین ریلیز

> **برای فورک‌ها:** `app/build.gradle.kts` مقدار `CERT_SHA256` را به‌عنوان `EXPECTED_RELEASE_CERT_SHA256` داخل APK قرار می‌دهد. در بیلد شخصی، آن را برابر اثرانگشت گواهی خودتان بگذارید؛ وگرنه به‌روزرسان داخلی به‌خاطر ناهمخوانی امضا متوقف می‌شود.

### پشتهٔ فنی
- **زبان و هم‌زمانی:** Kotlin، Coroutines و StateFlow
- **رابط کاربری و ویجت:** Jetpack Compose، Material 3، Navigation Compose (مسیرهای type-safe)، Jetpack Glance
- **شبکه و سریال‌سازی:** OkHttp، Kotlinx Serialization
- **ذخیره‌سازی و پس‌زمینه:** Jetpack DataStore Preferences (`chand_prefs` و `chand_market_cache`)، WorkManager، دفتر محلی `JSONL`
- **تست و CI:** JUnit 4، Robolectric، Compose UI Test، GitHub Actions (`ci.yml`، `release-apk.yml`، `codeql.yml`، `dependency-review.yml`، `source-monitor.yml`)

### اسناد مخزن
- [`CHANGELOG.md`](CHANGELOG.md) — فهرست کامل تغییرات نسخه‌ها
- [`SECURITY.md`](SECURITY.md) — سیاست امنیت، ممیزی خودکار و گزارش آسیب‌پذیری
- [`docs/live-config.md`](docs/live-config.md) — ساختار و امضای `ECDSA P-256` پیکربندی زنده
- [`docs/provider-split.md`](docs/provider-split.md) — قرارداد و جداسازی سرویس‌دهنده‌های بازار
- [`docs/iran-first.md`](docs/iran-first.md) — سیاست طراحی بدون نیاز به فیلترشکن و فهرست دامنه‌ها
- [`docs/alerts.md`](docs/alerts.md) — چهار قاعدهٔ هشدار قیمت، از جمله هشدار سود/زیان نسبت به میانگین خرید
- [`docs/price-samples.md`](docs/price-samples.md) — نمونه‌های قیمتی که خود دستگاه ثبت می‌کند و خروجی CSV آن
- [`docs/battery.md`](docs/battery.md) — بودجهٔ بیدارشدن، بهینه‌سازی ویجت و صرفه‌جویی باتری
- [`docs/traffic-ledger.md`](docs/traffic-ledger.md) و [`docs/traffic-ledger-report.md`](docs/traffic-ledger-report.md) — دفتر محلی ترافیک شبکه و قالب گزارش `ZIP` نسخهٔ ۳
- [`docs/source-monitor.md`](docs/source-monitor.md) — پایش خودکار سلامت منابع در گیت‌هاب
- [`docs/store-distribution.md`](docs/store-distribution.md) — نسخه‌های `github` و `store` و روند انتشار در کافه‌بازار و مایکت
- [`docs/store-listing/README.md`](docs/store-listing/README.md) — متن، تصاویر و چک‌لیست سیاست‌های فروشگاه

---

## ⭐ حمایت و مشارکت

اگر **نرخ‌نما** برایتان مفید بوده، [به مخزن ستاره بدهید ⭐](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/stargazers) تا دیگران هم راحت‌تر پیدایش کنند. بازخورد فارسی و انگلیسی هر دو پذیرفته‌اند.

- گزارش خطا یا مغایرت نرخ: [ثبت گزارش خطا](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/issues/new?template=bug_report.md)
- درخواست ارز یا قابلیت: [ثبت پیشنهاد](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/issues/new?template=feature_request.md)
- نظر یا بازخورد عمومی: [ارسال بازخورد](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/issues/new?template=feedback.md)
- مشارکت در کد یا مستندات: Pull Request همراه با تست، با رعایت قواعد حریم خصوصی و بدون تبلیغات پروژه

---

🇬🇧 **English:** the full English documentation is available in [`README.en.md`](README.en.md).

<div align="center">
  <sub>منتشرشده تحت مجوز <a href="LICENSE">MIT License</a> • ساخته‌شده با ❤️ برای جامعه متن‌باز ایران</sub>
</div>
