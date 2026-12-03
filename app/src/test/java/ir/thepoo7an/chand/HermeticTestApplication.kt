package ir.thepoo7an.chand

import android.app.Application

/**
 * Side-effect-free [Application] for Robolectric tests.
 *
 * The manifest's [ChandApplication] kicks off background work in `onCreate`
 * (`WidgetSyncCoordinator.hydrateLiveConfigAsync`, `refreshWidgetsOnStartupIfNeeded`, ...). That
 * work runs on a process-wide `Dispatchers.IO` scope that is never cancelled between tests and reads
 * the app-level `chand_prefs` DataStore, which is itself a process-wide singleton (the
 * `preferencesDataStore` delegate) and therefore outlives a single test. Whatever an earlier test
 * persisted there - e.g. the real signed `chand-live-config.json` (v1, `cryptoDisagreementThresholdPct`
 * 4.0) that `ChandAppRobolectricTest`'s cold start syncs from the network - is then re-applied to the
 * global `LiveConfigRegistry` at an arbitrary point *during* the next test, overwriting whatever the
 * test applied or reset. Tests that do not exercise the real startup wiring use this application so
 * nothing mutates `LiveConfigRegistry` behind their back.
 *
 * It is the default for every Robolectric test via `src/test/resources/robolectric.properties`;
 * only tests that deliberately cover the cold start opt back in with
 * `@Config(application = ChandApplication::class)`.
 */
class HermeticTestApplication : Application()
