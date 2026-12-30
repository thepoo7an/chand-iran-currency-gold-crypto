<!-- owner-protected:header:start -->
<!-- Logo, title, tagline and badges are owner-protected: change them only with @thepoo7an's approval. -->
<div align="center">

<img src="docs/store-listing/icon-512.png" width="104" height="104" alt="Nerkhnama logo" />

# Nerkhnama (نرخ‌نما)

**Dollar, currency, gold, coin, crude oil and crypto rates in Toman — no ads, open source, and a clear source for every price**
<br/>
Built with **Kotlin**, **Jetpack Compose** and **Jetpack Glance** • Black **AMOLED** theme • **Jalali (Persian)** calendar • 7 widgets (home screen, lock screen and two full-width sizes)

[فارسی](README.md) • **English**

<p>
  <a href="https://github.com/thepoo7an/chand-iran-currency-gold-crypto/releases/latest">
    <img src="https://img.shields.io/github/v/release/thepoo7an/chand-iran-currency-gold-crypto?style=for-the-badge&color=10B981&label=Latest%20APK" alt="Latest Release" />
  </a>
  <a href="https://github.com/thepoo7an/chand-iran-currency-gold-crypto/releases">
    <img src="https://img.shields.io/github/downloads/thepoo7an/chand-iran-currency-gold-crypto/total?style=for-the-badge&color=3B82F6&label=Downloads" alt="Total Downloads" />
  </a>
  <a href="https://github.com/thepoo7an/chand-iran-currency-gold-crypto/stargazers">
    <img src="https://img.shields.io/github/stars/thepoo7an/chand-iran-currency-gold-crypto?style=for-the-badge&color=F59E0B&label=Stars" alt="GitHub Stars" />
  </a>
</p>

<p>
  <img src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024--36)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android API 24-36" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose%20%2B%20Glance-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin & Jetpack Compose" />
  <img src="https://img.shields.io/badge/Ads%20%26%20trackers-None-10B981?style=flat-square" alt="No ads, no trackers" />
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
<!-- owner-protected:header:end -->

