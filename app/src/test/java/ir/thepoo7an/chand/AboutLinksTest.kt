package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Test

class AboutLinksTest {

    private val canonical = "https://github.com/thepoo7an/chand-iran-currency-gold-crypto"

    @Test
    fun `about links point at the repository and its root files`() {
        val slug = AppLegalLinks.DEFAULT_REPOSITORY_SLUG
        assertEquals(canonical, AppLegalLinks.repositoryUrl(slug))
        assertEquals("$canonical/releases", AppLegalLinks.releasesUrl(slug))
        assertEquals("$canonical/issues", AppLegalLinks.issuesUrl(slug))
        assertEquals("$canonical/blob/main/SECURITY.md", AppLegalLinks.rootFileUrl(slug, "SECURITY.md"))
        assertEquals("$canonical/blob/main/LICENSE", AppLegalLinks.rootFileUrl(slug, "LICENSE"))
    }

    @Test
    fun `a blank or malformed slug falls back to the canonical repository`() {
        for (bad in listOf("", "   ", "no-slash", "a/b/c", "owner/repo?x=1", "owner name/repo", "../etc/passwd")) {
            assertEquals("slug '$bad'", canonical, AppLegalLinks.repositoryUrl(bad))
        }
    }

    @Test
    fun `a valid fork slug is used with surrounding spaces trimmed`() {
        assertEquals("https://github.com/someone/fork", AppLegalLinks.repositoryUrl("  someone/fork  "))
        assertEquals(
            "https://github.com/someone/fork/blob/main/PRIVACY.md",
            AppLegalLinks.privacyPolicyUrl("someone/fork", AppLanguage.FA)
        )
    }
}
