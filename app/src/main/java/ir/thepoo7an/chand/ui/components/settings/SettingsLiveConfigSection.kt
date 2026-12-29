package ir.thepoo7an.chand.ui.components.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.RemoteAppConfig
import ir.thepoo7an.chand.network.LiveConfigRegistry
import ir.thepoo7an.chand.network.RemoteConfigUiState
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.theme.LocalMarketColors

@Composable
internal fun SettingsLiveConfigCardSection(
    prefs: AppPreferences,
    strings: ChandStrings,
    liveConfig: RemoteAppConfig,
    liveConfigSyncState: RemoteConfigUiState,
    liveUrlInput: String,
    onLiveUrlChange: (String) -> Unit,
    onSetLiveConfigUrl: (String) -> Unit,
    onSyncLiveConfig: () -> Unit,
    onResetLiveConfig: () -> Unit,
    embedded: Boolean = false
) {
    val marketColors = LocalMarketColors.current
    val isFa = prefs.language == AppLanguage.FA

    val innerContent: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (embedded) Modifier else Modifier.padding(14.dp)),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CloudSync,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        val versionStatus = if (liveConfig.isBuiltInDefault) {
                            strings.liveConfigBuiltInLabel
                        } else {
                            val overrideCount = liveConfig.activeOverrideCount()
                            val verStr = "${strings.liveConfigVersionPrefix}${NumberFormatters.applyDigits(liveConfig.configVersion.toString(), prefs.usePersianDigits)}"
                            if (overrideCount > 0) {
                                "$verStr • ${NumberFormatters.applyDigits(overrideCount.toString(), prefs.usePersianDigits)} ${strings.liveConfigOverridesActiveLabel}"
                            } else {
                                verStr
                            }
                        }
                        Text(
                            text = versionStatus,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = strings.liveConfigSubtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (prefs.liveConfigLastSyncMillis > 0L) {
                    Text(
                        text = "${strings.liveConfigLastSyncPrefix} ${
                            NumberFormatters.formatJalaliDateTime(prefs.liveConfigLastSyncMillis, prefs.usePersianDigits)
                        }",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedTextField(
                    value = liveUrlInput,
                    onValueChange = { newUrl ->
                        onLiveUrlChange(newUrl)
                        if (newUrl.isBlank() || LiveConfigRegistry.isSafeHttpsUrl(newUrl)) {
                            onSetLiveConfigUrl(newUrl)
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onSyncLiveConfig() }),
                    label = { Text(strings.liveConfigUrlLabel, fontSize = 12.sp) },
                    placeholder = { Text(strings.liveConfigUrlPlaceholder, fontSize = 12.sp) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("live_config_url_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onSyncLiveConfig,
                        enabled = liveConfigSyncState !is RemoteConfigUiState.Syncing,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("sync_live_config_button")
                    ) {
                        if (liveConfigSyncState is RemoteConfigUiState.Syncing) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(strings.liveConfigSyncingLabel, fontSize = 12.sp)
                        } else {
                            Text(strings.liveConfigSyncButton, fontSize = 12.sp)
                        }
                    }
                    if (!liveConfig.isBuiltInDefault) {
                        OutlinedButton(
                            onClick = onResetLiveConfig,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reset_live_config_button")
                        ) {
                            Text(strings.liveConfigResetButton, fontSize = 12.sp)
                        }
                    }
                }

                when (liveConfigSyncState) {
                    is RemoteConfigUiState.Synced -> Text(
                        text = strings.liveConfigSyncedToast,
                        style = MaterialTheme.typography.bodySmall,
                        color = marketColors.gain
                    )
                    is RemoteConfigUiState.NoRemoteConfigYet -> Text(
                        text = strings.liveConfigNoRemoteLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    is RemoteConfigUiState.Incompatible -> Text(
                        text = strings.liveConfigIncompatibleLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = marketColors.gold
                    )
                    is RemoteConfigUiState.Error -> {
                        val signatureRejected =
                            liveConfigSyncState.message.startsWith("config_signature") ||
                                liveConfigSyncState.message == "config_unsigned"
                        Text(
                            text = if (signatureRejected) {
                                strings.liveConfigSignatureErrorLabel
                            } else {
                                "${strings.liveConfigErrorLabel}: ${liveConfigSyncState.message}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = marketColors.loss
                        )
                    }
                    RemoteConfigUiState.Idle, RemoteConfigUiState.Syncing -> Unit
                }

                if (!liveConfig.isBuiltInDefault) {
                    val summaryText = if (isFa) {
                        liveConfig.summaryFa.ifBlank { liveConfig.summaryEn }
                    } else {
                        liveConfig.summaryEn.ifBlank { liveConfig.summaryFa }
                    }.ifBlank { strings.liveConfigDefaultSummary }

                    Text(
                        text = summaryText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    if (liveConfig.appliedChanges.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = strings.liveConfigChangesTitle,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            liveConfig.appliedChanges.take(6).forEach { change ->
                                val changeText = if (isFa) change.titleFa else change.titleEn
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 6.dp)
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary)
                                    )
                                    Text(
                                        text = changeText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2
                                    )
                                }
                            }
                        }
                    }
                }
            }
    }

    if (embedded) {
        innerContent()
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = strings.liveConfigSection,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.36f),
                border = BorderStroke(1.dp, marketColors.hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                innerContent()
            }
        }
    }
}
