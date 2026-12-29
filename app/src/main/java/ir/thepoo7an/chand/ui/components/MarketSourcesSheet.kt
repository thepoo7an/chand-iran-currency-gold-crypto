package ir.thepoo7an.chand.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import java.util.Calendar
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.network.ProviderFailureKind
import ir.thepoo7an.chand.network.ProviderHealthRecord
import ir.thepoo7an.chand.ui.components.settings.SettingsGroupStrings
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.ProviderLabels
import ir.thepoo7an.chand.ui.theme.LocalMarketColors

/**
 * One provider that contributed to the feed.
 *
 * @param key stable tag suffix (the raw provider label slug)
 * @param assetCount how many visible assets this provider feeds
 * @param assetsLabel the first few asset names, so the sheet answers "which assets?" at a glance
 * @param lastFetchedMillis newest fetch timestamp seen for this provider
 */
data class ProviderSourceGroup(
    val key: String,
    val label: String,
    val assetCount: Int,
    val assetsLabel: String,
    val lastFetchedMillis: Long
)

/**
 * Turns the flat asset list into the provider list the "ℹ️" sheet shows: each provider once, with
 * when it was last fetched and which assets it feeds.
 */
object MarketSourcesSummary {

    private const val MAX_ASSETS_PER_ROW = 4

    fun build(
        assets: List<MarketAsset>,
        isFa: Boolean,
        strings: ChandStrings
    ): List<ProviderSourceGroup> = assets
        .filter { it.sourceLabel.isNotBlank() && it.priceToman > 0.0 }
        .groupBy { it.sourceLabel.trim() }
        .map { (rawLabel, fedAssets) ->
            val names = fedAssets
                .map { if (isFa) it.nameFa else it.nameEn }
                .distinct()
                .sorted()
            ProviderSourceGroup(
                key = ProviderLabels.short(rawLabel, isFa = false)
                    .lowercase()
                    .replace(Regex("[^a-z0-9]+"), "_")
                    .trim('_')
                    .ifEmpty { "provider" },
                label = ProviderLabels.short(rawLabel, isFa),
                assetCount = fedAssets.size,
                assetsLabel = if (names.size <= MAX_ASSETS_PER_ROW) {
                    names.joinToString(strings.sourcesListSeparator)
                } else {
                    names.take(MAX_ASSETS_PER_ROW).joinToString(strings.sourcesListSeparator) +
                        " " + strings.sourcesMoreCount(names.size - MAX_ASSETS_PER_ROW)
                },
                lastFetchedMillis = fedAssets.maxOf { asset ->
                    asset.fetchedAtMillis.takeIf { it > 0L } ?: asset.updatedAtMillis
                }
            )
        }
        .sortedWith(compareByDescending<ProviderSourceGroup> { it.assetCount }.thenBy { it.label })
        // Two spellings of the same provider can slug to the same key; LazyColumn keys must be unique.
        .let { groups ->
            val seen = mutableSetOf<String>()
            groups.map { group ->
                if (seen.add(group.key)) {
                    group
                } else {
                    var suffixed = "${group.key}_2"
                    var index = 2
                    while (!seen.add(suffixed)) {
                        index += 1
                        suffixed = "${group.key}_$index"
                    }
                    group.copy(key = suffixed)
                }
            }
        }

    /** Number of distinct providers behind the current feed, for the compact "Sources: N" chip. */
    fun providerCount(assets: List<MarketAsset>): Int =
        assets.map { it.sourceLabel.trim() }.filter { it.isNotEmpty() }.distinct().size
}

/**
 * A provider whose latest attempt failed, as the sources sheet lists it.
 *
 * @param lastSuccessMillis when the provider last returned a usable payload; 0 when none is recorded
 * @param pausedUntilMillis end of an active cooldown window; 0 when the provider is not paused
 */
data class ProviderOutage(
    val key: String,
    val label: String,
    val reason: ProviderFailureKind,
    val lastSuccessMillis: Long,
    val pausedUntilMillis: Long
)

/**
 * Turns the persisted provider health into the "not answering right now" list.
 *
 * A provider is listed when its latest event is a failure and that failure still matters: a cooldown is
 * running, or the failure is recent. [ProviderFailureKind.EMPTY] is left out - the provider answered, it
 * just had no price for one symbol, which is not an outage. Nothing here invents a price or a time: a
 * provider that never succeeded says so instead of showing 0 or 1970.
 */
object ProviderOutageSummary {

    /** How long a failure without a cooldown keeps a provider on the list. */
    const val RECENT_FAILURE_WINDOW_MILLIS: Long = 60L * 60L * 1000L

    fun build(
        records: List<ProviderHealthRecord>,
        nowMillis: Long,
        isFa: Boolean
    ): List<ProviderOutage> = records
        .asSequence()
        .filter { it.providerId.isNotBlank() }
        .mapNotNull { record ->
            val kind = record.lastFailureKind ?: return@mapNotNull null
            if (kind == ProviderFailureKind.EMPTY) return@mapNotNull null
            if (record.lastFailureAtMillis <= record.lastSuccessAtMillis) return@mapNotNull null
            val paused = record.cooldownUntilMillis > nowMillis
            val recent = nowMillis - record.lastFailureAtMillis <= RECENT_FAILURE_WINDOW_MILLIS
            if (!paused && !recent) return@mapNotNull null
            ProviderOutage(
                key = "outage_" + record.providerId.lowercase()
                    .replace(Regex("[^a-z0-9]+"), "_")
                    .trim('_')
                    .ifEmpty { "provider" },
                label = ProviderLabels.short(record.providerId, isFa),
                reason = kind,
                lastSuccessMillis = record.lastSuccessAtMillis.coerceAtLeast(0L),
                pausedUntilMillis = if (paused) record.cooldownUntilMillis else 0L
            )
        }
        .distinctBy { it.key }
        .sortedBy { it.label.lowercase() }
        .toList()

