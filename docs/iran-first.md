# Iran first: network hosts and how the app behaves on an Iranian IP

Goal: a user in Iran sees current prices **without a VPN**. Iranian sources render the screen; foreign hosts
are optional, fail fast, and are skipped for a while once they keep failing.

Audit date: 2026-12-03. "Unverified" means no measurement from inside Iran was found; nothing in this table
was measured from an Iranian IP by this project yet (the observations below come from a non-Iranian IP).

## Every host the app contacts

| Host | Used for | Iran status (source) |
|---|---|---|
| `call5.tgju.org` | TGJU `ajax.json`: Tehran USD and other fiats, gold gram/coins/mesghal, gold ounce (`ons`), Brent (`oil_brent`) | Iranian service. |
| `api.tgju.org` | TGJU daily tables: multi-day history, USD fallback when `ajax.json` fails | Iranian service. |
| `api.wallex.ir` | Wallex quotes (USDT/Toman, crypto Toman + USDT), 24h sparklines, charts | Iranian exchange. |
| `api.bitpin.ir` | Bitpin tickers, PAXG candles (gold-token fallback) | Iranian exchange. |
| `apiv2.nobitex.ir` | Nobitex `/market/stats` (crypto and USDT/Toman), UDF history; `/v3/orderbook` is no longer called by the live refresh | Iranian exchange. `api.nobitex.ir` (old v2 host) answered **403** to a non-Iranian IP on 2026-12-03 while `apiv2` answered 200. |
| `api.binance.com` | Optional crypto quotes, klines, PAXG 24h shape, **TON** | Binance bars users located in Iran (prohibited-countries list; https://www.binance.com/en/blog/compliance/6264258296613630636) and enforces IP checks for IR on its Web3 API (https://web3.binance.com/en/dev-docs/web3-api-prohibited-regions); restricted locations get HTTP 451 (https://dev.binance.vision/t/error-restricted-location-according-b-eligibility/15746). Iranian-side filtering: unverified. |
| `api.coingecko.com` | Crypto history fallback (charts) | Iran is on CoinGecko's Excluded Countries list (https://support.coingecko.com/articles/1193865412-excluded-countries-list); its ToS forbid access from there. Technical block: unverified. |
| `api.frankfurter.app`, `api.frankfurter.dev` | FX rates (fiat cross-check when TGJU fails), 24h FX history | Unverified. |
| `open.er-api.com` | FX rates | Unverified. |
| `cdn.jsdelivr.net` | currency-api FX + XAU (`@fawazahmed0/currency-api`), live-config mirror | Unverified for Iran (blocked in China and Egypt: https://stackoverflow.com/questions/76543640). |
| `api.gold-api.com` | Gold ounce spot cross-check | Unverified. |
| `query1/query2.finance.yahoo.com` | Brent/WTI quotes, **oil charts** | Unverified. |
| `quote.cnbc.com` | Brent/WTI quotes | Unverified. |
| `api.eia.gov` | Brent/WTI settlements (only when an EIA key or URL is configured; off by default) | Unverified. |
| `raw.githubusercontent.com` | Live-config fallback URL | DNS poisoning then DPI since 2017 (https://github.com/pi0/github-is-blocked-in-iran); 2026 user reports conflict (raw reachable while release assets are not: https://github.com/ircfspace/teleMirror/issues/17). |
| `api.github.com` | Update check (Releases API) | Stayed reachable during the June 2025 shutdown (https://ntc.party/t/network-shutdown-in-iran-since-2025-06-18/17068); current status unverified. |
| `github.com` → `release-assets.githubusercontent.com` / `objects.githubusercontent.com` | APK and `chand-update-metadata.json` downloads | Reported filtered/inconsistent from Iran in 2026 (https://github.com/therealaleph/MasterHttpRelayVPN-RUST/issues/538, https://github.com/ircfspace/teleMirror/issues/17). |
| user-set live-config URL | Live config (optional) | Whatever host the user sets. |

## What the code does

- **Ordering** (`MarketRemoteDataSource.fetchLiveMarket`, `LiveFetchBudget.foreignGraceMillis`): every source
  starts at once, Iranian first. The refresh waits for the Iranian quotes; when they carry the essentials
  (TGJU plus any Iranian USDT market) a foreign quote source gets at most 3.5 s more and a foreign history
  source 3.5 s + the extras margin. When the Iranian sources fail (for example abroad), foreign sources keep
  the full budget.
- **Fast fail** (`IranFirstPolicy`): foreign hosts get a 3 s connect and 4 s read/TLS-handshake timeout, and a
  connect-level failure (DNS, refused/reset, TLS, connect timeout) is not retried within the call. The
  updater's GitHub hosts keep the updater's own timeouts.
- **Cooldown** (`ProviderCooldownPolicy.unreachableStrikesBeforeCooldown`): Binance, CoinGecko, Yahoo, CNBC
  and EIA are left alone for 10 minutes after two unreachable cycles (Iranian providers: three). 403/451
  still cost the 30-minute block.
- **Domestic fallbacks**: USD, USDT and main crypto come from TGJU/Nobitex/Wallex/Bitpin; gold gram, coins and
  the ounce from TGJU (PAXG on Bitpin/Nobitex as the token fallback); Brent from TGJU `oil_brent`.

## Still foreign-only

- **TON**: only Binance prices it (no Iranian USDT pair). Shown as cached/unavailable on an Iranian IP.
- **WTI**: Yahoo/CNBC/EIA only; TGJU's `oil` row is stale (monthly).
- **Oil charts** (Brent and WTI history): Yahoo only.
- **Live config**: jsDelivr and raw.githubusercontent.com (plus an optional user URL). The config is
  signed, so a running config can now name mirrors in `endpoints.liveConfigMirrorUrls` (for example a copy
  on ArvanCloud or Liara object storage); they are tried before jsDelivr, every document is still
  signature-checked, and a mirror document older than the running config is skipped. None is configured yet:
  a mirror needs a host the maintainer has set up.
- **Updates**: api.github.com plus GitHub's release-asset CDN. An Iranian mirror would need its host added
  to the updater's trusted hosts in a release build; the SHA-256 and signing-certificate checks would still
  protect the APK. Store builds (Bazaar/Myket) avoid the problem entirely.

## Measured 2026-12-04 (non-Iranian IP)

- `apiv2.nobitex.ir/v3/orderbook/USDTIRT` and `/market/udf/history?symbol=USDTIRT` answered **403** (ArvanCloud)
  while `BTCIRT`/`ETHIRT` and `/market/stats` answered 200, so the live refresh takes Nobitex USDT from
  `/market/stats`. From inside Iran: unverified.
- Response times from the sandbox: Nobitex stats 0.9 s, Wallex UDF 0.9 s, TGJU `ajax.json` 1.0 s (185 KB, 26 KB
  gzipped), Bitpin tickers 1.6 s (174 KB / 35 KB), Wallex markets 2.0 s (444 KB / 56 KB); foreign FX hosts 0.5-0.7 s.
