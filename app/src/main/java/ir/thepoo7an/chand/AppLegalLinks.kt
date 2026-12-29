package ir.thepoo7an.chand

import ir.thepoo7an.chand.model.AppLanguage

/**
 * Public pages outside the app that the app itself links to.
 *
 * The privacy policy lives in the repository root (`PRIVACY.md` / `PRIVACY.en.md`) so the text users
 * are pointed at is exactly the text reviewed and versioned with the code — and exactly the URL
 * pasted into the Cafe Bazaar / Myket listing (see `docs/store-distribution.md`). The policy is
 * deliberately **not** inlined as strings in the app: one source of truth, one place to update.
 */
object AppLegalLinks {
    const val DEFAULT_REPOSITORY_SLUG = "thepoo7an/chand-iran-currency-gold-crypto"
    private val REPO_SLUG_PATTERN = Regex("""^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$""")

    /** File name of the policy in the repository root for the given UI language. */
    fun privacyPolicyFile(language: AppLanguage): String =
        if (language == AppLanguage.FA) "PRIVACY.md" else "PRIVACY.en.md"

    /** Browser URL of the repository home page; the same slug rules as [privacyPolicyUrl]. */
    fun repositoryUrl(repoSlug: String): String {
        val candidate = repoSlug.trim()
        val slug = if (REPO_SLUG_PATTERN.matches(candidate)) candidate else DEFAULT_REPOSITORY_SLUG
        return "https://github.com/$slug"
    }

    /**
     * Browser URL of the policy. A blank or malformed [repoSlug] falls back to the canonical
     * repository, and a valid fork slug gets a link to *its own* policy rather than to ours.
     */
    fun privacyPolicyUrl(repoSlug: String, language: AppLanguage): String {
        val candidate = repoSlug.trim()
        val slug = if (REPO_SLUG_PATTERN.matches(candidate)) candidate else DEFAULT_REPOSITORY_SLUG
        return "https://github.com/$slug/blob/main/${privacyPolicyFile(language)}"
    }
}
