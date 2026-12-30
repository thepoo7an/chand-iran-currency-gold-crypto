# Nerkhnama Privacy Policy

**Last updated:** 30 December 2026 (9 Dey 1405) • **Applies to:** version 1.9.0 and later
**فارسی:** [`PRIVACY.md`](PRIVACY.md)

---

## One line

Nerkhnama **collects no personal data, stores none on any server, and sends none**. No account, no
analytics, no ads, no crash reporting, and no backend operated by us. Everything the app knows about
you stays **on your own device**.

This document states plainly what stays on the device, what leaves it, and how to delete all of it.

---

## 1) What we never collect

| Category | Status |
| :--- | :--- |
| Account, email, phone number | ❌ never requested |
| Advertising ID, device fingerprint | ❌ never read |
| Analytics, user behaviour, in-app tracking | ❌ none — no analytics or Firebase SDK in the dependency set |
| Automatic remote crash reporting (Crashlytics, ACRA, …) | ❌ none; the text of the last crash stays on the device only — see §2 |
| Location, contacts, camera, shared storage, phone | ❌ never requested |
| Selling or sharing data with third parties | ❌ there is no data to sell |

You can audit this yourself in [`gradle/libs.versions.toml`](gradle/libs.versions.toml); CI runs
security scanning on exactly these dependencies.

## 2) What stays on your device (and why)

All of the following lives in the app's own local storage (Jetpack DataStore and the app-private
`files/` directory) and is never transmitted:

- **Display preferences:** theme (including AMOLED), language (Persian/English), Persian digits,
  grid layout, hiding categories without prices.
- **Personalisation:** pinned assets, watchlist, comparison selection, widget hero asset, widget
  opacity and size.
- **Price alerts and quiet hours:** thresholds you set yourself.
- **Portfolio (optional):** the asset, quantity and average buy price you enter. This is sensitive
  financial information and it **stays on the device only** (it is also kept out of Google cloud backup, see section 4); it is used to compute profit/loss and
  to evaluate cost-basis alerts. The "hide balances" switch changes display only.
- **Price cache:** last received prices, price samples (`price_samples.json`), cross-source spread
  samples, and a lightweight history so the app shows something offline and can draw charts.
- **Traffic ledger:** request counts per host and route so you can see the app's own network usage.
  It stores **no full URL, no query string, no headers, no cookies, no tokens, no request/response
  body and no account information** (see [`docs/traffic-ledger.md`](docs/traffic-ledger.md)).
- **The last crash report** (only if the app has actually crashed): app version, distribution flavor,
  Android API level, UTC time, thread name and the exception text — in
  `noBackupFilesDir/crash-reports/last-crash.txt`. It carries no device model or manufacturer, no
  `FINGERPRINT`, no install ID, no header, cookie or token, no portfolio, no settings and no user file;
  URLs and e-mail addresses inside the exception text are masked as `<url>` and `<email>`. It is
  excluded from Android backup and it only goes anywhere if you copy it yourself. One caveat, stated
  plainly: the exception text is written by the code or library that failed, so a value it was working
  with (a rate, a fragment of a server response) can appear in that message — which is why the report is
  shown to you in Settings before anything happens to it.
  Details: [`docs/crash-reports.md`](docs/crash-reports.md).
- **Signed live configuration** and the ID of the last dismissed notice, so the same notice is not
  shown twice.

## 3) What leaves the device

Only **HTTPS requests to fetch prices and configuration**. The app connects directly to the source
that publishes each price; there is no proxy or middle service of ours:

| Destination | Purpose | What is sent |
| :--- | :--- | :--- |
| `api.wallex.ir`, `api.bitpin.ir`, `apiv2.nobitex.ir` | Live FX and crypto prices from Iranian exchanges | a public price request only |
| `api.tgju.org`, `call5.tgju.org` | Gold, coin, oil | a public price request only |
| `cdn.jsdelivr.net`, `raw.githubusercontent.com` | Global FX rates and the signed live configuration | a file download only |
| `{date}.currency-api.pages.dev` | Fallback source for global rates | a file download only |
| `api.github.com` / allowlisted GitHub domains | **`github` flavour only**: update check and APK download | a public release request |

The technical fact we do not hide: like any internet client, the server you connect to sees your IP
address and standard protocol information such as `User-Agent`. The app cannot remove that, and
those servers' own privacy policies govern it. What the app does **not** do is send a device ID, an
install ID, location, email or any app content to those servers.

The store flavour (`store`) has no update check and no APK download; updates come from the store
itself.

## 4) Android backup

The app allows Android backup so that your **settings** come back after a reinstall or on a new phone.
Android picks whole files, not individual values, so the app keeps two separate files:

