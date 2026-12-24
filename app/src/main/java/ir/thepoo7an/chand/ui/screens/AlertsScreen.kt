package ir.thepoo7an.chand.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import ir.thepoo7an.chand.alerts.AlertCheckRecency
import ir.thepoo7an.chand.alerts.PriceAlertNotifier
import ir.thepoo7an.chand.model.AlertRuleType
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.PriceAlert
import ir.thepoo7an.chand.model.ThemeMode
import ir.thepoo7an.chand.network.DataSaverMode
import ir.thepoo7an.chand.ui.components.MotionPolicy
import ir.thepoo7an.chand.ui.components.alerts.PriceAlertCard
import ir.thepoo7an.chand.ui.components.alerts.PriceAlertEditorSheet
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.theme.LightBg
import ir.thepoo7an.chand.ui.theme.LightBgBottom
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import kotlinx.coroutines.launch

/** Outcome of the manual "Test alert" action, surfaced honestly in the UI. */
private enum class AlertTestNotice { SENT, FAILED }

private enum class AlertFilter { ALL, ACTIVE, TRIGGERED, DISABLED }

@Composable
fun AlertsScreen(
    alerts: List<PriceAlert>,
    availableAssets: List<MarketAsset>,
    prefs: AppPreferences,
    strings: ChandStrings,
    initialAssetIdForCreation: String? = null,
    initialRuleTypeForCreation: AlertRuleType = AlertRuleType.PRICE_BOUNDS,
    notificationsEnabledOverride: Boolean? = null,
    onConsumeInitialAssetId: () -> Unit = {},
    onBackClick: () -> Unit = {},
    onOpenSettings: (() -> Unit)? = null,
    onSaveAlert: (existingId: String?, assetId: String, upperToman: Double?, lowerToman: Double?, isEnabled: Boolean) -> Unit = { _, _, _, _, _ -> },
    onSaveSmartAlert: (
        (
            existingId: String?,
            assetId: String,
            ruleType: AlertRuleType,
            upperToman: Double?,
            lowerToman: Double?,
            changePercent: Double?,
            spreadPercent: Double?,
            plPercent: Double?,
            isEnabled: Boolean
        ) -> Unit
    )? = null,
    onToggleAlertEnabled: (String) -> Unit = {},
    onRearmAlert: (String) -> Unit = {},
    onDeleteAlert: (String) -> Unit = {},
    onSendTestAlert: suspend () -> Boolean = { false },
    onUpdateQuietHours: ((enabled: Boolean, startHour: Int, endHour: Int) -> Unit)? = null,
    onSnoozeAlertsFor: ((durationMillis: Long) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val marketColors = LocalMarketColors.current
    val isFa = prefs.language == AppLanguage.FA
    val tomanAssets = remember(availableAssets) {
        availableAssets.filter { !it.isUsdPerBarrel && it.priceToman > 0.0 }
    }
    val assetMap = remember(availableAssets) { availableAssets.associateBy { it.id } }

    var editingAlert by remember { mutableStateOf<PriceAlert?>(null) }
    var showEditorSheet by remember { mutableStateOf(false) }
    var preselectedAssetId by remember { mutableStateOf("USD") }
    var preselectedRuleType by remember { mutableStateOf(AlertRuleType.PRICE_BOUNDS) }
    var testNotice by remember { mutableStateOf<AlertTestNotice?>(null) }
    var selectedFilter by remember { mutableStateOf(AlertFilter.ALL) }
    val animationsEnabled = remember(context) { MotionPolicy.systemAnimationsEnabled(context) }
    val snackbarHostState = remember { SnackbarHostState() }
    val uStrings = ir.thepoo7an.chand.ui.strings.UpgradeFeatureStrings.forLanguage(isFa)

    val restoreAlert: (PriceAlert) -> Unit = { deleted ->
        if (onSaveSmartAlert != null) {
            onSaveSmartAlert(
                deleted.id,
                deleted.assetId,
                deleted.ruleType,
                deleted.upperBoundToman,
                deleted.lowerBoundToman,
                deleted.changePercentThreshold,
                deleted.spreadPercentThreshold,
                deleted.plPercentThreshold,
                deleted.isEnabled
            )
        } else if (deleted.ruleType == AlertRuleType.PRICE_BOUNDS) {
            onSaveAlert(
                deleted.id,
                deleted.assetId,
                deleted.upperBoundToman,
                deleted.lowerBoundToman,
                deleted.isEnabled
            )
        }
    }

    var notificationsEnabled by remember(context, notificationsEnabledOverride) {
        mutableStateOf(
            notificationsEnabledOverride ?: PriceAlertNotifier.areNotificationsEnabled(context)
        )
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (notificationsEnabledOverride == null) {
            notificationsEnabled = PriceAlertNotifier.areNotificationsEnabled(context)
        }
    }

    LaunchedEffect(initialAssetIdForCreation, initialRuleTypeForCreation) {
        if (!initialAssetIdForCreation.isNullOrBlank()) {
            preselectedAssetId = initialAssetIdForCreation
            preselectedRuleType = initialRuleTypeForCreation
            editingAlert = null
            showEditorSheet = true
            onConsumeInitialAssetId()
        }
    }

    val bgBrush = when (prefs.themeMode) {
        ThemeMode.LIGHT -> Brush.verticalGradient(listOf(LightBg, LightBgBottom))
        ThemeMode.DARK -> Brush.verticalGradient(listOf(Color(0xFF0E131B), Color(0xFF111824)))
        ThemeMode.AMOLED -> Brush.verticalGradient(listOf(Color.Black, Color.Black))
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind { drawRect(bgBrush) }
            .testTag("alerts_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 780.dp)
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("alerts_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = strings.backAction,
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.alertsTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = strings.alertsSubtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (onOpenSettings != null) {
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("alerts_settings_button")
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, marketColors.hairline),
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Settings,
                                    contentDescription = strings.settingsTitle,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            // The interval is a floor, not a promise: say so once, and show how old the newest live check is.
            val checkRecency = AlertCheckRecency.summarize(
                nowMillis = System.currentTimeMillis(),
                lastCheckAtMillis = prefs.alertLastCheckAtMillis,
                isFa = isFa,
                dataSaverMayStretch = prefs.dataSaverMode != DataSaverMode.OFF
            )
            Text(
                text = checkRecency.disclosure,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp)
                    .testTag("alerts_latency_disclosure")
            )
            checkRecency.lastCheckLabel?.let { lastCheck ->
                Text(
                    text = lastCheck,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp)
                        .testTag("alerts_last_check")
                )
            }

            if (onUpdateQuietHours != null && onSnoozeAlertsFor != null) {
                ir.thepoo7an.chand.ui.components.alerts.AlertQuietHoursCard(
                    prefs = prefs,
                    uStrings = ir.thepoo7an.chand.ui.strings.UpgradeFeatureStrings.forLanguage(isFa),
                    onUpdateQuietHours = onUpdateQuietHours,
                    onSnoozeFor = onSnoozeAlertsFor
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val delivered = onSendTestAlert()
                            notificationsEnabled = notificationsEnabledOverride
                                ?: PriceAlertNotifier.areNotificationsEnabled(context)
                            testNotice = if (delivered) AlertTestNotice.SENT else AlertTestNotice.FAILED
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("test_alert_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.NotificationsActive,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = strings.alertTestButton,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Button(
                    onClick = {
                        editingAlert = null
                        preselectedAssetId = tomanAssets.firstOrNull()?.id ?: "USD"
                        showEditorSheet = true
                        if (!notificationsEnabled) {
                            PriceAlertNotifier.ensureNotificationsAllowed(context)
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("add_alert_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = strings.addAlertButton,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            testNotice?.let { notice ->
                val delivered = notice == AlertTestNotice.SENT
                val accent = if (delivered) marketColors.gain else marketColors.loss
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (delivered) marketColors.gainContainer else marketColors.lossContainer,
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .testTag(if (delivered) "alert_test_sent_banner" else "alert_test_failed_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (delivered) Icons.Outlined.CheckCircle else Icons.Outlined.NotificationsOff,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (delivered) strings.alertTestSentNotice else strings.alertTestFailedNotice,
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (!notificationsEnabled) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = marketColors.gold.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, marketColors.gold.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clickable { PriceAlertNotifier.ensureNotificationsAllowed(context) }
                        .testTag("alerts_notifications_disabled_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.NotificationsOff,
                            contentDescription = null,
                            tint = marketColors.gold,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = strings.alertNotificationsDisabledBanner,
                            style = MaterialTheme.typography.labelSmall,
                            color = marketColors.gold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = strings.alertEnableNotificationsAction,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = marketColors.gold,
                            modifier = Modifier.testTag("alert_enable_notifications_action")
                        )
                    }
                }
            }

            if (alerts.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp)
                        .testTag("alerts_empty_state"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.NotificationsActive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = strings.alertsEmptyTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = strings.alertsEmptySubtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                val activeCount = remember(alerts) { alerts.count { it.isEnabled && !it.isTriggered } }
                val triggeredAlerts = remember(alerts) { alerts.filter { it.isTriggered } }
                val disabledCount = remember(alerts) { alerts.count { !it.isEnabled && !it.isTriggered } }
                val filteredAlerts = remember(alerts, selectedFilter) {
                    when (selectedFilter) {
                        AlertFilter.ALL -> alerts
                        AlertFilter.ACTIVE -> alerts.filter { it.isEnabled && !it.isTriggered }
                        AlertFilter.TRIGGERED -> alerts.filter { it.isTriggered }
                        AlertFilter.DISABLED -> alerts.filter { !it.isEnabled && !it.isTriggered }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val chips = listOf(
                        Triple(AlertFilter.ALL, uStrings.alertFilterAll, alerts.size),
                        Triple(AlertFilter.ACTIVE, uStrings.alertFilterActive, activeCount),
                        Triple(AlertFilter.TRIGGERED, uStrings.alertFilterTriggered, triggeredAlerts.size),
                        Triple(AlertFilter.DISABLED, uStrings.alertFilterDisabled, disabledCount)
                    )
                    chips.forEach { (filter, label, count) ->
                        val countStr = NumberFormatters.applyDigits(count.toString(), prefs.usePersianDigits)
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            label = {
                                Text(
                                    text = "$label ($countStr)",
                                    maxLines = 1
                                )
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("alerts_filter_${filter.name.lowercase()}")
                        )
                    }
                    if (triggeredAlerts.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                val snapshot = triggeredAlerts.toList()
                                snapshot.forEach { onDeleteAlert(it.id) }
                                val msg = uStrings.triggeredAlertsClearedMessage.replace(
                                    "{count}",
                                    NumberFormatters.applyDigits(snapshot.size.toString(), prefs.usePersianDigits)
                                )
                                scope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    val result = snackbarHostState.showSnackbar(
                                        message = msg,
                                        actionLabel = uStrings.undoAction,
                                        duration = SnackbarDuration.Short
                                    )
                                    if (result == SnackbarResult.ActionPerformed) {
                                        snapshot.forEach(restoreAlert)
                                    }
                                }
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("alerts_clear_triggered_button")
                        ) {
                            Text(
                                text = uStrings.clearTriggeredAlertsAction,
                                maxLines = 1
                            )
                        }
                    }
                }

                if (filteredAlerts.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp)
                            .testTag("alerts_filter_empty_state"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = uStrings.alertsFilterEmptyMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 104.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredAlerts, key = { it.id }) { alert ->
                            Box(
                                modifier = if (animationsEnabled) Modifier.animateItem() else Modifier
                            ) {
                                PriceAlertCard(
                                    alert = alert,
                                    asset = assetMap[alert.assetId],
                                    isFa = isFa,
                                    usePersianDigits = prefs.usePersianDigits,
                                    strings = strings,
                                    onToggleEnabled = { onToggleAlertEnabled(alert.id) },
                                    onRearm = { onRearmAlert(alert.id) },
                                    onEdit = {
                                        editingAlert = alert
                                        preselectedAssetId = alert.assetId
                                        showEditorSheet = true
                                    },
                                    onDelete = {
                                        val deleted = alert
                                        onDeleteAlert(deleted.id)
                                        scope.launch {
                                            snackbarHostState.currentSnackbarData?.dismiss()
                                            val result = snackbarHostState.showSnackbar(
                                                message = uStrings.alertDeletedMessage,
                                                actionLabel = uStrings.undoAction,
                                                duration = SnackbarDuration.Short
                                            )
                                            if (result == SnackbarResult.ActionPerformed) {
                                                restoreAlert(deleted)
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 88.dp, start = 16.dp, end = 16.dp)
                .testTag("alerts_snackbar_host")
        )
    }

    if (showEditorSheet) {
        PriceAlertEditorSheet(
            existingAlert = editingAlert,
            defaultAssetId = preselectedAssetId,
            assets = tomanAssets.ifEmpty { availableAssets.filter { !it.isUsdPerBarrel } },
            isFa = isFa,
            usePersianDigits = prefs.usePersianDigits,
            strings = strings,
            initialRuleType = preselectedRuleType,
            onSave = { assetId, ruleType, upper, lower, changePct, spreadPct, plPct ->
                val enabled = editingAlert?.isEnabled ?: true
                if (onSaveSmartAlert != null) {
                    onSaveSmartAlert(
                        editingAlert?.id,
                        assetId,
                        ruleType,
                        upper,
                        lower,
                        changePct,
                        spreadPct,
                        plPct,
                        enabled
                    )
                } else if (ruleType == AlertRuleType.PRICE_BOUNDS) {
                    onSaveAlert(
                        editingAlert?.id,
                        assetId,
                        upper,
                        lower,
                        enabled
                    )
                }
                showEditorSheet = false
            },
            onDismiss = { showEditorSheet = false }
        )
    }
}
