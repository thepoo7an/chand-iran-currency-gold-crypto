# آزمون میدانی دفتر ترافیک (S3)

این سند **پروتکل** آزمون میدانی است، نه نتیجهٔ آن. هیچ عددی در این سند از دستگاه واقعی نیامده است؛
اعدادِ آزمون میدانی باید در جدول‌های بخش ۸ پر شوند. تنها چیزی که در همین مخزن اثبات شده، درستی خودِ
ابزار تحلیل است (`scripts/analyze-traffic-ledger.py --self-test`).

هدف: سنجش دقتِ واقعیِ اندازه‌گیری S0/S1 و دفتر S2، و سرباری که همین اندازه‌گیری روی دستگاه دارد.

---

## ۱) یافته‌های بازبینی کد (پیش از آزمون)

این‌ها با خواندن کد تأیید شده‌اند و آزمون میدانی باید بر همین پایه تفسیر شود.

**دفتر در همهٔ variantها روشن است.**
`ChandApplication.onCreate` آخرین کارش `TrafficLedger.start(this)` است؛ `TrafficLedgerPolicy.ENABLED = true`
است و هیچ شرطی روی debug/release یا flavor ندارد. یعنی هر build (github/store، debug/release) می‌نویسد،
به‌شرط آنکه `start` خطا نخورد (خطا در `AppLog.w` ثبت می‌شود و فقط در build دیباگ دیده می‌شود).

**سه دستهٔ جدا، هر سه به دیسک می‌رسند.**

| دسته | تولیدکننده | نکته |
|---|---|---|
| `call` | `TrafficEventListenerFactory` + `DecodedBodyCountingInterceptor` | یک رکورد به ازای هر `Call` (هر تلاش یک call است؛ ریدایرکت داخل همان call) |
| `operation` | `TrafficContext.withOperation` | یک رکورد در پایان هر عملیات، با `callCount` فقط برای callهای لینک‌شده |
| `counter` | `NetworkTrafficRecorder.count` | ۱۱ نام، ۱۵ نقطهٔ صدا زدن در ۶ فایل؛ برخی با origin، برخی با origin تهی |

**آنچه به دفتر نمی‌رسد (باید در گزارش به‌عنوان محدودیت بیاید):**

1. **بدنه‌ای که هرگز بسته نشود** رکورد تولید نمی‌کند: تا `onBodyFinished` (بستن یا رسیدن به انتهای بدنه)
   رکورد ساخته نمی‌شود. اگر کدی بدنه را رها کند، آن call در دفتر نیست.
2. **شمارنده‌های شکست در حافظه‌اند، نه روی دیسک.** `TrafficLedgerStats` (`failedWrites`،
   `droppedQueueFull`، `droppedSizeCap`، `rejectedDuplicates`) فقط `StateFlow` است و هیچ نسخهٔ روی دیسک
   ندارد. تنها شاهدِ روی دیسک برای یک «رکورد از دست‌رفته» این است: **حفره در `seq` یک `sessionId`**.
   چون `seq` پیش از ورود به صف گرفته می‌شود، هر رکوردی که صف پر بوده، سقف حجم رد کرده، یا نوشتنش شکست
   خورده، یک شمارهٔ بی‌صاحب باقی می‌گذارد. تحلیلگر همین را گزارش می‌کند (`missing_sequences`).
   تفکیک علت ممکن نیست؛ برای تفکیک، `logcat` build دیباگ (پیام‌های `Traffic ledger: …`) لازم است و آن هم
   فقط تا وقتی بافر logcat نگه دارد.
3. **`operationId` برای درخواست‌های Retrofit تهی است.** تنها مصرف‌کنندهٔ Retrofit مسیر بررسی آپدیت است
   (`AppUpdateService`)، که `NetworkTrafficTags` روی request نمی‌گذارد. پس رکوردِ `call` آن با
   `origin = UPDATE_CHECK` (از host/path) اما `operationId = null` ذخیره می‌شود و `callCount` عملیات
   `UPDATE_CHECK` صفر می‌ماند. پیامد: برای جمع بایت‌ها همیشه از رکوردهای `call` استفاده کنید، نه از
   `callCount`. آمار «callهای بدون operation» در تحلیلگر همین پوشش را نشان می‌دهد.
4. **بدنه‌های `UNREAD`/`ABSENT`/`EMPTY`** در `bodyState` ذخیره می‌شوند، اما «صفر بایت» به‌تنهایی معنا ندارد؛
   تفسیر فقط با `bodyState` و `outcome` ممکن است.
