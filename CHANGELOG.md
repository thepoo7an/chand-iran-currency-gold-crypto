# Changelog

All notable changes to **Nerkhnama (نرخ‌نما)** are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Removed
- **کدی که برنامه دیگر به آن نمی‌رسید، حذف شد:** `HistoryNormalizer.filterRevertingSpikes` (پوشش مردهٔ
  روی فیلتر زندهٔ `filterRevertingSpikesWithStats`)، `ProviderParsing.udfResolutionFor` (جای آن
  `TimeRange.nobitexResolution` استفاده می‌شود)، `NumberFormatters.formatChartDate` (فرمت‌کنندهٔ تاریخ
  **میلادی** که با `ChartDateFormat` جلالی جایگزین شده بود و اگر کسی روزی صدایش می‌زد تاریخ غلط می‌ساخت)
  و `WidgetDesign.freshnessStatusColor` (جای آن `freshnessColor`/`levelColor`). همچنین سه fixture بی‌مرجع
  در `app/src/test/resources/fixtures/tgju/`.
- **۱۲ رشتهٔ ترجمهٔ استفاده‌نشده** از `ChandStrings` (و هر دو زبان) حذف شد: `singleSourceLabel`،
  `delayedBanner`، `pinnedSectionTitle`، `allMarketsTitle`، `usdUnit`، `lastUpdatePrefix`،
  `newVersionLabel`، `downloadFailedLabel`، `openUpdateCatalogButton`، `alertEnabledLabel`،
  `comparisonDivergenceTag`، `comparisonVsPrefix`. جدا از تمیزی، این ۱۲ فیلد **فضای مانور**
  `ChandStrings` را برمی‌گرداند: آن کلاس روی سقف ۲۵۵ اسلات امضای JVM است و هر رشتهٔ تازه آن را می‌شکند.

### Added
- **تصویرهای مرجع رابط کاربری، حالا واقعاً در ریپو:** دو گلدن Roborazzi
  (`app/src/test/screenshots/markets-fa.png` و `markets-en.png`) کامیت شدند و CI از این پس روی هر اجرا
  **verify** می‌کند؛ هر تغییر پیکسلی در صفحهٔ بازار، شکست CI است. برای ضبط/به‌روزرسانی، workflow دستی
  «Record UI screenshots» (`.github/workflows/record-screenshots.yml`) تصویرها را روی یک شاخهٔ غیر از
  `main` می‌گذارد تا با PR بازبینی شوند.
- **سیاست حریم خصوصی، هم در سند و هم داخل برنامه:** سند مستقل [`PRIVACY.md`](PRIVACY.md) /
  [`PRIVACY.en.md`](PRIVACY.en.md) (همان نشانی‌ای که در کافه‌بازار و مایکت استفاده می‌شود) و ردیف
  «سیاست حریم خصوصی» در پایین شیت تنظیمات که همین سندِ هم‌زبان را در مرورگر باز می‌کند
  (`AppLegalLinks`). هیچ داده یا میزبان تازه‌ای اضافه نشده؛ فقط ادعای «بدون تبلیغ و ردیاب» قابل
  راستی‌آزمایی شده است.
- **گزارش خطای محلی، بدون هیچ ارسال:** آخرین استثنای مدیریت‌نشده در
  `noBackupFilesDir/crash-reports/last-crash.txt` ذخیره می‌شود (نسخه، فلیور، API، زمان UTC، ترد و متن
  استثنا؛ بدون مدل گوشی، شناسه، نشانی یا تنظیمات) و هندلر سیستم دست‌نخورده باقی می‌ماند. در تنظیمات، بخش
  «گزارش آخرین خطا» فقط وقتی گزارش وجود دارد ظاهر می‌شود و دو کار می‌کند: کپی متن، یا پاک کردن. نه مجوز
  تازه، نه میزبان تازه، نه ارسال خودکار. جزئیات در `docs/crash-reports.md`.

## [1.8.0] - 2026-12-24

نسخهٔ بعد از ۱٫۷٫۳ و بزرگ‌ترین تغییر داخلی از ۱٫۰٫۰: **نمودارها حالا قابل مقایسه‌اند** (دو سری فقط روی
هم‌پوشانی واقعی زمان رسم می‌شوند و با لمس/کشیدن می‌توانید مقدار و اختلاف هر لحظه را ببینید)، **کارت تاریخ
۲۴ ساعتهٔ پرتفولیو** با اسکراب و نمایش پوشش دارایی‌ها به آن اضافه شده، **بکاپ محلی نسخهٔ ۲** پین‌ها و ساعات
سکوت را هم با پیش‌نمایش و انتخاب ادغام/جایگزینی برمی‌گرداند، و در پس‌زمینه `Moshi`، `KSP` و `Retrofit` از
پشتهٔ شبکه حذف شدند (مدل‌های به‌روزرسانی روی `kotlinx.serialization` و `OkHttp`). هیچ مجوز تازه‌ای اضافه نشده،
هیچ میزبانی عوض نشده، کلید امضا همان است و نصب روی ۱٫۷٫۳ داده‌ها (هشدارها، پرتفوی، تنظیمات، بکاپ) را حفظ
می‌کند.

### Changed
- **حذف Moshi، KSP و Retrofit:** مدل‌های به‌روزرسانی به `kotlinx.serialization` منتقل شدند و فراخوانی‌های `GitHub Releases` در `AppUpdateService` مستقیماً از `OkHttp` و `NetworkConfig.executeRequest` استفاده می‌کنند (`HttpStatusException` جایگزین `retrofit2.HttpException`).
- **مقایسهٔ نمودارها روی هم‌پوشانی واقعی:** دو سری تنها در بازهٔ مشترک واقعی رسم می‌شوند و لمس/کشیدن روی نمودار، مقدار و اختلاف هر لحظه را نمایش می‌دهد.
- **بهبود عملکرد و خوانایی نمودار ۲۴ ساعتهٔ پرتفولیو:** محاسبهٔ `portfolioHistoryPoints` به `Dispatchers.Default` منتقل شد و کارت نمودار اکنون بازهٔ زمانی شروع/پایان، لمس/کشیدن و نمایش ارزش لحظه‌ای را پشتیبانی می‌کند.

### Added
- **بکاپ محلی نسخهٔ ۲ (سازگار با نسخهٔ ۱):** شامل دارایی‌های پین‌شده و ساعات سکوت با دیالوگ پیش‌نمایش و انتخاب ادغام (`MERGE`) یا جایگزینی (`REPLACE`) پیش از بازیابی.
- **دکمهٔ کاهش ساعت پایان ساعات سکوت** (`End −1h`) و **میانبر هشدار سود/زیان** (`PROFIT_LOSS_PERCENT`) روی کارت دارایی‌های قیمت‌دار در پرتفولیو.

## [1.7.3] - 2026-12-22

نسخهٔ کوچک و کاربرمحور بعد از ۱٫۷٫۲. سه چیز تازه به دست کاربر می‌رسد: **هشدار سود/زیان نسبت به میانگین
خرید** (قاعدهٔ چهارم هشدارها که دربارهٔ موقعیت خودش حرف می‌زند، نه دربارهٔ بازار)، **صداقت دربارهٔ زمان‌بندی
هشدارها** (به‌جای وعدهٔ «هر ۱۵ دقیقه»، جملهٔ واقعی و سن آخرین بررسی واقعی)، و **خروجی CSV از قیمت‌هایی که خود
دستگاه ثبت کرده**. در بخش شبکه هم حکم «شبکه مرده» دیگر فقط DNS را نمی‌شمارد: سوکت refused/reset و TLS
شکست‌خورده هم شاهد اتصال شمرده می‌شوند، ولی timeout عمداً نه. هیچ مجوز تازه‌ای اضافه نشده، هیچ میزبانی عوض
نشده، کلید امضا همان است و نصب روی ۱٫۷٫۲ داده‌ها (هشدارها، پرتفوی، تنظیمات) را حفظ می‌کند.

### Changed
- **صفحهٔ هشدارها دیگر «هر ۱۵ دقیقه» را وعده نمی‌دهد؛ می‌گوید واقعاً چه خبر است.** کارگر هشدارها یک کار
  دوره‌ای `WorkManager` است و برنامه `SCHEDULE_EXACT_ALARM` نمی‌خواهد؛ پس ۱۵ دقیقه فقط **کف** فاصله است و
  اندروید می‌تواند برای Doze، صرفه‌جویی باتری یا مدیریت سازندهٔ گوشی دیرتر اجرا کند. حالا زیر عنوان صفحه یک
  جملهٔ صادقانه (`AlertCheckRecency.disclosureText`) و سن آخرین بررسی واقعی
  (`AlertCheckRecency.relativeLabel`، مثل «آخرین بررسی: ۴۰ دقیقه پیش») نمایش داده می‌شود. زمان آخرین بررسی
  فقط وقتی ثبت می‌شود که بررسی واقعاً با قیمت تازه اجرا شده باشد؛ رد شدن به‌خاطر صرفه‌جویی داده، نبود اتصال
  یا دادهٔ کهنه آن را جابه‌جا نمی‌کند. تغییر ساعت گوشی به عقب هم به عدد منفی تبدیل نمی‌شود و اگر هیچ بررسی‌ای
  اجرا نشده باشد، اصلاً سنی نشان داده نمی‌شود.

### Added
- **خروجی CSV از قیمت‌هایی که خود دستگاه ثبت کرده است.** بخش «عیب‌یابی و مصرف شبکه» در تنظیمات حالا یک دکمهٔ
  «خروجی CSV نمونه‌های قیمت» دارد: فایل `price-samples-<تاریخ>.csv` با ستون‌های
  `assetId,timestampSec,utcTime,price`، مرتب بر اساس دارایی و سپس زمان، در همان پوشه‌ای که گزارش عیب‌یابی
  ساخته می‌شود و تنها با انتخاب شما به برنامهٔ دیگری می‌رود. اگر نمونه‌ای ثبت نشده باشد، به‌جای فایل
  سرستون‌تنها صریحاً می‌گوید چیزی برای خروجی نیست؛ قیمت‌های نامعتبر یا بدون زمان منبع هم اصلاً ردیف نمی‌شوند.
  هیچ داده‌ای اضافه‌تر از پیش نمی‌رود: همان چیزی است که `PriceSampleStore` از قبل روی دستگاه داشت.
- **هشدار سود/زیان نسبت به میانگین قیمت خرید (قاعدهٔ چهارم هشدارها).** تا حالا هر هشدار دربارهٔ قیمت بازار بود:
  عبور از یک رقم، یا نوسان ۲۴ساعته. قاعدهٔ تازه `PROFIT_LOSS_PERCENT` دربارهٔ **موقعیت خود کاربر** حرف می‌زند:
  وقتی قیمت به اندازهٔ مثبت یا منفی آستانه از میانگین قیمت خرید همان دارایی در سبد فاصله بگیرد، یک بار اعلان
  می‌دهد و تا وقتی قیمت به داخل باند برنگردد دوباره اعلان نمی‌دهد (همان منطق یک‌بار‌در‌هر‌عبور). اگر برای آن
  دارایی میانگین قیمت خرید ثبت نشده باشد، هشدار **مسلح ولی خاموش** می‌ماند و هیچ‌وقت عدد حدسی نمی‌فرستد.
  دو لات از یک دارایی با میانگین وزن‌دار بر حسب مقدار یکی می‌شوند، چون هشدار برای دارایی است نه برای لات.
  شرط جدید در `PriceAlert` (`plPercentThreshold`)، ارزیاب، کارگر، اعلان و برگهٔ ویرایش هشدار اضافه شده است؛
  نگهبان‌های موجود (ساعات سکوت، داده‌سازی، فقط داده‌های تازه) بدون تغییر روی آن هم اعمال می‌شوند.

### Fixed
- **شبکه‌ای که DNS را جواب می‌دهد ولی همهٔ اتصال‌ها را می‌بندد، حالا «مشکل کاربر» شناخته می‌شود.** حکم «شبکه
  مرده» (و برچسب `OFFLINE` در برگهٔ منابع) تا حالا فقط `UnknownHostException` را می‌شمرد، چون در گزارش ۶۵
  ساعتهٔ ۱٫۷٫۱ همهٔ ۱۱۷ شکست آنی اتفاقاً DNS بودند. نتیجه این بود که کپتیوپورتال، VPN خراب یا اپراتوری که به‌جای
  رها کردن، اتصال را RST می‌کند، همهٔ ارائه‌دهنده‌ها را در یک چرخه می‌انداخت و باز هم پیام «صرافی‌ها جواب
  ندادند» به کاربر نشان داده می‌شد. حالا شکست در سطح اتصال (نبود پاسخ DNS، سوکت refused/reset، و TLS که
  دست نمی‌دهد) هم در همان آستانهٔ سه ارائه‌دهندهٔ متفاوت شمرده می‌شود، همان دروازهٔ ردکردن درخواست
  (`NETWORK_DOWN_SKIPPED`) را مسلح می‌کند، و در پایان چرخه آن‌ها را `OFFLINE` می‌کند نه `UNREACHABLE`.
  **timeout عمداً بیرون است**: ارائه‌دهندهٔ کند و میزبان فیلترشدهٔ خارجی هر دو همین شکل را دارند و شاهدی
  دربارهٔ شبکهٔ کاربر نیستند. نام ثابت هم صادق شد: `NETWORK_DOWN_CONNECTION_FAILURES`.

