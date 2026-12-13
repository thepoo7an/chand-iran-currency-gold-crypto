# گزارش عیب‌یابی شبکه (S3.1)

این سند **قالب گزارش** و معنای هر عدد در آن است. گزارش، خودش را هم توضیح می‌دهد
(`README.txt` داخل آرشیو)، ولی آن توضیح برای خوانندهٔ فایل است؛ این سند برای کسی است که
می‌خواهد بداند چرا هر فیلد وجود دارد و چه چیزی را اثبات نمی‌کند.

هیچ عددی در این سند از دستگاه واقعی نیامده است. آزمون‌ها و CI فقط درستیِ **ساخت** گزارش را
اثبات می‌کنند، نه دقتِ اندازه‌گیری روی یک دستگاه مشخص؛ آن کارِ آزمون میدانی است
(`docs/traffic-ledger-field-test.md`).

---

## ۱) مسیر تولید گزارش در build رسمی

| لایه | محل | نقش |
|---|---|---|
| دفتر | `network/traffic/ledger/` (`src/main`) | نوشتن JSONL روزانه، نگهداری ۷ روز، سقف ۳۲ MiB |
| سازندهٔ گزارش | `network/traffic/ledger/report/TrafficReportBuilder.kt` (`src/main`) | خواندن دفتر، ساخت آرشیو، پاک‌سازی، محدودیت حجم |
| وضعیت | `TrafficStatsSnapshot.kt` (`src/main`) | شمارنده‌های همین اجرا؛ همان شیئی که مسیر debug هم می‌نویسد |
| اشتراک‌گذاری | `share/TrafficReportFileProvider.kt` + `TrafficReportSharer.kt` (`src/main`) | URI موقت با اجازهٔ خواندن، فقط برای برنامهٔ انتخابی کاربر |
| رابط کاربری | `ui/components/TrafficDiagnosticsSection.kt` + `ui/strings/TrafficDiagnosticsStrings.kt` (`src/main`) | بخش «گزارش عیب‌یابی و مصرف شبکه» در تنظیمات |

همهٔ این‌ها در `src/main` هستند، پس در **هر دو** variant (`github` و `store`) و در هر دو
build (debug و release) یکسان‌اند. هیچ نسخهٔ دوم و ناهمگون وجود ندارد: مسیر debug
(`app/src/debug/…/TrafficLedgerStatsExport.kt`) فقط یک **trigger** و یک **مقصد فایل** اضافه
می‌کند و همان `TrafficStatsSnapshot` را می‌نویسد؛ خودِ شیء snapshot در `src/main` است.

مسیر debug هرگز به build رسمی نمی‌رود: `src/debug` فقط در variantهای debug کامپایل می‌شود و
هیچ ارجاعی از `src/main`/`src/store` به آن نیست (یک آزمون همین را می‌سنجد).

## ۲) ساختار ZIP

نام فایل: `nerkhnama-traffic-report-<millis>.zip` در `cacheDir/traffic-reports/`.
حداکثر ۳ آرشیو نگه داشته می‌شود و قدیمی‌ترها پاک می‌شوند.

| عضو | محتوا |
|---|---|
| `manifest.json` | `reportVersion`، زمان ساخت، نسخهٔ برنامه (`appVersionName`/`appVersionCode`)، `applicationId`، نسخهٔ schema دفتر، دورهٔ نگهداری و سقف حجم، بازهٔ پوشش رکوردهای موجود، تعداد رکورد، `truncated` |
| `traffic-ledger.jsonl` | همان خط‌های JSONL دفتر، بدون تغییر، فقط برای رکوردهای داخل بازه و تا سقف حجم |
| `traffic-stats.json` | شمارنده‌های همین **process** + `caveat` + `processUptimeMillis` |
| `summary.json` | جمع‌ها به‌تفکیک دسته/مبدأ/provider، `integrity`، `limitations` |
| `README.txt` | معنای فیلدها و محدودیت‌ها، به‌صورت متن ساده برای کسی که آرشیو را باز می‌کند |

## ۳) معنای فیلدهای `traffic-ledger.jsonl`

هر خط یک شیء JSON است که با `v` (نسخهٔ schema) و `kind` شروع می‌شود. سه نوع:

- **`call`** — یک درخواست HTTP:
  `host` و `route` (فقط مسیر، **بدون query string**)، `method`، `statusCode`، `attempt`،
  `redirectHops`، `encodedBodyBytes`، `decodedBodyBytes`، `durationMillis`، `outcome`،
  `bodyState`، `origin`، `operationId`.
- **`operation`** — یک کار منطقی (به‌روزرسانی بازار، بارگذاری نمودار، ویجت):
  `operationKind`، `outcome`، `durationMillis`، `callCount`، `redirectHops`، و جمع بایت‌های
  همان callهای **لینک‌شده**.
- **`counter`** — یک تصمیم بدون بایت (cache hit، ویجت رد‌شده…): `counter`، `origin`، `value`.

### آنچه `encodedBodyBytes` هست و نیست

