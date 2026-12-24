package ir.thepoo7an.chand.ui.components.alerts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.alerts.AlertQuietHours
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.UpgradeFeatureStrings
import ir.thepoo7an.chand.ui.theme.LocalMarketColors

@Composable
internal fun AlertQuietHoursCard(
    prefs: AppPreferences,
    uStrings: UpgradeFeatureStrings,
    onUpdateQuietHours: (enabled: Boolean, startHour: Int, endHour: Int) -> Unit,
    onSnoozeFor: (durationMillis: Long) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val now = System.currentTimeMillis()
    val isSnoozed = AlertQuietHours.isSnoozed(now, prefs.alertsSnoozedUntilMillis)

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.hairline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("alert_quiet_hours_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = uStrings.quietHoursTitle,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val startText = NumberFormatters.applyDigits(
                        AlertQuietHours.formatHour(prefs.alertQuietStartHour),
                        prefs.usePersianDigits
                    )
                    val endText = NumberFormatters.applyDigits(
                        AlertQuietHours.formatHour(prefs.alertQuietEndHour),
                        prefs.usePersianDigits
                    )
                    Text(
                        text = "${uStrings.quietHoursRangePrefix} $startText ${uStrings.quietHoursTo} $endText",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = prefs.alertQuietHoursEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateQuietHours(enabled, prefs.alertQuietStartHour, prefs.alertQuietEndHour)
                    },
                    modifier = Modifier.testTag("alert_quiet_hours_switch")
                )
            }

            if (prefs.alertQuietHoursEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            onUpdateQuietHours(true, (prefs.alertQuietStartHour + 23) % 24, prefs.alertQuietEndHour)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("alert_quiet_start_minus")
                    ) { Text(uStrings.quietStartMinus, maxLines = 1) }
                    TextButton(
                        onClick = {
                            onUpdateQuietHours(true, (prefs.alertQuietStartHour + 1) % 24, prefs.alertQuietEndHour)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("alert_quiet_start_plus")
                    ) { Text(uStrings.quietStartPlus, maxLines = 1) }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            onUpdateQuietHours(true, prefs.alertQuietStartHour, (prefs.alertQuietEndHour + 23) % 24)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("alert_quiet_end_minus")
                    ) { Text(uStrings.quietEndMinus, maxLines = 1) }
                    TextButton(
                        onClick = {
                            onUpdateQuietHours(true, prefs.alertQuietStartHour, (prefs.alertQuietEndHour + 1) % 24)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("alert_quiet_end_plus")
                    ) { Text(uStrings.quietEndPlus, maxLines = 1) }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isSnoozed) {
                    val untilStr = NumberFormatters.formatTime(
                        prefs.alertsSnoozedUntilMillis,
                        prefs.usePersianDigits
                    )
                    Text(
                        text = "${uStrings.snoozedActivePrefix} $untilStr",
                        style = MaterialTheme.typography.labelSmall,
                        color = marketColors.gold,
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = true,
                        onClick = { onSnoozeFor(0L) },
                        label = { Text(uStrings.snoozeResume) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("alert_snooze_resume_chip")
                    )
                } else {
                    Text(
                        text = uStrings.snoozeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = false,
                        onClick = { onSnoozeFor(3_600_000L) },
                        label = { Text(uStrings.snooze1h) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("alert_snooze_1h_chip")
                    )
                    FilterChip(
                        selected = false,
                        onClick = { onSnoozeFor(4 * 3_600_000L) },
                        label = { Text(uStrings.snooze4h) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("alert_snooze_4h_chip")
                    )
                    FilterChip(
                        selected = false,
                        onClick = { onSnoozeFor(24 * 3_600_000L) },
                        label = { Text(uStrings.snooze24h) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("alert_snooze_24h_chip")
                    )
                }
            }
        }
    }
}
