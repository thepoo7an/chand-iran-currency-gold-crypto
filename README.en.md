<div align="center">

<img src="docs/store-listing/icon-512.png" width="104" height="104" alt="Nerkhnama logo" />

# Nerkhnama (نرخ‌نما)

**Dollar, currency, gold, coin, crude oil and crypto rates in Toman — no ads, and a clear source for every price**
<br/>
Built with **Kotlin**, **Jetpack Compose** and **Jetpack Glance** • Black **AMOLED** theme • **Jalali (Persian)** calendar • 5 widgets (home screen and lock screen)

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
  <a href=".github/workflows/ci.yml">
    <img src=".github/workflows/ci.yml/badge.svg" alt="Android CI" />
  </a>
  <a href=".github/workflows/release-apk.yml">
    <img src=".github/workflows/release-apk.yml/badge.svg" alt="Release APKs" />
  </a>
</p>

[⬇️ Download APK](#download) • [📸 Screenshots](#screenshots) • [✨ Features](#features) • [🛡 Security & permissions](#security) • [🛠 Build from source](#build)

<br/>

<img src="docs/store-listing/feature-graphic-1-1280x720.png" width="100%" alt="Nerkhnama banner — currency, gold, coin and crypto rates" />

</div>

---

## Why Nerkhnama?

- **Free, open source and ad-free:** the project's dependencies contain no advertising SDK, analytics or app-store SDK.
- **Every price has a known source:** for each asset you can see which sources were accepted or rejected, when the source published the rate, and when the app received it.
- **Cache first, then network:** the app and widgets show the last saved rate immediately, and only query the sources again in the background when that rate is older than 30 seconds.
- **Verifiable:** the live config is checked against an `ECDSA P-256` signature, and the in-app updater (GitHub build only) installs only an APK whose `SHA-256` hash, size, `versionCode` and signing certificate are correct.

---

<a id="download"></a>
## ⬇️ Download and distribution flavors

Nerkhnama is built in two distribution flavors (product flavors). Both are the same app: the same `applicationId` (`ir.thepoo7an.chand`), the same signing key and the same `versionCode` scheme. So only one of them can be installed on a phone, and switching between them (with an equal or higher `versionCode`) keeps your data.

| Flavor | Published on | Updates |
| :--- | :--- | :--- |
| **`github`** (default) | [GitHub Releases](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/releases/latest) | Signed in-app updater: **Settings → Check for a new version** |
| **`store`** | Cafe Bazaar and Myket (uploaded manually) | Handled by the store; the in-app updater is turned off |

All files on GitHub Releases are the `github` flavor; the `store` APK is not published on GitHub Releases. How the store build is made and uploaded is described in [`docs/store-distribution.md`](docs/store-distribution.md).

| File in the Release | Best for |
| :--- | :--- |
| `Nerkhnama-arm64-v8a-release.apk` *(recommended)* | Most current phones (64-bit ARM processor) |
| `Nerkhnama-armeabi-v7a-release.apk` | 32-bit ARM phones |
| `Nerkhnama-universal-release.apk` | When you don't know your phone's architecture |

> The in-app updater picks the file matching the phone's architecture (`Build.SUPPORTED_ABIS`) on its own, and falls back to `universal` if it can't find one.

> **File names after the rebrand:** new releases are published with the `Nerkhnama-` prefix and older ones with `Chand-*`; the in-app updater accepts both prefixes. The package ID (`ir.thepoo7an.chand`) and the signing key were deliberately left unchanged so existing installs keep updating as always. The metadata file name (`chand-update-metadata.json`) is also part of the update protocol and was deliberately left unchanged.

---

<a id="screenshots"></a>
## 📸 Screenshots

The screenshots below were taken in the black **AMOLED** theme:

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/store-listing/screenshots/01-market-bento-amoled.png" width="240" alt="Nerkhnama main Bento AMOLED market view" />
      <br/>
      <b>Main market view (Bento)</b>
      <br/>
      <sub>Rate, sparkline, freshness indicator and source comparison</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/store-listing/screenshots/02-asset-chart-jalali.png" width="240" alt="Interactive history chart with the Jalali calendar" />
      <br/>
      <b>History chart with the Jalali calendar</b>
      <br/>
      <sub>Line or bar, over 24H, 7D, 1M and 1Y ranges</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/store-listing/screenshots/03-source-breakdown.png" width="240" alt="Market rate source details and source time" />
      <br/>
      <b>Per-asset source details</b>
      <br/>
      <sub>Source time separate from fetch time, and the reason each rate was rejected</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/store-listing/screenshots/04-price-alerts.png" width="240" alt="Managing price alerts in Nerkhnama" />
      <br/>
      <b>Price threshold alerts</b>
      <br/>
      <sub>Toman upper and lower bounds, checked automatically every 15 minutes in the background</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/store-listing/screenshots/05-currency-converter.png" width="240" alt="Currency, gold, coin and crypto converter" />
      <br/>
      <b>Currency, gold and crypto converter</b>
      <br/>
      <sub>Converts to Toman, with the equivalent in dollars, euros, 18K gold and bitcoin</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/store-listing/screenshots/06-widgets-and-lockscreen.png" width="240" alt="Home screen widgets and the transparent lock screen widget" />
      <br/>
      <b>5 widgets</b>
      <br/>
      <sub>2×2 single rate, 2×1, 4×2 watchlist, 2×2 crypto and a transparent lock screen widget</sub>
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
| **Currencies** | **14** | US dollar (`USD`), euro (`EUR`), UAE dirham (`AED`), British pound (`GBP`), Kuwaiti dinar (`KWD`), Turkish lira (`TRY`), Canadian dollar (`CAD`), Swiss franc (`CHF`), Chinese yuan (`CNY`), Australian dollar (`AUD`), Japanese yen (`JPY`), Saudi riyal (`SAR`), Iraqi dinar (`IQD`), Afghan afghani (`AFN`) | Toman • Free-market dollar from the median Tether rate across Iranian exchanges (`Wallex`/`Bitpin`/`Nobitex`), falling back to the cached USD anchor or offline reference; other currencies are "Derived: USD × global rate": the free-market dollar ÷ the currency's daily global cross rate (the `fawazahmed0/exchange-api` dataset from jsDelivr, Cloudflare Pages as fallback, then the last stored rate) |
| **Gold and coins** | **9** | 18K gold (`GRAM`), 24K gold (`GRAM24`), mesghal (`MESGHAL`), Emami coin (`SEKE`), Bahar Azadi coin (`BAHAR`), half coin (`HALF`), quarter coin (`QUARTER`), gram coin (`GERAMI`), global ounce (`XAU`) | Toman • Global ounce (`XAU`) from domestic gold tokens on Iranian exchanges (`PAXG` or `XAUT` on `Bitpin`/`Nobitex`) × USD; 18K, 24K gold and mesghal are derived from `XAU × USD`; physical coins keep any previously cached rate with live intrinsic value and bubble calculations, or show `UNAVAILABLE` when uncached |
| **Crude oil** | **1** | Brent (`BRENT`) | US dollars per barrel (`USD/bbl`); preserves a previously cached rate with a live Toman estimate when valid USD is present, otherwise `UNAVAILABLE` (no remaining Iranian exchange source publishes live Brent or WTI; WTI was removed) |
| **Cryptocurrencies** | **7** | Tether (`USDT`, labelled `$1 peg`), Bitcoin (`BTC`), Ethereum (`ETH`), Solana (`SOL`), `BNB`, XRP (`XRP`), Dogecoin (`DOGE`) | Toman • from `Wallex`, `Bitpin` and `Nobitex` (Toman pairs; dollar price from their USDT pairs). Toncoin was removed: no Iranian exchange trades it |

### 🔍 2. Sources, price spread and data freshness
- **Sources:** the dollar, gold, coins and crypto come only from `Wallex`, `Bitpin` and `Nobitex`. The one exception is the daily global cross rate of the other currencies (euro, dirham, pound, …), which have no Iranian source: it comes from jsDelivr, with Cloudflare Pages as fallback (OONI measurements show jsDelivr reachable from Iranian networks, and neither host refuses Iranian IPs), and those prices are labelled "Derived: USD × global rate" — Tehran's cash market may differ. GitHub/jsDelivr also serve the signed live config and the updater.
- **Consensus between sources:** with three or more sources, the median price is shown and sources more than **3%** away from the median are dropped. If exactly **two** sources are active and they are more than 3% away from their mean, the primary source's rate is shown and the asset is labelled `disputed`; the same label is applied when, out of three or more sources, fewer than two remain in agreement. The 3% threshold for currencies and crypto can be changed from the live config.
- **Comparison badge on the card:** for the dollar, Tether, euro and 18K gold (selectable in settings), the difference between two active sources is shown in Toman (for example `Bitpin +300 vs Wallex`), and the badge is highlighted when the difference is above `0.5%`. This badge is display-only and does not change the price.
- **Per-asset source details:** the list of accepted and rejected sources, the **source's published time**, the **fetch time** and the rejection reason (stale, invalid, large deviation, no data, source error).
- **Sources not answering right now:** the data sources sheet has a section showing failed sources with the reason (access denied `HTTP 403/451`, unreachable, timeout, server error, etc.) and the time of the last successful response. A source that denies access with `403/451` is set aside for up to **30 minutes**, and a source that is unreachable for three cycles in a row for 10 minutes; a manual refresh ignores this pause once for each waiting source (at most once a minute).
- **Freshness indicator:** data age is shown by color (`<= 30 minutes` normal, `> 30 minutes` amber, `> 2 hours` red) on cards and widgets.

### 📈 3. Charts and history
- **4 ranges and 2 modes:** `24H`, `7D`, `1M` and `1Y`, as **line** or **bar**, with touch on data points showing **Jalali** date and time.
- **Crypto charts:** `Wallex` candles, else `Nobitex`, each stamped at its bar's **close** time (the open bar at the fetch time).
- **Charts of the other currencies:** the USDT/TMN candles behind the dollar divided by each day's global cross rate; without cross rates no chart is drawn.
- **24H charts for other asset classes:** gold and coins have no remote history provider; 24H series are built from prices this phone itself observed on live refreshes (`PriceSampleStore`, labelled "This device"). Nothing is interpolated and no fake "now" point is added.
- **High / low:** the range high and low are the highest and lowest prices the source actually recorded (bar highs/lows), not the highest close.
- **Reliable after the background:** a failed, empty or cancelled reload never replaces a chart that was showing; the last good series stays until a good one arrives, and the open chart reloads when the app returns to the foreground.
- **Tehran clock and Jalali calendar:** every chart tooltip shows the Jalali date and Tehran time (`14 Azar 1405, 11:05`), whatever the phone's time zone.
- **Cleanup (`HistoryNormalizer`):** only single-point spikes that immediately revert are removed, and sustained market jumps are kept; gap detection is not run on series with fewer than 5 points. If data is stale or insufficient, the sparkline and percentage change are hidden so a misleading `0.0%` is not shown.
- **Free-market dollar vs. Tether spread:** the `USD` and `USDT` detail sheets have a section for the percentage spread between the free-market dollar and Tether. These samples are recorded **only on this phone**, from refreshes in which both rates were fresh, not `disputed`, and the dollar came from a non-exchange fiat source; until enough data has been collected, "Collecting data" is shown.

### 🔔 4. Price alerts (WorkManager)
- Set an upper and/or lower Toman bound for each asset; stored only on the phone (`DataStore`).
- Checked every **15 minutes** in the background (with internet; at most hourly while the data saver is active) and also after every successful rate fetch.
- Each crossing triggers only one notification (**hysteresis**), and the alert re-arms when the price returns inside the range; manual re-activation and a **test notification** are also available on the alerts screen.

### 🧩 5. Five Jetpack Glance widgets
1. **Single rate (default `2×2`):** the asset is chosen in settings (default: dollar), and the text size is calculated from the widget's actual size with `SizeMode.Exact`.
2. **`2×1`:** dollar, euro and 18K gold.
3. **Watchlist `4×2`:** three non-crypto assets from your favorites (excluding the dollar) with daily change and data age; if there are fewer than three, it is filled with the euro, pound, dirham, dollar or 18K gold.
4. **Crypto `2×2`:** `BTC`, `ETH` and `USDT`.
5. **Lock screen (transparent, inspired by Nothing OS):** the dollar plus two other assets, with no background. On Android 12 and up (`API 31+`) it is also declared with the `keyguard` category so lock screens that accept widgets can show it; on earlier versions it is a home screen widget only.

> **Glass background:** can be turned off for the four home screen widgets, and its opacity is `50%`, `70%` (default) or `85%`.

> **Widget updates:** widgets refresh when the internet connection comes back (`NetworkCallback`), and a periodic `WorkManager` job updates them every 15 minutes.

### 🎨 6. Appearance, converter and settings
- **3 themes:** black **AMOLED** (default), dark and light.
- **Two-column Bento view or compact list**, pinning assets, and search.
- **Auto-refresh** every 15, 30 or 60 seconds while the app is open, or manual only.
- **Converter:** numeric keypad with a `000` key, preset amounts, and equivalents in dollars, euros, 18K gold and bitcoin.
- **Language and digits set separately:** right-to-left Persian or left-to-right English, and Persian (`۱۲۳`) or Latin (`123`) digits.
- **Data saver:** Off, Automatic (default; on mobile data and other metered networks, or while Android's Data Saver is on) or Always. While saving, widgets and price alerts refresh at most once an hour in the background and 1M/1Y charts download only when you tap "Load chart"; a manual refresh always works.
- **Support-the-project card:** hidden by default and can be enabled from settings.
- **Share prices as an image:** a share button in the market header (pinned assets, or the listed ones when nothing is pinned, up to 8 rows) and in every asset's detail sheet renders a 1080 px price card on the phone, offline, for family groups: Jalali date and Tehran time, Toman price, 24h change, source and receive time of each price. A stale, delayed or cached price is never shared without its label and age, and derived currencies keep their "Derived: USD × global rate" label. The card follows the app theme.

---

<a id="security"></a>
## 🛡 Security, privacy and permissions

Nerkhnama has no access to location, camera, contacts, storage or phone. Manifest permissions in the two flavors:

| Permission | `github` | `store` | Used for |
| :--- | :---: | :---: | :--- |
| `INTERNET` | ✅ | ✅ | Fetching rates and the live config; in the `github` flavor, checking for a new version |
| `ACCESS_NETWORK_STATE` | ✅ | ✅ | Detecting when the internet comes back to refresh widgets, and avoiding pointless requests while offline |
| `POST_NOTIFICATIONS` *(Android 13+)* | ✅ | ✅ | Price alert notifications; the user is asked for permission |
| `REQUEST_INSTALL_PACKAGES` | ✅ | — | Installing an update APK from the app's settings |

In the `store` flavor, the `REQUEST_INSTALL_PACKAGES` permission and the updater's `FileProvider` are removed in [`app/src/store/AndroidManifest.xml`](app/src/store/AndroidManifest.xml), and CI checks on every run that the store APK does not have this permission and that the GitHub APK does. Both flavors have a separate share-only `FileProvider` for the price-card image (`ShareImageFileProvider`, `cache/share/` only), which needs no permission.

### Security layers
- **Signed live config (`chand-live-config.json`):** any change to source URLs or thresholds must be signed with an `ECDSA P-256` key and must not be expired; non-`https` URLs and private IPs are rejected, and after 3 consecutive failed refreshes the app falls back to the built-in config. Both flavors read this config.
- **In-app updater (`github` flavor only):** downloads only from allowed GitHub domains over HTTPS, mandatory matching of the `SHA-256` hash and file size against `chand-update-metadata.json`, checking the `packageName` and that the `versionCode` is higher, and matching the signing certificate fingerprint against `EXPECTED_RELEASE_CERT_SHA256`. An invalid file is deleted immediately.

More details in [`SECURITY.md`](SECURITY.md) and [`docs/live-config.md`](docs/live-config.md).

---

<a id="build"></a>
## 🛠 Build from source

### Requirements
- **JDK 21** (Temurin / OpenJDK)
- **Android SDK** (`compileSdk 36`, `minSdk 24`, `targetSdk 36`)
- The Gradle Wrapper in the repository (`./gradlew`, version 9.3.1); no separate Gradle install is needed.

### Commands
```bash
# Unit and Robolectric tests
./gradlew :app:testGithubDebugUnitTest

# Debug APK (github flavor, the Android Studio default)
./gradlew :app:assembleGithubDebug
./gradlew :app:assembleStoreDebug

# github-flavor release APKs split by architecture (universal + arm64-v8a + armeabi-v7a)
KEYSTORE_PATH=/path/to/your-upload-key.jks \
STORE_PASSWORD=your_store_password \
KEY_PASSWORD=your_key_password \
CERT_SHA256=<your_release_cert_sha256> \
./gradlew :app:assembleGithubRelease -PenableAbiSplits=true

# A single APK for Cafe Bazaar and Myket (same signing variables)
./gradlew :app:assembleStoreRelease -PversionCode=<versionCode>
```

### Versioning
- **versionName** is the semver in [`version.txt`](version.txt) (currently `1.1.0`). Local builds and CI both read it; `-PversionName=...` still overrides it. `scripts/compute-version.sh` fails the build if it is not a valid `MAJOR.MINOR.PATCH[-prerelease][+build]`.
- **versionCode** is computed in CI from the run number plus the `VERSION_CODE_OFFSET` repository variable; a release is tagged `build-<run>` (the run number). It always increases and is the only value Android, the stores and the in-app updater use to decide which build is newer; local builds default to `1` (`-PversionCode=...` to set it).
- **Before a user-facing release, bump `version.txt`** in a commit on `main`. A `v*` tag must match `version.txt` or the release job fails. Releases are titled `Nerkhnama v<versionName> (Build <versionCode>)`.

### Optional build properties
- `LIVE_CONFIG_PUBLIC_KEYS` / `-PliveConfigPublicKeys=...` — overrides the `gradle/live-config-keys.properties` trust store for forks.

### Publish policy
Publishing to GitHub Releases is **manual and explicit**, and no ordinary merge or push creates or overwrites a public release. Its logic lives in `scripts/resolve-publish-policy.sh` and is tested with `bash scripts/test-publish-policy.sh` (in CI on every PR). Only the `github` flavor is published.

| Event | Result |
|---|---|
| Push to a branch (including `main` / `master`) and any other event | **Build only**: the APKs and `chand-update-metadata.json` are stored as artifacts of that run (30 days) and nothing is published |
| Push of a `v*` tag | **Official release** |
| Run workflow with `publish=true` and `channel=official` (only from `main`/`master` or a `v*` tag) | **Official release** |
| Run workflow with `publish=true` and `channel=test` | **Test pre-release** with a temporary key (tag `test-build-<run>`) |

Requirements for an official release (if any one is missing, the job fails and nothing is published):
- All three signing secrets: `KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD` (no fallback to a temporary key)
- The repository variable `CERT_SHA256`: the SHA-256 fingerprint of the signing certificate, normalized to **64 lowercase hex characters**; if it is empty, malformed or mismatched, publishing stops
- Passing tests, the `zipalign` check, signer fingerprint matching, and the `versionCode`/signature guard against the latest release

> The `test` channel is only allowed when the signing secrets are not set; otherwise `channel=test` is rejected so that a public build is never made with a temporary key.

> **For forks:** `app/build.gradle.kts` embeds the `CERT_SHA256` value in the APK as `EXPECTED_RELEASE_CERT_SHA256`. In your own build, set it to your own certificate's fingerprint; otherwise the in-app updater will stop because of the signature mismatch.

### Tech stack
- **Language and concurrency:** Kotlin, Coroutines and StateFlow
- **UI and widgets:** Jetpack Compose, Material 3, Navigation Compose (type-safe routes), Jetpack Glance
- **Networking and serialization:** Retrofit, OkHttp, Moshi (KSP codegen), Kotlinx Serialization
- **Storage and background work:** Jetpack DataStore Preferences (`chand_prefs`), WorkManager
- **Testing and CI:** JUnit 4, Robolectric, Compose UI Test, GitHub Actions (`ci.yml` and `release-apk.yml`)

### Repository docs
- [`CHANGELOG.md`](CHANGELOG.md) — changelog
- [`SECURITY.md`](SECURITY.md) — security policy and vulnerability reporting
- [`docs/live-config.md`](docs/live-config.md) — live config structure and signing
- [`docs/provider-split.md`](docs/provider-split.md) — splitting of market data providers
- [`docs/store-distribution.md`](docs/store-distribution.md) — the `github` and `store` flavors and the Cafe Bazaar and Myket release process
- [`docs/store-listing/README.md`](docs/store-listing/README.md) — store listing text and images for Cafe Bazaar and Myket

---

## ⭐ Support and contributing

If **Nerkhnama** is useful to you, help others find it with a **star (⭐)**.

- Bug reports or currency/feature suggestions: **[Open an issue](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/issues/new/choose)**
- Contributing code or docs: a Pull Request with tests, following the project's privacy rules

<div align="center">
  <sub>Released under the <a href="LICENSE">MIT License</a> • Made with ❤️ for Iran's open-source community</sub>
</div>
