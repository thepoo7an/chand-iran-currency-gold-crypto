package ir.thepoo7an.chand

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.network.AppUpdateDownloadState
import ir.thepoo7an.chand.network.AppUpdateInfo
import ir.thepoo7an.chand.network.AppUpdateService
import ir.thepoo7an.chand.ui.components.UpdateCatalogDialog
import ir.thepoo7an.chand.ui.strings.stringsFor
import ir.thepoo7an.chand.ui.theme.ChandTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * "A new version is available - what changed?"
 *
 * The update dialog used to be dominated by the version/build card: the notes it did print were the
 * release body verbatim, including the download section, the generated `### Changes since v1.4.0` commit
 * list (with reverts and hashes) and the `- Version: / - Base: / - Commit:` footer. These tests pin what a
 * user actually reads, and what the dialog does when there is nothing to read.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class UpdateNotesPresentationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val strings = stringsFor(AppLanguage.EN)
    private val prefs = AppPreferences(language = AppLanguage.EN)

    /** The shape of the body this repository's release workflow publishes (v1.4.1, trimmed). */
    private val realReleaseBody = """
        ### 📲 Download / دانلود فایل نصب
        - **Most modern Android phones (`arm64-v8a`):** `Nerkhnama-arm64-v8a-release.apk` *(Recommended)*
        - **Universal (all CPUs):** `Nerkhnama-universal-release.apk`

        ### ✨ What's new / تازه‌ها

        **A stored price stops claiming to be live**

        - **A stored oil price can no longer claim to be live.** The cached row keeps the real fetch time.
        - The price breakdown now says **why** a provider has no price - `Timed out`, `Access refused (403)`.

        ### 📝 Changes since `v1.4.0`

        - release: version 1.4.1 (30eda4d)
        - fix(sources): say why a provider is down (8abc236)
        - revert(sources): keep this pull request to the oil fix (56e36e4)

        ---

        - Version: `v1.4.1`
        - Base: `v1.4.0`
        - Commit: `faab689`
        - Generated: 2026-12-12T12:25:27Z
    """.trimIndent()

    // ---------------------------------------------------------------- parsing

    @Test
    fun `the repository's own release body becomes the human summary only`() {
        val sections = AppUpdateService.parseReleaseNotes(realReleaseBody)

        assertEquals("one human section", 1, sections.size)
        val section = sections.single()
        assertTrue("the section keeps its own title: ${section.title}", section.title!!.contains("What's new"))
        assertTrue("the download file list is not release notes", section.items.none { it.contains(".apk") })
        assertTrue(
            "the commit audit trail is not release notes",
            section.items.none { Regex("""\([0-9a-f]{7}\)$""").containsMatchIn(it) }
        )
        assertTrue(
            "the generated footer is not release notes",
            section.items.none { Regex("""^(Version|Base|Commit|Generated):""").containsMatchIn(it) }
        )
        assertTrue("the horizontal rule is not a note", section.items.none { it == "---" })
        assertTrue("markdown is stripped from the items", section.items.none { it.contains("**") || it.contains("`") })
        assertTrue("the summary itself survives", section.items.any { it.startsWith("A stored oil price") })
        assertTrue("bullets keep their percent signs", section.items.any { it.contains("Timed out") })
    }

    @Test
    fun `a body with nothing but boilerplate produces no sections`() {
        val onlyBoilerplate = """
            ### 📲 Download / دانلود فایل نصب
            - **Universal:** `Nerkhnama-universal-release.apk`

            ### 📝 Changes since `v1.4.0`
            - release: version 1.4.1 (30eda4d)

            ---
            - Version: `v1.4.1`
            - Base: `v1.4.0`
        """.trimIndent()

        assertTrue(AppUpdateService.parseReleaseNotes(onlyBoilerplate).isEmpty())
        assertTrue(AppUpdateService.parseReleaseNotes("").isEmpty())
        assertTrue(AppUpdateService.parseReleaseNotes("   \n\n  ").isEmpty())
    }

    @Test
    fun `a very long body parses without crashing and keeps its bullets`() {
        val body = buildString {
            appendLine("### What's new")
            repeat(300) { index -> appendLine("- item $index of a very long release") }
            appendLine("- " + "a single line that is paragraphs long ".repeat(200))
        }

        val sections = AppUpdateService.parseReleaseNotes(body)

        assertEquals(1, sections.size)
        assertEquals(301, sections.single().items.size)
        assertTrue(sections.single().items.last().length > 1000)
    }

    // ---------------------------------------------------------------- dialog

    private fun updateInfo(notes: String) = AppUpdateInfo(
        currentVersionName = "1.4.0",
        currentVersionCode = 95,
        latestVersionName = "1.4.1",
        latestVersionCode = 102,
        releaseTitle = "Nerkhnama v1.4.1 (Build 102)",
        releaseNotes = notes,
        releasePageUrl = "https://github.com/thepoo7an/chand-iran-currency-gold-crypto/releases/tag/v1.4.1",
        downloadUrl = "https://github.com/thepoo7an/chand-iran-currency-gold-crypto/releases/download/v1.4.1/Nerkhnama-arm64-v8a-release.apk",
        matchedApkName = "Nerkhnama-arm64-v8a-release.apk",
        matchedApkSizeBytes = 3_239_956L,
        publishedAtIso = "2026-12-12T12:25:27Z"
    )

    private fun renderDialog(notes: String) {
        composeRule.setContent {
            ChandTheme(language = AppLanguage.EN) {
                UpdateCatalogDialog(
                    info = updateInfo(notes),
                    downloadState = AppUpdateDownloadState.Idle,
                    prefs = prefs,
                    strings = strings,
                    onStartDownload = {},
                    onCancelDownload = {},
                    onInstallApk = { _, _ -> },
                    onDismiss = {}
                )
            }
        }
    }

    @Test
    fun `the dialog shows the release notes when the release has them`() {
        renderDialog(realReleaseBody)

        composeRule.onNodeWithTag("update_catalog_dialog").assertExists()
        composeRule.onNodeWithTag("update_changelog_list").assertExists()
        composeRule.onNodeWithText("A stored oil price can no longer claim to be live", substring = true)
            .assertExists()
        composeRule.onNodeWithText("8abc236", substring = true).assertDoesNotExist()
    }

    @Test
    fun `an empty release body shows the release page fallback`() {
        renderDialog(notes = "")

        composeRule.onNodeWithTag("update_changelog_fallback").assertExists()
        composeRule.onNodeWithText(strings.changelogEmptyFallback).assertExists()
    }

    @Test
    fun `a body with nothing but technical noise shows the fallback, not hashes`() {
        renderDialog(
            notes = """
                ### 📝 Changes since `v1.4.0`
                - fix(oil): a stored Brent price may not claim to be live (613bf94)

                ---
                - Commit: `faab689`
            """.trimIndent()
        )

        composeRule.onNodeWithTag("update_changelog_fallback").assertExists()
        composeRule.onNodeWithText("613bf94", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a very long release body renders inside the scrollable changelog`() {
        val longNotes = buildString {
            appendLine("### What's new")
            repeat(200) { index -> appendLine("- change number $index") }
        }

        renderDialog(longNotes)

        composeRule.onNodeWithTag("update_catalog_dialog").assertExists()
        composeRule.onNodeWithTag("update_changelog_list").assertExists()
        composeRule.onNodeWithText("change number 0", substring = true).assertExists()
    }

    @Test
    fun `the footer of the dialog still offers the release page`() {
        renderDialog(realReleaseBody)

        assertFalse("the dialog must not print raw markdown", strings.changelogEmptyFallback.contains("###"))
        composeRule.onNodeWithText(strings.viewReleaseButton).assertExists()
    }
}
