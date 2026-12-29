package ir.thepoo7an.chand

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.network.AppUpdateState
import ir.thepoo7an.chand.ui.components.SettingsSheet
import ir.thepoo7an.chand.ui.strings.EnStrings
import ir.thepoo7an.chand.ui.strings.FaStrings
import ir.thepoo7an.chand.ui.strings.PrivacyStrings
import ir.thepoo7an.chand.ui.theme.ChandTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The in-app entry point to the privacy policy.
 *
 * The policy itself lives in the repository (`PRIVACY.md` / `PRIVACY.en.md`) and is what the store
 * listings link to; these tests hold the app-to-document link together so the row can never point at
 * a file that does not exist, at the other language, or at some other repository by accident.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp", application = HermeticTestApplication::class)
class PrivacyPolicyLinkTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `persian builds open the persian policy and english builds the english one`() {
        val fa = AppLegalLinks.privacyPolicyUrl(AppLegalLinks.DEFAULT_REPOSITORY_SLUG, AppLanguage.FA)
        val en = AppLegalLinks.privacyPolicyUrl(AppLegalLinks.DEFAULT_REPOSITORY_SLUG, AppLanguage.EN)

        assertEquals(
            "https://github.com/thepoo7an/chand-iran-currency-gold-crypto/blob/main/PRIVACY.md",
            fa
        )
        assertEquals(
            "https://github.com/thepoo7an/chand-iran-currency-gold-crypto/blob/main/PRIVACY.en.md",
            en
        )
        // The repository the app points at is the one the store copy and the settings placeholder
        // name, so a rename of the repository fails here instead of shipping a dead link.
        assertTrue(AppLegalLinks.DEFAULT_REPOSITORY_SLUG == FaStrings.githubRepoPlaceholder)
        assertTrue(AppLegalLinks.DEFAULT_REPOSITORY_SLUG == EnStrings.githubRepoPlaceholder)
    }

    @Test
    fun `a blank or padded repository slug falls back to the canonical repository`() {
        val expected = "https://github.com/${AppLegalLinks.DEFAULT_REPOSITORY_SLUG}/blob/main/PRIVACY.md"
        assertEquals(expected, AppLegalLinks.privacyPolicyUrl("", AppLanguage.FA))
        assertEquals(expected, AppLegalLinks.privacyPolicyUrl("   ", AppLanguage.FA))
        assertEquals(
            "https://github.com/someone/fork/blob/main/PRIVACY.md",
            AppLegalLinks.privacyPolicyUrl("  someone/fork  ", AppLanguage.FA)
        )
        assertEquals(expected, AppLegalLinks.privacyPolicyUrl("bad/slug/extra", AppLanguage.FA))
        assertEquals(expected, AppLegalLinks.privacyPolicyUrl("not-a-slug", AppLanguage.FA))
        assertEquals(expected, AppLegalLinks.privacyPolicyUrl("owner/repo?x=1", AppLanguage.FA))
    }

    @Test
    fun `the policy file names are the ones committed in the repository root`() {
        assertEquals("PRIVACY.md", AppLegalLinks.privacyPolicyFile(AppLanguage.FA))
        assertEquals("PRIVACY.en.md", AppLegalLinks.privacyPolicyFile(AppLanguage.EN))
    }

    @Test
    fun `both languages have the whole privacy block and they are not the same text`() {
        val fa = PrivacyStrings.forLanguage(isFa = true)
        val en = PrivacyStrings.forLanguage(isFa = false)
        assertEquals(PrivacyStrings.FA, fa)
        assertEquals(PrivacyStrings.EN, en)

        // Every field non-blank, and no field silently left as the English default in the Persian set:
        // a half-translated settings row is worse than an untranslated one.
        val fields = listOf(
            fa.sectionTitle, fa.policyTitle, fa.policySubtitle, fa.policyOpen, fa.openFailed,
            en.sectionTitle, en.policyTitle, en.policySubtitle, en.policyOpen, en.openFailed
        )
        assertTrue(fields.none { it.isBlank() })
        assertTrue(fa.sectionTitle != en.sectionTitle)
        assertTrue(fa.policyTitle != en.policyTitle)
        assertTrue(fa.policySubtitle != en.policySubtitle)
        assertTrue(fa.policyOpen != en.policyOpen)
        assertTrue(fa.openFailed != en.openFailed)
        // Persian strings must not be the English defaults.
        val english = listOf(en.sectionTitle, en.policyTitle, en.policySubtitle, en.policyOpen, en.openFailed)
        val persian = listOf(fa.sectionTitle, fa.policyTitle, fa.policySubtitle, fa.policyOpen, fa.openFailed)
        assertTrue(persian.none { it in english })
    }

    @Test
    fun `settings sheet shows the privacy row and reports the tap`() {
        var opened = 0
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                ChandTheme(language = AppLanguage.FA) {
                    SettingsSheet(
                        prefs = AppPreferences(language = AppLanguage.FA),
                        strings = FaStrings,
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
                        onOpenPrivacyPolicy = { opened++ },
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Scroll to the row itself: the section header can be visible while the card below it is
        // still outside the sheet's viewport (assertIsDisplayed means "inside the window").
        composeRule.onNodeWithText(PrivacyStrings.FA.policyTitle).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(PrivacyStrings.FA.sectionTitle).assertExists()
        composeRule.onNodeWithTag("settings_privacy_policy").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(1, opened)
    }
}