## [1.7.2] - 2026-12-19

نسخهٔ بعد از ۱٫۷٫۱ دو نیمه دارد. **نیمهٔ اول** همان پنج موج سختی‌سازی است که از گزارش واقعی ۶۵ ساعتهٔ
نسخهٔ ۱٫۷٫۱ (۹۵۱ درخواست) بیرون آمد و در بخش‌های پایین همین نسخه فهرست شده‌اند: تلاش مجدد، deduplication،
حافظهٔ ویجت، و درخواست شرطی برای جدول‌های بزرگ. **نیمهٔ دوم** قابلیت‌های تازه‌ای است که روی همین پایه اضافه
شد: بهای تمام‌شده و سود/زیان پرتفوی، ساعات سکوت هشدارها، مقایسهٔ نمودار دو دارایی، بکاپ/ریاستور محلی،
حافظهٔ دیسکیِ `ETag`، و پیش‌نمایش ویجت صفحهٔ قفل. هیچ مجوز تازه‌ای اضافه نشده، کلید امضا همان است و
`version.txt` هم فقط `1.7.1` → `1.7.2` شده است.

**موج چهارم از همان گزارش** (فاز A5): پرهزینه‌ترین مسیر دفتر، `Wallex /v1/markets` با ۱۲۴ فراخوانی، ۸٫۹
مگابایت روی سیم و **۴۵٫۸ مگابایت decoded** (حدود ۳۷۰ کیلوبایت در هر فراخوانی، برای خواندن چند جفت از کل
جدول صرافی). این موج رفتارِ درخواست را عوض می‌کند و در همین‌جا اعلام می‌شود.

**موج سوم از همان گزارش ۶۵ ساعته** (فازهای A3 و A4): حافظهٔ sparkline ویجت که هیچ‌وقت hit نمی‌شد، انتظارِ
تلاش مجدد که کورکورانه تکرار می‌شد، و دو deduplicator که به یک نمونه گره خورده بودند. هر سه رفتاری‌اند و
در همین‌جا اعلام می‌شوند؛ هیچ‌کدام مسیر قیمت، cache، snapshot، مجوز، میزبان یا امضا را لمس نمی‌کند، هیچ
timeoutی کوتاه نمی‌شود و هیچ عددی برای نمایش ساخته نمی‌شود.

دو موج از یک گزارش. **موج اول فقط اندازه‌گیری بود** (مدت واقعی اجرا، hopهای دستی آپدیت، پروب دیباگ)؛
**موج دوم رفتار تلاش مجدد را عوض می‌کند**، چون داده نشان داد بخش بزرگی از آن تلاش‌ها فقط انتظار را چند برابر
می‌کرد. هیچ‌کدام مسیر قیمت، cache، snapshot، مجوزها، میزبان‌ها یا امضا را لمس نمی‌کند و هیچ timeoutی کوتاه
نشده است. منبع هر دو، گزارش واقعی ۶۵ ساعتهٔ ۱.۷.۱ است: ۹۵۱ درخواست، ۳٬۰۴۹ رکورد، ۱۱۷ شکستِ آنی
(≤ ۱۰ میلی‌ثانیه، بدون کد وضعیت) و ۸۶ تلاشِ سوخته روی همان‌ها.

### Fixed
- **جدولی که ارائه‌دهنده می‌گوید عوض نشده، دوباره دانلود نمی‌شود.** هر GET که پاسخ قبلی‌اش `ETag` داشته باشد
  با `If-None-Match` فرستاده می‌شود؛ `304` یعنی بدنهٔ همان پاسخِ اعتبارسنجی‌شده سرو شود، با `receivedAtMillis`
  خودش (پس برچسب سن داده با یک `304` تازه نمی‌شود) و با شمارندهٔ تازهٔ `CONDITIONAL_NOT_MODIFIED`. فقط
  `ETag` استفاده می‌شود نه `Last-Modified` (دقت یک‌ثانیه‌ای برای جدول قیمت درشت است)، حافظه درون‌فرایندی و
  حداکثر ۳۰ دقیقه‌ای است (حداکثر ۸ آدرس و ۲ میلیون کاراکتر، تا هیچ‌وقت دلیلِ بزرگ‌شدن heap نباشد)، و
  ارائه‌دهنده‌ای که `ETag` نمی‌دهد دقیقاً مثل قبل دانلود می‌شود. `304` هرگز «شکست ارائه‌دهنده» نیست و اگر
  بدنه‌ای برای سرو نباشد، درخواست بدون اعتبارسنج دوباره و عادی فرستاده می‌شود.
- **ویجت دیگر سه سری ۲۴ساعته را دوباره نمی‌گیرد.** شمارندهٔ `LIVE_EXTRAS_MEMO` روی مسیر ویجت در گزارش
  **۰ hit و ۱۵۹ miss** بود (پیش‌زمینه: ۱۲۳ / ۲۵۲). علت TTL نبود: هر سینک ویجت در یک پروسهٔ تازه اجرا
  می‌شود و `MarketRemoteDataSource` هم هر بار نو ساخته می‌شد، پس حافظهٔ extras هر بار خالی بود و ویجت سه سری
  را که در همان snapshot تازه داشت از شبکه می‌گرفت (۱۹۰ فراخوانی Wallex UDF، ۳۳ کندل Bitpin، ۳۳ فراخوانی
  Nobitex UDF — بزرگ‌ترین خانواده‌های فراخوانی گزارش، برای یک نمودار تزئینی). حالا `LiveExtrasMemo.seed`
  سری‌های همان snapshot را در حافظه می‌نشاند و `WidgetSparklineSeed` فقط وقتی اجازه می‌دهد که snapshot
  کمتر از یک ساعت سن داشته باشد و سری حداقل سه نقطه داشته باشد؛ عددها ساخته نمی‌شوند و از همان snapshotی
  می‌آیند که ویجت قرار بود رسمش کند، و برچسب زمان همچنان `updatedAtMillis` خود snapshot است. کلید حافظه با
  `LiveExtrasMemo.sparklineKey` در یک جا ساخته می‌شود تا نسخهٔ live config هم داخلش باشد.
- **میزبان خارجی که timeout می‌دهد دیگر تلاش دوم نمی‌گیرد.** قبلاً فقط شکست اتصال (DNS، refused، TLS،
  connect timeout) تلاش مجدد نداشت و read/هند‌شیکِ TLS دوباره امتحان می‌شد. روی IP ایرانی میزبان فیلترشده
  «رد» نمی‌کند، «بی‌صدا» می‌ماند — یعنی همان timeout — و پنجرهٔ ۳ ثانیه/۴ ثانیهٔ خارجی تا آن لحظه خرج شده
  است؛ تلاش دوم فقط کل انتظار را سه‌برابر می‌کرد. گام درست بعدی mirror دیگر و بعد نرخ ذخیره‌شده است.
- **شکست آنیِ DNS روی هر میزبانی قطعی است.** اگر resolver در چند میلی‌ثانیه «چنین میزبانی نیست» بگوید،
  تلاش دوم ۲۵۰ میلی‌ثانیه بعد همان جواب را می‌گیرد (بدترین حالت، از کش منفی خودش). این قاعده برای میزبان‌های
  داخلی هم اعمال می‌شود، چون بیشترِ آن ۱۱۷ شکست همان‌جا بود (بیت‌پین ۴۳، نوبیتکس ۳۸، والکس ۳۳). شکست DNSی
  که زمان برده باشد تلاش مجدد خود را نگه می‌دارد.
- **`durationMillis` حالا زمانِ روی شبکه است، نه زمان انتظار.** ساعتِ این فیلد در سازندهٔ listener
  (`newCall`، پیش از صف dispatcher) روشن می‌شد، پس انتظار در صف هم «زمان شبکه» ثبت می‌شد. شاهدش در گزارش
  میدانی بود: پنج رکورد `CANCELLED` با ۱۶٫۶ تا ۲۲٫۱ ثانیه روی profileهایی که call timeout آن‌ها ۱۲ تا ۱۵
  ثانیه است. اصلاحِ بدیهی («در `callStart` روشن شود») **کافی نبود** و این هم با کد همان نسخه سنجیده شد:
  OkHttp ۴.۱۰ رویداد `callStart` را در `RealCall.enqueue` و **قبل از** `Dispatcher.enqueue` صدا می‌زند، پس
  صف را هم شامل می‌شود. ساعت حالا با اولین رویداد شبکه‌ای (`dnsStart`، `connectStart`، `secureConnectStart`،
  `connectionAcquired`، `requestHeadersStart` یا `proxySelectStart`) روشن می‌شود؛ callی که در صف کنسل شده
  مدت `0` می‌گیرد، چون هیچ زمان شبکه‌ای مصرف نکرده است. رکوردهای قدیمی‌تر ممکن است زمان صف را داشته باشند.
- **`redirectHops` روی مسیر آپدیت قابل مشاهده شد.** ریدایرکت‌های دستیِ به‌روزرسان
  (`followRedirects(false)` + اعتبارسنجی هر hop) هرکدام یک call جدا هستند، پس این فیلد روی آن مسیر
  ساختاراً همیشه ۰ بود. حالا هر hopِ دستی یک رویداد شمارندهٔ `UPDATE_REDIRECT_HOP` می‌سازد. این فقط
  مشاهده است: هیچ hop، هاست مجاز یا قاعده‌ای تغییر نکرده.

### Added
- **بهای تمام‌شده و سود/زیان در پرتفوی.** هر دارایی می‌تواند قیمت میانگین خرید بگیرد
  (`PortfolioHolding.averageBuyPriceToman`، اختیاری)؛ ارزش فعلی، سود/زیان به تومان و درصد، هم برای همان دارایی
  و هم برای کل پرتفوی محاسبه می‌شود. دارایی‌ای که بهای تمام‌شده ندارد صفر حساب نمی‌شود: از جمع بیرون می‌ماند و
  تعدادشان جدا شمرده می‌شود، تا «سود ۰٪» جعلی ساخته نشود.
- **ساعات سکوت و اسنوز برای هشدارها.** پنجرهٔ سکوت با ساعت دیواری تهران (۰ تا ۲۳، شامل پنجرهٔ شبانه مثل
  ۲۳ تا ۸) به‌همراه یک اسنوز موقت. هنگام سکوت فقط **ارسال اعلان** متوقف است؛ منطق هشدار با همان هیسترزیس
  اجرا می‌شود، پس شرطی که یک‌بار برقرار شده گم نمی‌شود.
- **کارت مقایسهٔ نمودار دو دارایی.** دو سری با قیمت‌های متفاوت (مثلاً دلار و تتر) به «درصد تغییر از اولین
  مشاهدهٔ معتبر» تبدیل می‌شوند و اختلافشان به واحد درصد گزارش می‌شود؛ سری‌ای با کمتر از دو نقطهٔ معتبر
  رسم نمی‌شود.
- **بکاپ و ریاستور پرتفوی و هشدارها، بدون هیچ مجوزی.** خروجی JSON (و CSV) از طریق Storage Access Framework
  خود اندروید و فقط با انتخاب کاربر؛ فایل نسخهٔ schema دارد تا ریاستور نسخه‌های قدیمی‌تر هم ممکن بماند و
  کلیدهای ناشناس نادیده گرفته شوند.
- **حافظهٔ دیسکی `ETag` (ادامهٔ A5).** اعتبارسنج پاسخ‌های بزرگ روی دیسک هم نگه داشته می‌شود، پس فرایندی که
  تازه بالا می‌آید (سینک ویجت هر ۱۵ دقیقه) هم می‌تواند «عوض نشده» را بپرسد و همان ۴۵٫۸ مگابایتِ decodedی که
  در گزارش بود را دوباره دانلود نکند. باز هم فقط `ETag` است، با سقف سن ۳۰ دقیقه و بدون ذخیرهٔ هیچ چیز حساسی.
- **ویجت صفحهٔ قفل: پیش‌نمایش و پیکربندی.** در `res/xml-v31` علاوه بر `keyguard|home_screen`،
  `previewLayout` و `configure` و `widgetFeatures="reconfigurable|configuration_optional"` اعلام می‌شود؛
  اندازهٔ ویجت تغییر نکرده و `docs/widgets.md` هم به‌روز شده است.
