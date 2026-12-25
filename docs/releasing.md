# چک‌لیست انتشار / Release checklist

یک مسیر واحد از «تغییر آماده است» تا «کاربر نسخهٔ تازه را دارد». همهٔ مراحل با ابزارهای همین ریپو انجام
می‌شوند؛ هیچ‌کدام نیاز به کار دستی روی APK ندارد.

## ۰. قواعدی که همیشه برقرارند

- `versionCode` = شمارهٔ اجرای CI (+ `VERSION_CODE_OFFSET`)؛ `versionName` = semver داخل `version.txt`.
- تگ `v*` باید **دقیقاً** برابر `version.txt` باشد وگرنه اجرا شکست می‌خورد (`scripts/compute-version.sh`).
- نام نسخه باید مالک خودش باشد: یک `1.6.0` در بیرون نماند که بعداً نسخهٔ نهایی همان نام را بگیرد. برای
  کاندید از پسوند پیش‌انتشار استفاده کنید (`1.6.0-rc.1`).
- انتشار فقط از سه راه: push تگ `v*`، یا `workflow_dispatch` با `publish=true, channel=official`، یا
  `channel=prerelease`. push به `main` هیچ‌وقت منتشر نمی‌کند.

## ۱. آماده‌سازی (روی `main`، در یک PR)

- [ ] `version.txt` را بالا ببرید (`1.6.0` یا `1.6.0-rc.1`).
- [ ] `CHANGELOG.md`: بخش `## [<version>] - <تاریخ>` زیر `## [Unreleased]`.
- [ ] `docs/release-highlights/<version>.md` — خلاصهٔ دوزبانه؛ همین در بدنهٔ ریلیز می‌آید.
- [ ] برای انتشار رسمی: `docs/store-listing/whats-new-<version>-fa.md` و به‌روزرسانی توضیحات/اسکرین‌شات‌ها.
- [ ] اگر ویجت یا اندازهٔ ویجت تغییر کرده: `docs/widgets.md` و بخش ویجت‌های README.
- [ ] دروازه‌های محلی:

  ```bash
  bash scripts/test-publish-policy.sh
  bash scripts/test-compute-version.sh
  bash scripts/test-release-notes.sh
  bash scripts/test-live-config-signature.sh
  python3 scripts/analyze-traffic-ledger.py --self-test
  python3 -m pip install --break-system-packages pyyaml && python3 scripts/validate-workflows.py
  ```

- [ ] CI، CodeQL و (اگر بود) Dependency review روی همان کامیت سبز باشند.

## ۲. کاندید (اختیاری ولی توصیه‌شده برای تغییرات بزرگ)

- [ ] Actions → **Build & Release Android APKs** → Run workflow، روی `main`، با
      `publish=true` و `channel=prerelease`.
- [ ] نتیجه: یک ریلیز `rc-build-<run>` با `prerelease: true`، **بدون** `chand-update-metadata.json`.
      `releases/latest` و به‌روزرسان داخل برنامه آن را نمی‌بینند.
- [ ] روی دستگاه واقعی تست کنید: نصب روی نسخهٔ قبلی بدون حذف داده، هشدارهای ذخیره‌شده، هر ویجت که
      ساخته و تغییر اندازه داده می‌شود، اعلان‌ها، پروفایل/پرتفوی، بخش گزارش شبکه، بکاپ/ریاستور.
- [ ] فقط اگر تست قبول شد، مرحلهٔ ۳.

## ۳. انتشار رسمی

- [ ] مطمئن شوید `version.txt` نسخهٔ نهایی است (بدون پسوند پیش‌انتشار).
- [ ] `git tag v<version> && git push origin v<version>` — این تنها «درخواست انتشار» مستند است.
- [ ] در اجرا این مراحل باید `success` باشند: «Verify APK signatures and 4-byte alignment»،
      «Verify the store APK»، «Guard versionCode and signer continuity»، «Assert publish preconditions»،
      «Publish all 3 APKs to GitHub Release (Signed)».
- [ ] قاعدهٔ گارد: **بسته و امضا** روی هر بیلد امضاشده بررسی می‌شوند، ولی **`versionCode` باید بزرگ‌تر از
      آخرین نسخهٔ رسمی باشد** فقط وقتی همین اجرا منتشر می‌کند. یک اجرای `publish=false` روی `main` ممکن است
      زودتر از اجرای تگ شروع شود و شمارهٔ اجرای کمتری بگیرد؛ چنین اجرایی فقط یک `::notice::` می‌نویسد و
      قرمز نمی‌شود (منطق در `scripts/test-release-guard.sh` تست می‌شود).
- [ ] تأیید ریلیز: عنوان `Nerkhnama v<name> (Build <code>)`، سه APK + `chand-update-metadata.json`
      پیوست، `releases/latest` همان تگ (و صفحهٔ پیش‌انتشارها دست‌نخورده).

## ۴. آپلود در کافه‌بازار و مایکت

- [ ] `nerkhnama-store-release` را از **همان اجرای انتشار** بردارید، نه از push معمولی و نه از اجرای
      `channel=prerelease` (جدول در `docs/store-distribution.md`).
- [ ] versionCode داخل APK باید برابر versionCode ریلیز باشد (`aapt2 dump badging`).
- [ ] متن «تغییرات نسخه» را از `docs/store-listing/whats-new-<version>-fa.md` بردارید.
- [ ] هرگز اجازهٔ re-sign توسط فروشگاه را نپذیرید.

## ۵. پس از انتشار

- [ ] یک نصب تمیز و یک نصب روی نسخهٔ قبلی از همان APK عمومی.
- [ ] اگر چیزی خراب بود: ریلیز را حذف/جابه‌جا نکنید تا `releases/latest` به نسخهٔ بد اشاره نکند؛
      ابتدا یک نسخهٔ اصلاحی با versionCode بالاتر و تگ `v<next>` منتشر کنید. `chand-update-metadata.json`
      تنها قرارداد به‌روزرسانی است، پس اصلاح باید از همان مسیر برسد.
- [ ] خلاصهٔ ریلیز را در `CHANGELOG.md` بررسی کنید (بخش نسخه نباید خالی بماند).
