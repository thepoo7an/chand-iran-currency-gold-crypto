# Iran first: network hosts and how the app behaves on an Iranian IP

Goal: a user in Iran sees current prices **without a VPN**. Every **price** comes from an
Iranian exchange (`Wallex`, `Bitpin`, `Nobitex`); no foreign price source and no third-party scraper is
contacted at all. The only foreign hosts left are GitHub/jsDelivr for the signed live config and the
in-app updater, which fail fast.

Audit date: 2026-12-05. "Unverified" means no measurement from inside Iran was found; nothing in this table
was measured from an Iranian IP by this project yet (the observations below come from a non-Iranian IP).

## Every host the app contacts

| Host | Used for | Iran status (source) |
|---|---|---|
| `api.wallex.ir` | Wallex quotes (USDT/Toman, crypto Toman + USDT), 24h sparklines, crypto charts (first choice) | Iranian exchange. |
| `api.bitpin.ir` | Bitpin tickers, PAXG candles (gold-token quote) | Iranian exchange. |
| `apiv2.nobitex.ir` | Nobitex `/market/stats` (crypto, PAXG/XAUT, and USDT/Toman), UDF history; `/v3/orderbook` is no longer called by the live refresh | Iranian exchange. `api.nobitex.ir` (old v2 host) answered **403** to a non-Iranian IP on 2026-12-03 while `apiv2` answered 200. |
| `cdn.jsdelivr.net` | Live-config mirror (no prices) | Unverified for Iran (blocked in China and Egypt: https://stackoverflow.com/questions/76543640). |
| `raw.githubusercontent.com` | Live-config fallback URL | DNS poisoning then DPI since 2017 (https://github.com/pi0/github-is-blocked-in-iran); 2026 user reports conflict (raw reachable while release assets are not: https://github.com/ircfspace/teleMirror/issues/17). |
| `api.github.com` | Update check (Releases API) | Stayed reachable during the June 2025 shutdown (https://ntc.party/t/network-shutdown-in-iran-since-2025-06-18/17068); current status unverified. |
| `github.com` → `release-assets.githubusercontent.com` / `objects.githubusercontent.com` | APK and `chand-update-metadata.json` downloads | Reported filtered/inconsistent from Iran in 2026 (https://github.com/therealaleph/MasterHttpRelayVPN-RUST/issues/538, https://github.com/ircfspace/teleMirror/issues/17). |
| user-set live-config URL | Live config (optional) | Whatever host the user sets. |

## What the code does

- **Iranian exchanges only**: `Wallex`, `Bitpin`, and `Nobitex` are the only live price providers (`BinanceMarketService`, `CoinGeckoMarketService`, `FinancialApiService`, and `TgjuMarketService` were removed, and `OilApiService` uses `EMPTY_BATCH`). A unit test (`IranOnlyChartsTest`) fails the build if a foreign price host or removed provider appears in the app sources.
- **Catalog**: `TON` (no Iranian exchange trades it) and `WTI` (no Iranian live price) were removed. Free-market `USD` uses the consensus Tether rate from `Wallex`, `Bitpin`, and `Nobitex`; `XAU_OZ` uses domestic gold tokens (`PAXG`/`XAUT` on `Bitpin`/`Nobitex`) with `GOLD_18K`, `GOLD_24K`, and `GOLD_MESGHAL` derived from `XAU × USD`; other fiats, physical coins, and Brent preserve cached snapshots (`CACHED`) or show `UNAVAILABLE` without inventing prices.
- **Charts**: Crypto charts use `Wallex` candles, else `Nobitex`, stamped at each bar's close. Other asset classes have no remote history provider; 24H series are built from prices this device recorded on live refreshes (`PriceSampleStore`).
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

## Measured 2026-12-04 (non-Iranian IP)

- `apiv2.nobitex.ir/v3/orderbook/USDTIRT` and `/market/udf/history?symbol=USDTIRT` answered **403** (ArvanCloud)
  while `BTCIRT`/`ETHIRT` and `/market/stats` answered 200, so the live refresh takes Nobitex USDT from
  `/market/stats`. From inside Iran: unverified.
- Response times from the sandbox: Nobitex stats 0.9 s, Wallex UDF 0.9 s, Bitpin tickers 1.6 s (174 KB / 35 KB), Wallex markets 2.0 s (444 KB / 56 KB).