- **پروب ارائه‌دهنده‌ها، فقط در build دیباگ.** یازده endpoint (والکس markets و udf، بیت‌پین tickers و
  candles، نوبیتکس stats، orderbook و udf، دو مسیر TGJU و دو مسیر FX) را یکی‌یکی و با یک تلاش می‌زند و فقط
  `outcome`، `statusCode`، اندازهٔ بدنه، مدت، خانوادهٔ شکست و «شکل JSON دارد یا نه» را در
  `files/debug-export/provider-probe-*.json` می‌نویسد؛ بدنه، قیمت، هدر و URL ذخیره نمی‌شود. دلیل وجودش:
  مسیرهای حلقهٔ دوم fallback (candleهای بیت‌پین و تاریخ نوبیتکس) در ترافیک عادی فقط **بعد از** شکست والکس
  صدا زده می‌شوند، پس ۱۰۰٪ شکستشان در گزارش چیزی دربارهٔ خود endpoint نمی‌گفت. این پروب هیچ اثری روی
  cooldown، `ProviderHealth`، UI یا cache ندارد و در APK انتشار وجود ندارد.
- شمارندهٔ `UPDATE_REDIRECT_HOP`، که در `VerifiedHttpsTransport` به‌ازای هر hopِ دستی ثبت می‌شود.
- **«چرخهٔ مرده»: اگر سه ارائه‌دهندهٔ مختلف در یک چرخه در لایهٔ DNS شکست بخورند و هیچ‌چیز موفق نشود،
  درخواست‌های بعدیِ همان چرخه بدون تماس با شبکه رد می‌شوند** و با شمارندهٔ `NETWORK_DOWN_SKIPPED` ثبت
  می‌شوند. در چهار دقیقه از شش دقیقهٔ مشکل‌دار گزارش، هیچ هاستی جواب نداده بود و در چهار دقیقه هر سه صرافی
  هم‌زمان شکست خوردند — یعنی مشکل اتصال بود، نه صرافی‌ها. این حکم با پایان چرخه می‌میرد (پس رفرش دستی همیشه
  واقعاً تلاش می‌کند)، هیچ جریمه/cooldownای برای آن ارائه‌دهنده نمی‌سازد، و چون فقط با `providerId` کار می‌کند
  به بررسی آپدیت و دریافت live config نمی‌رسد.

### Changed
- **منبع TGJU از live config قابل خاموش‌کردن است.** کلید `enableTgjuSource` (پیش‌فرض روشن) اضافه شد تا اگر
  روزی این منبع مشکل داشت، بدون انتشار نسخهٔ تازه از سمت سرور خاموش شود؛ هیچ میزبان یا مجوزی جابه‌جا نشد.
- **ساختار رشته‌ها به فارسی/انگلیسی جدا شد** (`AppStringsFa`، `AppStringsEn`، `ContextualStrings`,
  `NumberFormatters`): تغییر داخلی و بدون اثر دیدنی، ولی متن‌ها را قابل نگه‌داری‌تر می‌کند.
- **انتظار قبل از تلاش مجدد پخش می‌شود، نه ثابت.** نردبان همان ۲۵۰ / ۵۰۰ / ۱۰۰۰ / ۲۰۰۰ میلی‌ثانیه است، ولی
  `NetworkConfig.jitteredBackoffMillis` تا نصف هر پله را به‌صورت تصادفی اضافه می‌کند (حداکثر ۱٫۵ برابر).
  یک رفرش نُه فراخوانی را هم‌زمان می‌فرستد و با نردبان ثابت همه دقیقاً همان ۲۵۰ میلی‌ثانیه را می‌خوابیدند و
  با هم به ارائه‌دهنده برمی‌گشتند — همان الگویی که ۸۶ تلاشِ سوختهٔ گزارش را ساخت. تعداد تلاش، شرط
  تلاش مجدد و قواعد رها کردن دست‌نخورده‌اند و `computeBackoffMillis` هنوز خالص و در تست‌ها قفل است.
- **دو رفرش در یک پروسه دوباره می‌توانند به هم بپیوندند.** deduplicatorهای «بازار زنده» و «تاریخ نمودار»
  فیلدِ نمونهٔ `MarketRemoteDataSource` بودند و سینک ویجت هر ۱۵ دقیقه یک نمونهٔ تازه می‌سازد؛ پس رفرش ویجت
  هیچ‌وقت نمی‌توانست به رفرش پیش‌زمینه‌ای که همان ارائه‌دهنده‌ها را می‌پرسید بپیوندد (۱۰۷۶ leader در برابر ۱۲۲
  waiter، و ۱۹۰ فراخوانی Wallex UDF از ویجت). حالا پیش‌فرض، نمونهٔ مشترک پروسه‌ای است
  (`ProcessScopedRefreshDedupers`): کلیدها از قبل همهٔ ورودی‌های مؤثر را دارند و هر ورودی فقط تا وقتی
  فراخوانی در جریان است زنده می‌ماند، پس این اشتراک کارِ تکراری را حذف می‌کند نه خواندنِ تازه را.
- **مستندسازی:** `docs/widgets.md` بخش «چرخهٔ به‌روزرسانی ویجت و مینی‌اسپارک‌لاین‌ها» را دارد و
  `docs/iran-first.md` قواعد چهارم و پنجم (jitter و deduplicator مشترک).
- **مستندسازی:** `docs/traffic-ledger.md` معنای دقیق `durationMillis` و دامنهٔ `redirectHops` را می‌گوید و
  `docs/traffic-ledger-field-test.md` پروتکل پروب (فرمان `adb`، سه قاعدهٔ جداسازی، تفسیر نتیجه) را دارد.

## [1.7.1-rc.1] - 2026-12-16

پیش‌انتشار برای تست. روی فروشگاه‌ها نمی‌رود، به‌روزرسان داخل برنامه آن را پیشنهاد نمی‌دهد و
`chand-update-metadata.json` هم ندارد؛ اما با همان کلید رسمی امضا شده، پس روی ۱٫۷٫۰ به‌شکل یک به‌روزرسانی
عادی می‌نشیند و داده‌ها را نگه می‌دارد. محتوایش برابر `## [1.7.1]` پایین است.

### نکتهٔ تست
- پس از نصب، یک بستهٔ گزارش عیب‌یابی بگیرید و ببینید رکوردهای `call` فیلد `failureReason` دارند، ۳۰۲ها
  `SUCCESS` شمرده شده‌اند، و دانلود فایل نصبی زیر `UPDATE_DOWNLOAD` آمده است.
- این کاندید منتشر شد (`rc-build`، `prerelease: true`، بدون `chand-update-metadata.json`) و `version.txt`
  برای انتشار رسمی به `1.7.1` برگشت.

## [1.7.1] - 2026-12-16

نسخهٔ اصلاحی روی ۱٫۷٫۰: **هیچ چیز در ظاهر برنامه تغییر نکرده** — همان کلید امضا، همان مجوزها، همان
میزبان‌ها، همان رفتار. چیزی که تغییر کرده گزارش عیب‌یابی‌ای است که از داخل برنامه می‌فرستید: سه عددِ آن
غلط بود و از گزارش واقعی ۶۵ ساعتهٔ روی یک گوشی (۹۵۱ درخواست) پیدا شد، نه از حدس. این نسخه همان چیزی است که
سرانجام می‌گوید دو مسیرِ همیشه‌شکست‌خورده (نمودار بیت‌پین و تاریخچهٔ نوبیتکس) در کدام خانواده شکست
می‌خورند؛ بدون آن، هر اصلاحی برایشان حدس بود.

### Fixed
- **گزارش عیب‌یابی ترافیک دیگر سه چیز را اشتباه نمی‌گوید:** (۱) هر پاسخ **۳xx** (از جمله ۳۰۲ دانلود
  تازه‌سازی) «خطا» شمرده می‌شد، در حالی که ریدایرکت شکست نیست؛ حالا `SUCCESS` است و `HTTP_ERROR` فقط برای
  ۴xx/۵xx. (۲) دانلود واقعی فایل نصبی از `release-assets.githubusercontent.com` — که نام فایل در query
  string است و دفتر آن را حذف می‌کند — به‌جای «دانلود» زیر «بررسی به‌روزرسانی» ثبت می‌شد؛ چند مگابایت با
  چند کیلوبایت اشتباه گرفته می‌شد. (۳) هر شکستی فقط `IO_FAILURE` بود و دلیلش معلوم نمی‌شد؛ حالا هر رکورد
  `call` فیلد `failureReason` دارد (`UNKNOWN_HOST`، `CONNECT_TIMEOUT`، `READ_TIMEOUT`، `CALL_TIMEOUT`،
  `TLS`، `CONNECT_REFUSED`، `CONNECTION_RESET`، `PROTOCOL`، `OTHER`) و `failureClass` (فقط نام کلاس
  استثنا، هرگز پیامش — چون پیام می‌تواند host یا مسیر داشته باشد). دفتر به schema نسخهٔ ۲ رفت؛ خط‌های
  نسخهٔ ۱ بی‌تغییر خوانده می‌شوند و دلیلشان `NONE` است، چون در آن زمان اندازه‌گیری نمی‌شد.
- یک خط با نسخهٔ شناخته‌شده ولی محتوای خراب دیگر «نسخهٔ ناشناخته» شمرده نمی‌شود؛ خراب است.

### Added
- **`calls.csv` در بستهٔ گزارش.** همان رکوردهای `call` به‌صورت یک ردیف در هر درخواست، برای صفحه‌گسترده؛ و در
  `summary.json` بخش `failures` (شکست‌ها به‌تفکیک خانواده). `reportVersion` = ۳. هیچ ورودی قبلی حذف نشده است.

### Changed
- **مستندسازی:** `README.txt` داخل بسته و `docs/traffic-ledger-report.md` معنای `failureReason` و این قاعده را
  که ۳xx شکست نیست توضیح می‌دهند.
- **تحلیلگر آفلاین دفتر** (`scripts/analyze-traffic-ledger.py`) هر دو نسخهٔ schema را می‌فهمد و جدول «دلیل
  شکست» چاپ می‌کند.

## [1.7.0] - 2026-12-15

نسخهٔ رسمی ۱٫۷٫۰: **پیام اپراتور حالا به‌صورت اعلان هم می‌رسد** — بدون Firebase، بدون حساب، بدون سرور ما و
بدون مجوز تازه — و کلید لایوکانفیگ چرخید تا انتشار پیام‌ها بعد از گم‌شدن کلید قبلی ادامه پیدا کند. همان کلید
امضای ۱٫۶٫۰، همان مجوزها، همان میزبان‌ها؛ نصب روی ۱٫۶٫۰ داده‌ها را حفظ می‌کند.

### Security
- **چرخش کلید لایوکانفیگ.** کلید خصوصی `prod-2026-11` (که همهٔ انتشارهای قبلی را امضا کرده بود) گم شد. کلید
  عمومی تازه با شناسهٔ `prod-2026-12` **کنار** کلید قبلی در `gradle/live-config-keys.properties` ثبت شد و
  `chand-live-config.json` نسخهٔ ۲ با همان کلید امضا شده است. نسخه‌های قدیمی‌تر از این تغییر فقط
  `prod-2026-11` را می‌شناسند، پس نسخهٔ ۲ را نامعتبر می‌بینند و همان کانفیگ فعلی را نگه می‌دارند (هیچ چیز
  خراب نمی‌شود)؛ از این نسخه به بعد هر دو کلید معتبرند و نسخهٔ ۲ — همراه اطلاعیهٔ بازخورد — اعمال می‌شود.
- `Sign live config` حالا خودش می‌تواند کلید تازه را ثبت کند (`register_key_id`)، سکرت را به شکل PEM یا
  base64 می‌پذیرد، و **قبل از امضا** اثر انگشت کلید را با trust store مقایسه می‌کند.

### Added
- **اطلاعیهٔ زنده به‌صورت اعلان سیستمی.** تا امروز پیام اپراتور (`liveNotice` در لایوکانفیگ
  امضاشده) فقط با باز کردن برنامه دیده می‌شد. حالا `LiveNoticeCheckWorker` روزی دو بار همان کانفیگ امضاشده را
  می‌خواند و اگر اطلاعیهٔ تازه‌ای داشته باشد **یک** اعلان محلی می‌دهد (`id` تازه = پیام تازه؛ همان `id` دوباره
  اعلان نمی‌شود). بدون Firebase، بدون حساب، بدون سرور ما و بدون مجوز تازه؛ در حالت «صرفه‌جویی داده: همیشه» و
  وقتی اعلان‌ها خاموش‌اند اجرا نمی‌شود و هرگز retry نمی‌کند.
- قالب تازهٔ Issue برای جمع‌آوری بازخورد (`.github/ISSUE_TEMPLATE/feedback.md`).

## [1.6.0] - 2026-12-15

نسخهٔ رسمی ۱٫۶٫۰: ویجت‌های قابل تنظیم (و دو اندازهٔ تازه برای شبکهٔ سامسونگ)، سه نوع هشدار، پرتفوی،
و **نفت برنت زنده از یک منبع ایرانی**. با همان کلید رسمی امضا شده و `chand-update-metadata.json` همراه آن
منتشر می‌شود، پس به‌روزرسان داخل برنامه همین نسخه را پیشنهاد می‌دهد.

