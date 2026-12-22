# Price alerts

Four rule types, all evaluated by the same worker (`PriceAlertWorker`, periodic `WorkManager` job with a 15-minute minimum interval while the device is
online; see "How fresh is a check?" below) through one pure evaluator (`PriceAlertEvaluator`). Everything here runs on-device; no alert leaves
the phone and no account is involved.

| Rule | Fires when | Needs |
| --- | --- | --- |
| `PRICE_BOUNDS` | the price reaches an upper and/or lower Toman target | a Toman quote |
| `CHANGE_PERCENT_24H` | the 24h change reaches `±threshold%` | a provider-reported 24h change |
| `USDT_USD_SPREAD` | the free-market USD vs. USDT gap reaches `±threshold%` | two fresh, non-disputed quotes |
| `PROFIT_LOSS_PERCENT` | the position is `±threshold%` away from its average buy price | a recorded cost basis for that asset |

## Profit/loss against the cost basis

`PROFIT_LOSS_PERCENT` is the only rule that speaks about the user's own position instead of the market:

```
plPercent = (livePrice − averageBuyPrice) / averageBuyPrice × 100
```

- **Upper side = profit, lower side = loss.** One threshold covers both, the same way `CHANGE_PERCENT_24H`
  works. A stop-loss and a take-profit target are two separate alerts with different thresholds, not one dial.
- **Once per crossing.** A position sitting at +40% with a 20% threshold notifies once; it re-arms only after
  the number leaves the `±20%` band and crosses again. This is the same hysteresis the other percentage rules
  use, so a 15-minute worker cannot turn into a notification loop.
- **No cost basis, no notification.** An asset without a recorded average buy price (or with a
  non-positive/zero quantity) keeps the alert armed and silent. A guessed purchase price would be a wrong
  number inside a money notification, which is worse than no notification.
- **Two lots, one average.** Holdings of the same asset are averaged weighted by quantity
  (`PriceAlertWorker.weightedAverageBuyPrices`); the alert is per asset, not per lot.
- **Fresh quotes only.** `CACHED`/`UNAVAILABLE` quotes and unusable primary prices are skipped without losing
  the armed state, exactly like the other rules.

## What gates every alert

- **Quiet hours and snooze** (`AlertQuietHours`): the worker still updates the stored alerts, but suppresses the
  notification inside the user's quiet window or snooze period, so nothing is lost - the alert stays triggered
  and the next crossing after the window notifies again.
- **Data saver**: while active, at most one refresh per hour, shared with the widget through the snapshot age.
- **Freshness**: no alert ever fires from a cached or stale fallback snapshot; the check is skipped instead.

## How fresh is a check?

The worker is a WorkManager periodic job, and the app does not request `SCHEDULE_EXACT_ALARM`:

- **15 minutes is the floor, not a promise.** It is WorkManager's minimum periodic interval; Android may defer
  a run for Doze, battery saving or an OEM's housekeeping, and the data saver stretches it to an hour on
  metered connections.
- **The screen says so.** Instead of only promising an interval, the alerts screen prints a disclosure
  (`AlertCheckRecency.disclosureText`) and the age of the newest live check
  (`AlertCheckRecency.relativeLabel`), e.g. "last check: 40 minutes ago".
- **Only real checks count.** `alertLastCheckAtMillis` moves when a check actually fetched fresh prices. A
  skipped run (data saver, offline, stale cached fallback) leaves it alone, so a stale timestamp is never
  dressed up as a fresh check.
- A check that never ran shows no age at all, and a timestamp implausibly far in the future (a clock change)
  is ignored rather than rendered as a negative age.
- Alerts are stored in the app's own preferences and travel with the local backup JSON; nothing is synced.