5. **فایل ۷ روز نگه داشته می‌شود** و پاک‌سازی حداکثر یک‌بار در روز و هنگام اولین نوشتن پس از تغییر روز اجرا
   می‌شود. اگر برنامه باز نشود، پاک‌سازی هم اجرا نمی‌شود.

**استخراج بدون هیچ تغییر در کد تولیدی ممکن است**، به شرط نصب build **دیباگ**: `applicationIdSuffix = ".debug"`
یعنی بستهٔ `ir.thepoo7an.chand.debug` و `adb run-as` برای آن کار می‌کند. شمارنده‌های شکست/صف‌پر/سقف حجم که
فقط در حافظه‌اند، با یک **receiver فقط‌دیباگی** (بخش ۴-ب) روی دستگاه به JSON نوشته و بیرون کشیده می‌شوند؛ این
receiver در `app/src/debug/` است و در هیچ APK انتشار وجود ندارد. روی build انتشار برای *شاردها* هنوز راه
مستقیمی نیست، و لازم هم نیست: آزمون میدانی با build دیباگ انجام می‌شود.

---

## ۲) پیش‌نیازها

- دستگاه فیزیکی (نه امولاتور) با Android 7+، ترجیحاً یک دستگاه که در طول آزمون در دست کاربر دیگری نباشد.
- `adb`، و `python3` (۳.۸+) برای تحلیلگر. هیچ وابستگی بیرونی لازم نیست.
- APK دیباگ: `./gradlew :app:assembleGithubDebug` (یا نسخهٔ ساخته‌شده در CI).
- زمان و منطقهٔ زمانی دستگاه روی «خودکار» باشد. شاردها با UTC ساخته می‌شوند، ولی زمان نادرست دستگاه
  همهٔ برچسب‌ها را جابه‌جا می‌کند.
- شارژ کامل در شروع هر پنجره؛ درصد باتری در ابتدا و انتها ثبت شود.
- یک پوشه برای هر پنجرهٔ آزمون (مثلاً `s3/window-A/`) برای نگهداری artifactها.

شروع از صفر (بی‌اثر کردن داده‌های قبلی):

```bash
adb shell pm clear ir.thepoo7an.chand.debug
adb shell dumpsys batterystats --reset   # روی برخی دستگاه‌ها بدون root کار نمی‌کند؛ اگر نشد یادداشت کنید
```

---

## ۳) پروتکل: سه پنجرهٔ ۴۸ ساعته

| پنجره | شبکه | شرط |
|---|---|---|
| A | فقط Wi-Fi | دادهٔ همراه خاموش |
| B | فقط دادهٔ همراه | Wi-Fi خاموش |
| C | ترکیبی (اگر عملی است) | استفادهٔ معمول، با ثبت دقیق زمان هر تغییر شبکه |

**پنجره‌ها نباید هم‌پوشانی داشته باشند**: پیش از شروع هر پنجره، با استخراج پنجرهٔ قبلی تمام کنید (و در صورت
لزوم `pm clear` کنید تا شاردهای پنجره‌های قبل با هم قاطی نشوند).

### گام‌های هر پنجره

1. **آماده‌سازی**: شبکه را روی حالت پنجره بگذارید، `pm clear` (**دادهٔ قبلی پاک می‌شود؛ پس از استخراج
   پنجرهٔ قبل**)، برنامه را نصب کنید.
2. **ثبت شروع** (UTC، دقیق تا ثانیه):
   ```bash
   date -u +%Y-%m-%dT%H:%M:%SZ
   adb shell dumpsys netstats detail > s3/window-A/netstats-before.txt
   ```
   و عدد «Data usage» برنامه را از تنظیمات اندروید (Network & internet → Data usage → App data usage)
   بخوانید و در جدول ۸ ثبت کنید (Wi-Fi و همراه را **جدا** بخوانید).
3. **اجرای سناریوی ثابت استفاده** (برای مقایسه‌پذیر بودن پنجره‌ها لازم است):
   هر ساعت، ۱۰ دقیقه برنامه باز و روی صفحهٔ بازار بماند؛ در دقیقهٔ ۵ یک pull-to-refresh؛ یک بار در روز یک
   نمودار باز شود؛ یک ویجت روی صفحهٔ اصلی باشد. دفعات دقیق را ثبت کنید. اگر استفاده متفاوت شد، پنجره
   تکرار شود.