### Added
- **نفت برنت حالا نرخ زنده دارد — از `TGJU`.**
  قیمت، درصد/مقدار تغییر ۲۴ ساعته و سقف/کف روز از ردیف `oil_brent` همان تابلوی زنده‌ای می‌آید که برنامه از
  قبل برای سکه‌های بانک مرکزی یک‌بار در هر چرخه می‌خواند: **یک درخواست برای هر دو**، بدون میزبان تازه، بدون
  مجوز تازه و بدون هیچ مسئلهٔ تحریم (TGJU خودش ایرانی است). تا پیش از این، هر چرخه از
  `OilApiService.EMPTY_BATCH` شروع می‌شد و کارت نفت فقط می‌توانست `CACHED` یا `UNAVAILABLE` باشد.
  - واحد **دلار بر بشکه** است و تبدیل ریال‌به‌تومانِ سکه‌ها روی آن اعمال نمی‌شود؛ معادل تومانی فقط یک تخمین
    از دلار زندهٔ همان لحظه است.
  - روشن یا خاموش بودن رنگ تغییر از `dt` می‌آید؛ اگر ناشر تغییری منتشر نکند، کارت «بدون تغییر ۲۴ ساعته»
    می‌گوید، نه `0.00%`.
  - نرخی خارج از بازهٔ ۵ تا ۵۰۰ دلار به‌عنوان `INVALID` رد می‌شود و عددش در برگهٔ «چرا این قیمت؟» می‌ماند؛
    تلاشِ ناموفق `PROVIDER_FAILURE` است و نبودِ ردیف نفت `MISSING_DATA` — و در هر دو حالت قیمت ذخیره‌شده با
    `CACHED` می‌ماند. نرخ قدیمی‌تر از ۳۰ دقیقه `DELAYED` است، نه `LIVE`.
  - `WTI` و سبد اوپک همچنان بیرون‌اند: روی همان تابلو مقدار مرجع روزانه‌اند (سقف = کف = آخرین مقدار).
- **ویجت‌ها برای هر نمونه جدا تنظیم می‌شوند** و دو اندازهٔ تازه برای شبکهٔ ۵ ستونی سامسونگ اضافه شد:
  `SamsungWideRow` (۵×۱) و `SamsungPanel` (۵×۲) — ویجت‌های قبلی دست‌نخورده ماندند (در کل ۷ ویجت).
  صفحهٔ تنظیم فقط به `getAppWidgetInfo()` پلتفرم اعتماد می‌کند: شناسهٔ ناموجود بدون نوشتن بسته می‌شود.
- **سه نوع قاعدهٔ هشدار:** حد بالا/پایین تومانی، تغییر ۲۴ ساعته (درصد) و اختلاف دلار آزاد با تتر (اسپرد)،
  هرکدام با عبور یک‌بارهٔ خودش.
- **پرتفوی:** ثبت دارایی و مقدار، ارزش‌گذاری لحظه‌ای، سهم هر دسته و تغییر ۲۴ ساعتهٔ ترکیبی — فقط روی گوشی.
- **«پنهان‌کردن دسته‌های بی‌قیمت»** در تنظیمات.
- **تست قرارداد provider:** `WidgetProviderContractTest` مجموعهٔ receiverهای exported، قرارداد XML هر ویجت و
  توافق manifest↔bindings↔profile را قفل می‌کند؛ `OilTgjuSourceTest` مسیر نفت را با یک تابلوی ضبط‌شدهٔ واقعی.
- **مستندات:** `docs/widgets.md`، `docs/releasing.md`، بخش تازهٔ «Brent crude» در `docs/iran-first.md`، و
  README فارسی/انگلیسی به‌روزشده.

### Changed
- صفحه‌های بازار، مبدل، جزئیات دارایی، هشدارها، تنظیمات و پرتفوی به کامپوننت‌های کوچک‌تر تفکیک شدند (رفتار
  ظاهری/منطقی یکسان).
- **بکاپ باریک‌تر:** فقط `datastore/chand_prefs.preferences_pb` بکاپ می‌شود؛ کش قیمت که هر ۳۰ ثانیه بازنویسی
  می‌شود دیگر با بکاپ نمی‌رود.
- **دفتر ترافیک قطعی شد:** شمارندهٔ `DEDUPE_LEADER` پیش از شروع کار روی `Dispatchers.IO` ثبت می‌شود، پس ترتیب
  رکوردها به زمان‌بندی ترد وابسته نیست.

### Security
- هیچ مجوز، وابستگی، workflow یا اسکریپت تازه‌ای اضافه نشده است؛ تنها میزبان‌های TGJU همان دو مورد قبلی‌اند و
  `IranOnlyChartsTest` قفل می‌کند که نام میزبان فقط در `TgjuMarketService.kt` ظاهر شود.
- اکتیویتی تنظیم ویجت `exported=true` است (الزام پلتفرم) اما شناسهٔ ویجت را اعتبارسنجی می‌کند و هیچ مسیر
  فایل/URI/دستور از intent نمی‌پذیرد؛ بقیهٔ receiverها/serviceها/providerها `exported=false` مانده‌اند.
- گزارش ترافیک هیچ قیمت، مبلغ یا بخش مسیری جز میزبان/مسیر/عملیات را حمل نمی‌کند.

## [1.6.0-rc.2] - 2026-12-15

پیش‌انتشار دوم برای تست. همان قواعد `rc.1`: روی فروشگاه‌ها منتشر نمی‌شود، به‌روزرسان داخل برنامه آن را
پیشنهاد نمی‌دهد و `chand-update-metadata.json` هم ندارد.

### Added
- **نفت برنت حالا منبع زنده دارد — و آن منبع ایرانی است.** نرخ برنت از ردیف `oil_brent` همان تابلوی زندهٔ
  `TGJU` خوانده می‌شود که تا امروز فقط برای سکه‌های بانک مرکزی صدا زده می‌شد: `call5.tgju.org/ajax.json`،
  **همان یک درخواست**، بدون میزبان تازه، بدون مجوز تازه و بدون هیچ مسیر دور زدن تحریم (TGJU خودش ایرانی است).
  تا امروز هر چرخه از `OilApiService.EMPTY_BATCH` شروع می‌شد، پس کارت نفت فقط می‌توانست `CACHED` یا
  `UNAVAILABLE` باشد؛ حالا `LIVE` است، با درصد و مقدار تغییر ۲۴ ساعتهٔ خود ناشر و سقف/کف روز.
- **یک تست تازه برای همین مسیر** (`OilTgjuSourceTest`) با یک تابلوی ضبط‌شدهٔ واقعی: واحد دلار بر بشکه
  (تبدیل ریال‌به‌تومانِ سکه‌ها روی این ردیف اعمال نمی‌شود)، علامت منفی از `dt`، «بدون تغییر» به‌جای `0.00%`،
  رد شدن قیمت خارج از بازهٔ ۵ تا ۵۰۰ دلار با نگه‌داشتن عدد در برگهٔ منابع، و تفاوت «درخواست خطا داد» با
  «تابلو پاسخ داد ولی ردیف نفت را نداشت».

### Changed
- **`OilApiService` دیگر `EMPTY_BATCH` نیست.** `OilApiService.batchOf(provider, quotes, responded)` ساخته
  می‌شود تا خطای شبکه و نبودِ ردیف دو جملهٔ متفاوت باشند؛ در هر دو حالت قیمت ذخیره‌شده با `CACHED` می‌ماند و
  قیمتی ساخته نمی‌شود. یک نرخ قدیمی‌تر از ۳۰ دقیقه `DELAYED` است، نه `LIVE`.
- **`WTI` و سبد اوپک همچنان بیرون می‌مانند:** روی همان تابلو مقدار مرجع روزانه‌اند (سقف = کف = آخرین مقدار،
  یک لحظه در روز)، پس نرخ زنده‌ای برای انتساب نیست. همین دلیل در `docs/iran-first.md` ثبت شد.
- **مستندات:** `README.md`/`README.en.md`، `docs/provider-split.md` و `docs/iran-first.md` دیگر نمی‌گویند
  «منبع زندهٔ نفت وجود ندارد»؛ بخش تازهٔ «Brent crude» منبع، دلیل، گزینه‌های ردشده و قواعد ایمنی را دارد.

### Security
- هیچ میزبان، مجوز، وابستگی، workflow یا اسکریپت تازه‌ای اضافه نشده است. تنها میزبان‌های TGJU همان دو مورد
  قبلی‌اند و `IranOnlyChartsTest` همان قاعده را قفل می‌کند: نام میزبان فقط در `TgjuMarketService.kt` می‌تواند
  ظاهر شود.
- نفت هم مثل بقیه از همان دفتر ترافیک عبور می‌کند؛ گزارش‌ها هنوز فقط میزبان/مسیر/عملیات را دارند و هیچ قیمتی
  ندارند.

## [1.6.0-rc.1] - 2026-12-14

پیش‌انتشار (release candidate) برای تست. روی فروشگاه‌ها منتشر نمی‌شود و به‌روزرسانی داخل برنامه هم آن را پیشنهاد نمی‌دهد.

### Added
- **تنظیم ویجت برای هر نمونه.** هر پنج ویجت Glance حالا صفحهٔ تنظیم اختصاصی دارند (`reconfigurable`): ویجت تک‌نرخ، نوار ۲×۱، برگزیده‌ها، رمزارز و صفحهٔ قفل. انتخاب هر نمونه جدا ذخیره می‌شود و با پاک‌کردن ویجت، همان کلید هم پاک می‌شود.
- **سه نوع قاعدهٔ هشدار.** علاوه بر حد بالا/پایین تومانی: تغییر ۲۴ ساعته (درصد) و اختلاف قیمت دلار آزاد با تتر (اسپرد). هر قاعده منطق عبور یک‌بارهٔ خودش را دارد و پیام اعلانش هم به همان قاعده ترجمه شده است.
- **پرتفوی.** ثبت دارایی و مقدار، ارزش‌گذاری لحظه‌ای، سهم هر دسته و تغییر ۲۴ ساعتهٔ ترکیبی.
- **«پنهان‌کردن دسته‌های بی‌قیمت»** در تنظیمات؛ دسته‌ای که هیچ قیمت قابل‌استفاده‌ای ندارد از فهرست/چیپ‌ها کنار می‌رود.
- **مستندات و تصاویر تازه:** README فارسی/انگلیسی، `docs/store-listing/` و ۸ اسکرین‌شات به‌روزشده (دو تای تازه: صفحهٔ تنظیمات/عیب‌یابی و کارت اشتراک‌گذاری).

### Changed
- صفحه‌های بازار، مبدل، جزئیات دارایی، هشدارها، تنظیمات و پرتفوی به کامپوننت‌های کوچک‌تر تفکیک شدند (رفتار ظاهری/منطقی یکسان؛ تست‌های UI و دسترس‌پذیری همان مسیرها را پوشش می‌دهند).
- **قوانین بکاپ باریک‌تر شد:** فقط `datastore/chand_prefs.preferences_pb` بکاپ می‌شود؛ کش قیمت (`chand_market_cache`) که هر ۳۰ ثانیه بازنویسی می‌شود دیگر با بکاپ نمی‌رود.

### Security
- هیچ مجوز، وابستگی، workflow یا اسکریپت تازه‌ای اضافه نشده است.
- اکتیویتی تنظیم ویجت همان‌طور که پلتفرم الزام می‌کند `exported=true` است، اما شناسهٔ ویجت را اعتبارسنجی می‌کند و هیچ مسیر فایل/URI/دستور از intent نمی‌پذیرد؛ بقیهٔ receiverها/serviceها/providerها `exported=false` مانده‌اند.
- اعلان‌ها همان داده‌ای را دارند که کاربر برایش هشدار ساخته، و `PendingIntent` با `FLAG_IMMUTABLE` ساخته می‌شود.
- مدل هشدار سازگار با دادهٔ قبلی است: `ruleType` مقدار پیش‌فرض `PRICE_BOUNDS` دارد، پس هشدارهای ذخیره‌شدهٔ نسخه‌های قبلی از دست نمی‌روند.

### Pre-release notes
- با همان کلید رسمی امضا شده است، پس روی نسخهٔ ۱٫۵٫۰ بدون حذف داده نصب می‌شود.
- چون `prerelease` است، `releases/latest` و به‌روزرسان داخل برنامه آن را نمی‌بینند و کاربران عادی چیزی دریافت نمی‌کنند.
- `chand-update-metadata.json` عمداً به این پیش‌انتشار پیوست نشده است؛ آن فایل قرارداد نسخهٔ رسمی است.

## [1.5.0] - 2026-12-13

