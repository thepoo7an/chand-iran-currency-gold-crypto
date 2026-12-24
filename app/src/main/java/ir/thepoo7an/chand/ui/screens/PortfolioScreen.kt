package ir.thepoo7an.chand.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.data.LocalBackupCodec
import ir.thepoo7an.chand.data.LocalBackupImportMode
import ir.thepoo7an.chand.data.LocalBackupImportSummary
import ir.thepoo7an.chand.data.LocalBackupPayload
import ir.thepoo7an.chand.data.PortfolioHistoryPoint
import ir.thepoo7an.chand.data.PortfolioSummary
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.AppPreferences
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.PortfolioHolding
import ir.thepoo7an.chand.model.ThemeMode
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import ir.thepoo7an.chand.ui.components.portfolio.PortfolioAllocationCard
import ir.thepoo7an.chand.ui.components.portfolio.PortfolioBackupCard
import ir.thepoo7an.chand.ui.components.portfolio.PortfolioHistoryCard
import ir.thepoo7an.chand.ui.components.portfolio.PortfolioHoldingCard
import ir.thepoo7an.chand.ui.components.portfolio.PortfolioHoldingEditorSheet
import ir.thepoo7an.chand.ui.components.portfolio.PortfolioSummaryCard
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.PortfolioStrings
import ir.thepoo7an.chand.ui.strings.UpgradeFeatureStrings
import ir.thepoo7an.chand.ui.theme.LightBg
import ir.thepoo7an.chand.ui.theme.LightBgBottom
import ir.thepoo7an.chand.ui.components.MotionPolicy
import ir.thepoo7an.chand.ui.theme.LocalMarketColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PortfolioScreen(
    summary: PortfolioSummary,
    availableAssets: List<MarketAsset>,
    prefs: AppPreferences,
    strings: ChandStrings,
    initialAssetIdForCreation: String? = null,
    onConsumeInitialAssetId: () -> Unit = {},
    onBackClick: () -> Unit = {},
    onOpenSettings: (() -> Unit)? = null,
    onSaveHolding: (existingId: String?, assetId: String, quantity: Double, note: String, averageBuyPriceToman: Double?) -> Unit = { _, _, _, _, _ -> },
    onDeleteHolding: (String) -> Unit = {},
    onExportBackupJson: (suspend () -> String)? = null,
    onExportPortfolioCsv: (suspend () -> String)? = null,
    onImportBackupJson: (suspend (String, LocalBackupImportMode) -> Result<LocalBackupImportSummary>)? = null,
    historyPoints: List<PortfolioHistoryPoint> = emptyList(),
    historyIncludedAssetCount: Int = 0,
    historyTotalNonCashAssetCount: Int = 0,
    onSetPlAlertForAsset: ((String) -> Unit)? = null,
    isRefreshing: Boolean = false,
    onRefreshClick: (() -> Unit)? = null,
    onToggleHideBalances: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val marketColors = LocalMarketColors.current
    val isFa = prefs.language == AppLanguage.FA
    val pStrings = PortfolioStrings.forLanguage(isFa)
    val uStrings = UpgradeFeatureStrings.forLanguage(isFa)
    val selectableAssets = remember(availableAssets) {
        availableAssets.filter { !it.isUsdPerBarrel }
    }

    var editingHolding by remember { mutableStateOf<PortfolioHolding?>(null) }
    var showEditorSheet by remember { mutableStateOf(false) }
    var preselectedAssetId by remember { mutableStateOf("USD") }
    var backupStatus by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var pendingImport by remember { mutableStateOf<Pair<String, LocalBackupPayload>?>(null) }
    var localHideBalances by remember(prefs.portfolioHideBalances) { mutableStateOf(prefs.portfolioHideBalances) }
    val hideBalances = if (onToggleHideBalances != null) prefs.portfolioHideBalances else localHideBalances
    val animationsEnabled = remember(context) { MotionPolicy.systemAnimationsEnabled(context) }
    val snackbarHostState = remember { SnackbarHostState() }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null && onExportBackupJson != null) {
            scope.launch {
                val ok = runCatching {
                    val payload = onExportBackupJson()
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(payload.toByteArray(Charsets.UTF_8))
                        } ?: error("Cannot open output stream")
                    }
                }.isSuccess
                backupStatus = if (ok) uStrings.backupExportedNotice to false else uStrings.backupErrorNotice to true
            }
        }
    }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null && onExportPortfolioCsv != null) {
            scope.launch {
                val ok = runCatching {
                    val payload = onExportPortfolioCsv()
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(payload.toByteArray(Charsets.UTF_8))
                        } ?: error("Cannot open output stream")
                    }
                }.isSuccess
                backupStatus = if (ok) uStrings.backupExportedNotice to false else uStrings.backupErrorNotice to true
            }
        }
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && onImportBackupJson != null) {
            scope.launch {
                val res = runCatching {
                    val raw = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            input.bufferedReader(Charsets.UTF_8).readText()
                        } ?: error("Cannot open input stream")
                    }
                    raw to LocalBackupCodec.decodeJson(raw).getOrThrow()
                }
                res.fold(
                    onSuccess = { pendingImport = it },
                    onFailure = { backupStatus = uStrings.backupErrorNotice to true }
                )
            }
        }
    }

    fun applyPendingImport(mode: LocalBackupImportMode) {
        val (raw, _) = pendingImport ?: return
        pendingImport = null
        val importer = onImportBackupJson ?: return
        scope.launch {
            val res = importer(raw, mode)
            backupStatus = res.fold(
                onSuccess = { info ->
                    val msg = uStrings.backupImportedNotice
                        .replace("{holdings}", NumberFormatters.applyDigits(info.holdingsCount.toString(), prefs.usePersianDigits))
                        .replace("{alerts}", NumberFormatters.applyDigits(info.alertsCount.toString(), prefs.usePersianDigits))
                        .replace("{pins}", NumberFormatters.applyDigits(info.pinnedCount.toString(), prefs.usePersianDigits))
                    msg to false
                },
                onFailure = { uStrings.backupErrorNotice to true }
            )
        }
    }

    LaunchedEffect(initialAssetIdForCreation) {
        if (!initialAssetIdForCreation.isNullOrBlank()) {
            preselectedAssetId = initialAssetIdForCreation
            editingHolding = null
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
            .testTag("portfolio_screen"),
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
                    .padding(top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("portfolio_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = strings.backAction,
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = pStrings.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = pStrings.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (onOpenSettings != null) {
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("portfolio_settings_button")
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

            val bodyContent: @Composable () -> Unit = {
                if (summary.items.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(24.dp)
                            .testTag("portfolio_empty_state"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                        Icon(
                            imageVector = Icons.Outlined.AccountBalanceWallet,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = pStrings.emptyTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = pStrings.emptySubtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = {
                                editingHolding = null
                                preselectedAssetId = selectableAssets.firstOrNull()?.id ?: "USD"
                                showEditorSheet = true
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("portfolio_add_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = pStrings.addHoldingButton)
                        }
                        if (onImportBackupJson != null) {
                            PortfolioBackupCard(
                                uStrings = uStrings,
                                statusMessage = backupStatus?.first,
                                isError = backupStatus?.second ?: false,
                                onExportJson = { exportJsonLauncher.launch("nerkhnama-backup.json") },
                                onExportCsv = { exportCsvLauncher.launch("nerkhnama-portfolio.csv") },
                                onImportJson = { importJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 104.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "portfolio_summary") {
                        PortfolioSummaryCard(
                            summary = summary,
                            pStrings = pStrings,
                            strings = strings,
                            usePersianDigits = prefs.usePersianDigits,
                            hideBalances = hideBalances,
                            onToggleHideBalances = {
                                if (onToggleHideBalances != null) {
                                    onToggleHideBalances()
                                } else {
                                    localHideBalances = !localHideBalances
                                }
                            }
                        )
                    }

                    if (historyPoints.size >= 2 || historyTotalNonCashAssetCount > 0) {
                        item(key = "portfolio_history") {
                            PortfolioHistoryCard(
                                points = historyPoints,
                                uStrings = uStrings,
                                isFa = prefs.language == AppLanguage.FA,
                                usePersianDigits = prefs.usePersianDigits,
                                includedAssetCount = historyIncludedAssetCount,
                                totalNonCashAssetCount = historyTotalNonCashAssetCount,
                                hideBalances = hideBalances
                            )
                        }
                    }

                    item(key = "portfolio_add_row") {
                        Button(
                            onClick = {
                                editingHolding = null
                                preselectedAssetId = selectableAssets.firstOrNull()?.id ?: "USD"
                                showEditorSheet = true
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("portfolio_add_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = pStrings.addHoldingButton)
                        }
                    }

                    if (summary.categories.isNotEmpty()) {
                        item(key = "portfolio_allocation") {
                            PortfolioAllocationCard(
                                categories = summary.categories,
                                pStrings = pStrings,
                                strings = strings,
                                usePersianDigits = prefs.usePersianDigits
                            )
                        }
                    }

                    item(key = "portfolio_holdings_header") {
                        Text(
                            text = pStrings.holdingsTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }

                    items(summary.items, key = { it.holding.id }) { valuation ->
                        Box(
                            modifier = if (animationsEnabled) Modifier.animateItem() else Modifier
                        ) {
                            PortfolioHoldingCard(
                                item = valuation,
                                isFa = isFa,
                                usePersianDigits = prefs.usePersianDigits,
                                pStrings = pStrings,
                                strings = strings,
                                onEdit = {
                                    editingHolding = valuation.holding
                                    preselectedAssetId = valuation.holding.assetId
                                    showEditorSheet = true
                                },
                                onDelete = {
                                    val deleted = valuation.holding
                                    onDeleteHolding(deleted.id)
                                    scope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        val result = snackbarHostState.showSnackbar(
                                            message = uStrings.holdingDeletedMessage,
                                            actionLabel = uStrings.undoAction,
                                            duration = SnackbarDuration.Short
                                        )
                                        if (result == SnackbarResult.ActionPerformed) {
                                            onSaveHolding(
                                                deleted.id,
                                                deleted.assetId,
                                                deleted.quantity,
                                                deleted.note,
                                                deleted.averageBuyPriceToman
                                            )
                                        }
                                    }
                                },
                                onSetPlAlert = onSetPlAlertForAsset?.let { cb ->
                                    { cb(valuation.holding.assetId) }
                                }
                            )
                        }
                    }

                    if (onExportBackupJson != null && onExportPortfolioCsv != null && onImportBackupJson != null) {
                        item(key = "portfolio_backup") {
                            PortfolioBackupCard(
                                uStrings = uStrings,
                                statusMessage = backupStatus?.first,
                                isError = backupStatus?.second ?: false,
                                onExportJson = { exportJsonLauncher.launch("nerkhnama-backup.json") },
                                onExportCsv = { exportCsvLauncher.launch("nerkhnama-portfolio.csv") },
                                onImportJson = { importJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
                            )
                        }
                    }
                }
            }
            }
            if (onRefreshClick != null) {
                PullToRefreshBox(
                    isRefreshing = isRefreshing,
                    onRefresh = onRefreshClick,
                    modifier = Modifier.fillMaxSize()
                ) {
                    bodyContent()
                }
            } else {
                bodyContent()
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 88.dp, start = 16.dp, end = 16.dp)
                .testTag("portfolio_snackbar_host")
        )
    }

    if (showEditorSheet) {
        PortfolioHoldingEditorSheet(
            existingHolding = editingHolding,
            defaultAssetId = preselectedAssetId,
            assets = selectableAssets,
            language = prefs.language,
            usePersianDigits = prefs.usePersianDigits,
            pStrings = pStrings,
            strings = strings,
            onSave = { assetId, qty, note, avgBuy ->
                onSaveHolding(editingHolding?.id, assetId, qty, note, avgBuy)
                showEditorSheet = false
            },
            onDismiss = { showEditorSheet = false }
        )
    }

    pendingImport?.let { (_, payload) ->
        val summaryText = uStrings.backupPreviewSummary
            .replace("{holdings}", NumberFormatters.applyDigits(payload.holdings.size.toString(), prefs.usePersianDigits))
            .replace("{alerts}", NumberFormatters.applyDigits(payload.alerts.size.toString(), prefs.usePersianDigits))
            .replace("{pins}", NumberFormatters.applyDigits(payload.pinnedIds.size.toString(), prefs.usePersianDigits))
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text(uStrings.backupPreviewTitle) },
            text = { Text(summaryText) },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { applyPendingImport(LocalBackupImportMode.REPLACE) },
                        modifier = Modifier.testTag("backup_import_replace_button")
                    ) {
                        Text(uStrings.backupReplaceButton)
                    }
                    Button(
                        onClick = { applyPendingImport(LocalBackupImportMode.MERGE) },
                        modifier = Modifier.testTag("backup_import_merge_button")
                    ) {
                        Text(uStrings.backupMergeButton)
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingImport = null },
                    modifier = Modifier.testTag("backup_import_cancel_button")
                ) {
                    Text(uStrings.backupCancelButton)
                }
            },
            modifier = Modifier.testTag("backup_import_preview_dialog")
        )
    }
}
