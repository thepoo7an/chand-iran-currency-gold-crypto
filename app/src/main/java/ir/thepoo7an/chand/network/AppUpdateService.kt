package ir.thepoo7an.chand.network

import android.os.Build
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import ir.thepoo7an.chand.BuildConfig
import ir.thepoo7an.chand.network.traffic.TrafficContext
import ir.thepoo7an.chand.network.traffic.TrafficOperationKind
import ir.thepoo7an.chand.network.traffic.TrafficOrigin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

@JsonClass(generateAdapter = true)
data class GitHubReleaseAssetDto(
    val name: String = "",
    @Json(name = "browser_download_url") val browserDownloadUrl: String = "",
    val size: Long = 0L
)

@JsonClass(generateAdapter = true)
data class GitHubReleaseDto(
    @Json(name = "tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
    @Json(name = "html_url") val htmlUrl: String = "",
    val prerelease: Boolean = false,
    val draft: Boolean = false,
    @Json(name = "published_at") val publishedAt: String = "",
    val assets: List<GitHubReleaseAssetDto> = emptyList()
)

interface GitHubReleaseApi {
    @GET("repos/{owner}/{repo}/releases/latest")
    suspend fun getLatestRelease(
        @Path("owner") owner: String,
        @Path("repo") repo: String
    ): GitHubReleaseDto

    @GET("repos/{owner}/{repo}/releases")
    suspend fun listReleases(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Query("per_page") perPage: Int = 5
    ): List<GitHubReleaseDto>
}

data class ChangelogSection(
    val title: String?,
    val items: List<String>
)

data class AppUpdateInfo(
    val currentVersionName: String,
    val currentVersionCode: Int,
    val latestVersionName: String,
    val latestVersionCode: Int?,
    val releaseTitle: String,
    val releaseNotes: String,
    val releasePageUrl: String,
    val downloadUrl: String,
    val matchedApkName: String,
    val matchedApkSizeBytes: Long,
    val publishedAtIso: String = "",
    val hasDirectApkAsset: Boolean = downloadUrl.endsWith(".apk", ignoreCase = true),
    val expectedPackageName: String = UpdateSecurityValidator.EXPECTED_PACKAGE_NAME,
    val expectedSha256: String = "",
    val hasVerifiedMetadata: Boolean = false
) {
    /**
     * Whether [other] describes the same release build. versionName comes from version.txt and is not
     * unique per build (two builds can both be "1.1.0"), so the build's versionCode is part of the
     * identity; the name is kept so a legacy release without a build number still matches itself.
     */
    fun isSameReleaseAs(other: AppUpdateInfo): Boolean =
        latestVersionCode == other.latestVersionCode && latestVersionName == other.latestVersionName
}

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data object RepoNotConfigured : AppUpdateState
    data class UpToDate(
        val currentVersionName: String,
        val currentVersionCode: Int,
        val checkedAtMillis: Long
    ) : AppUpdateState

    data class UpdateAvailable(val info: AppUpdateInfo) : AppUpdateState
    data class Error(
        val message: String,
        val reason: UpdateErrorReason = UpdateErrorReason.fromCode(message)
    ) : AppUpdateState
}

/**
 * GitHub Releases update checker & hardened in-app APK downloader.
 * Enforces HTTPS-only transfers with redirect downgrade checks, fetches & binds trusted release
 * metadata (package name, versionCode, download URL, size, SHA-256), verifies APK ZIP structure,
 * and preflights the production release signing certificate prior to launching Android's installer.
 */