### Added
- **یک بخش تازه در تنظیمات: «گزارش عیب‌یابی و مصرف شبکه».** برنامه حالا می‌تواند همان چیزی را که خودش از شبکه اندازه گرفته، در قالب یک فایل ZIP روی همین دستگاه بسازد و فقط با انتخاب خودتان به اشتراک بگذارد: تعداد رکوردهای ذخیره‌شده، حجم آن‌ها، بازهٔ زمانی پوشش‌داده‌شده (UTC)، آخرین ثبت موفق، و شمارنده‌های همین اجرای برنامه (که صریحاً «همین اجرا» برچسب خورده‌اند، نه کل عمر نصب). دو دکمه دارد: «ساخت گزارش و اشتراک‌گذاری» و «حذف اطلاعات محلی» (با تأیید). بخش توضیح می‌دهد گزارش چه دارد، چه ندارد، و اینکه چیزی به هیچ سروری فرستاده نمی‌شود. کد مشترک این بخش در `src/main` است، پس در build گیت‌هاب و build فروشگاه یکسان است.
- **اندازه‌گیری محلیِ ترافیک شبکه (بدون هیچ ارسال).** برنامه برای هر درخواست، میزبان و مسیر (بدون query string)، بایت‌های بدنه، زمان، کد وضعیت، مبدأ و عملیات منطقی را در یک دفتر JSONL روی حافظهٔ خصوصی خودش می‌نویسد: حداکثر ۷ روز نگهداری و سقف ۳۲ مگابایت. هیچ هدر، کوکی، توکن، بدنه یا شناسهٔ حسابی ذخیره نمی‌شود و هیچ Analytics یا سرور عیب‌یابی‌ای وجود ندارد.
- **قالب گزارش (نسخهٔ ۲)** در `docs/traffic-ledger-report.md` مستند شد: `manifest.json`، `traffic-ledger.jsonl` (با سقف ۸ مگابایت و نام‌بردن روزهای کنارگذاشته‌شده)، `traffic-stats.json`، `summary.json` و `README.txt`. صادقانه‌بودنِ عددها بخشی از قالب است: خط ناخوانا، شارد ناخوانا، روز کاملاً حذف‌شده و روز نیمه‌بریده چهار چیز جدا هستند و هر کدام جای خودش را دارد.

### Fixed
- **حفره‌های `seq` مستقل از برش گزارش حساب می‌شوند.** قبلاً اگر سقف حجم بخشی از رکوردها را کنار می‌گذاشت، شمارش «رکورد گم‌شده» می‌توانست تغییر کند؛ حالا روی **کل** دفترِ خوانده‌شده حساب می‌شود، پس نه بریدنِ گزارش می‌تواند گم‌شدنی بسازد و نه آن را پنهان کند.
- **شاردی که خوانده نمی‌شود دیگر «خالی» حساب نمی‌شود.** فهرست شاردهای ناخوانا در گزارش و در صفحهٔ تنظیمات می‌آید و گزارش با علامت `readIncomplete` صادر می‌شود؛ یک دفتر ناخوانا هرگز به‌شکل «دفتر خالی» نشان داده نمی‌شود.
- **حذف اطلاعات محلی فقط وقتی «موفق» است که اثبات شود.** فهرست‌گیری دفتر و پوشهٔ گزارش‌ها حالا سخت‌گیرانه است و سه حالت «نیست»، «خالی» و «نتوانستم ببینم» را جدا می‌کند؛ حالت سوم «حذف کامل انجام نشد» گزارش می‌شود، نه «حذف شد».

### Security
- **گزارش فقط با اقدام خودتان و فقط برای برنامه‌ای که خودتان انتخاب می‌کنید خارج می‌شود.** فایل روی حافظهٔ خصوصی برنامه ساخته می‌شود (`cache/traffic-reports/`)، از طریق یک `FileProvider` غیرصادرشده و با اجازهٔ خواندن یک‌بارمصرف به صفحهٔ اشتراک‌گذاری اندروید داده می‌شود، و هیچ ارسال خودکاری به هیچ سروری وجود ندارد. در هیچ‌جای آرشیو نشانی کامل یا query string، هدر، کوکی، توکن، کلید API یا بدنهٔ درخواست/پاسخ نیست و نوع رکوردهای دفتر فیلدی برای نگه‌داشتن‌شان ندارد.
- **بازهٔ به‌روزرسانی، تعداد درخواست‌های providerها، WorkManager، رفتار کش، ادغام درخواست‌های تکراری، فهرست providerها و امنیت به‌روزرسانی (SHA-256، اثر انگشت گواهی، `chand-update-metadata.json`) دست نخورده‌اند.**

## [1.4.2] - 2026-12-12

### Fixed
- **One asset now shows one 24-hour change.** The card printed the provider's own published change while the detail sheet recomputed a change from the chart series (first sample → last sample) whenever that series spanned six hours or more - so the same USD snapshot read **-1.9%** on the card and **+2.6%** in the sheet, two honest numbers under one label. The rule now lives in one place (`AssetChangePresentation`): 24 hours always shows the provider's published change, which is also the string the card chip prints, and a series measurement is only used for another range (7D/1M/1Y, labelled "period change (…)", as before) or while a point is being scrubbed (labelled "change to this point" instead of pretending to be a 24h figure). The sheet's badge also stops appending the percentage a second time ("↓19K • -1.9% (1.9%)"). A provider that published no change still prints nothing rather than a zero, and a genuinely flat day still prints an honest `0`. `HistoricalChartAccuracyTest` pinned the old 24H-labelled series delta and was updated to the new rule.
- **The update dialog shows what changed, and nothing else.** The dialog already rendered the release body, but it rendered it verbatim: the APK file list, this repository's generated `### Changes since v1.4.0` commit list (including reverts and hashes) and the `- Version: / - Base: / - Commit: / - Generated:` footer all reached the user. `AppUpdateService.parseReleaseNotes` now drops the download section, skips the commit-list sections, stops at the horizontal rule before the generated footer, and strips markdown from the section titles, so a user sees the written summary (the `docs/release-highlights` block the release workflow puts at the top). When there is nothing left to show - an empty body, or a body that was nothing but boilerplate - the dialog and the settings row print "the full change list is on its release page" (the dialog's "view release" button opens it) instead of the old invented "performance improvements and bug fixes" line. Long bodies stay inside the same 250dp scrollable card.

## [1.4.1] - 2026-12-12

### Added
- **TGJU runs through the same HTTP contract as the exchanges.** `ProviderHttpContractTest` drives every provider service through its real OkHttp call against a local mock server and asserts what each failure *is* (403/451 and a Cloudflare challenge → `BLOCKED` with the 30-minute cooldown, 429 → `RATE_LIMITED` with `Retry-After`, 5xx → `HTTP_5XX` after the retry budget, a 200 with a blank body → `EMPTY`, a 200 with an unparseable body → `MALFORMED`, a read timeout → `TIMEOUT`, a refused connection → `UNREACHABLE` per cycle) - but the coin board and the coin history were missing from it. TGJU is the only publisher of the CBI coin market price, which is exactly why it cannot be the one source whose outage behaviour is only asserted by its own unit tests: the two TGJU cases now go through the same matrix, including the strike threshold and the cooldown, and both are parsed with the gold-context spike threshold so the fetch and the parse are compared like with like.
- **The store APK is a release artifact now.** `assembleStoreRelease` ran on every CI push and its APK was thrown away, while the release workflow never built the flavor at all - so right after v1.4.0 was published there was no Bazaar/Myket build to upload, and a store user stays on the old version until someone builds one by hand. The release workflow now builds it with the same release key, refuses it when it declares `REQUEST_INSTALL_PACKAGES` (both stores reject self-updating apps), checks its signer against `CERT_SHA256`, and uploads it as the `nerkhnama-store-release` artifact. It is deliberately **not** a GitHub release asset: that build has no updater.
- **`docs/release-highlights/<version>.md`** puts a written summary at the top of the release body, above the commit list. `scripts/release-notes.sh` reads the file named by `version.txt` when it exists and prints nothing when it does not, and `scripts/test-release-notes.sh` proves both halves plus the ordering.

### Fixed
- **A provider row in the price breakdown says *why* it has no price.** The breakdown sheet is opened from an asset, so it lists the providers that were asked for that asset - and a provider that did not answer showed a single generic "No provider response" while the sources sheet's outage section already knew the reason (timed out, blocked, 5xx, unusable body). `MarketSourceBreakdownBuilder.build` now takes the cycle's `ProviderHealthRecord`s and appends the kind's own wording (`strings.outageReason`, the same string the outage section prints) to a `PROVIDER_FAILURE` row: "No provider response · Timed out" / "عدم پاسخگویی ارائه‌دهنده · زمان پاسخ تمام شد". The row is matched to its provider by `providerId`, never by guessing from the row's text, and the reason is only used while that failure is the provider's **latest** event - an older refusal followed by a success keeps the generic text. It changes what the row says, not what the price is: a failed candidate is still rejected out of the median, which `ProviderOutageReasonTest` pins together with the wording for all nine kinds in both languages.
- **A cached Brent price no longer claims to be live.** There is no live Iranian oil source (`OilApiService.EMPTY_BATCH` is a constant), so the oil row is always a stored quote or nothing - but two things made a stored quote look fetched: `OilPriceMapper`'s cache branch overwrote `fetchedAtMillis` with `nowMillis`, and the card's LIVE chip was the fallback for "no status badge". The age label reads `fetchedAtMillis`, so a months-old Brent price reported "updated just now", its age tier came out `NORMAL`, that suppressed the `CACHED` badge, and the card printed **LIVE** for a value read off the disk. The cached row now keeps its own fetch time (the moment of the read goes in `servedFromCacheAtMillis`), the LIVE chip is drawn only when `freshness == LIVE` (the grid card **and** the list row had the same "LIVE as a fallback for no badge" branch), an oil card states `CACHED`/`DELAYED`/`UNAVAILABLE` instead of waiting for the age chip to look old, and the detail sheet's source pill no longer falls back to "LIVE" when an asset has no source at all. With no cache the row stays `UNAVAILABLE` with no USD value, no Toman value, no sparkline and no 24h change - it never invents a price, and the live path is untouched for a future Iranian feed.

### Changed
- **`docs/store-distribution.md` described a world that no longer exists.** It said "the release workflow publishes only the github flavor, and no store-specific build step exists in the project" and told the reader to build the store APK by hand with `-PversionCode=<n>` read out of the release metadata. The workflow now builds, checks and uploads it, so step 2 is "download the artifact from the release run" with the manual build kept as the fallback - plus the reason the artifact must come from the *release* run and not from an ordinary `main` push (a later run number would make the store build newer than the GitHub release, and a store user could then no longer install the GitHub build over it).
- **`docs/store-listing/whats-new-1.4.0-fa.md`** holds the store console copy for this release: a one-line summary, the full change list, and the panel notes (which artifact, character budget, and the fact that the screenshots predate the coins).

