# Iran first: network hosts and how the app behaves on an Iranian IP

Goal: a user in Iran sees current prices **without a VPN**. Every **price** of USD, gold, Brent and crypto
comes from an Iranian exchange (`Wallex`, `Bitpin`, `Nobitex`), and the five CBI **coins** come from the Iranian
aggregator `TGJU` (owner decision, 2026-11-27 — no Iranian exchange lists them; see "Coins" below). The other
exception (owner decision, 2026-12-06) is the **daily USD cross rate of the other fiats** (EUR, AED, GBP, …), which have no Iranian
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
| `call5.tgju.org` | **Live board of the five CBI coins and of Brent (`oil_brent`)** (`ajax.json`, one request for the whole board) | Iranian site; the only publisher of the Tehran coin market, and the live Brent row the oil card had been missing. Its host is deliberately *not* in `IranFirstPolicy`'s domestic list, so a request to it fails fast like a foreign host. |
| `api.tgju.org` | **Daily coin archive** (`/v1/market/indicator/summary-table-data/{slug}`) for 7D/1M/1Y coin charts | Same host owner as above; same fast-fail treatment. |
| user-set live-config URL | Live config (optional) | Whatever host the user sets. |

## What the code does

- **Iranian sources only**: `Wallex`, `Bitpin` and `Nobitex` are the only live price providers for USD, gold and
  crypto (`BinanceMarketService`, `CoinGeckoMarketService` and `FinancialApiService` were removed), plus exactly
  one non-exchange source — `TGJU`, which is itself Iranian — for the CBI coins and Brent (below). A unit test
  (`IranOnlyChartsTest`) fails the build if a foreign price host or another provider appears in the app sources;
  the coin exception is a single named host file and a named set of mentioning files, and a second test
  (`TgjuCoinSourceTest`) asserts that no other file so much as contains the host name.
- **Catalog**: `TON` (no Iranian exchange trades it) and `WTI` (TGJU's board carries it only as a dated reference
  value, not a live quote) were removed. Free-market `USD` uses the consensus Tether rate from `Wallex`, `Bitpin`, and `Nobitex`; `XAU_OZ` uses domestic gold tokens (`PAXG`/`XAUT` on `Bitpin`/`Nobitex`) with `GOLD_18K`, `GOLD_24K`, and `GOLD_MESGHAL` derived from `XAU × USD`; the other fiats are derived from `USD` and the daily cross rate (below); physical coins and Brent are priced live by `TGJU` and, when it does not answer, preserve cached snapshots (`CACHED`) or show `UNAVAILABLE` without inventing prices. Brent says which of the two it is on **every** card: the LIVE chip is only drawn for a quote that was fetched live, and a stored quote keeps the timestamp of the fetch that produced it, so its age label cannot read "just now".
- **Charts**: Coin charts use TGJU's **daily** archive (7D/1M/1Y; a daily close is dated 17:00 Tehran), and the
  24H range keeps the on-device samples because the archive has no intraday granularity. Crypto charts use
  `Wallex` candles, else `Bitpin`, else `Nobitex`, stamped at each bar's close. `USD` uses the same exchanges' USDT/TMN candles; a derived fiat uses those candles divided by the cross rate published for each candle's UTC day (1Y: weekly cross-rate samples), and a candle older than the first cross rate fetched is dropped. Other asset classes have no remote history provider; 24H series are built from prices this device recorded on live refreshes (`PriceSampleStore`).
- **Fast fail** (`IranFirstPolicy`): any remaining foreign host gets a 3 s connect and 4 s read/TLS-handshake
  timeout. The updater's GitHub hosts keep the updater's own timeouts.

### Retrying, revised after the 65-hour report (1.7.1)

The first version of the rules was written from what filtering *should* look like. The field report (951 calls
over 65 h) showed what it costs, and two rules changed. Both are observation-driven; nothing about which host
may supply a price changed, and no timeout was shortened.

1. **A foreign host that timed out is not retried either** (before: only a connect-level failure was).
   On an Iranian IP a filtered host does not refuse, it black-holes - which is a *timeout*, not a refusal - and
   by the time the 3 s / 4 s foreign window expires the attempt is already expensive. Retrying it made every
   foreign stall cost three windows. The caller's next step is the other mirror, then the cached rates.
2. **An instant DNS failure is final on every host.** 117 failures in the report ended in 10 ms or less with
   no status code, and 86 retries were spent on them. A resolver that answers "no such host" in a couple of
   milliseconds answers the same way 250 ms later (its own negative cache at worst), so the retry cannot change
   the outcome. This applies to domestic hosts too - that is where most of those 117 were (Bitpin 43, Nobitex
   38, Wallex 33). A DNS failure that took longer than
   `IranFirstPolicy.INSTANT_DNS_FAILURE_MILLIS` keeps its retry.