4. **ثبت رویدادهای بیرونی**: تماس تلفنی، تغییر شبکه، روشن/خاموش شدن صفحه به‌طور غیرعادی، شارژ.
5. **ثبت پایان**:
   ```bash
   date -u +%Y-%m-%dT%H:%M:%SZ
   adb shell dumpsys netstats detail > s3/window-A/netstats-after.txt
   adb shell dumpsys batterystats > s3/window-A/batterystats-after.txt
   adb logcat -d -s Nerkhnama:W > s3/window-A/logcat.txt
   ```
   و دوباره عدد Data usage اندروید.
6. **استخراج دفتر** (بخش ۴)، سپس پاک‌سازی برای پنجرهٔ بعد.

**تفکیک پیش‌زمینه/پس‌زمینه**: تنظیمات اندروید این تفکیک را برای هر برنامه نمی‌دهد. دو شاهد داریم:
(a) `dumpsys usagestats` / `batterystats` برای زمان پیش‌زمینه؛ (b) خودِ دفتر، از روی `origin`:
`FOREGROUND_REFRESH`/`USER_MANUAL`/`CHART_HISTORY` ⇔ پیش‌زمینه و `WIDGET_SYNC`/`ALERT_CHECK` ⇔ پس‌زمینه،
و `LIVE_CONFIG`/`UPDATE_CHECK` هر دو حالت. این تفکیک **استنباطی** است و باید همین‌طور برچسب بخورد.

---

## ۴) استخراج

### الف) شاردهای دفتر (build دیباگ، بدون هیچ کد اضافه‌ای)

```bash
mkdir -p s3/window-A
adb exec-out run-as ir.thepoo7an.chand.debug sh -c 'ls -l files/traffic_ledger' \
  > s3/window-A/shards.txt
adb exec-out run-as ir.thepoo7an.chand.debug sh -c 'cat files/traffic_ledger/traffic-*.jsonl' \
  > s3/window-A/ledger.jsonl
sha256sum s3/window-A/ledger.jsonl > s3/window-A/ledger.sha256
```

- `exec-out` (نه `shell`) لازم است تا `\n` خراب نشود.
- گلوب داخل `sh -c '…'` باز می‌شود، یعنی روی دستگاه، نه روی رایانهٔ میزبان.
- اگر `run-as` خطا داد: build دیباگ نیست. برای build انتشار، مسیر بدون تغییر کد وجود ندارد (بخش ۹).

### ب) شمارنده‌های درون‌حافظه‌ای (receiver فقط‌دیباگ)

S2 شمارنده‌های شکست/صف‌پر/سقف حجم را فقط در حافظه نگه می‌دارد. برای دیدنشان، پیش از استخراج شاردها یک
snapshot بگیرید:

```bash
adb shell am broadcast \
  -a ir.thepoo7an.chand.debug.TRAFFIC_LEDGER_STATS \
  -n ir.thepoo7an.chand.debug/ir.thepoo7an.chand.debug.TrafficLedgerStatsReceiver \
  --include-stopped-packages
# Broadcast completed: result=0
adb exec-out run-as ir.thepoo7an.chand.debug sh -c 'cat files/debug-export/traffic-stats-*.json' \
  > s3/window-A/stats.json
```

- `am broadcast` تا تمام‌شدن کارِ receiver صبر می‌کند (چون `goAsync` تا `finish()` معلق می‌ماند)، پس فایل
  پیش از بازگشت دستور نوشته شده است. برای اطمینان بیشتر یک `sleep 1` پیش از `cat` بگذارید، و در build دیباگ
  لاگ `Traffic stats exported to traffic-stats-...json` را با
  `adb logcat -d -s Nerkhnama:D` ببینید.
- نام کامپوننت باید کامل باشد (`-n <applicationId>/<class>`)، چون receiver عمداً **intent-filter ندارد**:
  تنها با هدف‌گیری صریح در دسترس است و با `android:permission="android.permission.DUMP"` فقط shell/root
  می‌تواند آن را بفرستد. اگر پیام `Permission Denial` دیدید، یعنی فرستنده shell نبوده است.
- فایل در `files/debug-export/traffic-stats-<millis>.json` نوشته می‌شود؛ حداکثر ۵ snapshot نگه داشته
  می‌شود و قدیمی‌ترها پاک می‌شوند. این پوشه بیرون از `traffic_ledger/` است، پس نه شارد به‌حساب می‌آید و نه
  پاک‌سازی به آن دست می‌زند.
