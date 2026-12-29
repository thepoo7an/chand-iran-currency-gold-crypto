package ir.thepoo7an.chand

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.network.AppUpdateState
import ir.thepoo7an.chand.ui.components.SettingsSheet
import ir.thepoo7an.chand.ui.strings.EnStrings
import ir.thepoo7an.chand.ui.theme.ChandTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The crash-report row appears only when there is a report, and its two actions report what they got. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp", application = HermeticTestApplication::class)
class CrashReportUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun setSheet(
        crashReportText: String?,
        onCopy: (String) -> Unit = {},
        onClear: () -> Unit = {}
    ) {
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                ChandTheme(language = AppLanguage.EN) {
                    SettingsSheet(
                        prefs = AppPreferences(language = AppLanguage.EN),
                        strings = EnStrings,
                        updateState = AppUpdateState.Idle,
                        onSetThemeMode = {},
                        onSetLanguage = {},
                        onSetPersianDigits = {},
                        onSetIsGridView = {},
                        onSetRefreshInterval = {},
                        onSetWidgetTranslucent = {},
                        onSetWidgetOpacityPercent = {},
                        onSetWidgetHeroAsset = {},
                        onSetGithubRepoSlug = {},
                        onCheckForUpdates = {},
                        crashReportText = crashReportText,
                        onCopyCrashReport = onCopy,
                        onClearCrashReport = onClear,
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun `no report means no crash row`() {
        setSheet(crashReportText = null)

        composeRule.onNodeWithTag("crash_report_copy").assertDoesNotExist()
        composeRule.onNodeWithTag("crash_report_clear").assertDoesNotExist()
    }

    @Test
    fun `a blank report means no crash row either`() {
        setSheet(crashReportText = "   \n  ")

        composeRule.onNodeWithTag("crash_report_copy").assertDoesNotExist()
    }

    @Test
    fun `copy hands the stored text over and clear asks for deletion`() {
        val copied = mutableListOf<String>()
        var cleared = 0
        setSheet(
            crashReportText = "Nerkhnama crash report\nthread: main\nboom",
            onCopy = { copied += it },
            onClear = { cleared++ }
        )

        composeRule.onNodeWithTag("crash_report_copy").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("Nerkhnama crash report\nthread: main\nboom"), copied)

        composeRule.onNodeWithTag("crash_report_clear").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, cleared)
    }

    @Test
    fun `preview toggle reveals and hides the crash report text`() {
        val sample = "Nerkhnama crash report\nthread: main\nboom"
        setSheet(crashReportText = sample)

        composeRule.onNodeWithTag("crash_report_preview_text").assertDoesNotExist()
        composeRule.onNodeWithTag("crash_report_preview_toggle").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("crash_report_preview_text").assertExists()

        composeRule.onNodeWithTag("crash_report_preview_toggle").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("crash_report_preview_text").assertDoesNotExist()
    }
}