3. **A cycle that lost three different providers at the connection level stops asking.** In four of the six
   minutes with instant failures, *no host succeeded at all*, and in four of them all three exchanges failed at
   once: that is the connection, not the providers. `ProviderHealthRegistry.isNetworkDownThisCycle()` is true
   once three **different** providers failed at the connection level in the current cycle and nothing has
   succeeded since; the next provider requests are then skipped without a call, counted as
   `NETWORK_DOWN_SKIPPED`, and cost the provider nothing (no strike, no window, no failure timestamp). The
   verdict dies with the cycle (`beginCycle`), so a manual refresh always really tries, and it is gated on
   `providerId != null` - the release lookup and the live-config fetch are never suppressed.

   "Connection level" is `ProviderHealthRegistry.isConnectionLevelFailure`: no resolver answer
   (`UnknownHostException`), a refused or reset socket (`ConnectException`, `SocketException`) or a TLS
   handshake that could not be negotiated (`SSLException`). The first version of this rule counted DNS only,
   because all 117 instant failures in the report happened to be DNS - which meant a network that still
   answers DNS and then resets every connection (a captive portal, a broken VPN, an operator-side RST) failed
   every provider in a cycle and was still reported as "the exchanges did not answer". **A timeout is
   deliberately excluded**: a slow provider and a filtered foreign host both look like one, so it is not
   evidence about the user's own connection. The same evidence relabels the cycle in `finishCycle`: when every
   provider that failed was a connection-level failure and nothing succeeded, they become `OFFLINE` instead of
   `UNREACHABLE` (no strike, no window), which is what the source breakdown then shows.
4. **The wait before a retry is spread, not fixed.** The ladder is still 250 / 500 / 1000 / 2000 ms, but up to
   half of each step is added as jitter (`NetworkConfig.jitteredBackoffMillis`), so a retry waits between that
   value and 1.5x it. One refresh fires nine provider calls in parallel; with a fixed ladder they all slept the
   same 250 ms and came back at the providers in one burst - exactly the pattern behind the 86 instant failures
   that burned a retry. Nothing else about retrying changed: attempt count, retry eligibility and the give-up
   rules are the same, and `computeBackoffMillis` is still pure and pinned by tests.
5. **Two refreshes in one process can join each other again.** The in-flight deduplicators of the live market
   and of chart history used to be fields of `MarketRemoteDataSource`, and the widget sync builds a new data
   source every 15 minutes - so a widget refresh could never join the foreground refresh that was already
   asking the same providers for the same thing. The ledger shows 1076 leaders against 122 waiters, and 190 of
   the 269 Wallex UDF calls came from the widget. They are now process-scoped defaults
   (`ProcessScopedRefreshDedupers`); the keys already carry every input that changes the answer (fallback USD
   rate, cached-snapshot size, live-config version, asset and range), and an entry lives only while its call is
   in flight, so sharing removes duplicate *work*, never a fresh read.

## Coins (owner exception, 2026-11-27)

- **What**: `COIN_EMAMI`, `COIN_BAHAR`, `COIN_HALF`, `COIN_QUARTER`, `COIN_GERAMI` (سکه امامی، بهار آزادی، نیم،
  ربع، گرمی) take their live price, 24h change, high/low and daily chart from `TGJU`.
- **Why an exception**: the CBI coins are listed on **no** Iranian exchange — `Wallex`, `Bitpin` and `Nobitex`
  offer only the gold *tokens* `PAXG`/`XAUT`. Before this, a coin price was a weight formula over that token
  (`pureGoldGrams / 0.750 × gram18`), which ignores the minting and collectible premium the Tehran market pays.
  TGJU is Iranian, publishes the actual market, and needs no key.
- **Rejected**: keeping the formula as the only source (a wrong price shown as fact); a browser-side scrape of
  tgju.org's HTML (breaks silently); any foreign coin/bullion API (blocked or geo-refusing from Iran).
- **Cost**: one request per live refresh for the whole board, and one per chart open (7D/1M/1Y), both behind the
  normal provider cooldown — a 403/451 or three unreachable cycles parks TGJU exactly like an exchange.
- **Safety**: a quote is only published when it is within 3× of the derived price (a Rial/Toman or gram/coin slip
  is 10× or 1000× away) and above zero; cells keep `sourceLabel = "TGJU"` with its own timestamp; the gold
  benchmark deliberately does *not* flag a TGJU row, because a coin premium over its gold content is real.
- **Charts**: the archive is daily, so 7D/1M/1Y come from it and 24H stays with the recorded device samples.

## Brent crude (2026-12-15)

- **What**: `BRENT` takes its live price, 24h change and high/low from the **same** `ajax.json` board as the coins
  (`oil_brent`, USD per barrel). It is the one row on that board that is not Rial, so it has its own parser
  (`TgjuMarketService.parseOilQuote`) and no `/10` conversion.
- **Why**: no Iranian exchange quotes crude, and the oil row had no live source at all — every refresh started
  from `OilApiService.EMPTY_BATCH`, so the card could only ever be `CACHED` or `UNAVAILABLE`. TGJU is Iranian, is
  already contacted for the coins, and needs no key: the fix costs **no new host, no new request and no new
  permission**.
- **Rejected**: a foreign Brent API (Yahoo/ICE-style endpoints are geo-refusing or blocked from Iran, and would be
  the first foreign price host in the app); scraping tgju.org's HTML profile page (breaks silently); showing the
  board's `oil` / `oil_opec` rows as a live WTI or OPEC quote (high = low = last, one instant per day — they are
  dated reference values, so `WTI` stays out of the catalog).
- **Safety**: an out-of-range barrel price (5–500 USD) is rejected as `INVALID` with the number kept in the
  breakdown record, so a unit slip cannot be drawn as a price; a failed board marks the provider failed and a
  board without the row is "missing data", and both keep the cached Brent as `CACHED`; a quote older than the
  30-minute oil window is `DELAYED`, never `LIVE`.
- **Charts**: none yet — the USD row has no per-point history provider, so the card keeps its empty sparkline
  rather than a Toman series divided by today's rate.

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