- **هشدار مهم:** این اعداد مالِ همین فرایندند. اگر broadcast فرایند را از حالت بسته بالا بیاورد، دفتر تازه
  شروع شده و همهٔ شمارنده‌ها صفرند در حالی که شاردهای روزهای قبل داده دارند. برای همین فایل دو فیلد
  `processUptimeMillis` و `caveat` دارد: صفرِ یک فرایند تازه را هرگز «هیچ خطایی رخ نداد» نخوانید.**

تحلیل:

```bash
python3 scripts/analyze-traffic-ledger.py --self-test        # یک‌بار: اثبات درستی ابزار
python3 scripts/analyze-traffic-ledger.py \
  --dir s3/window-A --from 2026-11-27T00:00:00Z --to 2026-11-29T23:59:59Z \
  --android-bytes 20MiB \
  --out s3/window-A/report.md --json s3/window-A/metrics.json
```

`--android-bytes` عدد اندروید برای **همان بازه** است؛ در گزارش جدا چاپ می‌شود و هرگز با اعداد دفتر جمع نمی‌شود.
هم بایت خام (`20971520`) و هم شکل خودِ صفحهٔ اندروید (`20MiB`، `21.5 MB`) پذیرفته می‌شود. بازه‌های زمانی باید
UTC باشند؛ رشته‌ای با offset رد می‌شود تا پنجره بی‌صدا روی رکوردهای اشتباه نیفتد.

---

### ج) پروب ارائه‌دهنده‌ها (فقط build دیباگ)

مسیرهای «حلقهٔ دوم و سوم» زنجیرهٔ fallback (candleهای Bitpin و تاریخ Nobitex) در ترافیک عادی تقریباً همیشه
**بعد از** شکست Wallex صدا زده می‌شوند. پس شمارش ترافیک عادی هرگز نمی‌تواند بگوید آن endpointها سالم‌اند یا نه؛
در گزارش ۶۵ساعتهٔ ۱.۷.۱ هر دو ۱۰۰٪ شکست داشتند، ولی همهٔ آن شکست‌ها در دقایقی رخ داد که هیچ هاستی جواب
نمی‌داد. برای همین یک پروب صریح، فقط در دیباگ، اضافه شد:

```bash
adb shell am broadcast \
  -a ir.thepoo7an.chand.debug.PROVIDER_PROBE \
  -n ir.thepoo7an.chand/ir.thepoo7an.chand.debug.ProviderProbeReceiver \
  --include-stopped-packages
# خروجی: files/debug-export/provider-probe-<millis>.json  (۵ فایل آخر نگه داشته می‌شود)
```

چه می‌کند: هر یازده هدف (`wallex/markets`, `wallex/udf/history`, `bitpin/tickers`, `bitpin/candles`,
`nobitex/stats`, `nobitex/orderbook`, `nobitex/udf/history`, `tgju/ajax`, `tgju/summary-table/sekeke`,
`fx/jsdelivr`, `fx/pages.dev`) را **یکی‌یکی** و با **یک تلاش** می‌زند و برای هرکدام فقط این‌ها را می‌نویسد:
`outcome`, `statusCode`, `bodyBytes`, `durationMillis`, `failureReason`, `failureClass`, `looksLikeJson`.
بدنه، قیمت، هدر و هیچ فیلدی از payload ذخیره نمی‌شود؛ URL هم نوشته نمی‌شود، فقط برچسب هدف.

سه قاعده‌ای که این پروب را از یک «تغییر رفتار» جدا می‌کند:

1. **فقط دیباگ.** سورس در `app/src/debug/` است و `src/debug/AndroidManifest.xml` آن را با
   `android.permission.DUMP` و بدون intent-filter اعلام می‌کند؛ APK انتشار نه کلاس را دارد نه receiver را.
2. **هیچ اثری روی مسیر قیمت ندارد.** `providerId = null` و `health = null` پاس می‌شود، پس نه cooldown
   می‌سازد نه `ProviderHealth` را جابه‌جا می‌کند؛ خروجی هم به UI، کش و snapshot نمی‌رود.
3. **از endpoint مستندِ کد استفاده می‌کند، نه templateِ live config.** پرسش این است که «آیا خودِ endpoint
   جواب می‌دهد»؛ اگر live config به mirror اشاره کند، تفاوت این دو عدد همان چیزی است که باید در گزارش بیاید.

