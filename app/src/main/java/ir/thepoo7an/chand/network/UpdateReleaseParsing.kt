package ir.thepoo7an.chand.network

/**
 * Pure GitHub release-notes parsing, release selection, APK ABI matching, and version comparison
 * helpers extracted from [AppUpdateService].
 */
internal object UpdateReleaseParsing {

    private val TIDY_INLINE_SPACES = Regex("""[ \t]{2,}""")
    private val NUMBERED_BULLET = Regex("""^\d+\.\s+""")
    private val BULLET_PREFIX = Regex("""^(?:[-*•]|\d+\.)\s+""")
    private val AUDIT_TRAIL_LINE = Regex("""^[-*•]?\s*(version|base|commit|generated)\s*:""", RegexOption.IGNORE_CASE)
    private val MARKDOWN_LINK = Regex("""\[([^\]]+)]\([^)]+\)""")
    private val BY_AUTHOR_LINK = Regex("""\s+by\s+@\S+\s+in\s+https?://\S+$""", RegexOption.IGNORE_CASE)
    private val IN_GITHUB_LINK = Regex("""\s+in\s+https?://github\.com/\S+$""", RegexOption.IGNORE_CASE)
    private val TAG_BUILD_NUMBER = Regex("""(?:build[-_]?|b)(\d+)""", RegexOption.IGNORE_CASE)
    private val TITLE_BUILD_NUMBER = Regex("""\(Build\s+(\d+)\)""", RegexOption.IGNORE_CASE)
    private val TITLE_SEMVER = Regex("""v(\d+(?:\.\d+)*)""", RegexOption.IGNORE_CASE)
    private val NON_VERSION_CHARS = Regex("[^0-9.]")