| What | File | Google cloud backup | Direct phone-to-phone transfer |
| --- | --- | --- | --- |
| Settings: theme, language, digits, pins, watchlist, comparison, widget options, price alerts, quiet hours | `datastore/chand_prefs.preferences_pb` | Yes | Yes |
| **Portfolio:** assets, quantities, average buy prices | `datastore/chand_portfolio.preferences_pb` | **No, never** | Yes (Android 9 and later) |
| Price cache, samples, history, update downloads | various | No | No |

Your portfolio is sensitive financial information, so it is **never** sent to cloud backup. A direct
transfer (cable or local Wi-Fi from your old phone to the new one, no server in between) does carry it,
on Android 12+ and, on Android 9–11, only when the system marks the transfer as device-to-device. On
Android 7–8.1 the system cannot tell those two apart, so the portfolio is left out of both there. To
move a portfolio anywhere else, use the in-app **JSON/CSV export** (section 7), which only goes where
you send it. Builds up to 1.10.0 kept the portfolio in the settings file, which cloud backup did
include; the first launch of a newer build moves it into its own file and removes it from the
settings file, so the next cloud backup no longer contains it (the rules are in
[`data_extraction_rules.xml`](app/src/main/res/xml/data_extraction_rules.xml),
[`backup_rules.xml`](app/src/main/res/xml/backup_rules.xml) and
[`xml-v28/backup_rules.xml`](app/src/main/res/xml-v28/backup_rules.xml)).

That backup is performed by the operating system: if you enabled backup on your device/Google
account, the copy goes to **your** account, not to us. Disabling Android backup means no app data is
copied at all.

## 5) Notifications

Price alerts and notifications are produced **entirely locally**: the app fetches the rate, evaluates
your condition and posts the notification itself. There is no push service — no FCM, no Firebase
Cloud Messaging, no third-party notification provider. `POST_NOTIFICATIONS` (Android 13+) is only
requested with your consent; if you decline, the app still shows prices and simply posts no
notifications.

## 6) App permissions

| Permission | Why |
| :--- | :--- |
| `INTERNET` | fetch prices and the signed live configuration; update check in the `github` flavour only |
| `ACCESS_NETWORK_STATE` | detect connectivity for widget refresh and data saving |
| `POST_NOTIFICATIONS` | price alerts (optional, with your consent) |
| `REQUEST_INSTALL_PACKAGES` | install the downloaded update — **`github` flavour only**; the store flavour does not request it |
| `WAKE_LOCK` | keep the CPU awake only while the scheduled price-alert check runs |
| `RECEIVE_BOOT_COMPLETED` | re-schedule those checks after the phone boots |
| `FOREGROUND_SERVICE` | run the same check as a foreground service when the system decides it must |

The last three are not declared by the app: **WorkManager** (`androidx.work`) merges them into the
manifest so price-alert checks and widget refreshes survive a reboot. None of them is a "dangerous"
permission, none of them reaches location, contacts, storage, camera or telephony, and the app uses
them for nothing else. Nothing else is requested. Details in [`SECURITY.md`](SECURITY.md).

## 7) Sharing an image or a file

When you tap "share price image" or "share the traffic report", the app writes the file into **its
own `cache` directory** and grants a one-off read permission for that single file to the app you
picked. Nothing is ever sent automatically, and the destination is your choice. Android may clear
that cache directory whenever it needs space.

Exporting settings or the portfolio (JSON/CSV) also happens only when you ask for it, and the file
only goes where you send it.

## 8) Children

The app collects no data from anyone of any age, and its content is market pricing. The
"children's privacy" problem that applies to data-driven apps does not arise here.

## 9) Control and deletion

- **Delete everything:** Android Settings → Apps → Nerkhnama → **Clear data** (or uninstall). Since
  no data exists on any server of ours, nothing remains to delete afterwards.
- **Delete the backup:** if you enabled Android backup, the copy sits in your own account and is
  removed from that account's backup settings.
- **Delete a single part:** portfolio, alerts, pins, history and the **last crash report** (Settings →
  "Delete") can each be cleared inside the app.

## 10) Changes to this policy

If the app ever gains a feature that conflicts with this document (for example sending data to a
server of ours), this file and [`PRIVACY.md`](PRIVACY.md) are updated **before** that release and the
date at the top changes. The full history lives in [`CHANGELOG.md`](CHANGELOG.md) and in this
repository's git history.

## 11) Contact

- Questions about this policy: [open an issue](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/issues/new/choose)
- Security problems: **never a public issue** — use
  [Security Advisories](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/security/advisories/new)
  (see [`SECURITY.md`](SECURITY.md)).

---

### Using this in a store listing

For Cafe Bazaar and Myket, both files can serve as the "privacy policy" entry. Stable URLs:

```
https://github.com/thepoo7an/chand-iran-currency-gold-crypto/blob/main/PRIVACY.md
https://github.com/thepoo7an/chand-iran-currency-gold-crypto/blob/main/PRIVACY.en.md
```