تفسیر: `TIMEOUT` یعنی سقف ۲۰ ثانیهٔ خودِ پروب (نه لزوماً timeout اپ)؛ `UNKNOWN_HOST` یعنی DNS همین دستگاه
در همان لحظه؛ `SUCCESS` با `looksLikeJson = false` یعنی پاسخی آمد که payload نیست (صفحهٔ چالش). برای
مقایسه، فیلدهای `origin` و `operationKind` در دفتر برای همان اجرا `PROVIDER_PROBE` است، پس یک اجرا در دفتر
به‌صورت یک operation با یازده call دیده می‌شود.

## ۵) معیارهای پذیرش (چه چیزی «سالم» است)

| بررسی | مقدار سالم |
|---|---|
| `duplicate (sessionId, seq)` | ۰ |
| خط خراب | ۰، یا فقط آخرین خط یک شارد + توضیح کرش |
| نسخهٔ ناشناخته | ۰ (یک نسخه در کل آزمون) |
| خط در شارد روز اشتباه | ۰ |
| حفرهٔ `seq` | ۰؛ هر حفره = یک رکورد از دست‌رفته (علت از `logcat`) |
| رکورد بیرون از پنجره | فقط رکوردهای قبل/بعد از بازه، هیچ رکورد درون بازه گم نشده |
| ترتیب زمانی | خواننده با `(timestampMillis, sessionId, seq)` مرتب می‌کند؛ جابه‌جایی داخل فایل مجاز است |
| ری‌استارت | تعداد `sessionId`ها = تعداد اجرای واقعی فرایند؛ هیچ seq تکراری بین دو session |
| `UNREAD`/`HTTP_ERROR` | با `logcat`/رفتار برنامه سازگار باشد (مثلاً ۴۰۳ چالش Cloudflare) |

---

## ۶) بررسی اینکه مکانیزم فقط در دیباگ است

```bash
# روی APK انتشار (خروجی مشخص‌شده در CI: app-github-universal-release.apk):
unzip -p app-github-universal-release.apk 'classes*.dex' | strings | grep -c TrafficLedgerStatsReceiver
# انتظار: 0
unzip -p app-store-release.apk 'classes*.dex' | strings | grep -c TrafficLedgerStatsReceiver
# انتظار: 0
```

همین بررسی روی APK دیباگ باید عددی بزرگ‌تر از صفر بدهد (تا معلوم شود آزمون واقعاً چیزی را می‌بیند و
«صفرِ کورکورانه» نیست):

```bash
unzip -p app-github-debug.apk 'classes*.dex' | strings | grep -c TrafficLedgerStatsReceiver
# انتظار: > 0
```

همین دو بررسی برای پروب ارائه‌دهنده‌ها (بخش ۴-ج):

```bash
unzip -p app-github-universal-release.apk 'classes*.dex' | strings | grep -c ProviderProbeReceiver
# انتظار: 0
unzip -p app-github-debug.apk 'classes*.dex' | strings | grep -c ProviderProbeReceiver
# انتظار: > 0
```

منبع، در `app/src/debug/` است و Gradle آن را فقط به variantهای `debug` می‌دهد؛ `src/main` هیچ ارجاعی به آن
ندارد. (این بررسی روی APK نیاز به build دارد و در محیط بدون SDK اجرا نشد؛ فرمان بالا برای اجرای شما آمده
است.)

## ۷) سرباری دفتر

- **رشد**: تحلیلگر `bytes/hour`، `bytes/day` و `bytes/record` را می‌دهد. با ۷ روز و سقف ۳۲ MiB مقایسه کنید:
  «چند روز طول می‌کشد تا سقف پر شود؟»
- **تعداد نوشتن**: هر batch یک `write` + یک `fsync` است؛ batch با ۶۴ رکورد یا هر ۲ ثانیه بسته می‌شود.
  شمارش واقعیِ syscallها ابزار ندارد؛ تخمین = `ceil(records/64)` به‌علاوهٔ flushهای زمانی، و باید
  **تخمین** برچسب بخورد.
- **CPU/باتری**: `dumpsys batterystats` (قبل/بعد) و مقایسهٔ سهم UID برنامه. **این عدد از build دیباگ معتبر
  نیست**؛ برای نتیجهٔ باتری یک پنجرهٔ کنترل با build انتشار و همان سناریو لازم است. تا آن زمان هر جمله‌ای
  دربارهٔ «سرباری ناچیز» ممنوع است.
- **پاک‌سازی**: پس از عبور از ۷ روز، `shards.txt` باید فقط ۷ فایل روز داشته باشد. اگر آزمون کوتاه‌تر بود،
  بنویسید «در میدان اجرا نشد» و به آزمون واحد S2 ارجاع دهید.
