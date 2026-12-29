package ir.thepoo7an.chand.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.AppContainer
import ir.thepoo7an.chand.data.PriceSampleCsv
import ir.thepoo7an.chand.data.PriceSampleCsvExporter
import ir.thepoo7an.chand.network.traffic.ledger.report.TrafficDiagnosticsStatus
import ir.thepoo7an.chand.network.traffic.ledger.report.TrafficReportBuilder
import ir.thepoo7an.chand.network.traffic.ledger.report.TrafficReportResult
import ir.thepoo7an.chand.network.traffic.ledger.report.TrafficReportSharer
import ir.thepoo7an.chand.ui.components.settings.SettingsCardGroup
import ir.thepoo7an.chand.ui.components.settings.SettingsSectionHeader
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.TrafficDiagnosticsStrings
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.launch

/**
 * The "diagnostics & network usage" section of the settings sheet.
 *
 * It reports what is actually known and nothing more:
 * - **durable facts** read from the shards: records, the covered period, and the sequence holes that prove
 *   a record is missing;
 * - **process facts** from the in-memory counters, labelled as such, because a value that resets with the
 *   process must not be read as a lifetime total;
 * - and the two actions: build-and-share, and delete.
 *
 * The section is self-contained on purpose (it owns its builder and its state) so the 1.4k-line settings
 * sheet gains one call, not a second state machine. Every suspend call it makes runs off the main thread
 * inside [TrafficReportBuilder].
 */