- **`docs/provider-split.md` now states the contract every provider shares.** The "providers" table still said `TgjuMarketService` was **removed** - true until the coins shipped, and wrong since - so TGJU is listed as active for the CBI coins only (with the owner's exception linked), and a new table spells out what each HTTP answer becomes: `BLOCKED` (403/451 and a Cloudflare challenge, also one served as 200) with the 30-minute cooldown, `RATE_LIMITED` (429 + `Retry-After`, clamped to 1-30 minutes, 5 when absent), `HTTP_5XX` inside the profile's retry budget, `EMPTY`, `MALFORMED`, `TIMEOUT`, and `UNREACHABLE` (3 strikes, 2 for a foreign host, then 10 minutes; `OFFLINE` when the whole cycle is offline). The four rules under it - a 200 is not a success, a failed fetch is an empty map and never a zero price, the survivors are painted from the stored snapshot as `CACHED`, and a rejected candidate never enters the median - were true in code and unwritten in the docs.
- **`docs/store-listing/whats-new-1.4.1-fa.md`** holds the store console copy for 1.4.1 (the short line, the full list, and the panel notes for both Cafe Bazaar and Myket).
- **Release bodies are now written for users.** The v1.4.0 body opened with `- release: version 1.4.0 (de80291)` and thirty lines of commit subjects - accurate, and useless to anyone deciding whether to install. The feature that motivated the release never appeared in it.

## [1.4.0] - 2026-12-08

### Security
- **The signing passwords no longer travel through `$GITHUB_ENV`.** That file is readable by every later step of the release job, including the third-party upload/release actions, so the keystore passwords outlived the one step that needed them. They now go to a `0600` file in `$RUNNER_TEMP` (written with `printf %q` quoting, so a password with spaces or quotes still arrives byte-for-byte), which the build step sources and immediately deletes; only the non-secret `RELEASE_SIGNING_READY` flag stays in `$GITHUB_ENV`.
- **Release builds refuse an unauthenticated live config.** `LiveConfigSignature.verify` defaults `requireTrustedSignature` to `BuildConfig.BUILD_TYPE == "release"`, so a shipped build turns a missing signature into `Invalid("missing_signature")` and an empty trust store into `Invalid("missing_trust_store")` — the file decides endpoints, kill switches and the minimum supported version, and an unsigned one is a remote-settings takeover for anyone on the network path. `RemoteConfigService` already rejects `Invalid` (last good config is kept). Debug builds keep the lenient behaviour for the signing tooling and forks, and `app/build.gradle.kts` now **fails a release build** whose `LIVE_CONFIG_PUBLIC_KEYS` is empty, instead of shipping an APK whose remote config can never apply.
- **CI runs on pushes to `main`/`master`** as well as pull requests (a merge was the one push that never had a test run of its own), the job is capped at 45 minutes (a wedged runner once sat in the test step for ~55 minutes with no retrievable log), and `scripts/apply-branch-protection.sh` can make that job, plus the CodeQL analysis, required checks — with the payload printed by `--print` so the exact context names can be verified before anything is applied.

### Fixed
- **Release notes no longer compare against a throwaway tag.** The body used `git tag --sort=-v:refname | grep -v -x "$CURRENT_TAG" | head -1`, which picks a `test-build-*` pre-release whenever one is the newest tag — so an official release advertised "Changes since test-build-90" and skipped every real change in between. `scripts/release-notes.sh` always uses the newest **official** tag (`v*`/`build-*`) as its baseline, and `scripts/test-release-notes.sh` (run by CI and by the release workflow) proves it against a repository whose newest tag is a pre-release.

### Changed
- **The market cache moved out of the settings DataStore.** The price snapshot and the provider health were stored next to the theme, language and alerts in `chand_prefs`, and they are rewritten every refresh cycle (30 s foreground / 15 min background). Every such write re-emitted the whole preferences blob, so the settings flows, the live config, the alerts and the widget all re-decoded it several times a minute. They now live in their own `chand_market_cache` store (`MarketCacheRepository`), the settings flows are `distinctUntilChanged` on their own key, and the existing `PreferencesRepository` API is unchanged (it delegates), so no call site moved. An upgraded install is migrated on the first read — gaps only, so a value this build already wrote always wins — and the hot keys are then removed from `chand_prefs`.
- The Data Saver mode is no longer published as a side effect of `preferencesFlow`: it has its own `dataSaverModeFlow`/`getDataSaverMode()`, and `hydrateDataSaverMode()` fills `DataSaverModeHolder` once in the app start-up, widget start-up and refresh-cycle paths that read it synchronously.
- **App updates moved out of `MarketViewModel`** into `UpdateCoordinator`: the periodic check, the APK download with its progress/cancellation, the "install unknown apps" permission round-trip and the banner's dismissal memory are not market data and shared nothing with it. The ViewModel keeps the same public flows and functions and delegates, so no screen or test changed; the class went from 1198 to 976 lines.
- **The cross-rate half of `MarketRemoteDataSource` moved to `FxCrossRateResolver`** (838 → 756 lines): which fiat codes to ask for, the newest table known without the network, one refresh per cycle and the dated tables a chart needs now live together, and the process-wide dated-table memo went with them. Behaviour is unchanged - `derivedFiatHistory` asks the resolver instead of reaching into the class' own fields.
- **The asset catalogue moved out of `fetchLiveMarket`** (`AssetCatalog`): the built-in tables with their per-asset overrides, the extra assets a live config adds and the rule that hides a disabled one (USD never) were four `buildList` blocks inside a refresh function; they are now pure functions, and `MarketRemoteDataSource` went from 838 to 690 lines across the two extractions.
- **`fetchLiveMarket` is now two halves with names.** The gather (the provider fan-out, its deadlines and the memo) returns a `Gathered` holder, and the mapping - the dollar, the derived fiats, gold with the TGJU coin override, crypto and oil, each with its cached fallback - is `buildLiveAssets`, which touches neither the network nor the clock. The refresh function went from ~450 lines to ~200 without a single rule changing.
- **The update service's HTTPS transport is its own class** (`VerifiedHttpsTransport`, `AppUpdateService` 825 → 760 lines): "validate the URL, follow the redirect, validate again, cap the hops, re-validate what the response actually came from" was two private functions inside a class about release metadata and APK verification. It takes the failure mapping as a lambda, so it knows nothing about the update error vocabulary.
- **The APK download is three named steps** (`downloadApk` 175 → 55 lines): the refusals that need no network (`expectationsFor`, collected in one `ApkExpectations` object the verification half reuses), "did the bytes arrive" (`streamApkToTemp`: HTTP status, announced length, the copy loop and its count), and "are these the right bytes" (`commitVerifiedApk`: checksum, structure, package, version, signer, then the atomic replace). The class itself grew by ~90 lines of signatures and doc; each function is now short enough to read at once.
- **Network watching left `WidgetSyncCoordinator`** (`WidgetConnectivity`, coordinator 508 → 469 lines): the default-network callback, the online check and the "did we just come back from offline?" state machine are one platform integration; the coordinator keeps only the decision of what to do about it (force a sync on a real transition, revalidate on a capability change, and let the data saver veto). A registration is still best-effort, and `isOnline` / `networkRestoredEvents` / `registerConnectivityMonitor` keep their names, so no caller changed.
- **Scheduling left it too** (`WidgetSyncSchedule`, plus `WidgetBindings` for the widget list both halves need): the persisted 15-minute WorkManager job, the one-shot "wake me when the network returns" JobScheduler job, and "is any widget even placed?" are a third platform integration. `WidgetSyncCoordinator` is now 508 → 342 lines and holds what its name says: the sync cycle and the decisions around it. Every public name the receivers, workers and tests use was kept, including the job id, the work name and the interval.
- **The update check says what it does, step by step** (`checkForUpdate` 172 → 95 lines): `lookUpRelease` is the two attempts (`releases/latest`, then the first page of releases) and returns *why* nothing came back - only a failed request falls back to the list, while a draft or pre-release latest release is an answer, not a retry. `withVerifiedMetadata` is the release that publishes `chand-update-metadata.json` (checksum and signer, so the installer may have it), and `browserOnlyUpdate` is the one that does not. The distinction that matters - "no stable release" versus "GitHub unreachable" - is now the return type instead of two mutable locals.
- **The refresh cycle's three answers are named** (`runRefreshCycle` 126 → 57 lines): a live answer goes to `publishLiveSnapshot` (benchmark check, recorded samples, each row's own 24h line, snapshot save, spread pair, failure-streak reset, alerts, widget repaint), and a stored snapshot worth showing goes to `markStoredSnapshot` (every row marked as served from it, the quote keeping its own verdict). The prologue - provider health, the two process-wide holders, the cached anchor - still reads top to bottom in the cycle itself.

### Added
- **Gold coins (سکه) get a real Iranian market price and a chart** (owner decision 2026-11-27, an explicit exception to the exchange-only rule): `COIN_EMAMI`, `COIN_BAHAR`, `COIN_HALF`, `COIN_QUARTER` and `COIN_GERAMI` now come from TGJU's live board (`https://call5.tgju.org/ajax.json` — one request per refresh for the whole board, Rial converted to Toman, `dt = low` read as a fall), attributed `TGJU` with its own source timestamp, instead of being derived from the `PAXG`/`XAUT` gold token. No Iranian exchange lists the CBI coins (`Wallex`, `Bitpin` and `Nobitex` carry only the gold tokens), and a weight formula cannot know the market's premium over the gold content. The derivation stays as the fallback when TGJU does not answer, and a TGJU quote is published **only** when it is within 3× of that derivation, so a Rial/Toman or gram/coin slip is refused rather than displayed. TGJU is tracked like an exchange: its own `ProviderHealth` entry, the same 30-minute cooldown / three-strike rule, and a short label in both languages.
- **Coin charts**: TGJU's daily archive (`https://api.tgju.org/v1/market/indicator/summary-table-data/{slug}`) serves 7D/1M/1Y, each daily close dated 17:00 Tehran; 24H keeps the prices this device recorded, because that endpoint has no intraday granularity and a weekly series must not be passed off as a day.
- `GoldUnitBenchmark` no longer flags a TGJU-sourced coin: a published market quote carries a real premium, so the unit check — which exists to catch *derivation* errors — skips it, while the 3× plausibility rule above still catches gross unit mistakes.
- The "no foreign price host" guard in `IranOnlyChartsTest` gets a deliberately narrow exception: only `TgjuMarketService.kt` may contain a `tgju.org` host, and only a named set of files may mention the provider; `TgjuCoinSourceTest` asserts that narrowness and covers the recorded `ajax.json` / `summary-table-data` fixtures, the Rial→Toman conversion, the sign of a fall, the plausibility refusal, the freshness rule and the benchmark exemption. `docs/iran-first.md` documents the exception and what was rejected.

### Performance
- **Background refreshes cost less battery.** The widget sync now needs a persisted snapshot older than the 30 s soft TTL *and* at least 60 s since the last **successful** sync before it touches the network (`SnapshotPolicy.shouldRunWidgetSync`, `MIN_SYNC_GAP_MS` 8 s → 60 s). The platform fires `APPWIDGET_UPDATE` once per provider — five are registered — so a single periodic alarm could arrive as five broadcasts within the same second and each one started a full multi-provider cycle for data that was seconds old; those now repaint the widgets from the snapshot and leave the radio alone. User actions (`force = true`: the widget refresh button, adding a widget, an app upgrade, connectivity returning) are never throttled.
- The price-alert worker sets an explicit exponential backoff of 15 minutes (matching the widget worker) instead of WorkManager's 30-second default, so a failing provider cycle is no longer retried several times inside the same Doze window.
- **Idle animations no longer hold the frame clock.** The dock spinner is created only while `isRefreshing` (it was animating for the whole session while being invisible), and the "live" dot breathes in steps (a 600 ms fade every ~3 s) instead of sweeping continuously. Both paint a static value when the system reports `ANIMATOR_DURATION_SCALE = 0` ("remove animations"). The whole budget — wakeup sources, per-cycle request cost, the existing `DataSaverPolicy` / `LiveExtrasMemo` / deadline rules — is documented in `docs/battery.md`.

## [1.3.0] - 2026-12-06

### Security
- **CodeQL code scanning** (`.github/workflows/codeql.yml`): `java-kotlin` (manual build of `:app:assembleGithubDebug` with the CI toolchain) and `actions`, `security-extended` queries, on push / pull request to `main` and weekly; job permissions limited to `contents: read`, `actions: read`, `security-events: write`.
- **Dependency review** (`.github/workflows/dependency-review.yml`): pull requests to `main` fail when they add a dependency with a high or critical known vulnerability. Skipped with a warning while the repository's dependency graph is disabled. `SECURITY.md` lists the automated checks.

