# Battery & request budget

این سند «بودجهٔ» نرخ‌نما را ثبت می‌کند: چه چیزی رادیو یا ساعت فریم را بیدار می‌کند، هر بیدارشدن چه هزینه‌ای
دارد، و کدام قاعده جلوی تکرار بی‌فایده را می‌گیرد. هر تغییر بعدی که این بودجه را بالا ببرد باید همین سند را
هم به‌روز کند.

## ۱) منابع بیدارشدن

| منبع | تناوب | کار | محافظ |
|---|---|---|---|
| حلقهٔ خودکار درون‌برنامه | `refreshIntervalSeconds` (کف `minAutoRefreshSeconds`) | یک چرخهٔ زنده | فقط بین `ON_RESUME` و `ON_PAUSE`؛ با رفتن اپ به پس‌زمینه یا خاموش‌شدن صفحه متوقف می‌شود؛ اولین تأخیر از `AutoRefreshPolicy` |
| `WidgetPeriodicSyncWorker` | `DataSaverPolicy.backgroundIntervalMinutes` (۱۵ دقیقه، ۶۰ با data saver) | یک چرخه + بازنقاشی ویجت‌ها | بدون ویجت فعال کار نمی‌کند؛ `NetworkType.CONNECTED`؛ backoff نمایی ۱۵ دقیقه؛ گارد فاصله + ترمز اسنپ‌شات (پایین) |
| `PriceAlertWorker` | همان تناوب؛ فقط اگر هشدار فعالی باشد | یک چرخه + ارزیابی هشدارها | `NetworkType.CONNECTED`؛ backoff نمایی ۱۵ دقیقه |
| `APPWIDGET_UPDATE` سیستم | دورهٔ خود provider، **به‌ازای هر provider** (۵ تای آن ثبت شده) | بازنقاشی Glance + درخواست سینک | گارد فاصلهٔ ۶۰ ثانیه + ترمز اسنپ‌شات |
| `WidgetConnectivityJobService` (JobScheduler ۷۴۰۱) | فقط پس از بازگشت اینترنت | سینک اجباری | یکی‌بارمصرف؛ بعد از موفقیت لغو می‌شود |
| `NetworkCallback` پیش‌فرض | گذار offline → online | سینک اجباری | فقط گذار واقعی، نه هر تغییر capability |

هیچ `WAKE_LOCK`، هیچ exact alarm و هیچ foreground service در manifest نیست؛ این را حفظ کنید.

## ۲) بودجهٔ یک چرخهٔ زنده

- **قیمت‌ها اول:** Wallex، Bitpin و Nobitex هر کدام تا `quotesDeadlineNanos` فرصت دارند؛ هر منبعی که دیر
  کند، کنار گذاشته می‌شود و رفرش بدون آن منتشر می‌شود (`asyncWithinBudget` / `awaitBy`).
- **ورودی‌های کند memo می‌شوند:** sparklineهای ۲۴ساعته از `LiveExtrasMemo` می‌آیند
  (`SPARKLINE_TTL_MILLIS`)، پس یک رفرش ۱۵–۳۰ ثانیه‌ای فقط منتظر قیمت‌ها می‌ماند؛ پاسخ خالی هرگز جای سری
  سالم را نمی‌گیرد (`keepLastGoodMillis`).
- **یک درخواست برای همهٔ نمادها** و **single-flight** روی GETهای یکسان (`InFlightRequestDeduplicator`).
- **data saver:** با فعال‌بودنش، رفرش پس‌زمینه روی شبکهٔ حجم‌دار تا وقتی قیمت‌ها از یک ساعت جوان‌ترند انجام
  نمی‌شود (`DataSaverPolicy.shouldSkipBackgroundRefresh`) و تناوب‌های دوره‌ای کشیده می‌شوند.

## ۳) گارد سینک ویجت (این تغییر)

`SnapshotPolicy.shouldRunWidgetSync` دو ترمز دارد:

1. `force = true` (دکمهٔ رفرش ویجت، افزودن ویجت، آپدیت APK، بازگشت اینترنت) هرگز ترمز نمی‌شود.
2. در غیر این صورت هم باید از آخرین سینک **موفق** حداقل `MIN_SYNC_GAP_MS` = ۶۰ ثانیه گذشته باشد، هم اسنپ‌شات
   از `SOFT_TTL_MS` = ۳۰ ثانیه قدیمی‌تر باشد.

قبلاً فاصله ۸ ثانیه بود و اصلاً به تازگی اسنپ‌شات نگاه نمی‌کرد، پس پنج زنگ هم‌زمانِ providerها (و هر تغییر
capability) می‌توانست یک چرخهٔ کامل چنددرخواستی را برای داده‌ای چند ثانیه‌ای تکرار کند. حالا تیکِ تکراری فقط
ویجت‌ها را از اسنپ‌شات بازنقاشی می‌کند و رادیو دست نمی‌خورد. `lastSyncElapsedMs` تنها با سینک واقعی شبکه جلو
می‌رود، پس یک بازنقاشی هرگز سینک بعدی را عقب نمی‌اندازد.

## ۴) انیمیشن (این تغییر)

دو دکوراسیون قبلاً بی‌پایان اجرا می‌شدند و ساعت فریم را هر ۱۶ms بیدار نگه می‌داشتند — در تمام مدتی که صفحه
روشن است، حتی وقتی چیزی برای دیدن نبود:

- **نقطهٔ «زنده»** → `rememberSteppedPulse`: یک تپش پله‌ای (۶۰۰ms محو، ۲.۴s سکون) به‌جای جاروب پیوسته.
- **اسپینر داک** → فقط وقتی `isRefreshing` است ساخته می‌شود؛ قبلاً همیشه می‌چرخید و فقط لحظهٔ رفرش دیده می‌شد.

هر دو از `MotionPolicy.systemAnimationsEnabled` تبعیت می‌کنند: با `ANIMATOR_DURATION_SCALE = 0`
(«حذف انیمیشن‌ها») مقدار ثابت رسم می‌شود و هیچ فریمی درخواست نمی‌شود.

## ۵) اندازه‌گیری روی دستگاه

```bash
# هزینهٔ کلی جلسه
adb shell dumpsys batterystats ir.thepoo7an.chand | head -60

# زنگ‌های ویجت و کارهای زمان‌بندی‌شده
adb shell dumpsys alarm | grep -i chand
adb shell dumpsys jobscheduler | grep -i -A3 chand

# اجرای دستی سینک اتصال (بدون انتظار)
adb shell cmd jobscheduler run -f ir.thepoo7an.chand 7401

# فریم‌های رندرترد؛ روی صفحهٔ بازار باید بین تپش‌ها خالی بماند
adb shell dumpsys gfxinfo ir.thepoo7an.chand framestats | head -20
```

معیار پذیرش این تغییر: در `dumpsys batterystats` بخش «Mobile radio active time» برای جلسهٔ ۱۰ دقیقه‌ای
بازار نباید با هر زنگ ویجت یک جهش کامل نشان بدهد، و روی صفحهٔ ثابت، تعداد فریم‌های رندرترد باید به حدود
۲۰٪ قبل برسد.
