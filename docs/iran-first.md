# Iran first: network hosts and how the app behaves on an Iranian IP

Goal: a user in Iran sees current prices **without a VPN**. Every **price** of USD, gold, coins, Brent and
crypto comes from an Iranian exchange (`Wallex`, `Bitpin`, `Nobitex`). The one exception (owner decision,
2026-12-06) is the **daily USD cross rate of the other fiats** (EUR, AED, GBP, …), which have no Iranian
source: they are derived as `USD (Toman) ÷ units-per-USD` from a foreign reference chosen because it does
not filter or refuse Iranian IPs (see "Fiat cross rates" below). The other foreign hosts are GitHub/jsDelivr
for the signed live config and the in-app updater. Every foreign host fails fast.

Audit date: 2026-12-05. "Unverified" means no measurement from inside Iran was found; nothing in this table
was measured from an Iranian IP by this project yet (the observations below come from a non-Iranian IP).

## Every host the app contacts

| Host | Used for | Iran status (source) |
|---|---|---|
| `api.wallex.ir` | Wallex quotes (USDT/Toman, crypto Toman + USDT), 24h sparklines, crypto charts (first choice) | Iranian exchange. |
| `api.bitpin.ir` | Bitpin tickers, PAXG candles (gold-token quote) | Iranian exchange. |
| `apiv2.nobitex.ir` | Nobitex `/market/stats` (crypto, PAXG/XAUT, and USDT/Toman), UDF history; `/v3/orderbook` is no longer called by the live refresh | Iranian exchange. `api.nobitex.ir` (old v2 host) answered **403** to a non-Iranian IP on 2026-12-03 while `apiv2` answered 200. |
| `cdn.jsdelivr.net` | Live-config mirror; **primary mirror of the daily fiat cross rates** (`/npm/@fawazahmed0/currency-api@{date}/v1/currencies/usd.min.json`) | OONI, probe_cc=IR, 2026-09-01..2026-12-05: 493 measurements, 477 OK, 14 anomalies, **0 confirmed blocks** (`api.ooni.io/api/v1/aggregation?probe_cc=IR&domain=cdn.jsdelivr.net`). Multi-CDN (Fastly / Cloudflare answered from the sandbox). Blocked in China and Egypt at times: https://stackoverflow.com/questions/76543640. |
| `latest.currency-api.pages.dev`, `<yyyy-mm-dd>.currency-api.pages.dev` | **Fallback mirror of the daily fiat cross rates** (Cloudflare Pages, the dataset author's documented fallback) | Not in OONI's test lists (no Iranian measurement). Cloudflare (AS13335) does not geo-block Iranian visitors of free sites. |
| `raw.githubusercontent.com` | Live-config fallback URL | DNS poisoning then DPI since 2017 (https://github.com/pi0/github-is-blocked-in-iran); 2026 user reports conflict (raw reachable while release assets are not: https://github.com/ircfspace/teleMirror/issues/17). |
| `api.github.com` | Update check (Releases API) | Stayed reachable during the June 2025 shutdown (https://ntc.party/t/network-shutdown-in-iran-since-2025-06-18/17068); current status unverified. |
| `github.com` → `release-assets.githubusercontent.com` / `objects.githubusercontent.com` | APK and `chand-update-metadata.json` downloads | Reported filtered/inconsistent from Iran in 2026 (https://github.com/therealaleph/MasterHttpRelayVPN-RUST/issues/538, https://github.com/ircfspace/teleMirror/issues/17). |
| user-set live-config URL | Live config (optional) | Whatever host the user sets. |

## What the code does

- **Iranian exchanges only**: `Wallex`, `Bitpin`, and `Nobitex` are the only live price providers (`BinanceMarketService`, `CoinGeckoMarketService`, `FinancialApiService`, and `TgjuMarketService` were removed, and `OilApiService` uses `EMPTY_BATCH`). A unit test (`IranOnlyChartsTest`) fails the build if a foreign price host or removed provider appears in the app sources.
- **Catalog**: `TON` (no Iranian exchange trades it) and `WTI` (no Iranian live price) were removed. Free-market `USD` uses the consensus Tether rate from `Wallex`, `Bitpin`, and `Nobitex`; `XAU_OZ` uses domestic gold tokens (`PAXG`/`XAUT` on `Bitpin`/`Nobitex`) with `GOLD_18K`, `GOLD_24K`, and `GOLD_MESGHAL` derived from `XAU × USD`; the other fiats are derived from `USD` and the daily cross rate (below); physical coins and Brent preserve cached snapshots (`CACHED`) or show `UNAVAILABLE` without inventing prices.
- **Charts**: Crypto charts use `Wallex` candles, else `Bitpin`, else `Nobitex`, stamped at each bar's close. `USD` uses the same exchanges' USDT/TMN candles; a derived fiat uses those candles divided by the cross rate published for each candle's UTC day (1Y: weekly cross-rate samples), and a candle older than the first cross rate fetched is dropped. Other asset classes have no remote history provider; 24H series are built from prices this device recorded on live refreshes (`PriceSampleStore`).
- **Fast fail** (`IranFirstPolicy`): any remaining foreign host gets a 3 s connect and 4 s read/TLS-handshake
  timeout, and a connect-level failure is not retried within the call. The updater's GitHub hosts keep the
  updater's own timeouts.

## Fiat cross rates (owner exception, 2026-12-06)

- **What**: EUR, AED, GBP, KWD, TRY, CAD, CHF, CNY, AUD, JPY, SAR, IQD, AFN (and any live-config fiat with an
  `fxCode`) = `USD (Toman) ÷ units per USD`, per **one** unit (JPY and IQD included, as before). `USD` itself is
  untouched (USDT consensus of Wallex / Bitpin / Nobitex). Gold, coins, Brent and crypto never use these rates.
- **Source**: the CC0 `fawazahmed0/exchange-api` dataset: daily, ~340 currencies including AFN, IQD, KWD, SAR and
  AED, one dated file per day, no key, no rate limit. Primary `cdn.jsdelivr.net` (npm package), fallback
  `<date>.currency-api.pages.dev` (built from the GitHub repository on Cloudflare Pages).
- **Rejected**: Frankfurter / ECB (no AED, KWD, SAR, IQD, AFN); open.er-api.com (its terms forbid
  redistributing the data; single VPS host, no Iranian measurement); floatrates.com (no history API, unclear
  terms); `cbi.ir` (an Iranian host, but its WAF answered "Request Rejected" to every non-Iranian request, so the
  page format could not be verified and no parser was written).
- **Code**: `ForeignFxCrossRateService` (fetch, primary → fallback), `FiatCrossRates` (parsing, math, freshness,
  snapshot cache), `FiatPriceMapper.mapDerivedFiat`. Both mirrors are tracked foreign providers
  (`IranFirstPolicy.FOREIGN_PROVIDER_IDS`: short timeouts, no retry when unreachable, two-strike cooldown) and are
  the only foreign price hosts `IranOnlyChartsTest` allows, in that one file.
- **Cache**: a table is fetched at most every 3 h; the cross rate (and the previous day's) is stored in each
  derived row's candidate (`detail = fx=…`), so a new process or the widget worker reuses it without a request.
  When both mirrors fail, the stored rates are used up to 14 days old (a published day older than 3 days makes
  the row `DELAYED`); with no stored rate the row keeps its last cached price.
- **Labels**: source «محاسبه‌شده از دلار و نرخ جهانی» / "Derived: USD × global rate", marked as a calculated price,
  and the detail sheet says Tehran's cash market price may differ. The breakdown sheet shows the mirror, the
  raw `X/USD` rate and its published day.

## Still foreign

- **Live config**: jsDelivr and raw.githubusercontent.com (plus an optional user URL). The config is
  signed, so a running config can name mirrors in `endpoints.liveConfigMirrorUrls` (for example a copy
  on ArvanCloud or Liara object storage); they are tried before jsDelivr, every document is still
  signature-checked, and a mirror document older than the running config is skipped. None is configured yet.
- **Updates**: api.github.com plus GitHub's release-asset CDN. An Iranian mirror would need its host added
  to the updater's trusted hosts in a release build; the SHA-256 and signing-certificate checks would still
  protect the APK. Store builds (Bazaar/Myket) avoid the problem entirely.

## Measured 2026-12-04 (non-Iranian IP)

- `apiv2.nobitex.ir/v3/orderbook/USDTIRT` and `/market/udf/history?symbol=USDTIRT` answered **403** (ArvanCloud)
  while `BTCIRT`/`ETHIRT` and `/market/stats` answered 200, so the live refresh takes Nobitex USDT from
  `/market/stats`. From inside Iran: unverified.
- Response times from the sandbox: Nobitex stats 0.9 s, Wallex UDF 0.9 s, Bitpin tickers 1.6 s (174 KB / 35 KB), Wallex markets 2.0 s (444 KB / 56 KB).