    /** Clock time for today, Jalali date and time for anything older, empty for "never". */
    fun formatMoment(millis: Long, nowMillis: Long, usePersianDigits: Boolean): String {
        if (millis <= 0L) return ""
        val then = Calendar.getInstance().apply { timeInMillis = millis }
        val now = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val sameDay = then.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
            then.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
        return if (sameDay) {
            NumberFormatters.formatTime(millis, usePersianDigits)
        } else {
            NumberFormatters.formatJalaliDateTime(millis, usePersianDigits)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarketSourcesSheet(
    groups: List<ProviderSourceGroup>,
    outages: List<ProviderOutage> = emptyList(),
    prefs: AppPreferences,
    strings: ChandStrings,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isFa = prefs.language == AppLanguage.FA

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        MarketSourcesContent(
            groups = groups,
            outages = outages,
            nowMillis = System.currentTimeMillis(),
            isFa = isFa,
            usePersianDigits = prefs.usePersianDigits,
            strings = strings,
            onDismiss = onDismiss
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MarketSourcesContent(
    groups: List<ProviderSourceGroup>,
    isFa: Boolean,
    usePersianDigits: Boolean,
    strings: ChandStrings,
    outages: List<ProviderOutage>,
    nowMillis: Long,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null
) {
    val marketColors = LocalMarketColors.current
    val groupStrings = SettingsGroupStrings.forLanguage(isFa)
    val textAlign = if (isFa) TextAlign.End else TextAlign.Start
    val fetchedAt = remember(groups, usePersianDigits) {
        groups.associate { group ->
            group.key to NumberFormatters.formatTime(group.lastFetchedMillis, usePersianDigits)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .testTag("sources_sheet"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.sourcesSheetTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = textAlign,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sources_sheet_title")
                )
                Text(
                    text = strings.sourcesSheetSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = textAlign,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (onDismiss != null) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("sources_sheet_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = groupStrings.closeAction,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        if (groups.isNotEmpty() || outages.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp)
            ) {
                if (groups.isNotEmpty()) {
                    val countText = NumberFormatters.applyDigits(groups.size.toString(), usePersianDigits)
                    Surface(
                        shape = RoundedCornerShape(99.dp),
                        color = marketColors.gainContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, marketColors.gain.copy(alpha = 0.35f))
                    ) {
                        NumberDirection(usePersianDigits) {
                            Text(
                                text = "${strings.sourcesLabel}: $countText",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = marketColors.gain,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                if (outages.isNotEmpty()) {
                    val outCount = NumberFormatters.applyDigits(outages.size.toString(), usePersianDigits)
                    Surface(
                        shape = RoundedCornerShape(99.dp),
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.32f))
                    ) {
                        NumberDirection(usePersianDigits) {
                            Text(
                                text = "${strings.outage.title}: $outCount",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }

        if (groups.isEmpty() && outages.isEmpty()) {
            Text(
                text = strings.sourcesSheetEmpty,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = textAlign,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 24.dp)
                    .testTag("sources_sheet_empty")
            )
            return@Column
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 860.dp),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 8.dp,
                bottom = 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(groups, key = { it.key }) { group ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.36f),
                    border = BorderStroke(1.dp, marketColors.hairline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("provider_row_${group.key}")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                // Short deterministic label: never truncated, in either language.
                                text = group.label,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = textAlign,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("provider_label_${group.key}")
                            )
                            Text(
                                text = "${strings.sourcesAssetsLabel}: ${group.assetsLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = textAlign,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Spacer(modifier = Modifier.size(4.dp))
                        NumberDirection(usePersianDigits) {
                            Text(
                                text = fetchedAt[group.key].orEmpty(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.testTag("provider_fetched_${group.key}")
                            )
                        }
                    }
                }
            }
            if (outages.isNotEmpty()) {
                item(key = "outage_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = if (groups.isEmpty()) 0.dp else 12.dp)
                            .testTag("sources_outage_header")
                    ) {
                        Text(
                            text = strings.outage.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = textAlign,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = strings.outage.hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = textAlign,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                items(outages, key = { it.key }) { outage ->
                    val lastSuccess = ProviderOutageSummary
                        .formatMoment(outage.lastSuccessMillis, nowMillis, usePersianDigits)
                        .ifEmpty { strings.outage.neverSucceeded }
                    val pausedUntil = ProviderOutageSummary
                        .formatMoment(outage.pausedUntilMillis, nowMillis, usePersianDigits)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.28f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("provider_${outage.key}")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = outage.label,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = textAlign,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = strings.outageReason(outage.reason),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                textAlign = textAlign,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("${outage.key}_reason")
                            )
                            NumberDirection(usePersianDigits) {
                                Text(
                                    text = buildString {
                                        append(strings.outage.lastSuccessLabel).append(": ").append(lastSuccess)
                                        if (pausedUntil.isNotEmpty()) {
                                            append(strings.sourcesListSeparator)
                                            append(strings.outage.pausedUntilLabel).append(": ").append(pausedUntil)
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = textAlign,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("${outage.key}_last_success")
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