[⬇️ Download APK](#download) • [🆕 Recent changes](#whats-new) • [📸 Screenshots](#screenshots) • [✨ Features](#features) • [🛡 Security & permissions](#security) • [🛠 Build from source](#build)

<br/>

<img src="docs/store-listing/feature-graphic-1-1280x720.png" width="100%" alt="Nerkhnama banner — currency, gold, coin and crypto rates" />

</div>

---

## Why Nerkhnama?

- **Free, open source and ad-free:** the project's dependencies contain no advertising SDK, analytics or store SDK.
- **Every price has a known source:** for each asset you can see which sources were accepted or rejected, when the source published the rate, and when the app received it.
- **Iran-first connectivity:** dollar, gold and crypto rates come from Iranian exchanges (`Wallex`, `Bitpin`, `Nobitex`), physical CBI coins come from `TGJU`, and daily FX cross rates use `jsDelivr` / Cloudflare Pages, so the app works reliably inside Iran without a VPN.
- **Cache first, then network:** the app and widgets render the last saved rate immediately, and only query the network in the background when it is older than 30 seconds.
- **Battery and data conscious:** Data Saver mode, 60-second background widget deduplication, and low-overhead animations avoid unnecessary radio and frame wakeups.
- **Verifiable and auditable:** live configs require an `ECDSA P-256` signature, the GitHub in-app updater verifies `SHA-256`, file size, `versionCode` and signer certificate, and you can inspect the app's own on-device network usage directly from Settings.

---

<a id="whats-new"></a>
## 🆕 Recent changes

The source version is recorded in [`version.txt`](version.txt); the download badge above links to the latest published APK.

- **Gold purchase calculator & sectioned Settings (`v1.10.0`):** accessible from the scale button in Converter (weight, 18K/24K karat, wage, profit, tax, quick weight chips, share bar, per-gram all-in cost, copy total & full invoice breakdown, persistent defaults across launches, stale-price warning), plus reorganized Settings with an About section linking to the repository.
- **Unified Persian numbers, crash reports & privacy (`v1.9.0`):** consistent Persian separators/scale suffixes (`٬`, `٫`, `هزار`/`میلیون`/`میلیارد`, `٪`), unit label under card prices, in-app privacy policy entry, local last-crash viewer/copy, explicit v2/v3 APK signature checks, `composeBom` `2026.12.00` + `compileSdk` `37.1`, and `Roborazzi` screenshot tests.
- **Comparable charts, a portfolio trend and a fuller backup (`v1.8.0`):** asset comparison trimmed to real overlapping timestamps with touch/drag scrubbing, local backup schema v2 (pins & quiet hours with preview and merge/replace), interactive offline 24H portfolio value trend (with asset coverage & collecting state), portfolio P&L alert shortcut, and removal of `Moshi`, `KSP`, and `Retrofit`.
- **P&L alerts & sample CSV export (`v1.7.3`):** added `PROFIT_LOSS_PERCENT` alerts against recorded average buy price, honest `WorkManager` check-recency disclosure, and `CSV` export of on-device price samples.
- **More useful network diagnostics (`v1.7.1`):** APK downloads are distinguished from update checks, `3xx` redirects are not counted as failures, and network failures are classified. The exported `ZIP` now also includes `calls.csv`.
- **Operator notices (`v1.7.0`):** new signed notices can arrive as local notifications without opening the app; no Firebase or separate notification server is used.
- **Portfolio and smarter alerts (`v1.6.0`):** a local portfolio with live valuation and three alert rule types (Toman thresholds, 24-hour percentage change, and USD/Tether spread) were added. Brent also gets a live quote from `TGJU`.

See [`CHANGELOG.md`](CHANGELOG.md) for the full history.

---

<a id="download"></a>
## ⬇️ Download and distribution flavors

Nerkhnama is built in two distribution flavors (product flavors). Both are the same app: the same `applicationId` (`ir.thepoo7an.chand`), the same signing key and the same `versionCode` scheme. Only one can be installed on a phone, and switching between them (with an equal or higher `versionCode`) keeps your data.

| Flavor | Published on | Updates |
| :--- | :--- | :--- |
| **`github`** (default) | [GitHub Releases](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/releases/latest) | Signed in-app updater: **Settings → Check for a new version** |
| **`store`** | Cafe Bazaar and Myket (uploaded manually) | Handled by the store; the in-app updater and `REQUEST_INSTALL_PACKAGES` are stripped |

All files attached to GitHub Releases are the `github` flavor; the `store` APK is not published on GitHub Releases and is instead built during the release run with the release key as the `nerkhnama-store-release` workflow artifact. See [`docs/store-distribution.md`](docs/store-distribution.md) for details.

| File in the Release | Best for |
| :--- | :--- |
| `Nerkhnama-arm64-v8a-release.apk` *(recommended)* | Most modern phones (64-bit ARM processor) |
| `Nerkhnama-armeabi-v7a-release.apk` | 32-bit ARM phones |
| `Nerkhnama-universal-release.apk` | When you don't know your phone's architecture |

> The in-app updater picks the file matching `Build.SUPPORTED_ABIS` automatically and falls back to `universal` if none matches.

> **File names after the rebrand:** newer releases use the `Nerkhnama-` prefix and older ones used `Chand-*`; the in-app updater accepts both. The package ID (`ir.thepoo7an.chand`), signing key, and metadata file name (`chand-update-metadata.json`) remain unchanged so existing installs update seamlessly.

---

<a id="screenshots"></a>
## 📸 Screenshots (`v1.5.0`)

The gallery below was captured from the **v1.5.0** UI and widgets in the black **AMOLED** theme. Up-to-date automated **Roborazzi** reference captures (Markets in dark & light themes, Settings, and the Gold Purchase Calculator) are maintained under [`app/src/test/screenshots/`](app/src/test/screenshots/):

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/store-listing/screenshots/01-market-bento-amoled.png" width="210" alt="Nerkhnama AMOLED Bento grid with daily Jalali header and quick settings button" />
      <br/>
      <b>Market Bento (AMOLED)</b>
      <br/>
      <sub>Tehran daily date, quick settings button, sparklines & spreads</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/store-listing/screenshots/02-asset-chart-jalali.png" width="210" alt="Interactive 24H USD history chart with stacked Tehran time and Jalali dates" />
      <br/>
      <b>Jalali History Charts</b>
      <br/>
      <sub>Line/bar charts across 24H, 7D, 1M & 1Y with stacked time/date ticks</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/store-listing/screenshots/03-source-breakdown.png" width="210" alt="Per-asset source breakdown with source timestamps and rejection reasons" />
      <br/>
      <b>Source Breakdown</b>
      <br/>
      <sub>Accepted & rejected sources, source vs fetch times, outage reasons</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/store-listing/screenshots/04-price-alerts.png" width="210" alt="Price threshold alerts checked in the background via WorkManager" />
      <br/>
      <b>Price Alerts</b>
      <br/>
      <sub>Upper/lower Toman bounds via WorkManager (15-min minimum; Android may defer)</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="25%">
      <img src="docs/store-listing/screenshots/05-currency-converter.png" width="210" alt="Quick currency, gold and crypto converter with 000 key" />
      <br/>
      <b>Quick Converter</b>
      <br/>
      <sub>Custom keypad with 000 key, presets and live multi-market equivalents</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/store-listing/screenshots/06-widgets-and-lockscreen.png" width="210" alt="Five translucent Glance home and lock screen widgets" />
      <br/>
      <b>5 Glass & Lock Widgets</b>
      <br/>
      <sub>2×2 single & crypto, 2×1 ticker, 4×2 sparkline watchlist, lock screen</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/store-listing/screenshots/07-settings-diagnostics.png" width="210" alt="Data saver settings and on-device network usage diagnostics" />
      <br/>
      <b>Data Saver & Diagnostics</b>
      <br/>
      <sub>Data Saver controls, local traffic ledger, ZIP export & verified wipe</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/store-listing/screenshots/08-share-price-card.png" width="210" alt="Offline 1080px RTL price card rendered for sharing" />
      <br/>
      <b>Shareable Price Card</b>
      <br/>
      <sub>Offline 1080 px RTL snapshot card ready for messaging apps</sub>
    </td>
  </tr>
</table>

<div align="center">
  <img src="docs/store-listing/feature-graphic-2-1280x720.png" width="100%" alt="Nerkhnama glass widgets and price alerts" />
</div>

---

<a id="features"></a>
## ✨ Features

### 📊 1. 31 assets in 4 categories
| Category | Count | Assets (symbol) | Unit and source |
| :--- | :---: | :--- | :--- |
| **Currencies** | **14** | US dollar (`USD`), euro (`EUR`), UAE dirham (`AED`), British pound (`GBP`), Kuwaiti dinar (`KWD`), Turkish lira (`TRY`), Canadian dollar (`CAD`), Swiss franc (`CHF`), Chinese yuan (`CNY`), Australian dollar (`AUD`), Japanese yen (`JPY`), Saudi riyal (`SAR`), Iraqi dinar (`IQD`), Afghan afghani (`AFN`) | Toman • Free-market dollar from the median Tether rate across Iranian exchanges (`Wallex`/`Bitpin`/`Nobitex`), falling back to the cached USD anchor or offline reference; other currencies are "Derived: USD × global rate" (`USD ÷ daily cross rate` from `fawazahmed0/exchange-api` via jsDelivr, Cloudflare Pages fallback, or cached snapshot) |
| **Gold and coins** | **9** | 18K gold (`GRAM`), 24K gold (`GRAM24`), mesghal (`MESGHAL`), Emami coin (`SEKE`), Bahar Azadi coin (`BAHAR`), half coin (`HALF`), quarter coin (`QUARTER`), gram coin (`GERAMI`), global ounce (`XAU`) | Toman • Global ounce (`XAU`) from domestic gold tokens on Iranian exchanges (`PAXG` or `XAUT` on `Bitpin`/`Nobitex`) × USD; 18K, 24K gold and mesghal derive from `XAU × USD`; physical CBI coins fetch **live Tehran coin board prices** from `TGJU` (one request per cycle, Rial → Toman), falling back to calculated `XAU × USD` estimates with intrinsic value and coin bubble stats when TGJU does not respond |
| **Crude oil** | **1** | Brent (`BRENT`) | US dollars per barrel (`USD/bbl`) • from `TGJU`: the `oil_brent` key of the same live board the coins use (one request for both; this row is **not** converted from Rials because it is already dollar-denominated), 24h change taken from the publisher, Toman figure only as an estimate from the live dollar, and a missed update keeps the stored price as `CACHED` (never `LIVE`), `UNAVAILABLE` when there is nothing stored (`WTI` and the OPEC basket are dated reference values on that board, not live quotes, so they stay out) |
| **Cryptocurrencies** | **7** | Tether (`USDT`, labelled `$1 peg`), Bitcoin (`BTC`), Ethereum (`ETH`), Solana (`SOL`), `BNB`, XRP (`XRP`), Dogecoin (`DOGE`) | Toman • from `Wallex`, `Bitpin` and `Nobitex` (Toman pairs; USD price from their USDT pairs). Toncoin was removed: no Iranian exchange lists it |

### 🔍 2. Sources, price spread and data freshness
- **Sources (Iran-First):** the dollar, gold and crypto come only from `Wallex`, `Bitpin` and `Nobitex`; physical CBI coins use `TGJU` (explicit owner exception for the Tehran coin market). Non-USD fiat currencies use daily global cross rates from jsDelivr with Cloudflare Pages fallback (both accessible from Iran per OONI measurements) and are clearly labelled `"Derived: USD × global rate"` (Tehran cash market rates may differ). See [`docs/iran-first.md`](docs/iran-first.md) and [`docs/provider-split.md`](docs/provider-split.md).
- **Consensus between sources:** with three or more sources, the median price is shown and outliers more than **3%** from the median are excluded. If two active sources disagree by more than 3% (or fewer than two agree), the primary source is shown with a `disputed` tag. The 3% threshold for fiat/crypto can be adjusted via signed live config.
- **Comparison badge on the card:** for `USD`, `USDT`, `EUR` and `GOLD_18K` (configurable in Settings), the Toman spread between active sources is displayed (e.g. `Bitpin +150 vs Wallex`) and highlighted above `0.5%`. Display-only; never mutates the price.
- **Per-asset source breakdown & outage reasons:** lists accepted and rejected candidates, **source published time**, **fetch time**, and exact failure or rejection reasons (timed out, blocked `HTTP 403/451`, 5xx, malformed, stale, large deviation). Blocked providers enter a 30-minute cooldown (10 minutes after 3 consecutive unreachable cycles); manual refresh bypasses cooldown once per minute.
- **Freshness indicator & gold unit check:** color-coded age (`<= 30m` normal, `> 30m` amber, `> 2h` red) across cards and widgets, plus a >20% `XAU × USD` unit-mismatch guard on gold/coin quotes.

### 📈 3. Charts and history
- **4 ranges and 2 modes:** `24H`, `7D`, `1M` and `1Y`, **line** or **bar**, with scrub tooltips, a header date-span readout (`۱۳–۱۴ آذر ۱۴۰۵`), and two-line stacked Tehran time + Jalali date X-axis labels on `24H`.
- **Crypto & fiat charts:** crypto and `USD` `24H` charts use `USDT/TMN` candles from `Wallex` → `Bitpin` → `Nobitex` fallback (stamped at bar close time); other fiats divide the dollar candles by each day's global cross rate.
- **Coin charts & device samples:** physical coins serve `TGJU` daily archive closes (17:00 Tehran) for `7D`/`1M`/`1Y`; `24H` series for coins (and fallback windows) come strictly from live observations saved on this device (`PriceSampleStore`, labelled `"This device"`). Nothing is interpolated or fabricated.
- **Unified 24H change & range high/low:** high/low reflect true recorded extremes (bar highs/lows), and `AssetChangePresentation` guarantees the card and sheet always agree on the 24H percentage while scrubbing shows `"change to this point"`.
- **Background resilience & `HistoryNormalizer`:** failed/cancelled reloads never erase a displayed chart; only reverting single-point spikes are pruned, `< 5` point series skip gap detection, and stale/insufficient sparklines stay hidden. `USD`/`USDT` sheets also track the local free-market dollar vs. Tether spread.

### 🔔 4. Price alerts (WorkManager)
- Four rule types per asset: upper/lower Toman thresholds, 24-hour percentage change, free-market USD vs. Tether spread, and profit/loss vs. average buy price; rules are stored locally (`DataStore`).
- Periodic `WorkManager` checks while online (minimum interval **15 minutes**; Android may defer runs for Doze or battery saving, and Data Saver caps them at once per hour), plus after every successful foreground fetch. The alerts screen shows the age of the last real check.
- Hysteresis fires once per crossing for each rule; includes manual re-arm and a **test notification**.

### 🧩 5. Seven Jetpack Glance widgets
1. **Single rate (default `2×2`):** configurable hero asset in Settings with adaptive typography (`SizeMode.Exact` + `WidgetHeroMetrics` supporting `fontScale` up to `1.3` without clipping).
2. **`2×1` Ticker:** hero asset, `USDT`, and `GOLD_18K` (switches responsively when resized taller).
3. **Watchlist `4×2`:** pinned/favorite assets with daily change chips, inline mini sparklines, and freshness status.
4. **Crypto `2×2`:** `BTC`, `ETH` and `USDT`.
5. **Lock screen (transparent, Nothing OS-inspired):** dollar plus two other assets without background card; declares `keyguard` category on Android 12+ (`API 31+`) and falls back cleanly as a home widget on earlier versions.
6. **Full-width `5×1` row (five-column home screens):** three rates on one full-width strip. `minWidth` is 320dp (the Android formula for five cells) and `minResizeWidth` is explicit, so launchers that measure from `minWidth`/`minHeight` place it at the right width and keep it resizable.
7. **Full-width `5×2` panel (five-column home screens):** up to six assets across the whole screen width.

> **Samsung / One UI Home:** this launcher computes a widget's footprint from `minWidth`/`minHeight` in its own grid (usually 4 or 5 columns, depending on the model and the home screen settings) and often ignores `targetCellWidth`/`height`; without `minResizeWidth`/`height` it also sometimes offers no resize handle at all. That is why all seven widgets now declare an explicit resize floor and why the two full-width sizes exist. See [`docs/widgets.md`](docs/widgets.md).

> **Glass background & battery-friendly sync:** four home widgets support toggling glass translucency (`50%`, `70%` default, `85%`) or following Android 12+ Material You wallpaper colors in solid mode. Widgets refresh via `NetworkCallback` on connectivity return and 15-minute `WorkManager` with a 60-second minimum sync gap across widget receivers.

### 🎨 6. Appearance, converter and sharing
- **Tehran daily header & quick Settings:** daily Jalali date header with weekday/year subtitle and a standalone circular Settings button at the top corner of both Market and Converter screens.
- **3 themes & 2 layouts:** pure **AMOLED** black (default), Dark and Light; 2-column Bento grid or compact list, pinning and search.
- **Converter:** numeric keypad with `000` key, quick presets, and instant multi-market equivalents (`USD`, `EUR`, `GRAM`, `BTC` etc.).
- **Independent language & numerals:** RTL Persian or LTR English paired independently with Persian (`۱۲۳`) or Latin (`123`) digits.
- **Data saver mode:** Off, Automatic (default on metered networks or Android Data Saver) or Always — throttles background syncs to once per hour and loads `1M`/`1Y` charts on demand.
- **Offline price card sharing:** renders an honest 1080 px themed PNG card (`ShareImageFileProvider`) with Jalali timestamp, source labels, freshness warnings, and derived tags.
- **Personal portfolio:** on-device holdings, live valuation, category allocation, and combined 24-hour change.
- **Support-the-project card:** hidden by default and opt-in from Settings.

### 📡 7. Diagnostics & Network Usage
At the bottom of **Settings → Diagnostics & network usage**, you can audit the app's own network activity on-device:
- **Strictly local ledger (`TrafficLedger`):** logs host, path (no query string), separate compressed/decoded byte counts, latency, HTTP status, attempt count, origin, operation ID and failure family in private `JSONL` shards (capped at **7 days** and **32 MiB**). `3xx` redirects are successful; only `4xx/5xx` responses count as HTTP errors.
- **Never recorded or exported:** full URLs with query strings, headers (`Authorization`), cookies, tokens, API keys, request/response bodies, or account data are never captured anywhere.
- **User-initiated ZIP report & verified wipe:** **Build report & share** packages `manifest.json`, `traffic-ledger.jsonl` (capped at 8 MiB), `calls.csv`, `traffic-stats.json`, `summary.json` and `README.txt` and shares only to the target app you pick via Android's share sheet (`TrafficReportFileProvider`) — nothing is ever uploaded automatically. **Delete local data** verifies complete deletion of shards and exported archives. See [`docs/traffic-ledger.md`](docs/traffic-ledger.md) and [`docs/traffic-ledger-report.md`](docs/traffic-ledger-report.md).

---

<a id="security"></a>
## 🛡 Security, privacy and permissions

Nerkhnama has zero access to location, camera, contacts, shared storage or telephony. Manifest permissions across flavors:

| Permission | `github` | `store` | Purpose |
| :--- | :---: | :---: | :--- |
| `INTERNET` | ✅ | ✅ | Fetching market quotes and live config; checking updates in `github` flavor |
| `ACCESS_NETWORK_STATE` | ✅ | ✅ | Connectivity restoration widget syncs, metered detection (Data Saver) and offline guard |
| `POST_NOTIFICATIONS` *(Android 13+)* | ✅ | ✅ | Price alert notifications (user-requested at runtime) |
| `REQUEST_INSTALL_PACKAGES` | ✅ | — | Installing verified update APKs from Settings |
| `WAKE_LOCK` | ✅ | ✅ | Keeping the CPU awake only while the scheduled price-alert check runs |
| `RECEIVE_BOOT_COMPLETED` | ✅ | ✅ | Re-scheduling those checks after the phone boots |
| `FOREGROUND_SERVICE` | ✅ | ✅ | Running the same check as a foreground service when the system requires it |

The last three are not declared by the app: **WorkManager** (`androidx.work`) merges them into the manifest so price-alert checks survive a reboot. None of them is a dangerous permission and none reaches personal data.

In the `store` flavor, `REQUEST_INSTALL_PACKAGES` and the updater's `FileProvider` are stripped in [`app/src/store/AndroidManifest.xml`](app/src/store/AndroidManifest.xml), and CI verifies every build against this rule. Both flavors share two unexported, zero-permission `FileProvider`s: `ShareImageFileProvider` (`cache/share/` only) and `TrafficReportFileProvider` (`cache/traffic-reports/` only).

### Security & CI verification layers
- **Signed live config (`chand-live-config.json`):** `ECDSA P-256` signature and expiry verification (fail-closed in release builds, which abort if trust keys are empty); non-HTTPS URLs and private IPs are rejected, and 3 consecutive failed refreshes auto-rollback to built-in defaults.
- **In-app updater (`github` flavor only):** enforces HTTPS on allowlisted GitHub domains, `SHA-256` + byte-length verification against `chand-update-metadata.json`, `packageName` + ascending `versionCode` checks, and `EXPECTED_RELEASE_CERT_SHA256` signer validation.
- **Automated repository security checks:** **CodeQL** (`.github/workflows/codeql.yml`), **Dependency Review** (`.github/workflows/dependency-review.yml`), and 6-hourly **Source Monitor** (`.github/workflows/source-monitor.yml`).

The full privacy policy — what stays on the device, what leaves it, and how to delete all of it — is in [`PRIVACY.en.md`](PRIVACY.en.md). Security details: [`SECURITY.md`](SECURITY.md) and [`docs/live-config.md`](docs/live-config.md).

---

<a id="build"></a>
## 🛠 Build from source

### Requirements
- **JDK 21** (Temurin / OpenJDK)
- **Android SDK** (`compileSdk 37`, i.e. API 37.1, `minSdk 24`, `targetSdk 36`)
- Included Gradle Wrapper (`./gradlew`, Gradle 9.9.4); no system Gradle install needed.

### Commands
```bash
# Unit and Robolectric tests
./gradlew :app:testGithubDebugUnitTest

# Debug APKs (github is the Android Studio default)
./gradlew :app:assembleGithubDebug
./gradlew :app:assembleStoreDebug

# Release APKs split by ABI (github flavor)
KEYSTORE_PATH=/path/to/your-upload-key.jks \
STORE_PASSWORD=your_store_password \
KEY_PASSWORD=your_key_password \
CERT_SHA256="REPLACE_WITH_64_HEX_CHAR_CERT_FINGERPRINT" \
./gradlew :app:assembleGithubRelease -PenableAbiSplits=true

# Single store APK for Cafe Bazaar and Myket (same signing credentials)
KEYSTORE_PATH=/path/to/your-upload-key.jks \
STORE_PASSWORD=your_store_password \
KEY_PASSWORD=your_key_password \
CERT_SHA256="REPLACE_WITH_64_HEX_CHAR_CERT_FINGERPRINT" \
./gradlew :app:assembleStoreRelease -PversionCode=123
```

Replace the sample passwords, certificate fingerprint and `versionCode` with your own values. `versionCode` must be an integer and must be higher than the installed build when upgrading it.

### Versioning
- **versionName** tracks semver in [`version.txt`](version.txt). Local builds and CI read it (`-PversionName=...` overrides); `scripts/compute-version.sh` validates strict semver.
- **versionCode** in CI is derived from run number + `VERSION_CODE_OFFSET` and is Android's signal for which build is newer; `versionName` comes from `version.txt`. Manual releases from a branch use a `build-<run>` tag, while a `v*` tag must match the version in the file. Local builds default to `1` (`-PversionCode=...` overrides).
- **Before any public release, bump `version.txt`** on `main`. A `v*` tag must match `version.txt`, and user-facing release notes are pulled from `docs/release-highlights/<version>.md`.

### Optional build properties
- `LIVE_CONFIG_PUBLIC_KEYS` / `-PliveConfigPublicKeys=...` — overrides `gradle/live-config-keys.properties` for forks.

### Publish policy
Publishing to GitHub Releases is **manual and explicit** (`scripts/resolve-publish-policy.sh`, verified by `scripts/test-publish-policy.sh` in CI). Only `github` APKs are published to GitHub Releases; the release workflow also builds, checks, signs and uploads the store flavor as the `nerkhnama-store-release` workflow artifact.

| Event | Outcome |
|---|---|
| Push to any branch (including `main`/`master`) or PR | **Build only**: APKs and metadata saved as workflow artifacts; nothing published |
| Push of a `v*` tag | **Official release** |
| Manual workflow dispatch with `publish=true` & `channel=official` (`main`/`master` or `v*`) | **Official release** |
| Manual workflow dispatch with `publish=true` & `channel=prerelease` (`main`/`master` or `v*`) | **Signed pre-release**: same key and pinned fingerprint as an official release, published with `prerelease: true` under `rc-build-<run>` and deliberately without `chand-update-metadata.json`, so `releases/latest` and the in-app updater never offer it. `version.txt` must carry a pre-release suffix (for example `1.8.0-rc.1`) or the run is refused. |
| Manual workflow dispatch with `publish=true` & `channel=test` | **Test pre-release** with ephemeral key (`test-build-<run>`) |

Official release requirements (hard-checked before publishing):
- Signing secrets (`KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`) and 64-char hex `CERT_SHA256`
- Green unit/Robolectric tests, `zipalign` verification, flavor install-permission verification, signer fingerprint verification, and ascending `versionCode` guard against the latest release

> **For forks:** `app/build.gradle.kts` bakes `CERT_SHA256` into `EXPECTED_RELEASE_CERT_SHA256`. Set it to your own certificate fingerprint when building your fork so your updater accepts your builds.

### Tech stack
- **Language & concurrency:** Kotlin, Coroutines, StateFlow
- **UI & widgets:** Jetpack Compose, Material 3, Navigation Compose (type-safe routes), Jetpack Glance
- **Networking & serialization:** OkHttp, Kotlinx Serialization
- **Storage & background work:** Jetpack DataStore Preferences (`chand_prefs` & `chand_market_cache`), WorkManager, local `JSONL` traffic ledger
- **Testing & CI:** JUnit 4, Robolectric, Compose UI Test, GitHub Actions (`ci.yml`, `release-apk.yml`, `codeql.yml`, `dependency-review.yml`, `source-monitor.yml`)

### Repository docs
- [`CHANGELOG.md`](CHANGELOG.md) — full release changelog
- [`SECURITY.md`](SECURITY.md) — security policy, automated scans and vulnerability reporting
- [`docs/live-config.md`](docs/live-config.md) — signed `ECDSA P-256` live config schema & rotation
- [`docs/provider-split.md`](docs/provider-split.md) — provider separation and HTTP failure contract
- [`docs/iran-first.md`](docs/iran-first.md) — VPN-free Iran-first network architecture & host audit
- [`docs/alerts.md`](docs/alerts.md) — four alert rule types, including P&L against average buy price
- [`docs/price-samples.md`](docs/price-samples.md) — on-device price samples, CSV export & offline portfolio trend
- [`docs/battery.md`](docs/battery.md) — background wakeup budget & widget sync optimizations
- [`docs/traffic-ledger.md`](docs/traffic-ledger.md) & [`docs/traffic-ledger-report.md`](docs/traffic-ledger-report.md) — on-device traffic ledger & ZIP report v3 spec
- [`docs/source-monitor.md`](docs/source-monitor.md) — automated 6-hourly source health monitor
- [`docs/store-distribution.md`](docs/store-distribution.md) — `github` vs `store` flavors & Cafe Bazaar/Myket workflow
- [`docs/store-listing/README.md`](docs/store-listing/README.md) — store listing copy, screenshots & policy checklist

---

## ⭐ Support and contributing

If **Nerkhnama** has been useful, [star the repository ⭐](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/stargazers) to help others discover it. Feedback is welcome in Persian or English.

- Report a bug or incorrect rate: [Open a bug report](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/issues/new?template=bug_report.md)
- Request an asset or feature: [Suggest an improvement](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/issues/new?template=feature_request.md)
- Share general feedback: [Send feedback](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/issues/new?template=feedback.md)
- Contributing code or docs: submit a tested Pull Request respecting the project's strict zero-ads, zero-trackers privacy principles — see [`CONTRIBUTING.md`](CONTRIBUTING.md)

---

🇮🇷 **فارسی:** نسخهٔ کامل مستندات فارسی در [`README.md`](README.md) قرار دارد.

<div align="center">
  <sub>Released under the <a href="LICENSE">MIT License</a> • Made with ❤️ for Iran's open-source community</sub>
</div>