    /**
     * Parses GitHub Release markdown notes into structured changelog sections, filtering out
     * redundant APK file-list boilerplate, audit-trail commit lists, and maintainer footer lines.
     */
    fun parseReleaseNotes(rawBody: String): List<ChangelogSection> {
        val normalized = rawBody.replace("\r\n", "\n").trim()
        if (normalized.isBlank()) return emptyList()

        val lines = normalized.lines()
        val sections = mutableListOf<ChangelogSection>()
        var currentTitle: String? = null
        var currentItems = mutableListOf<String>()
        var skippingSection = false

        fun flushSection() {
            if (currentItems.isNotEmpty()) {
                sections.add(ChangelogSection(title = currentTitle, items = currentItems.toList()))
            }
            currentItems = mutableListOf()
        }

        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue

            if (isHorizontalRule(trimmed)) break

            if (trimmed.startsWith("#")) {
                flushSection()
                val headingText = cleanMarkdownInline(trimmed.trimStart('#').trim())
                val lower = headingText.lowercase()
                skippingSection = isDownloadHeading(headingText, lower) || isAuditTrailHeading(lower)
                currentTitle = headingText.takeIf { it.isNotBlank() && !skippingSection }
                continue
            }

            if (skippingSection) continue

            if (trimmed.startsWith("**Full Changelog**", ignoreCase = true) ||
                trimmed.startsWith("Full Changelog:", ignoreCase = true)
            ) {
                continue
            }

            if (isAuditTrailLine(trimmed)) continue

            val isBullet = trimmed.startsWith("- ") ||
                trimmed.startsWith("* ") ||
                trimmed.startsWith("• ") ||
                NUMBERED_BULLET.containsMatchIn(trimmed)

            val content = if (isBullet) {
                trimmed.replaceFirst(BULLET_PREFIX, "").trim()
            } else {
                trimmed
            }

            val cleaned = cleanMarkdownInline(content).replace(TIDY_INLINE_SPACES, " ")
            if (cleaned.isNotBlank()) {
                currentItems.add(cleaned)
            }
        }
        flushSection()
        return sections
    }

    private fun isHorizontalRule(line: String): Boolean =
        line.length >= 3 && line.all { it == line[0] } && (line[0] == '-' || line[0] == '*' || line[0] == '_')

    private fun isDownloadHeading(headingText: String, lower: String): Boolean =
        "download" in lower &&
            ("فایل نصب" in headingText || "📲" in headingText || lower.startsWith("download"))

    private fun isAuditTrailHeading(lower: String): Boolean =
        "changes since" in lower || "recent commits" in lower || lower == "commits" || lower == "commit list"

    private fun isAuditTrailLine(trimmed: String): Boolean =
        AUDIT_TRAIL_LINE.containsMatchIn(trimmed)

    private fun cleanMarkdownInline(text: String): String {
        var out = text
        out = out.replace(MARKDOWN_LINK, "$1")
        out = out.replace(BY_AUTHOR_LINK, "")
        out = out.replace(IN_GITHUB_LINK, "")
        out = out.replace("**", "").replace("__", "").replace("`", "")
        return out.trim()
    }

    fun selectLatestStableRelease(releases: List<GitHubReleaseDto>): GitHubReleaseDto? =
        releases.firstOrNull { !it.draft && !it.prerelease }

    fun parseRepoSlug(raw: String): Pair<String, String>? {
        val cleaned = raw.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .trim('/')
        val parts = cleaned.split('/').filter { it.isNotBlank() }
        if (parts.size < 2) return null
        return parts[0] to parts[1]
    }

    fun pickBestApkAsset(
        assets: List<GitHubReleaseAssetDto>,
        supportedAbis: Array<String>
    ): GitHubReleaseAssetDto? {
        val apkAssets = assets
            .filter { it.name.endsWith(".apk", ignoreCase = true) }
            .sortedBy { apkNameRank(it.name) }
        if (apkAssets.isEmpty()) return null

        for (abi in supportedAbis) {
            if (abi.isBlank()) continue
            val match = apkAssets.firstOrNull { it.name.contains(abi, ignoreCase = true) }
            if (match != null) return match
        }

        return apkAssets.firstOrNull { it.name.contains("universal", ignoreCase = true) }
            ?: apkAssets.first()
    }

    private fun apkNameRank(name: String): Int = when {
        name.startsWith(AppUpdateService.APK_PREFIX_CANONICAL, ignoreCase = true) -> 0
        name.startsWith(AppUpdateService.APK_PREFIX_LEGACY, ignoreCase = true) -> 1
        else -> 2
    }

    fun extractBuildNumber(release: GitHubReleaseDto): Int? {
        val tagMatch = TAG_BUILD_NUMBER.find(release.tagName)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (tagMatch != null) return tagMatch
        return TITLE_BUILD_NUMBER.find(release.name)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    fun extractCleanVersionName(release: GitHubReleaseDto): String {
        val tag = release.tagName.trim()
        if (tag.startsWith("v", ignoreCase = true)) {
            return tag.substring(1)
        }
        val titleSemver = TITLE_SEMVER.find(release.name)?.groupValues?.getOrNull(1)
        if (!titleSemver.isNullOrBlank()) return titleSemver
        return tag.ifBlank { release.name }
    }

    fun isRemoteNewer(
        currentVersionName: String,
        currentVersionCode: Int,
        remoteVersionName: String,
        remoteBuildCode: Int?
    ): Boolean {
        if (remoteBuildCode != null) {
            return remoteBuildCode > currentVersionCode
        }
        return compareVersionStrings(remoteVersionName, currentVersionName) > 0
    }

    fun compareVersionStrings(a: String, b: String): Int {
        val aParts = a.replace(NON_VERSION_CHARS, "").split('.').mapNotNull { it.toIntOrNull() }
        val bParts = b.replace(NON_VERSION_CHARS, "").split('.').mapNotNull { it.toIntOrNull() }
        if (aParts.isEmpty() || bParts.isEmpty()) return 0
        val maxLen = maxOf(aParts.size, bParts.size)
        for (i in 0 until maxLen) {
            val av = aParts.getOrElse(i) { 0 }
            val bv = bParts.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        return 0
    }
}