### Added
- **Share prices as an image:** a share button in the market header (pinned assets, or the listed ones when nothing is pinned, up to 8 rows) and in every asset's detail sheet renders a 1080 px RTL price card on the device and opens the system share sheet (`ACTION_SEND`, `image/png`) — for family groups. The card shows the app name and logo, the Jalali date and Tehran time, each price in Toman with its 24h change and source, and a footer with the app name (the GitHub repository name on `github` builds only). Light, dark or AMOLED follows the app theme. No network call is made.
- Honest by construction: every row carries the time its price was received; a stale (> 30 min), delayed or cached price also gets its label and relative age, the card adds a note when any price is not fresh, derived currencies carry «محاسبه‌شده از دلار و نرخ جهانی», and an asset that is unavailable or has no receive time is left out rather than shared without its age.
- The image is served by a new share-only `FileProvider` (`ShareImageFileProvider`, authority `${applicationId}.shareimage`, exposing only `cache/share/`) in **both** flavors; it needs no permission, so the store flavor still has no `REQUEST_INSTALL_PACKAGES`, and the github updater's `FileProvider` is unchanged. Flavor tests check both providers from the merged manifest.
- **Derived prices for currencies without an Iranian source** (owner decision 2026-12-06, an explicit exception to Iranian-only sources): EUR, AED, GBP, KWD, TRY, CAD, CHF, CNY, AUD, JPY, SAR, IQD and AFN are priced again as `USD (Toman) ÷ units per USD`, using the daily cross rates of the CC0 `fawazahmed0/exchange-api` dataset from jsDelivr (primary) with the Cloudflare Pages mirror as fallback, then the rates stored in the last snapshot. `USD` is unchanged (USDT consensus of Wallex / Bitpin / Nobitex); gold, coins, Brent and crypto do not use these rates. Rates are fetched at most every 3 hours and kept in the snapshot; both hosts keep the foreign fast-fail rules and are tracked providers with the foreign cooldown.
- These rows are labelled «محاسبه‌شده از دلار و نرخ جهانی» / "Derived: USD × global rate", marked as calculated, and the detail sheet notes that Tehran's cash market may differ. The 24h change combines the dollar's change with the day-over-day cross-rate move; charts are the dollar's USDT/TMN candles divided by each day's cross rate (no invented points).
- `docs/iran-first.md` documents the source choice (OONI, hosting, coverage, terms); `IranOnlyChartsTest` allows exactly these two foreign hosts, only in `ForeignFxCrossRateService.kt`.
- **Recorded-fixture tests**: real responses of Wallex, Bitpin, Nobitex and both Global FX mirrors recorded 2026-12-06 (`fixtures/*/…_20261206.json`) run through the app's real parsers in `RecordedProviderFixturesTest`, which also proves the checks catch format changes, Rial/Toman mix-ups, stale or inverted cross rates and cross-source divergence.
- **Scheduled source monitor** (`.github/workflows/source-monitor.yml`, every 6 h + manual): fetches every live source, runs the same parsers and checks, and compares USDT/Toman across sources (3%). Real failures open or update a single `source-monitor` issue, which closes itself when the checks pass again; hosts that merely refuse GitHub's foreign runner IPs are only warnings. Never runs on pull requests, publishes nothing, uses no secrets. See `docs/source-monitor.md`.
- **Data saver mode** (proposal 16): a new Settings section with three options — Off, Automatic (default: active on metered networks such as mobile data, detected with `NET_CAPABILITY_NOT_METERED`, or while Android's Data Saver restricts the app's background data, `RESTRICT_BACKGROUND_STATUS_ENABLED`) and Always. While it is active, the background widget refresh and the price-alert check touch the network at most once an hour (shared through the cached snapshot's age; with "Always" both WorkManager jobs are rescheduled to 60 minutes with `ExistingPeriodicWorkPolicy.UPDATE`, otherwise they keep 15 minutes so Wi-Fi is unchanged), a network capability change or an app start does not re-fetch for the widgets within that hour either, and 1M/1Y charts are shown from the cache or wait for a "Load chart" tap. 24H/7D charts, the in-app auto-refresh, manual refresh and retry always work as before. A small "Data saver" marker appears next to the last-update time while it is active. Strings in Persian and English (`DataSaverStrings`, outside `ChandStrings`).

## [1.2.2] - 2026-12-05

TGJU is no longer contacted: live prices come only from the Wallex, Bitpin and Nobitex exchanges.

### Removed
- **TGJU data source**: removed `TgjuMarketService`, `TEHRAN_FREE_MARKET`, TGJU URL/key overrides from `RemoteEndpointsConfig` / `RemoteAssetOverride` / `RemoteExtraAsset`, TGJU intraday/daily chart fetchers, and all TGJU test fixtures.

### Changed
- **Exchange-only market feed (`Wallex`, `Bitpin`, `Nobitex`)**: free-market `USD` now resolves strictly from the consensus Tether rate across `Wallex`, `Bitpin`, and `Nobitex` (falling back to cached USD anchor / offline reference); `XAU` resolves from domestic gold tokens (`PAXG` / `XAUT` on `Bitpin` / `Nobitex`) and `GOLD_18K` / `GOLD_24K` / `GOLD_MESGHAL` derive from `XAU × USD`; other fiats, CBI physical coins, and Brent preserve cached snapshots with `CACHED` freshness (and live intrinsic/bubble calculations for coins) or report `UNAVAILABLE` when uncached.

## [1.2.1] - 2026-12-05

### Changed
- **Iranian-only price sources**: every price now comes from TGJU, Wallex, Bitpin or Nobitex. The foreign sources were removed: Binance (quotes, klines, PAXG shape), CoinGecko (crypto history), `FinancialApiService` (Frankfurter/ECB, open.er-api, currency-api, gold-api) and the foreign oil feeds (Yahoo Finance, CNBC, U.S. EIA); `OilApiService` keeps only TGJU's Brent (`oil_brent`). Other currencies are priced by TGJU alone (no foreign FX cross rate); the ounce comes from TGJU `ons` with PAXG on Nobitex/Bitpin as the gold-token fallback. The `EIA_API_KEY` build property is gone. A unit test fails the build if a foreign price host appears in the app sources (GitHub/jsDelivr stay, for the signed live config and the updater only).
- **Catalog**: Toncoin (`TON`, no Iranian exchange trades it) and WTI (no Iranian live price) were removed; 31 assets in total. The crypto widget defaults are now BTC, ETH, USDT and SOL.
- **Accurate 24H charts**: currencies, gold, coins and Brent are drawn from every tick TGJU recorded today (`api.tgju.org/v1/market/indicator/today-table-data/{slug}`) at its Tehran time, thinned to the first, lowest, highest and last real tick per 5 minutes so the day's extremes survive; rows later than now are dropped, never guessed into another day. The ounce in Toman is each `ons` tick × the TGJU dollar in effect at that time. Crypto charts use Wallex candles, else Nobitex, each stamped at its bar's close (the open bar at the fetch time). No fake "now" point is appended and nothing is interpolated.
- **Real high / low**: a chart's high and low are the highest and lowest prices the source recorded (TGJU daily highs/lows, candle highs/lows), not the highest and lowest close.
- **Median wording**: a calculated median is labelled «میانه» / `Median`, never «میانگین» (average), and the ECB variants of the label are gone with Frankfurter.
- **Chart labels on the Tehran clock and Jalali calendar** (`ChartDateFormat`): `۱۴ آذر ۱۴۰۵، ۱۱:۰۵`, whatever the device's time zone; daily points show only the date.
- The yellow delay box was removed from the market feed (the per-card freshness indicator stays).

### Fixed
- **Charts disappearing after the app was in the background**: an empty, failed or cancelled reload no longer replaces a chart that was showing. The repository returns the last good cached series whatever its age (a request cancelled underneath by another waiter counts as a failure), empty series are never cached, `LiveExtrasMemo` keeps the last non-empty sparkline/table for up to 6 hours instead of remembering an empty answer, the ViewModel keeps the last good series per asset and range and shows it at once when the sheet reopens, and the open chart reloads when the app returns to the foreground and after a market refresh once its data is a minute old.
- **Sparklines without a source series**: each live refresh records the prices it published (source time, one per 5 minutes, 26 hours, on the device: `PriceSampleStore`); rows without a same-instrument series draw their recorded 24h line, a row whose series could not be fetched keeps the line it showed, and 24H charts fill the hours the source does not cover from these samples (labelled «ثبت‌شده در دستگاه» / `This device`).
- **Converter asset resolution**: when a saved converter side (`fromAssetId` / `toAssetId`) is no longer in the asset list or has no price, the screen used to show a fallback asset while `MarketViewModel` kept the old id, so swap, presets and the equivalents list acted on an id nobody could see. `ConverterAssetResolver` now makes that choice in one place: `MarketViewModel.converterAssetIds` is what the screen renders, swap / pick / equivalents start from it, and once the prices have settled (a `Ready` list with priced assets that is not mid-refresh) the resolved pair is written back to the saved ids. Loading, error and empty states keep the user's saved choice and the existing empty/error view.
- **Market header date in Tehran time**: the daily header date and weekday subtitle (`formatDailyHeaderDate` / `formatDailyHeaderSubtitle`, Persian and English) are computed on Tehran's wall clock (fixed UTC+03:30, the same `ProviderParsing.TEHRAN_FIXED_OFFSET` TGJU timestamps use) instead of the device time zone, so the date flips at Tehran midnight on any phone (21:00 UTC on Dec 5 already reads «۱۵ آذر» / `Dec 6`, Sunday).

## [1.2.0] - 2026-12-04

Includes the widget redesign (#45), price accuracy and lower update latency (#46), and the Afghan afghani + 15-minute background refresh (#47).

### Changed
- **Background refresh every 15 minutes** (#47): the periodic WorkManager jobs for the home-screen widgets (`WidgetSyncCoordinator.PERIODIC_SYNC_INTERVAL_MINUTES`) and for price alerts (`PriceAlertScheduler.CHECK_INTERVAL_MINUTES`) now run every 15 minutes (WorkManager's minimum) instead of 30, with the same constraints (network connected) and the same 15-minute exponential backoff for the widget job. The widget job is now enqueued with `ExistingPeriodicWorkPolicy.UPDATE` instead of `KEEP`, so an install upgraded from 1.1.0 moves its existing 30-minute job to 15 minutes in place instead of keeping the old period.
- **Lower update latency**: the foreground auto-refresh no longer sleeps a whole interval after the app comes back to the screen; the first poll is due one interval after the prices on screen were fetched (at once after a longer background stay, `AutoRefreshPolicy`). Sparklines, TGJU daily tables and the daily FX reference rates are remembered between refreshes (`LiveExtrasMemo`: 5 min sparklines/tables, 10 min FX snapshot, 30 min FX history; an empty answer for 2 min), so a 15-30 s refresh fetches only the quotes and no longer waits on a filtered foreign FX host every cycle. The live XAU spot is never remembered (only a failed lookup is).
- **Nobitex USDT/Toman from `/market/stats`**: the live refresh reads Nobitex's USDT price from the `usdt-rls` row of the stats call it already makes and no longer calls `/v3/orderbook/USDTIRT`. That halves the Nobitex requests per refresh (one per cycle, well under the documented 20/min even at the 15 s interval), and it stops a 403 the USDTIRT order book returns to non-Iranian IPs from putting the whole Nobitex provider - stats included - into its 30-minute block.
- **Signed live-config mirrors**: a live config may list `endpoints.liveConfigMirrorUrls` (HTTPS only, at most five). They are tried after the user's own URL and before jsDelivr / raw.githubusercontent.com; every document is signature-checked as before, and a mirror document older than the running config is skipped. No mirror is configured by default.
- **Iran first (works without a VPN on an Iranian IP)**: the live refresh now waits for the Iranian sources (TGJU, Nobitex, Wallex, Bitpin); once they carry the Tehran dollar and a USDT market, a foreign source still running gets only a 3.5 s grace instead of the whole 12 s quotes budget, so a filtered host no longer holds the screen back. Foreign hosts (everything but `*.ir`, TGJU and the updater's GitHub hosts) get a 3 s connect / 4 s read timeout, are not retried within a call after a connect-level failure, and the tracked foreign providers (Binance, CoinGecko, Yahoo, CNBC, EIA) take their 10-minute unreachable cooldown after two lost cycles instead of three. TGJU's Brent row (`oil_brent`, already in `ajax.json`) joins the oil sources, so Brent stays available when Yahoo/CNBC are filtered. See `docs/iran-first.md` for the host-by-host audit.
- **Live crypto no longer shows as delayed**: Nobitex `/market/stats` and Wallex `/v1/markets` publish no observation time, so their quotes are stamped with the response time (`Date` header minus `Age`, else the local receive time); a payload's own timestamp still wins and the staleness rules are unchanged.
- **Nobitex order book** moved from `api.nobitex.ir/v2/orderbook` to the documented `apiv2.nobitex.ir/v3/orderbook`, the host stats and history already use (one host, one health record). A `/v2` live-config override still parses.
- **Versioning**: `versionName` now comes from the committed `version.txt` (semver, starting at `1.1.0`) instead of following the CI run counter (`1.0.<run>`), and `scripts/compute-version.sh` rejects an invalid value. `versionCode`, the `build-<run>` tags and `chand-update-metadata.json` are unchanged. The in-app updater now orders releases by build number only (the name is a fallback only for a release with no build number) and treats two builds with the same name as different releases.

### Added
- **Afghan afghani (`AFN`, «افغانی افغانستان», 🇦🇫)** (#47): a new currency from TGJU's `price_afn` row, which is Rial per **one** afghani (live 2026-12-04: 45,120 Rial = 4,512 Toman, against 294,050 Toman / 66.54 AFN per USD from open.er-api = 4,419 Toman, 2.1% apart), so it takes the standard Rial -> Toman scale with no extra factor; its daily table (`price_afn`, same scale) feeds the 7D/1M/1Y charts and Currency-API/Open-ER give the FX cross-check. Searchable by name and symbol, pinnable, with short widget names (`Afghani` / «افغانی»). 14 currencies, 33 assets in total.
- **Redesigned home-screen widgets (responsive, honest freshness)**: the watchlist (4x2) and crypto (2x2) widgets now use `SizeMode.Responsive` with three layouts chosen by `WidgetLayoutSpec` — a single hero price on a 2x1 strip, a compact list of 3–5 rows (name, change chip, price), and from 4x3 rich rows (badge, name + symbol, a tiny sparkline from the stored series, price over its change chip, «تومان» unit). The 2x1 ticker shows one, two or three tiles by width (hero asset, Tether, 18K gold) and switches to the list once it is tall; the hero widget keeps its fitted 1x1 scale and gains a header with the Persian name, refresh button, unit and change chip on 2x2+. Changes read `▲ +1.2%` / `▼ -0.4%` on a tinted chip (arrow and sign, never colour alone; up = red, down = green as in the app) and every row has a spoken TalkBack description («دلار، ۱۰۴,۸۵۰ تومان، افزایش +۰.۸%»). Freshness is relative and always visible — «● ۲ دقیقه پیش», «◐ با تأخیر · …», «⚠ قدیمی · ۳ ساعت پیش», «⊘ منبع در دسترس نیست» — and a stale price is drawn muted with no change chip or sparkline, so old data is never shown as live. Tapping a row opens that asset's detail sheet (validated asset id via `WidgetDeepLink`), the refresh button turns into a spinner while a widget-started refresh runs (in-memory marker, capped at 45 s), and with the solid background on Android 12+ the widgets follow the wallpaper's Material You colours (glass and pre-12 keep the fixed, contrast-checked palette). Until the watchlist is customised the list leads with dollar, Tether, 18K gold and the Emami coin; otherwise it follows the pinned assets. The launcher picker shows a `previewLayout` and an updated description for each widget. No extra network: the widgets only redraw what the existing refresh stored. Widget strings live in a new `WidgetStrings` (fa/en) instead of growing `ChandStrings`.
- **Compact asset cards**: an asset card is now exactly as tall as its content. A card with no usable sparkline drops the chart slot entirely (168dp; 182dp with the oil benchmark line) instead of leaving a large empty band under the price, and the card, the list row and the widget picker agree on the same heights.
- **Markets-screen clarity pass**: the brand title can no longer wrap mid-word (`maxLines = 1` + a size ladder that steps down to 23sp at 320dp), every price surface shares **one** formatting policy (`< 1M` full integer with separators, `≥ 1M` compact with two decimals — `255.56M`, `12.9M`) including sparkline axis labels, widgets and the converter, delta chips show the absolute move **and** its percentage (`↑322.3K • +1.2%`), the header clock is replaced by a functional `Last sync: 09:37` / «آخرین همگام‌سازی: ۰۹:۳۷» line, long provider attributions (`Calculated Median (Frankfurter)`) get short labels (`Median (ECB)` / «میانگین (ECB)»), the category chip row keeps its 16dp insets so the first and last chip are never clipped, and the long provider sentence is replaced by `Sources: N` plus an ℹ️ button that opens a **data sources sheet** (each provider, when it was last fetched, and the assets it feeds) — correct in RTL and LTR.
- **Gold unit benchmark**: every gold and coin quote is cross-checked against a benchmark derived from spot XAU and the USD rate the app already fetched (`gram24 = XAU/31.1035 × USD_TMN`, `gram18 = gram24 × 0.750`, coins and the mesghal as documented multiples of the 18K gram from `COIN_SPECS`). A deviation above 20% sets the existing `disputed` flag **and** the new `unitMismatch` flag, and the card shows a «بازبینی واحد» / "Check unit" badge instead of presenting the number as fact. The check is skipped silently unless both XAU and USD are fresh and non-zero, and the price itself is never rewritten.
- **Cache-first feed and widgets (stale-while-revalidate)**: the persisted snapshot is always rendered first and the network is only consulted when it is actually stale. A snapshot younger than a 30-second soft TTL (`SnapshotPolicy.SOFT_TTL_MS`) is served without any provider call, so a cold start after Android killed the backgrounded process no longer re-runs a full multi-provider fetch for rates that are seconds old; older snapshots are shown immediately with the refresh indicator while the revalidation runs. The five widgets share the same policy instead of three separate `30_000L` literals, and widget-only refreshes now report success/failure to the live-config self-healing streak (previously only in-app refreshes did, so a widget-only user could never trigger a rollback).
- **Price Alerts (WorkManager)**: Per-asset upper and/or lower TMN alert thresholds stored in DataStore, a dedicated Alerts management screen (`Alerts`), per-crossing notifications (with the Android 13+ `POST_NOTIFICATIONS` runtime-permission flow), manual re-arm, and a "Test alert" action that reports the real delivery result.
- **Multi-Source Price Comparison**: Preserved individual Tehran free-market provider quotes (`TGJU`, `Wallex`, `Bitpin`, `Nobitex`) and global benchmark cross-checks, surfaced subtle comparison delta chips on asset cards/rows with divergence flagging (`> 0.5%`), and linked directly to the source breakdown bottom sheet showing both source and fetch timestamps.
- **Per-Asset Data Freshness Indicator**: Relative freshness age chips across asset cards, list rows, and all 5 Glance widgets (`<= 30m` normal, `> 30m` amber, `> 2h` red) backed by genuine fetch timestamps.
- **Support Development Card**: Optional open-source repository link card hidden by default behind a Settings toggle (zero ads/analytics preserved).
- **Iranian Store-Listing Prep**: Added Cafe Bazaar and Myket localized store copy, icons, feature graphics, and screenshots under `docs/store-listing/`.

### Fixed
- **Iraqi dinar was 1000x too cheap**: TGJU's `price_iqd` is Rial per **one** dinar (live 2026-12-04: 1,941 Rial = 194.1 Toman, matching 294,050 / 1,516.1 IQD per USD = 193.9), but the app divided it by 1000 (and the daily table by 10000). IQD now uses the standard Rial -> Toman scale; JPY keeps its per-100 correction.
- **TGJU rows not updated today claimed an observation at 00:00**: on weekends, holidays and before the market opens TGJU shows a date in `t` and fills `ts` with a synthetic time (`2026-12-03 00:00:00`). Those quotes are now reported as date-only (source breakdown "date only", still `DELAYED`) instead of "observed at 00:00".
- **TGJU times an hour off on devices with old tz data**: TGJU's Tehran wall-clock times are now read at the fixed UTC+03:30 offset (Iran has had no daylight saving since 2022) instead of the device's `Asia/Tehran` rule, so a minSdk-24 device without tzdata updates no longer sees every summer quote as an hour old.
- **Wallex quotes were always empty**: the live `GET https://api.wallex.ir/v1/markets` publishes its pairs under `result.symbols`, but the parser only read `result.markets`, so Wallex never contributed a quote (the recorded fixture used the wrong shape, so tests passed). The parser now reads `result.symbols` (keeping `result.markets` as a fallback); the fixture is a trimmed real response captured on 2026-12-03.
- **Truncated provider label on the Euro sheet**: the source pill printed `Calculated Median (Frank…` at 320dp. Provider attributions are now classified by rule (those names are built dynamically in the network layer) and the sheet renders a short fixed label — `Median (ECB)` / «میانگین (ECB)»، `Median (FX)`، `Median` — on one line that fits 320dp in both locales.
- **Stray `$1` on USDT**: a dollar-pegged stablecoin no longer prints a naked dollar amount beside its Toman price. Crypto assets whose USD price is within 0.97–1.03 carry a labelled chip (`$1 = peg` / «ثابت $۱»), so the number says what it means instead of looking like a broken conversion.
- **1×1 widget hero (critical)**: the smallest hero widget rendered `USD • DELAYED • 10:59 • ↓` plus a `• 0.0%` row, and clipped its own text. Stale, cached, unavailable or unchanged data now hides the delta entirely (no arrow, no misleading `0.0%`, one `stale` marker, and the clock only for a real fetch), and the hero is laid out as two short rows that fit a 1×1 cell: the ticker symbol instead of the full name (`GOLD_18K` → `GOLD18K`), the percent or the clock on the second line, the price alone on its own line, and a type scale chosen from the actual cell size (`SizeMode.Exact`). No decorative badge is drawn on a 1×1 cell.
- **Contradictory trend data on asset cards**: a missing or stale history no longer surfaces as `DELAYED` + `Updated just now` + a sparkline + a `• 0` delta chip. A new `AssetTrendPresentation` hides the sparkline and the delta chip unless there is real evidence (two or more usable points on a non-delayed quote; a non-zero change, or a genuinely flat series where `0` is the honest answer), and `DELAYED`/`CACHED` badges are suppressed while the age chip still says the data is fresh.
- **Price alerts on Android 13+**: Declared and request the `POST_NOTIFICATIONS` runtime permission, added an actionable "Enable notifications" banner (system settings deep link), and made the test-alert action surface failures instead of always reporting success.
- **Widget background sync after reboot**: Moved the 30-minute periodic widget refresh from a non-persisted `JobScheduler` job to persisted `WorkManager`, so it survives reboots and app upgrades.
- **Backup / restore**: Backup and device-transfer rules now include the DataStore file that actually holds theme, language, pins, watchlist and price alerts (they previously pointed only at `sharedpref`).
- **Fiat price safety**: The 100×/1000× TGJU unit normalisation is now applied only to `JPY`/`IQD` (the two symbols TGJU quotes in 100/1000 units). Other currencies keep their raw quote so a genuine cross-source divergence is flagged as `disputed` instead of being silently rescaled into a plausible-but-wrong price.
- **`EIA_API_KEY` is now build-injected**: Android apps cannot read shell environment variables, so the oil spot validation key is baked into `BuildConfig` from `EIA_API_KEY` / `-PeiaApiKey=` instead of an always-empty `System.getenv` lookup.
- Notification small icon now uses the monochrome vector instead of a launcher mipmap; removed a dead `&& false` expression in the update metadata fallback path.
- **Language switch no longer overrides the digit style**: an explicit Persian/Latin digit choice is remembered (new `use_persian_digits_explicit` flag) instead of being reset every time the UI language changes.
- **Silent failures are now diagnosable**: provider, live-config, widget-sync and background refresh errors are logged through a debug-only `AppLog` facade (release builds stay silent).

### Changed
- **Provider split**: Bitpin quotes into `BitpinMarketService` and Wallex quotes **plus** UDF history into `WallexMarketService`, both out of the 1,600-line `MarketRemoteDataSource` (endpoint, parsing and failure semantics unchanged), each with recorded-payload contract tests (`fixtures/bitpin/`, `fixtures/wallex/`) covering Toman/USD sides, `TMN`-vs-`IRT` quote currencies, root-timestamp fallback, epoch-seconds timestamps, zero prices, unusable series and malformed payloads. Shared payload helpers now live in `ProviderParsing`, and `docs/provider-split.md` documents the seam and the remaining providers.
- **Lock-Screen Widget Compatibility**: Split `res/xml/chand_widget_lockscreen_info.xml` (pre-Android 12 home-screen fallback) and `res/xml-v31/chand_widget_lockscreen_info.xml` (`keyguard|home_screen`), plus an Android 12+ notice in Settings on older OS versions.
- **History Gap Detection & Documentation**: Required at least 5 points before inferring historical chart gaps, and documented category/range spike-removal thresholds in code.
- **Signed live configuration**: `chand-live-config.json` now carries an ECDSA P-256 signature (`signature` + `keyId`) verified against a pinned trust store (`gradle/live-config-keys.properties`) before any endpoint, threshold or asset catalog change is applied; tampered, unknown-key and unsigned configs are rejected and the previous config is kept. Signing/verification tooling lives in `scripts/` and the committed config is verified by both CI and a unit test.
- **Live-config self-healing**: three consecutive market refreshes with no live data now roll an active remote config back to the built-in defaults, remember the rolled-back `configVersion` (so a mirror still serving the broken document cannot undo the recovery), and clear the state on an explicit reset; a successful refresh resets the failure streak.
- **Live-config expiry**: an optional signed `expiresAtIso` retires a publication — expired configs are neither applied nor kept after the next hydration. The check is fail-closed, so the expiry instant itself already counts as expired.
- **Live-config URL hardening**: Credential-bearing URLs, IP literals, loopback/private/link-local hosts and malformed DNS labels are now rejected before an endpoint override can be applied.
- **CI**: Pull requests now also build the minified release variant (R8 / keep-rule verification), run Android Lint, upload test/lint reports, and use the checked-in `./gradlew` wrapper (which is now executable).
- **Live-config signature operations**: `docs/live-config.md` documents the canonical payload, trust store, key rotation and the manual **Sign live config** workflow (`.github/workflows/sign-live-config.yml`).
- **Documentation**: Accurate permission list, alerts/comparison/freshness features, wrapper-based build commands, in-app update certificate requirements for forks, and a new `docs/live-config.md` schema reference plus `SECURITY.md`.
- **Versioning & Release Automation**: Aligned local fallback `versionName` to `1.0.0-dev`, logged resolved build version metadata during Gradle configuration, fetched full git history in GitHub Actions, and appended commit ranges to GitHub Release bodies.

## [1.0.0] - 2026-11-20

### Added
- Initial **Nerkhnama (نرخ‌نما)** release tracking Iranian Toman (`TMN`) rates for 13 fiat currencies, 9 gold/coin assets, global crude oil benchmarks (Brent & WTI), and 8 cryptocurrencies.
- Multi-provider aggregation (`TGJU`, `Wallex`, `Bitpin`, `Nobitex`, `Binance`, `Frankfurter`, `Currency-API`, `Gold-API`) with transparent source attribution and breakdown modal.
- Interactive `24H` / `7D` / `1M` / `1Y` historical charts (Line & Bar modes) with Jalali dates and per-card 7-day sparklines.
- 5 Jetpack Glance widgets (1×1 Hero, 2×1 Translucent Glass, 4×2 Watchlist, 2×2 Crypto, Transparent Lock-Screen) with connectivity-aware sync.
- Bilingual Persian (RTL) & English (LTR) interface, AMOLED Pure Black / Dark / Light themes, built-in currency converter, and GitHub Releases in-app update checker.