مقدارِ **بدنهٔ پاسخ** است همان‌طور که OkHttp از اتصال خوانده، پیش از باز کردن gzip.
هدرها، TLS، هدرهای TCP/IP، retransmission و DNS **در آن نیست**. این عدد همان عددی نیست که
«مصرف داده» در تنظیمات اندروید نشان می‌دهد و نباید با آن مقایسه شود.
`decodedBodyBytes` چیزی است که برنامه پس از باز کردن gzip خوانده؛ این دو هرگز با هم جمع
نمی‌شوند.

## ۴) معنای `summary.json`

سه دسته (`calls`، `operations`، `counters`) جدا شمرده و **هرگز** با هم جمع نمی‌شوند.
`bytes` هم چهار عدد جدا دارد: دو عدد `call` و دو عدد `operation`. عدد‌های `operation`
جمعِ callهای لینک‌شده‌اند، نه اندازه‌گیری مستقل.

`integrity` چیزی است که صداقت گزارش به آن وابسته است:

| فیلد | معنا |
|---|---|
| `malformedLinesExcluded` | خط‌هایی که خوانده نشدند (خط نیمه‌کارهٔ آخر فایل، فایل بیگانه) و از خروجی **کنار** گذاشته شدند |
| `unsupportedRecordsExcluded` | خط‌های سالم از نسخه‌ای که این build نمی‌فهمد |
| `duplicateLinesExcluded` | خط‌های تکراری `(sessionId, seq)`؛ اولی برنده است |
| `recordsLost` | **حفره‌های `seq`** در هر session: ثابت می‌کند رکوردی کم است، نه اینکه چرا |
| `sessions` / `shardsIncluded` | دامنهٔ واقعی دادهٔ موجود |
| `shardsDroppedForSize` / `truncated` | روزهایی که برای رعایت سقف حجم کنار گذاشته شدند (از قدیم به جدید) |

`recordsLost` عمداً یک عدد است و نه تفکیک: صفِ پر، سقف حجم و شکستِ نوشتن همه یک شمارهٔ
بی‌صاحب باقی می‌گذارند و پس از وقوع از هم قابل تفکیک نیستند.

## ۵) معنای `traffic-stats.json`

شمارنده‌های `TrafficLedgerStats` مربوط به **همین process** هستند: `writtenRecords`،
`failedWrites`، `droppedQueueFull`، `droppedSizeCap`، `rejectedDuplicates`، `prunedShards`،
`lastSuccessfulWriteAtMillis`. اگر گزارش بلافاصله بعد از یک cold start ساخته شود، این‌ها صفرند
در حالی که شاردهای روزهای قبل داده دارند. `processUptimeMillis` و جملهٔ `caveat` برای همین
آنجا هستند: صفرِ این فایل یعنی «این process هنوز ننوشته»، نه «هیچ‌وقت خطایی نبوده».
واقعیت‌های پایدار در `summary.json` هستند.

## ۶) حریم خصوصی

در هیچ عضوی از آرشیو این‌ها نیست و **فیلدی برای نگه‌داشتن‌شان وجود ندارد**:

- نشانی کامل یا query string (فقط `host` و مسیرِ پاک‌سازی‌شده)
- هدرها، از جمله `Authorization`
- کوکی، session، توکن، کلید API
- بدنهٔ درخواست یا پاسخ
- شناسهٔ حساب، ایمیل، شمارهٔ تلفن، IMEI/Android ID

مسیر (`route`) در همان مرزی که رکورد ساخته می‌شود پاک‌سازی می‌شود؛ گزارش چیز جدیدی از URL
بازسازی نمی‌کند. فایل فقط با انتخاب صریح کاربر و از طریق Sharesheet به برنامهٔ انتخابی‌اش
دسترسی می‌دهد (`FLAG_GRANT_READ_URI_PERMISSION`، یک URI، یک فایل) و هیچ ارسالی به هیچ سروری
وجود ندارد — برنامه backend عیب‌یابی ندارد.

## ۷) پاک کردن

«حذف اطلاعات محلی» با تأیید، شاردهای دفتر را (زیر همان قفلی که نویسنده می‌گیرد) و همهٔ
آرشیوهای تولیدشده را پاک می‌کند. شمارنده‌های درون‌حافظه‌ای process دست‌نخورده می‌مانند، چون
توصیفِ کاری هستند که این اجرا قبلاً انجام داده است.

## ۸) آزمون‌ها

`app/src/test/java/ir/thepoo7an/chand/TrafficReportTest.kt` این موارد را می‌سنجد: دفتر خالی،
رکوردهای معتبر، چند شارد روزانه، ساخت گزارش هنگام نوشتن هم‌زمان، خط ناخوانا، خطای خواندن،
خطای نوشتن، پاک شدن فایل موقت پس از خطا، نبودِ دادهٔ حساس، URI و اجازهٔ اشتراک، سقف حجم،
وضعیت و حذف، پیکربندی provider، و نبودِ ابزارهای debug در `src/main`.
آزمون مسیر debug در `app/src/testDebug/` است و فقط در variantهای debug کامپایل می‌شود.