- **سقف ۳۲ MiB**: تنها اگر واقعاً پر شود آزمودنی است؛ در غیر این صورت «اجرا نشد» + آزمون واحد.

---

## ۸) قواعد صداقت (نقض هرکدام = گزارش بی‌اعتبار)

1. `encodedBodyBytes` **هرگز** «مصرف شبکه» نامیده نمی‌شود: TLS/TCP/handshake/DNS و بدنهٔ درخواست در آن نیست.
2. `encoded` و `decoded` هرگز جمع نمی‌شوند.
3. Wi-Fi و دادهٔ همراه هرگز جمع نمی‌شوند، مگر آنکه اندروید خودش برای همان بازهٔ دقیق عدد ترکیبی بدهد.
4. `call`، `operation` و `counter` هرگز جمع نمی‌شوند؛ و `encoded` یک operation با `encoded` callهایش دو
   شمارش است، نه دو اندازه‌گیری.
5. عدد نبود = «اندازه‌گیری نشد»، نه صفر.
6. هر نتیجهٔ باتری/CPU بدون پنجرهٔ کنترلِ build انتشار = «اندازه‌گیری نشده».

---

## ۹) قالب جدول‌های گزارش (خام)

برای هر پنجره یکی از این جدول‌ها:

**الف) بازه و شرایط**

| مورد | مقدار |
|---|---|
| پنجره | A / B / C |
| شروع (UTC) | |
| پایان (UTC) | |
| شبکه | |
| build (نام/نسخه/commit) | |
| دستگاه و اندروید | |
| سایر برنامه‌های فعال | |
| باتری ابتدا/انتها (%) | |

**ب) مصرف گزارش‌شده توسط اندروید** (واحد: بایت یا مگابایت، جدا برای Wi-Fi و همراه)

| منبع | Wi-Fi | دادهٔ همراه | ترکیبی (فقط اگر اندروید بدهد) |
|---|---:|---:|---:|
| تنظیمات → App data usage | | | |
| `dumpsys netstats` (UID برنامه) | | | |

**ج) دفتر** (خروجی تحلیلگر)

| کمیت | مقدار |
|---|---:|
| `encodedBodyBytes` (جمع callها) | |
| `decodedBodyBytes` (جمع callها) | |
| تعداد callها | |
| تعداد operationها | |
| جمع `value` شمارنده‌ها | |
| ترافیک با origin تهی (call/بایت) | |
| `UNREAD` / `ABSENT` / `EMPTY` / `READ` / `UNKNOWN` | |
| `SUCCESS` / `HTTP_ERROR` / `IO_FAILURE` / `CANCELLED` | |
| حفرهٔ `seq` (رکورد از دست‌رفته) | |
| خط خراب / نسخهٔ ناشناخته / تکراری | |
| بایت/ساعت، بایت/روز، بایت/رکورد | |

**د) ترافیک به تفکیک origin** — جدول بخش ۳ خروجی تحلیلگر.
**ه) شمارنده‌ها به تفکیک نام و origin** — جدول بخش ۶ خروجی تحلیلگر.
**و) تفاوت با اندروید** — عدد اندروید، عدد encoded، تفاوت، و توضیح اینکه تفاوت چه چیزهایی را در خود دارد.

---

## ۱۰) اگر استخراج ممکن نبود

راه‌حل‌ها به ترتیب کم‌ریسک:

1. **build دیباگ** + `run-as` (همین سند؛ هیچ تغییر کدی لازم ندارد) — روش توصیه‌شده.
2. دستگاه **root‌شده** یا **emulator با اسنپ‌شات** برای آزمون دقت (نه برای باتری).
3. **شمارنده‌های حافظه‌ای:** با receiver فقط‌دیباگِ بخش ۴-ب (پیاده‌سازی و آزمون واحد شده؛ در APK انتشار
   وجود ندارد و شبکه‌ای نمی‌فرستد). برای *شاردها* روی build انتشار هیچ مسیر بی‌کدی وجود ندارد و لازم هم نیست:
   آزمون میدانی با build دیباگ اجرا می‌شود.

---

## ۱۱) خارج از دامنه

بهینه‌سازی مصرف، تغییر provider/فرکانس/WorkManager/کش، داشبورد/نمودار/گزارش ماهانه، تغییر UI تولیدی،
analytics یا telemetry از راه دور، تغییر شناسه/امضا/live-config/سیاست انتشار. S3 فقط اندازه‌گیری و داوری است.
