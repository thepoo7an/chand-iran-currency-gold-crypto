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

    /** File name of the policy in the repository root for the given UI language. */
    fun privacyPolicyFile(language: AppLanguage): String =
        if (language == AppLanguage.FA) "PRIVACY.md" else "PRIVACY.en.md"

    /**
     * Browser URL of the policy. A blank [repoSlug] (the default before the user ever touches the
     * repository setting) falls back to the canonical repository, and a fork that changes the slug
     * gets a link to *its own* policy rather than to ours.
     */
    fun privacyPolicyUrl(repoSlug: String, language: AppLanguage): String =
        "${repositoryUrl(repoSlug)}/blob/main/${privacyPolicyFile(language)}"

    /**
     * The slug the user typed, trimmed, when it is a plain `owner/repo` pair; otherwise the canonical
     * repository. A slug with spaces, a query string or a third path segment would turn every link
     * in the About section into a page that does not exist, so it is refused rather than pasted in.
     */
    fun normalizedRepoSlug(repoSlug: String): String {
        val slug = repoSlug.trim()
        return if (SLUG_PATTERN.matches(slug)) slug else DEFAULT_REPOSITORY_SLUG
    }

    /** Base page of the repository, e.g. `https://github.com/owner/repo`. */
    fun repositoryUrl(repoSlug: String): String = "https://github.com/${normalizedRepoSlug(repoSlug)}"

    /** Page listing every published release with its notes (the changelog is linked from there). */
    fun releasesUrl(repoSlug: String): String = "${repositoryUrl(repoSlug)}/releases"

    /** New-issue page; the reporter lands on the same tracker the maintainer reads. */
    fun issuesUrl(repoSlug: String): String = "${repositoryUrl(repoSlug)}/issues"

    /** Files in the repository root that the About section links to, on the main branch. */
    fun rootFileUrl(repoSlug: String, fileName: String): String =
        "${repositoryUrl(repoSlug)}/blob/main/$fileName"

    private val SLUG_PATTERN = Regex("""[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}""")
}