@Composable
fun TrafficDiagnosticsSection(
    strings: TrafficDiagnosticsStrings,
    usePersianDigits: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val marketColors = LocalMarketColors.current
    val scope = rememberCoroutineScope()
    val builder = remember(context) { TrafficReportBuilder(context) }
    val repository = remember(context) { AppContainer.get(context).marketRepository }

    var status by remember { mutableStateOf<TrafficDiagnosticsStatus?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var exportingSamples by remember { mutableStateOf(false) }
    var confirmingDelete by remember { mutableStateOf(false) }

    suspend fun refresh() {
        status = builder.status()
    }

    LaunchedEffect(builder) {
        refresh()
    }

    fun format(millis: Long): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return formatter.format(Date(millis))
    }

    fun formatBytes(bytes: Long): String {
        val text = when {
            bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MiB", bytes / (1024.0 * 1024.0))
            bytes >= 1024L -> String.format(Locale.US, "%.1f KiB", bytes / 1024.0)
            else -> "$bytes B"
        }
        return NumberFormatters.applyDigits(text, usePersianDigits)
    }

    fun digits(value: Int): String =
        NumberFormatters.applyDigits(value.toString(), usePersianDigits)

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingsSectionHeader(
            icon = Icons.Outlined.DataUsage,
            title = strings.sectionTitle
        )

        SettingsCardGroup {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val current = status
                StatusRow(
                    label = strings.statusLabel,
                    value = when {
                        current == null -> "…"
                        current.recording -> strings.statusRecording
                        else -> strings.statusOff
                    },
                    modifier = Modifier.testTag("traffic_diag_status")
                )
                if (current != null) {
                    StatusRow(
                        label = strings.recordsLabel,
                        value = "${digits(current.records)} · ${formatBytes(current.bytes)}",
                        modifier = Modifier.testTag("traffic_diag_records")
                    )
                    StatusRow(
                        label = strings.windowLabel,
                        value = if (current.hasRecords && current.oldestMillis != null &&
                            current.newestMillis != null
                        ) {
                            "${format(current.oldestMillis)} → ${format(current.newestMillis)} (UTC)"
                        } else {
                            strings.windowEmpty
                        },
                        modifier = Modifier.testTag("traffic_diag_window")
                    )
                    StatusRow(
                        label = strings.lastWriteLabel,
                        value = if (current.stats.lastSuccessfulWriteAtMillis > 0L) {
                            "${format(current.stats.lastSuccessfulWriteAtMillis)} (UTC)"
                        } else {
                            strings.lastWriteNever
                        }
                    )
                    // A failure count is only worth a row when there is something behind it: either the
                    // counters show failures, or this process has already written records (so a zero is a
                    // real observation rather than "nothing has happened yet").
                    if (current.hasProcessFailures || current.stats.writtenRecords > 0L) {
                        StatusRow(
                            label = strings.failuresLabel,
                            value = if (current.hasProcessFailures) {
                                digits(
                                    (current.stats.failedWrites + current.stats.droppedQueueFull +
                                        current.stats.droppedSizeCap).toInt()
                                )
                            } else {
                                strings.failuresNone
                            },
                            modifier = Modifier.testTag("traffic_diag_failures")
                        )
                    }
                    if (current.recordsLost > 0) {
                        StatusRow(
                            label = strings.lostLabel,
                            value = digits(current.recordsLost),
                            modifier = Modifier.testTag("traffic_diag_lost")
                        )
                    }
                    if (current.malformedLines > 0) {
                        StatusRow(
                            label = strings.malformedLabel,
                            value = digits(current.malformedLines)
                        )
                    }
                    if (current.readIncomplete) {
                        StatusRow(
                            label = strings.incompleteReadLabel,
                            value = NumberFormatters.applyDigits(
                                strings.shards(current.unreadableShards.size),
                                usePersianDigits
                            ),
                            modifier = Modifier.testTag("traffic_diag_unreadable")
                        )
                    }
                    // An unreadable shard is not an empty ledger: the "use the app for a few days" hint
                    // would be a false statement about data that exists and could not be read.
                    if (!current.hasRecords && !current.readIncomplete) {
                        Text(
                            text = strings.emptyHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                        )
                    }
                }

                Text(
                    text = strings.explanation,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    modifier = Modifier.testTag("traffic_diag_explanation")
                )
                Text(
                    text = strings.notStored,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    modifier = Modifier.testTag("traffic_diag_not_stored")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        enabled = !busy,
                        onClick = {
                            scope.launch {
                                busy = true
                                message = null
                                when (val result = builder.buildReport()) {
                                    is TrafficReportResult.Success -> {
                                        if (result.summary.readIncomplete) {
                                            message = strings.partialReportNotice
                                        }
                                        val shared = runCatching {
                                            context.startActivity(
                                                TrafficReportSharer.shareIntent(
                                                    context = context,
                                                    file = result.summary.file,
                                                    chooserTitle = strings.exportButton,
                                                    subject = strings.shareSubject
                                                )
                                            )
                                        }
                                        if (shared.isFailure) {
                                            message = strings.noShareTarget
                                        }
                                    }
                                    is TrafficReportResult.Failure -> message = strings.exportFailed
                                }
                                refresh()
                                busy = false
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("traffic_diag_export")
                    ) {
                        Text(
                            text = strings.exportButton,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                    }
                }

                OutlinedButton(
                    enabled = !busy,
                    onClick = { confirmingDelete = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("traffic_diag_delete")
                ) {
                    Text(
                        text = strings.deleteButton,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    enabled = !busy && !exportingSamples,
                    onClick = {
                        scope.launch {
                            exportingSamples = true
                            message = null
                            val samples = runCatching { repository.priceSampleStore.load() }
                                .getOrDefault(emptyMap())
                            val file = PriceSampleCsvExporter.export(context, samples)
                            if (file == null) {
                                // An empty header alone would look like a broken export, so say nothing was
                                // recorded instead of handing out a file with no rows.
                                message = strings.samplesExportEmpty
                            } else {
                                val shared = runCatching {
                                    context.startActivity(
                                        TrafficReportSharer.shareIntent(
                                            context = context,
                                            file = file,
                                            chooserTitle = strings.samplesExportButton,
                                            subject = strings.shareSubject,
                                            mimeType = PriceSampleCsv.MIME_TYPE
                                        )
                                    )
                                }
                                if (shared.isFailure) {
                                    message = strings.noShareTarget
                                }
                            }
                            exportingSamples = false
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("price_samples_csv_export")
                ) {
                    Text(
                        text = strings.samplesExportButton,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = strings.samplesExportHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    modifier = Modifier.testTag("price_samples_csv_hint")
                )

                if (busy) {
                    Text(
                        text = strings.exporting,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                message?.let { text ->
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        color = marketColors.loss,
                        modifier = Modifier.testTag("traffic_diag_message")
                    )
                }
            }
        }
    }

    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text(strings.deleteConfirmTitle) },
            text = { Text(strings.deleteConfirmMessage) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingDelete = false
                        scope.launch {
                            busy = true
                            message = null
                            val cleared = builder.deleteLocalData()
                            refresh()
                            busy = false
                            message = if (cleared) strings.deleteDone else strings.deleteIncomplete
                        }
                    },
                    modifier = Modifier.testTag("traffic_diag_delete_confirm")
                ) {
                    Text(strings.deleteConfirm)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) {
                    Text(strings.deleteCancel)
                }
            }
        )
    }
}

@Composable
private fun StatusRow(label: String, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.9f, fill = false)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.1f)
        )
    }
}
