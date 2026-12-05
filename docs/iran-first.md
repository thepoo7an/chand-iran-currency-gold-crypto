# Iran first: network hosts and how the app behaves on an Iranian IP

Goal: a user in Iran sees current prices **without a VPN**. Since 2026-12-05 every **price** comes from an
Iranian host (TGJU, Wallex, Bitpin, Nobitex); no foreign price source is contacted at all. The only foreign
hosts left are GitHub/jsDelivr for the signed live config and the in-app updater, which fail fast.

Audit date: 2026-12-03. "Unverified" means no measurement from inside Iran was found; nothing in this table
was measured from an Iranian IP by this project yet (the observations below come from a non-Iranian IP).

## Every host the app contacts

| Host | Used for | Iran status (source) |
|---|---|---|
| `call5.tgju.org` | TGJU `ajax.json`: Tehran USD and other fiats, gold gram/coins/mesghal, gold ounce (`ons`), Brent (`oil_brent`) | Iranian service. |
| `api.tgju.org` | TGJU daily tables (`summary-table-data`: multi-day history with real daily high/low, USD fallback when `ajax.json` fails) and intraday ticks (`today-table-data`: the 24H charts of currencies, gold, coins, the ounce and Brent) | Iranian service. |
| `api.wallex.ir` | Wallex quotes (USDT/Toman, crypto Toman + USDT), 24h sparklines, crypto charts (first choice) | Iranian exchange. |
| `api.bitpin.ir` | Bitpin tickers, PAXG candles (gold-token fallback) | Iranian exchange. |
| `apiv2.nobitex.ir` | Nobitex `/market/stats` (crypto and USDT/Toman), UDF history; `/v3/orderbook` is no longer called by the live refresh | Iranian exchange. `api.nobitex.ir` (old v2 host) answered **403** to a non-Iranian IP on 2026-12-03 while `apiv2` answered 200. |
| `cdn.jsdelivr.net` | Live-config mirror (no prices) | Unverified for Iran (blocked in China and Egypt: https://stackoverflow.com/questions/76543640). |
| `raw.githubusercontent.com` | Live-config fallback URL | DNS poisoning then DPI since 2017 (https://github.com/pi0/github-is-blocked-in-iran); 2026 user reports conflict (raw reachable while release assets are not: https://github.com/ircfspace/teleMirror/issues/17). |
| `api.github.com` | Update check (Releases API) | Stayed reachable during the June 2025 shutdown (https://ntc.party/t/network-shutdown-in-iran-since-2025-06-18/17068); current status unverified. |
| `github.com` → `release-assets.githubusercontent.com` / `objects.githubusercontent.com` | APK and `chand-update-metadata.json` downloads | Reported filtered/inconsistent from Iran in 2026 (https://github.com/therealaleph/MasterHttpRelayVPN-RUST/issues/538, https://github.com/ircfspace/teleMirror/issues/17). |
| user-set live-config URL | Live config (optional) | Whatever host the user sets. |

## What the code does

- **Iranian sources only**: `BinanceMarketService`, `CoinGeckoMarketService` and `FinancialApiService`
  (Frankfurter, open.er-api, currency-api, gold-api) were deleted, and `OilApiService` keeps only TGJU's Brent.
  A unit test (`IranOnlyChartsTest`) fails the build if a foreign price host appears in the app sources.
- **Catalog**: TON (no Iranian exchange trades it) and WTI (no Iranian live price; TGJU's `oil` row is a stale
  monthly value) were removed. Other currencies are priced by TGJU alone; without a TGJU quote the row keeps
  its cached price instead of borrowing a foreign FX cross rate.
- **Charts**: 24H for currencies, gold, coins and Brent comes from TGJU `today-table-data` (every tick of the
  day, thinned to first/low/high/last per 5 minutes); the ounce in Toman is `ons` × the TGJU dollar at the
  same time. Crypto charts use Wallex candles, else Nobitex, stamped at each bar's close. Hours the source
  does not cover are filled from prices this device recorded on live refreshes (`PriceSampleStore`).
- **Fast fail** (`IranFirstPolicy`): any remaining foreign host gets a 3 s connect and 4 s read/TLS-handshake
  timeout, and a connect-level failure is not retried within the call. The updater's GitHub hosts keep the
  updater's own timeouts.

## Still foreign

- **Live config**: jsDelivr and raw.githubusercontent.com (plus an optional user URL). The config is
  signed, so a running config can name mirrors in `endpoints.liveConfigMirrorUrls` (for example a copy
  on ArvanCloud or Liara object storage); they are tried before jsDelivr, every document is still
  signature-checked, and a mirror document older than the running config is skipped. None is configured yet.
- **Updates**: api.github.com plus GitHub's release-asset CDN. An Iranian mirror would need its host added
  to the updater's trusted hosts in a release build; the SHA-256 and signing-certificate checks would still
  protect the APK. Store builds (Bazaar/Myket) avoid the problem entirely.

## Measured 2026-12-05 (non-Iranian IP)

- TGJU `today-table-data`: `geram18` 2,119 ticks from 11:00:08 to 16:01:37 Tehran, `price_eur` 1,537, `ons` 48,
  `price_dollar_rl` 1 (the dollar row is updated rarely during the day; its 24H chart is those ticks, the
  current TGJU quote at TGJU's own time, and the prices this device recorded on live refreshes).

## Measured 2026-12-04 (non-Iranian IP)

- `apiv2.nobitex.ir/v3/orderbook/USDTIRT` and `/market/udf/history?symbol=USDTIRT` answered **403** (ArvanCloud)
  while `BTCIRT`/`ETHIRT` and `/market/stats` answered 200, so the live refresh takes Nobitex USDT from
  `/market/stats`. From inside Iran: unverified.
- Response times from the sandbox: Nobitex stats 0.9 s, Wallex UDF 0.9 s, TGJU `ajax.json` 1.0 s (185 KB, 26 KB
  gzipped), Bitpin tickers 1.6 s (174 KB / 35 KB), Wallex markets 2.0 s (444 KB / 56 KB).
