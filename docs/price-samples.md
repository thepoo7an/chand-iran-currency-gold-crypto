# Price samples and the CSV export

The app records the prices it actually saw, per asset, on the device — `PriceSampleStore`
(`app/src/main/java/ir/thepoo7an/chand/data/PriceSamples.kt`). They fill the hours of the 24-hour chart that the
provider's own history does not cover, and they are the only price history that is unambiguously *this device's
observations*.

## What is stored

- **One sample per asset per 5-minute bucket**, stamped with the **source's** observation time (an exchange's
  trade time), never the fetch time.
- **Nothing is interpolated or back-filled.** A gap in the chart is a gap in the data.
- **Only fresh, undisputed quotes** count: a sample served from the snapshot, a disputed price, or a missing
  source timestamp is not recorded.
- **26 hours of retention**, slightly longer than the 24-hour chart so its left edge is full.
- The store is a single small JSON file, written atomically (temp file, flush, rename) and never thrown on
  failure: a failed write leaves the previous file untouched.

## Exporting it

Settings → *Diagnostics & network usage* → **Share price samples (CSV)**:

- Writes `price-samples-<yyyyMMdd-HHmm>Z.csv` into `cache/traffic-reports/` — the only directory the
  diagnostics `FileProvider` exposes — and hands it to the system share sheet as `text/csv`.
- Columns: `assetId,timestampSec,utcTime,price`, sorted by asset id and then by time, so two exports of the same
  store are identical.
- **No rows, no file.** If nothing usable was recorded, the screen says so instead of sharing a header-only file.
- **Nothing leaves the device** unless a target is picked in the share sheet; there is no upload path.

The CSV contains no account data, no identifiers and no URLs — only asset ids, timestamps and prices.