class AppUpdateService(
    private val client: OkHttpClient = NetworkConfig.sharedClient,
    private val trustedHosts: Set<String> = UpdateSecurityValidator.DEFAULT_TRUSTED_HOSTS,
    private val apkInspector: ApkPackageInspector? = null
) {
    private val moshi: Moshi = Moshi.Builder().build()
    private val metadataAdapter by lazy { moshi.adapter(UpdateReleaseMetadataDto::class.java) }

    private val api: GitHubReleaseApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.github.com/")
            .client(NetworkConfig.clientFor(NetworkConfig.RequestProfile.UPDATE_CHECK, client))
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(GitHubReleaseApi::class.java)
    }

    private val downloadClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(15L, TimeUnit.SECONDS)
            .readTimeout(30L, TimeUnit.SECONDS)
            .writeTimeout(15L, TimeUnit.SECONDS)
            .callTimeout(0L, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private val checkDeduplicator = InFlightRequestDeduplicator<String, AppUpdateState>()

    suspend fun checkForUpdate(
        repoSlugInput: String,
        currentVersionName: String = BuildConfig.VERSION_NAME,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
        supportedAbis: Array<String> = Build.SUPPORTED_ABIS
    ): AppUpdateState = withContext(Dispatchers.IO) {
        val parsed = parseRepoSlug(repoSlugInput) ?: return@withContext AppUpdateState.RepoNotConfigured
        val (owner, repo) = parsed
        val dedupeKey = "${owner.lowercase()}/${repo.lowercase()}|$currentVersionCode|$currentVersionName|${supportedAbis.joinToString(",")}"
        val updateProfile = NetworkConfig.RequestProfile.UPDATE_CHECK

        // One logical check, however many calls it costs: the release lookup, its retry, and the metadata
        // asset. The dedupe key is unchanged; this only puts the origin in scope.
        TrafficContext.withOperation(
            kind = TrafficOperationKind.UPDATE_CHECK,
            origin = TrafficOrigin.UPDATE_CHECK
        ) { _ ->
        checkDeduplicator.execute(dedupeKey) {
            val lookup = lookUpRelease(owner, repo, updateProfile)
            val release = lookup.release
            val releaseListSucceeded = lookup.listSucceeded
            val lastFailure = lookup.lastFailure

            if (release == null) {
                return@execute if (releaseListSucceeded) {
                    AppUpdateState.UpToDate(
                        currentVersionName = currentVersionName,
                        currentVersionCode = currentVersionCode,
                        checkedAtMillis = System.currentTimeMillis()
                    )
                } else {
                    val reason = mapThrowableToUpdateError(lastFailure).reason
                    val code = if (reason == UpdateErrorReason.NETWORK_FAILURE) {
                        "release_fetch_failed"
                    } else {
                        reason.code
                    }
                    AppUpdateState.Error(message = code, reason = reason)
                }
            }

            val remoteBuild = extractBuildNumber(release)
            val remoteSemver = extractCleanVersionName(release)

            val newer = isRemoteNewer(
                currentVersionName = currentVersionName,
                currentVersionCode = currentVersionCode,
                remoteVersionName = remoteSemver,
                remoteBuildCode = remoteBuild
            )

            if (!newer) {
                return@execute AppUpdateState.UpToDate(
                    currentVersionName = currentVersionName,
                    currentVersionCode = currentVersionCode,
                    checkedAtMillis = System.currentTimeMillis()
                )
            }

            val safeReleasePageUrl = release.htmlUrl
                .takeIf { UpdateSecurityValidator.isSafeExternalHttpsUrl(it, trustedHosts) }
                .orEmpty()

            val apkAsset = pickBestApkAsset(release.assets, supportedAbis)
            val metadataAsset = findMetadataAsset(release.assets)

            if (metadataAsset != null) {
                if (apkAsset == null) {
                    return@execute AppUpdateState.Error(
                        message = UpdateErrorReason.METADATA_INVALID.code,
                        reason = UpdateErrorReason.METADATA_INVALID
                    )
                }
                return@execute withVerifiedMetadata(
                    release = release,
                    apkAsset = apkAsset,
                    metadataAsset = metadataAsset,
                    remoteBuild = remoteBuild,
                    remoteSemver = remoteSemver,
                    currentVersionName = currentVersionName,
                    currentVersionCode = currentVersionCode,
                    safeReleasePageUrl = safeReleasePageUrl
                )
            }

            if (apkAsset != null && apkAsset.browserDownloadUrl.trim().startsWith("http://", ignoreCase = true)) {
                return@execute AppUpdateState.Error(
                    message = UpdateErrorReason.HTTPS_VALIDATION_FAILED.code,
                    reason = UpdateErrorReason.HTTPS_VALIDATION_FAILED
                )
            }

            browserOnlyUpdate(
                release = release,
                apkAsset = apkAsset,
                remoteSemver = remoteSemver,
                remoteBuild = remoteBuild,
                currentVersionName = currentVersionName,
                currentVersionCode = currentVersionCode,
                safeReleasePageUrl = safeReleasePageUrl
            )
        }
        }
    }

    /**
     * The release publishes no `chand-update-metadata.json`, so there is no SHA-256 to verify against: the
     * APK is offered as a browser download and is never handed to the in-app installer.
     */
    private fun browserOnlyUpdate(
        release: GitHubReleaseDto,
        apkAsset: GitHubReleaseAssetDto?,
        remoteSemver: String,
        remoteBuild: Int?,
        currentVersionName: String,
        currentVersionCode: Int,
        safeReleasePageUrl: String
    ): AppUpdateState = AppUpdateState.UpdateAvailable(
        AppUpdateInfo(
            currentVersionName = currentVersionName,
            currentVersionCode = currentVersionCode,
            latestVersionName = remoteSemver,
            latestVersionCode = remoteBuild,
            releaseTitle = release.name.ifBlank { release.tagName },
            releaseNotes = release.body.trim(),
            releasePageUrl = safeReleasePageUrl,
            downloadUrl = apkAsset?.browserDownloadUrl?.takeIf { it.isNotBlank() } ?: safeReleasePageUrl,
            matchedApkName = apkAsset?.name ?: APK_NAME_PLACEHOLDER,
            matchedApkSizeBytes = apkAsset?.size ?: 0L,
            publishedAtIso = release.publishedAt,
            hasDirectApkAsset = false,
            expectedPackageName = UpdateSecurityValidator.EXPECTED_PACKAGE_NAME,
            expectedSha256 = "",
            hasVerifiedMetadata = false
        )
    )

    /** What the two release lookups produced, including *why* nothing came back. */
    private class ReleaseLookup(
        val release: GitHubReleaseDto?,
        /** The list answered, so "no stable release" is a real answer rather than a network failure. */
        val listSucceeded: Boolean,
        val lastFailure: Throwable?
    )

    /**
     * The release to consider: `releases/latest`, retried; and if that fails, the first page of releases
     * filtered to stable ones. The two attempts are kept apart from the state machine that decides between
     * "up to date" and "error", because only the second attempt's success can tell those apart.
     */
    private suspend fun lookUpRelease(
        owner: String,
        repo: String,
        profile: NetworkConfig.RequestProfile
    ): ReleaseLookup {
        val latest: GitHubReleaseDto? = try {
            NetworkConfig.retrySuspend(
                maxAttempts = profile.defaultMaxAttempts,
                baseDelayMillis = profile.baseDelayMillis,
                maxDelayMillis = profile.maxDelayMillis
            ) {
                api.getLatestRelease(owner, repo)
            }.takeUnless { it.draft || it.prerelease }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            // Only a failed request falls back to the list. A latest release that is a draft or a
            // pre-release is an answer: it goes back as "nothing usable", not as another attempt.
            return listFallback(owner, repo, profile, t)
        }
        return ReleaseLookup(latest, listSucceeded = false, lastFailure = null)
    }

    /** The second attempt, only after `releases/latest` failed. */
    private suspend fun listFallback(
        owner: String,
        repo: String,
        profile: NetworkConfig.RequestProfile,
        latestFailure: Throwable
    ): ReleaseLookup {
        return try {
            val list = NetworkConfig.retrySuspend(
                maxAttempts = profile.defaultMaxAttempts,
                baseDelayMillis = profile.baseDelayMillis,
                maxDelayMillis = profile.maxDelayMillis
            ) {
                api.listReleases(owner, repo, perPage = 10)
            }
            ReleaseLookup(selectLatestStableRelease(list), listSucceeded = true, lastFailure = latestFailure)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            ReleaseLookup(null, listSucceeded = false, lastFailure = t)
        }
    }

    /**
     * The release publishes `chand-update-metadata.json`, so its APK has a checksum and a signer the
     * installer can verify. Anything wrong here is a refusal (an error state), never a browser-download
     * fallback: a release that claims metadata but fails to match it must not be offered at all.
     */
    private suspend fun withVerifiedMetadata(
        release: GitHubReleaseDto,
        apkAsset: GitHubReleaseAssetDto,
        metadataAsset: GitHubReleaseAssetDto,
        remoteBuild: Int?,
        remoteSemver: String,
        currentVersionName: String,
        currentVersionCode: Int,
        safeReleasePageUrl: String
    ): AppUpdateState = try {
        val rawMeta = fetchHttpsText(metadataAsset.browserDownloadUrl)
        val metadataDto = runCatching { metadataAdapter.fromJson(rawMeta) }.getOrNull()
            ?: throw AppUpdateException(
                UpdateErrorReason.METADATA_INVALID,
                "Malformed update metadata JSON"
            )
        val verifiedArtifact = UpdateSecurityValidator.validateAndBindArtifactMetadata(
            metadata = metadataDto,
            expectedApkName = apkAsset.name,
            expectedDownloadUrl = apkAsset.browserDownloadUrl,
            expectedAssetSizeBytes = apkAsset.size,
            expectedReleaseBuildCode = remoteBuild,
            currentVersionCode = currentVersionCode,
            trustedHosts = trustedHosts
        )
        val info = AppUpdateInfo(
            currentVersionName = currentVersionName,
            currentVersionCode = currentVersionCode,
            latestVersionName = metadataDto.versionName.ifBlank { remoteSemver },
            latestVersionCode = verifiedArtifact.versionCode,
            releaseTitle = release.name.ifBlank { release.tagName },
            releaseNotes = release.body.trim(),
            releasePageUrl = safeReleasePageUrl,
            downloadUrl = verifiedArtifact.downloadUrl,
            matchedApkName = apkAsset.name,
            matchedApkSizeBytes = verifiedArtifact.sizeBytes,
            publishedAtIso = release.publishedAt,
            hasDirectApkAsset = true,
            expectedPackageName = verifiedArtifact.packageName,
            expectedSha256 = verifiedArtifact.sha256,
            hasVerifiedMetadata = true
        )
        AppUpdateState.UpdateAvailable(info)
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        val mapped = mapThrowableToUpdateError(t)
        AppUpdateState.Error(message = mapped.reason.code, reason = mapped.reason)
    }

    /** The metadata GET: an HTTPS request that refuses to follow a redirect off the trusted hosts. */
    private suspend fun fetchHttpsText(url: String): String = transport.fetchText(url)

    private val transport by lazy {
        VerifiedHttpsTransport(
            client = downloadClient,
            trustedHosts = trustedHosts,
            onFailure = this::mapThrowableToUpdateError
        )
    }

    /**
     * Downloads an update APK strictly over HTTPS from a trusted host (rejecting plain HTTP,
     * HTTPS->HTTP redirect downgrades, and untrusted final URLs), verifies byte length,
     * SHA-256 checksum, full ZIP/APK structure, package name, versionCode upgrade monotonicity,
     * and production release signing certificate before atomically committing [destinationFile].
     */
    /**
     * What the caller claims it is installing. The guards run **before** a byte is fetched, and the same
     * object is what the downloaded bytes are checked against afterwards.
     */
    private class ApkExpectations(
        val expectedSizeBytes: Long,
        val expectedSha256: String,
        val expectedPackageName: String,
        val expectedVersionCode: Int?,
        val currentVersionCode: Int,
        val expectedReleaseCertSha256: String,
        val apkInspector: ApkPackageInspector
    )

    /** How much arrived, so the last progress update can report a real total. */
    private class DownloadOutcome(
        val downloadedBytes: Long,
        val totalBytes: Long
    )

    suspend fun downloadApk(
        downloadUrl: String,
        destinationFile: File,
        expectedSizeBytes: Long = 0L,
        expectedSha256: String = "",
        expectedPackageName: String = UpdateSecurityValidator.EXPECTED_PACKAGE_NAME,
        expectedVersionCode: Int? = null,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
        expectedReleaseCertSha256: String = BuildConfig.EXPECTED_RELEASE_CERT_SHA256,
        apkInspector: ApkPackageInspector? = this.apkInspector,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        UpdateSecurityValidator.validateHttpsUrl(downloadUrl, trustedHosts)
        val expectations = expectationsFor(
            expectedSizeBytes = expectedSizeBytes,
            expectedSha256 = expectedSha256,
            expectedPackageName = expectedPackageName,
            expectedVersionCode = expectedVersionCode,
            currentVersionCode = currentVersionCode,
            expectedReleaseCertSha256 = expectedReleaseCertSha256,
            apkInspector = apkInspector
        )

        destinationFile.parentFile?.mkdirs()
        UpdateSecurityValidator.checkAvailableStorage(destinationFile.parentFile, expectedSizeBytes)

        val tempFile = File(destinationFile.parentFile, "${destinationFile.name}.part")
        if (tempFile.exists()) tempFile.delete()

        try {
            // The download is one logical operation even though it covers a single streaming call, and it
            // covers the verification too: an APK that arrived but did not verify failed the operation.
            TrafficContext.withOperation(
                kind = TrafficOperationKind.UPDATE_DOWNLOAD,
                origin = TrafficOrigin.UPDATE_DOWNLOAD
            ) { _ ->
                val outcome = streamApkToTemp(
                    downloadUrl = downloadUrl,
                    tempFile = tempFile,
                    expectations = expectations,
                    onProgress = onProgress
                )
                commitVerifiedApk(
                    tempFile = tempFile,
                    destinationFile = destinationFile,
                    outcome = outcome,
                    expectations = expectations,
                    onProgress = onProgress
                )
            }
        } catch (ce: CancellationException) {
            tempFile.delete()
            throw ce
        } catch (t: Throwable) {
            tempFile.delete()
            throw mapThrowableToUpdateError(t)
        }
    }

    /** The refusals that need no network: a bad URL, checksum, package, version, size, or no inspector. */
    private fun expectationsFor(
        expectedSizeBytes: Long,
        expectedSha256: String,
        expectedPackageName: String,
        expectedVersionCode: Int?,
        currentVersionCode: Int,
        expectedReleaseCertSha256: String,
        apkInspector: ApkPackageInspector?
    ): ApkExpectations {
        if (!UpdateSecurityValidator.isValidSha256Hex(expectedSha256)) {
            throw AppUpdateException(
                UpdateErrorReason.METADATA_INVALID,
                "Trusted SHA-256 checksum is required before downloading APK"
            )
        }
        if (expectedPackageName != UpdateSecurityValidator.EXPECTED_PACKAGE_NAME) {
            throw AppUpdateException(
                UpdateErrorReason.WRONG_PACKAGE_NAME,
                "Expected package name $expectedPackageName is not ${UpdateSecurityValidator.EXPECTED_PACKAGE_NAME}"
            )
        }
        if (expectedVersionCode != null && expectedVersionCode <= currentVersionCode) {
            throw AppUpdateException(
                UpdateErrorReason.OLDER_OR_EQUAL_VERSION,
                "Update versionCode $expectedVersionCode is not newer than $currentVersionCode"
            )
        }
        if (expectedSizeBytes > UpdateSecurityValidator.MAX_APK_SIZE_BYTES ||
            (expectedSizeBytes in 1L until UpdateSecurityValidator.MIN_APK_SIZE_BYTES)
        ) {
            throw AppUpdateException(
                UpdateErrorReason.UNREASONABLE_FILE_SIZE,
                "Expected APK size out of bounds: $expectedSizeBytes"
            )
        }
        val inspector = apkInspector ?: throw AppUpdateException(
            UpdateErrorReason.CORRUPTED_APK,
            "APK package inspector is required for pre-install verification"
        )
        return ApkExpectations(
            expectedSizeBytes = expectedSizeBytes,
            expectedSha256 = expectedSha256,
            expectedPackageName = expectedPackageName,
            expectedVersionCode = expectedVersionCode,
            currentVersionCode = currentVersionCode,
            expectedReleaseCertSha256 = expectedReleaseCertSha256,
            apkInspector = inspector
        )
    }

    /**
     * Fetches the APK into [tempFile] and reports progress while it does. Everything here is "did the bytes
     * arrive": the HTTP status, the announced length against the size limits, and the loop's own count
     * against that length. Whether the bytes are *the right* APK is [commitVerifiedApk]'s question.
     */
    private suspend fun streamApkToTemp(
        downloadUrl: String,
        tempFile: File,
        expectations: ApkExpectations,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): DownloadOutcome = transport.execute(
            url = downloadUrl,
            acceptHeader = "application/vnd.android.package-archive, application/octet-stream"
        ).use { response ->
            if (!response.isSuccessful) {
                throw AppUpdateException(
                    UpdateErrorReason.NETWORK_FAILURE,
                    "HTTP ${response.code} downloading update"
                )
            }
            val body = response.body ?: throw AppUpdateException(
                UpdateErrorReason.INCOMPLETE_DOWNLOAD,
                "Empty response body"
            )
            val rawContentLength = body.contentLength()
            if (rawContentLength == 0L) {
                throw AppUpdateException(
                    UpdateErrorReason.INCOMPLETE_DOWNLOAD,
                    "Server returned 0-byte APK response"
                )
            }
            if (rawContentLength > UpdateSecurityValidator.MAX_APK_SIZE_BYTES) {
                throw AppUpdateException(
                    UpdateErrorReason.UNREASONABLE_FILE_SIZE,
                    "Reported Content-Length ($rawContentLength) exceeds maximum allowed APK size"
                )
            }
            if (rawContentLength in 1L until UpdateSecurityValidator.MIN_APK_SIZE_BYTES) {
                throw AppUpdateException(
                    UpdateErrorReason.INCOMPLETE_DOWNLOAD,
                    "Reported Content-Length ($rawContentLength) is smaller than valid APK minimum"
                )
            }
            val headerLen = rawContentLength.takeIf { it > 0L } ?: 0L
            val totalBytes = if (headerLen > 0L) headerLen else expectations.expectedSizeBytes.coerceAtLeast(0L)
            UpdateSecurityValidator.checkAvailableStorage(tempFile.parentFile, totalBytes)

            var downloadedBytes = 0L
            var lastReportedBytes = 0L
            onProgress(0L, totalBytes)

            try {
                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(DEFAULT_DOWNLOAD_BUFFER_SIZE)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read > 0) {
                                downloadedBytes += read
                                if (downloadedBytes > UpdateSecurityValidator.MAX_APK_SIZE_BYTES) {
                                    throw AppUpdateException(
                                        UpdateErrorReason.UNREASONABLE_FILE_SIZE,
                                        "Stream exceeded maximum allowed APK size"
                                    )
                                }
                                output.write(buffer, 0, read)
                                if (downloadedBytes - lastReportedBytes >= PROGRESS_REPORT_STEP_BYTES) {
                                    lastReportedBytes = downloadedBytes
                                    onProgress(downloadedBytes, totalBytes)
                                }
                            }
                        }
                        output.flush()
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                throw mapThrowableToUpdateError(t)
            }

            if (downloadedBytes == 0L || downloadedBytes < UpdateSecurityValidator.MIN_APK_SIZE_BYTES) {
                throw AppUpdateException(
                    UpdateErrorReason.INCOMPLETE_DOWNLOAD,
                    "Downloaded APK is empty or truncated ($downloadedBytes bytes)"
                )
            }
            if (headerLen > 0L && downloadedBytes != headerLen) {
                throw AppUpdateException(
                    UpdateErrorReason.INCOMPLETE_DOWNLOAD,
                    "Incomplete download ($downloadedBytes / $headerLen bytes)"
                )
            }
            DownloadOutcome(downloadedBytes = downloadedBytes, totalBytes = totalBytes)
        }

    /**
     * The other question: are these bytes the release we asked for? Checksum, size, ZIP/APK structure,
     * package name, version monotonicity and the release signing certificate, and only then the temp file
     * becomes the real one.
     */
    private fun commitVerifiedApk(
        tempFile: File,
        destinationFile: File,
        outcome: DownloadOutcome,
        expectations: ApkExpectations,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): File {
        UpdateSecurityValidator.verifyDownloadedApkForInstall(
            apkFile = tempFile,
            expectedSha256 = expectations.expectedSha256,
            expectedSizeBytes = expectations.expectedSizeBytes,
            expectedPackageName = expectations.expectedPackageName,
            expectedVersionCode = expectations.expectedVersionCode,
            currentVersionCode = expectations.currentVersionCode,
            expectedReleaseCertSha256 = expectations.expectedReleaseCertSha256,
            apkInspector = expectations.apkInspector
        )

        onProgress(
            outcome.downloadedBytes,
            if (outcome.totalBytes > 0L) outcome.totalBytes else outcome.downloadedBytes
        )

        if (destinationFile.exists()) {
            destinationFile.delete()
        }
        if (!tempFile.renameTo(destinationFile)) {
            try {
                tempFile.copyTo(destinationFile, overwrite = true)
                tempFile.delete()
            } catch (t: Throwable) {
                destinationFile.delete()
                throw mapThrowableToUpdateError(t)
            }
        }
        return destinationFile
    }

    private fun findMetadataAsset(assets: List<GitHubReleaseAssetDto>): GitHubReleaseAssetDto? =
        assets.firstOrNull {
            it.name.trim().equals(UpdateSecurityValidator.METADATA_PRIMARY_FILENAME, ignoreCase = true)
        } ?: assets.firstOrNull {
            it.name.trim().equals(UpdateSecurityValidator.METADATA_FALLBACK_FILENAME, ignoreCase = true)
        }

    private fun mapThrowableToUpdateError(t: Throwable?): AppUpdateException {
        if (t is AppUpdateException) return t
        if (t == null) {
            return AppUpdateException(UpdateErrorReason.NETWORK_FAILURE, "Update network failure")
        }
        if (hasCause<SSLException>(t)) {
            return AppUpdateException(
                UpdateErrorReason.HTTPS_VALIDATION_FAILED,
                t.message ?: "TLS/HTTPS validation failed",
                t
            )
        }
        if (UpdateSecurityValidator.isInsufficientStorageCause(t)) {
            return AppUpdateException(
                UpdateErrorReason.INSUFFICIENT_STORAGE,
                t.message ?: "Insufficient storage space",
                t
            )
        }
        return AppUpdateException(
            UpdateErrorReason.NETWORK_FAILURE,
            t.message ?: "Network failure during update",
            t
        )
    }

    private inline fun <reified T : Throwable> hasCause(t: Throwable): Boolean {
        var cur: Throwable? = t
        while (cur != null) {
            if (cur is T) return true
            cur = cur.cause
        }
        return false
    }

    companion object {
        private const val DEFAULT_DOWNLOAD_BUFFER_SIZE = 16 * 1024
        private const val PROGRESS_REPORT_STEP_BYTES = 48 * 1024L

        /** Artifact prefix published from the Nerkhnama rename onwards. */
        const val APK_PREFIX_CANONICAL = "Nerkhnama-"

        /**
         * Artifact prefix of every release published before the rename. Kept as a first-class
         * alternative, not as a fallback hack: users already on those builds must keep updating.
         */
        const val APK_PREFIX_LEGACY = "Chand-"

        /** Label for a release that offers no direct APK asset at all (nothing to download yet). */
        const val APK_NAME_PLACEHOLDER = "Nerkhnama-release.apk"

        fun hasApkZipMagicHeader(file: File): Boolean {
            if (!file.exists() || !file.isFile || file.length() < 4L) return false
            return runCatching {
                RandomAccessFile(file, "r").use { raf ->
                    val magic = ByteArray(4)
                    val read = raf.read(magic)
                    read == 4 &&
                        magic[0] == 0x50.toByte() &&
                        magic[1] == 0x4B.toByte() &&
                        magic[2] == 0x03.toByte() &&
                        magic[3] == 0x04.toByte()
                }
            }.getOrDefault(false)
        }

        /**
         * Parses GitHub Release markdown notes into structured changelog sections, filtering out
         * redundant APK file-list boilerplate and Full Changelog URL lines while keeping clean
         * bilingual release bullets.
         *
         * Three kinds of text are deliberately dropped, because they are for maintainers and were
         * reaching the update dialog as if they were release notes:
         * - the download section (the dialog has its own download button),
         * - the audit trail this repository's release body appends below it (`### Changes since
         *   \`v1.4.0\`` with commit subjects and hashes) and the generated footer after the horizontal
         *   rule (`- Version:`, `- Base:`, `- Commit:`, `- Generated:`),
         * - markdown left-overs inside titles (backticks, bold, links).
         *
         * An empty result means "nothing worth showing", and the dialog prints its release-page
         * fallback instead of a wall of hashes.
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

                // Everything after the horizontal rule is the footer our release workflow appends
                // (base tag, commit, timestamp). A user reading "what changed" does not need it.
                if (isHorizontalRule(trimmed)) break

                if (trimmed.startsWith("#")) {
                    flushSection()
                    val headingText = cleanMarkdownInline(trimmed.trimStart('#').trim())
                    val lower = headingText.lowercase()
                    skippingSection = isDownloadHeading(headingText, lower) || isAuditTrailHeading(lower)
                    currentTitle = headingText.takeIf { it.isNotBlank() && !skippingSection }
                    continue
                }

                if (skippingSection) {
                    continue
                }

                if (trimmed.startsWith("**Full Changelog**", ignoreCase = true) ||
                    trimmed.startsWith("Full Changelog:", ignoreCase = true)
                ) {
                    continue
                }

                if (isAuditTrailLine(trimmed)) {
                    continue
                }

                val isBullet = trimmed.startsWith("- ") ||
                    trimmed.startsWith("* ") ||
                    trimmed.startsWith("• ") ||
                    Regex("""^\d+\.\s+""").containsMatchIn(trimmed)

                val content = if (isBullet) {
                    trimmed
                        .replaceFirst(Regex("""^(?:[-*•]|\d+\.)\s+"""), "")
                        .trim()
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

        /** Runs of spaces/tabs inside one line; a copy-pasted note should not keep its indentation. */
        private val TIDY_INLINE_SPACES = Regex("""[ \t]{2,}""")

        /** `---`, `***`, `___`: the separator the release body puts before its maintainer footer. */
        private fun isHorizontalRule(line: String): Boolean =
            line.length >= 3 && line.all { it == line[0] } && (line[0] == '-' || line[0] == '*' || line[0] == '_')

        /** The APK file list. The dialog has its own download button, so these lines are noise there. */
        private fun isDownloadHeading(headingText: String, lower: String): Boolean =
            "download" in lower &&
                ("فایل نصب" in headingText || "📲" in headingText || lower.startsWith("download"))

        /**
         * `### Changes since \`v1.4.0\`` / `### Recent commits`: the automatically generated commit
         * list (`- fix(sources): ... (8abc236)`, including the reverts of the review round-trip).
         * It duplicates the summary, and a hash means nothing to a user deciding whether to update.
         */
        private fun isAuditTrailHeading(lower: String): Boolean =
            "changes since" in lower || "recent commits" in lower || lower == "commits" || lower == "commit list"

        /** `- Version: v1.4.1` / `- Base: v1.4.0` / `- Commit: faab689` / `- Generated: ...` footer lines. */
        private fun isAuditTrailLine(trimmed: String): Boolean =
            Regex("""^[-*•]?\s*(version|base|commit|generated)\s*:""", RegexOption.IGNORE_CASE)
                .containsMatchIn(trimmed)

        private fun cleanMarkdownInline(text: String): String {
            var out = text
            out = out.replace(Regex("""\[([^\]]+)]\([^)]+\)"""), "$1")
            out = out.replace(Regex("""\s+by\s+@\S+\s+in\s+https?://\S+$""", RegexOption.IGNORE_CASE), "")
            out = out.replace(Regex("""\s+in\s+https?://github\.com/\S+$""", RegexOption.IGNORE_CASE), "")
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

        /**
         * Picks the APK that fits this device, independent of the product name.
         *
         * Releases published after the Nerkhnama rename carry `Nerkhnama-*` assets; every release
         * published before it carries `Chand-*`. Both are accepted on purpose: an install that
         * already exists must keep updating, and the ABI matching only looks at the architecture
         * token, so a rename can never redirect a device to the wrong build. When one release
         * carries both prefixes for the same ABI the canonical `Nerkhnama-*` asset wins, and the
         * ordering is stable so the choice never depends on the API's asset order.
         */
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

        /**
         * Canonical > legacy > anything else. The three ranks are what keeps a mixed release
         * deterministic; unchanged ordering inside a rank preserves the API's own preference.
         */
        private fun apkNameRank(name: String): Int = when {
            name.startsWith(APK_PREFIX_CANONICAL, ignoreCase = true) -> 0
            name.startsWith(APK_PREFIX_LEGACY, ignoreCase = true) -> 1
            else -> 2
        }

        fun extractBuildNumber(release: GitHubReleaseDto): Int? {
            val tagMatch = Regex("""(?:build[-_]?|b)(\d+)""", RegexOption.IGNORE_CASE)
                .find(release.tagName)
                ?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (tagMatch != null) return tagMatch

            val titleMatch = Regex("""\(Build\s+(\d+)\)""", RegexOption.IGNORE_CASE)
                .find(release.name)
                ?.groupValues?.getOrNull(1)?.toIntOrNull()
            return titleMatch
        }

        fun extractCleanVersionName(release: GitHubReleaseDto): String {
            val tag = release.tagName.trim()
            if (tag.startsWith("v", ignoreCase = true)) {
                return tag.substring(1)
            }
            val titleSemver = Regex("""v(\d+(?:\.\d+)*)""", RegexOption.IGNORE_CASE)
                .find(release.name)
                ?.groupValues?.getOrNull(1)
            if (!titleSemver.isNullOrBlank()) return titleSemver
            return tag.ifBlank { release.name }
        }

        fun isRemoteNewer(
            currentVersionName: String,
            currentVersionCode: Int,
            remoteVersionName: String,
            remoteBuildCode: Int?
        ): Boolean {
            // versionCode is the only ordering signal: versionName is a human-facing semver from
            // version.txt and is not tied to the build counter (1.0.62 -> 1.1.0 is a new build, and a
            // name can stay the same across builds). The name is only consulted for a legacy release
            // whose tag and title carry no build number at all.
            if (remoteBuildCode != null) {
                return remoteBuildCode > currentVersionCode
            }
            return compareVersionStrings(remoteVersionName, currentVersionName) > 0
        }

        fun compareVersionStrings(a: String, b: String): Int {
            val aParts = a.replace(Regex("[^0-9.]"), "").split('.').mapNotNull { it.toIntOrNull() }
            val bParts = b.replace(Regex("[^0-9.]"), "").split('.').mapNotNull { it.toIntOrNull() }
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
}
