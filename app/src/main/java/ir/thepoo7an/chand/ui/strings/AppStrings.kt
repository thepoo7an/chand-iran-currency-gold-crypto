package ir.thepoo7an.chand.ui.strings

import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AssetCategory
import ir.thepoo7an.chand.network.ProviderFailureKind
import ir.thepoo7an.chand.network.UpdateErrorReason

data class ChandStrings(
    val appTitle: String,
    val marketTab: String,
    val converterTab: String,
    val liveBadge: String,
    val delayedBadge: String,
    val cachedBadge: String,
    val unavailableBadge: String,
    val disputedLabel: String,
    val singleSourceLabel: String,
    val updating: String,
    val delayedBanner: String,
    val offlineCachedBanner: String,
    val offlineReferenceBanner: String,
    val searchPlaceholder: String,
    val pinnedSectionTitle: String,
    val allMarketsTitle: String,
    val emptySearchTitle: String,
    val emptySearchSubtitle: String,
    val emptyPinnedTitle: String,
    val emptyPinnedSubtitle: String,
    val tomanUnit: String,
    val usdUnit: String,
    val high24h: String,
    val low24h: String,
    val sourceLabel: String,
    val intrinsicEstimateLabel: String,
    val bubbleEstimateLabel: String,
    val convertThisAsset: String,
    val pinAsset: String,
    val unpinAsset: String,
    val converterTitle: String,
    val fromLabel: String,
    val toLabel: String,
    val swapLabel: String,
    val quickEquivalentTitle: String,
    val selectAssetTitle: String,
    val settingsTitle: String,
    val themeSection: String,
    val themeLight: String,
    val themeDark: String,
    val themeAmoled: String,
    val languageSection: String,
    val langPersian: String,
    val langEnglish: String,
    val persianDigitsLabel: String,
    val layoutSection: String,
    val layoutGrid: String,
    val layoutList: String,
    val watchlistTitle: String,
    val watchlistSubtitle: String,
    val autoRefreshSection: String,
    val manualRefreshOnly: String,
    val secondsUnit: String,
    val retryLabel: String,
    val lastUpdatePrefix: String,
    val ratePerOnePrefix: String,
    val categoryAll: String,
    val categoryPinned: String,
    val categoryFiat: String,
    val categoryGold: String,
    val categoryCrypto: String,
    val categoryOil: String,
    val tomanAssetName: String,
    val chartInteractiveHint: String,
    val widgetSection: String,
    val widgetTranslucentLabel: String,
    val widgetOpacityLabel: String,
    val widgetHeroAssetLabel: String,
    val widgetPreviewTitle: String,
    val widgetLockPreviewTitle: String,
    val rangeHighLabel: String,
    val rangeLowLabel: String,
    val historyUnavailable: String,
    val updateSection: String,
    val currentVersionLabel: String,
    val checkUpdatesButton: String,
    val checkingUpdatesLabel: String,
    val upToDateLabel: String,
    val updateAvailableTitle: String,
    val downloadUpdateButton: String,
    val viewReleaseButton: String,
    val githubRepoLabel: String,
    val githubRepoPlaceholder: String,
    val updateRepoMissingHint: String,
    val updateCheckErrorLabel: String,
    val laterButton: String,
    val updateCatalogTitle: String,
    val changelogTitle: String,
    val changelogEmptyFallback: String,
    val newVersionLabel: String,
    val downloadingUpdateLabel: String,
    val downloadCompleteLabel: String,
    val installUpdateButton: String,
    val grantInstallPermissionButton: String,
    val installPermissionHint: String,
    val cancelDownloadButton: String,
    val downloadFailedLabel: String,
    val retryDownloadButton: String,
    val openUpdateCatalogButton: String,
    val openInBrowserFallback: String,
    val publishedAtPrefix: String,
    val networkUnavailableBanner: String,
    val liveConfigSection: String,
    val liveConfigSubtitle: String,
    val liveConfigSyncButton: String,
    val liveConfigSyncingLabel: String,
    val liveConfigResetButton: String,
    val liveConfigBuiltInLabel: String,
    val liveConfigVersionPrefix: String,
    val liveConfigLastSyncPrefix: String,
    val liveConfigUrlLabel: String,
    val liveConfigUrlPlaceholder: String,
    val liveConfigSyncedToast: String,
    val liveConfigNoRemoteLabel: String,
    val liveConfigIncompatibleLabel: String,
    val liveConfigErrorLabel: String,
    val liveConfigChangesTitle: String,
    val liveConfigOverridesActiveLabel: String,
    val liveConfigDefaultSummary: String,
    val chartsDisabledNotice: String,
    val updateErrorNetwork: String,
    val updateErrorInvalidUrl: String,
    val updateErrorHttpsFailed: String,
    val updateErrorChecksumMismatch: String,
    val updateErrorMetadataInvalid: String,
    val updateErrorCorruptedApk: String,
    val updateErrorWrongPackage: String,
    val updateErrorOlderVersion: String,
    val updateErrorUnexpectedSigner: String,
    val updateErrorInsufficientStorage: String,
    val updateErrorUnreasonableSize: String,
    val updateErrorIncompleteDownload: String,
    val updateErrorInstallFailed: String,
    val sourceBreakdownTitle: String,
    val sourceBreakdownSubtitle: String,
    val calculatedMainPriceLabel: String,
    val primaryMainPriceLabel: String,
    val lastSuccessfulUpdateLabel: String,
    val configuredSourcesCountPrefix: String,
    val sourceTimestampLabel: String,
    val sourceTimestampUnavailable: String,
    val sourceTimestampUnknown: String,
    val sourceTimestampDateOnly: String,
    val sourceTimestampFuture: String,
    val sourceRawTimestampLabel: String,
    val sourceServedFromSnapshotLabel: String,
    val sourceEvidenceUsedPrefix: String,
    val sourceEvidenceWithoutTimestampSuffix: String,
    val sourceEvidenceStaleSuffix: String,
    val contributionReasonFresh: String,
    val contributionReasonStale: String,
    val contributionReasonDateOnly: String,
    val contributionReasonFuture: String,
    val contributionReasonUnknownTime: String,
    val sourceContributedYes: String,
    val sourceContributedNo: String,
    val sourcePrimaryTag: String,
    val sourceRawQuotePrefix: String,
    val sourceUnitCurrencyToman: String,
    val sourceStatusIncluded: String,
    val sourceStatusRejected: String,
    val sourceStatusDelayed: String,
    val sourceStatusUnavailable: String,
    val sourceStatusInvalid: String,
    val exclusionReasonValidationFailure: String,
    val exclusionReasonDisagreement: String,
    val exclusionReasonStale: String,
    val exclusionReasonInvalid: String,
    val exclusionReasonMissingData: String,
    val exclusionReasonProviderFailure: String,
    val sourceNoRecordsNotice: String,
    val sourceTapHint: String,
    val usdPerBarrelUnit: String,
    val usdPerBarrelShortUnit: String,
    val oilTomanEstimatePrefix: String,
    val change24hUnavailable: String,
    val sourceUnitCurrencyUsdPerBarrel: String,
    val chartModeLine: String,
    val chartModeBar: String,
    val chartPointsSuffix: String,
    val chartGapDetectedNotice: String,
    val periodChangeLabel: String,
    val change24hLabel: String,
    /**
     * Label for a change measured from the start of the drawn range to the point the user is scrubbing.
     * Deliberately not "24h change": the series' first sample is not the exchange's 24h open.
     */
    val chartPointChangeLabel: String,
    val supportDevCardTitle: String,
    val supportDevCardSubtitle: String,
    val supportDevOpenRepo: String,
    val supportCardToggleLabel: String,
    val lockScreenPreAndroid12Notice: String,
    val alertsTitle: String,
    val alertsSubtitle: String,
    val alertsEmptyTitle: String,
    val alertsEmptySubtitle: String,
    val addAlertButton: String,
    val createAlertTitle: String,
    val editAlertTitle: String,
    val alertUpperBoundLabel: String,
    val alertLowerBoundLabel: String,
    val alertBoundHint: String,
    val alertInvalidBoundsError: String,
    val alertEnabledLabel: String,
    val alertRearmButton: String,
    val alertArmedStatus: String,
    val alertTriggeredStatus: String,
    val alertUpperShort: String,
    val alertLowerShort: String,
    val alertTestButton: String,
    val alertTestSentNotice: String,
    val alertTestFailedNotice: String,
    val alertEnableNotificationsAction: String,
    val backAction: String,
    val liveConfigSignatureErrorLabel: String,
    val alertNotificationsDisabledBanner: String,
    val alertSaveButton: String,
    val alertDeleteButton: String,
    val setPriceAlertButton: String,
    val alertNotificationChannelName: String,
    val alertNotificationChannelDesc: String,
    val alertNotificationUpperText: String,
    val alertNotificationLowerText: String,
    val alertTestNotificationTitle: String,
    val alertTestNotificationBody: String,
    val comparisonSectionTitle: String,
    val comparisonSectionSubtitle: String,
    val comparisonDivergenceTag: String,
    val fetchedAtTimestampLabel: String,
    val comparisonVsPrefix: String,
    val freshnessPrefix: String,
    val freshnessJustNow: String,
    val freshnessMinutesAgoSuffix: String,
    val freshnessHoursAgoSuffix: String,
    val freshnessDaysAgoSuffix: String,
    /** Badge shown when a gold/coin quote fails the XAU-derived unit benchmark. */
    val checkUnitLabel: String = "Check unit",
    /** Prefix of the functional freshness line, e.g. "Last sync: 09:37". */
    val lastSyncPrefix: String = "Last sync",
    /** Compact provider count shown in the feed, e.g. "Sources: 4". */
    val sourcesLabel: String = "Sources",
    val sourcesSheetTitle: String = "Data sources",
    val sourcesSheetSubtitle: String = "Every provider behind this feed, when it was last fetched, and what it feeds.",
    val sourcesAssetsLabel: String = "Feeds",
    val sourcesSheetEmpty: String = "No provider reported a price yet.",
    /** Content description of the info button that opens the sources sheet. */
    val sourcesInfoAction: String = "Show data sources",
    /** Separator between asset names inside one provider row. */
    val sourcesListSeparator: String = ", ",
    /** Label for a dollar-pegged stablecoin, e.g. "$1 = peg" / «ثابت $۱». */
    val stablecoinPegLabel: String = "\$1 = peg",
    /** One-word marker for a quote that is not fresh, used by the widgets instead of a clock. */
    val staleShortLabel: String = "stale",
    /**
     * The sources sheet's "not answering right now" section. Grouped in one value on purpose: ChandStrings
     * already sits near the JVM's 255-slot limit for its synthetic default-arguments constructor, so new
     * strings must not be added as individual parameters.
     */
    val outage: SourceOutageStrings = SourceOutageStrings(),
    /** USD/USDT spread section of the USD and USDT detail sheets (grouped for the same reason). */
    val spread: SpreadStrings = SpreadStrings()
) {
    /** Why a provider is listed under [SourceOutageStrings.title]. */
    fun outageReason(kind: ProviderFailureKind): String = outage.reason(kind)

    /** "+3" suffix for a provider row that feeds more assets than the row can list. */
    fun sourcesMoreCount(count: Int): String = "+" + count
    fun categoryLabel(category: AssetCategory): String = when (category) {
        AssetCategory.ALL -> categoryAll
        AssetCategory.PINNED -> categoryPinned
        AssetCategory.FIAT -> categoryFiat
        AssetCategory.GOLD -> categoryGold
        AssetCategory.CRYPTO -> categoryCrypto
        AssetCategory.OIL -> categoryOil
    }

    fun updateErrorMessage(reason: UpdateErrorReason): String = when (reason) {
        UpdateErrorReason.NETWORK_FAILURE -> updateErrorNetwork
        UpdateErrorReason.INVALID_URL -> updateErrorInvalidUrl
        UpdateErrorReason.HTTPS_VALIDATION_FAILED -> updateErrorHttpsFailed
        UpdateErrorReason.CHECKSUM_MISMATCH -> updateErrorChecksumMismatch
        UpdateErrorReason.METADATA_INVALID -> updateErrorMetadataInvalid
        UpdateErrorReason.CORRUPTED_APK -> updateErrorCorruptedApk
        UpdateErrorReason.WRONG_PACKAGE_NAME -> updateErrorWrongPackage
        UpdateErrorReason.OLDER_OR_EQUAL_VERSION -> updateErrorOlderVersion
        UpdateErrorReason.UNEXPECTED_SIGNER -> updateErrorUnexpectedSigner
        UpdateErrorReason.INSUFFICIENT_STORAGE -> updateErrorInsufficientStorage
        UpdateErrorReason.UNREASONABLE_FILE_SIZE -> updateErrorUnreasonableSize
        UpdateErrorReason.INCOMPLETE_DOWNLOAD -> updateErrorIncompleteDownload
        UpdateErrorReason.INSTALL_FAILED -> updateErrorInstallFailed
    }
}

fun stringsFor(language: AppLanguage): ChandStrings =
    if (language == AppLanguage.FA) FaStrings else EnStrings
