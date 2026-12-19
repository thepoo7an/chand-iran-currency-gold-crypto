package ir.thepoo7an.chand.ui.components.portfolio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ir.thepoo7an.chand.model.AppLanguage
import ir.thepoo7an.chand.model.MarketAsset
import ir.thepoo7an.chand.model.PortfolioHolding
import ir.thepoo7an.chand.ui.components.alerts.parsePositiveNumber
import ir.thepoo7an.chand.ui.strings.ChandStrings
import ir.thepoo7an.chand.ui.strings.NumberFormatters
import ir.thepoo7an.chand.ui.strings.PortfolioStrings
import ir.thepoo7an.chand.ui.strings.UpgradeFeatureStrings
import ir.thepoo7an.chand.ui.theme.LocalMarketColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PortfolioHoldingEditorSheet(
    existingHolding: PortfolioHolding?,
    defaultAssetId: String,
    assets: List<MarketAsset>,
    language: AppLanguage,
    usePersianDigits: Boolean,
    pStrings: PortfolioStrings,
    strings: ChandStrings,
    onSave: (assetId: String, quantity: Double, note: String, averageBuyPriceToman: Double?) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val marketColors = LocalMarketColors.current
    val isFa = language == AppLanguage.FA
    val uStrings = UpgradeFeatureStrings.forLanguage(isFa)

    var selectedAssetId by remember(existingHolding, defaultAssetId) {
        mutableStateOf(existingHolding?.assetId ?: defaultAssetId)
    }
    var quantityText by remember(existingHolding) {
        mutableStateOf(
            existingHolding?.quantity?.let { q ->
                if (q % 1.0 == 0.0 && q < 1e12) q.toLong().toString() else q.toString()
            } ?: ""
        )
    }
    var buyPriceText by remember(existingHolding) {
        mutableStateOf(
            existingHolding?.averageBuyPriceToman?.let { p ->
                if (p % 1.0 == 0.0 && p < 1e12) p.toLong().toString() else p.toString()
            } ?: ""
        )
    }
    var noteText by remember(existingHolding) {
        mutableStateOf(existingHolding?.note ?: "")
    }
    var showError by remember { mutableStateOf(false) }

    val selectedAsset = assets.firstOrNull { it.id == selectedAssetId }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .testTag("portfolio_editor_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (existingHolding == null) pStrings.addHoldingButton else pStrings.editHoldingTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = pStrings.selectAssetLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(assets, key = { it.id }) { asset ->
                    val selected = asset.id == selectedAssetId
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else marketColors.hairline
                        ),
                        modifier = Modifier
                            .height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { selectedAssetId = asset.id }
                            .testTag("portfolio_asset_${asset.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(text = asset.badgeText)
                            Text(
                                text = if (isFa) asset.nameFa else asset.symbol,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            if (selectedAsset != null && selectedAsset.priceToman > 0.0) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = "${selectedAsset.symbol} = ${NumberFormatters.formatToman(selectedAsset.priceToman, usePersianDigits)} ${strings.tomanUnit}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            OutlinedTextField(
                value = quantityText,
                onValueChange = {
                    quantityText = it
                    showError = false
                },
                label = { Text(pStrings.quantityLabel) },
                placeholder = { Text(pStrings.quantityHint) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("portfolio_quantity_input")
            )

            OutlinedTextField(
                value = buyPriceText,
                onValueChange = { buyPriceText = it },
                label = { Text(uStrings.avgBuyPriceLabel) },
                placeholder = { Text(uStrings.avgBuyPriceHint) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("portfolio_buy_price_input")
            )

            OutlinedTextField(
                value = noteText,
                onValueChange = { noteText = it },
                label = { Text(pStrings.noteLabel) },
                placeholder = { Text(pStrings.notePlaceholder) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("portfolio_note_input")
            )

            if (showError) {
                Text(
                    text = pStrings.invalidQuantityError,
                    style = MaterialTheme.typography.labelSmall,
                    color = marketColors.loss,
                    modifier = Modifier.testTag("portfolio_quantity_error")
                )
            }

            Button(
                onClick = {
                    val qty = parsePositiveNumber(quantityText)
                    if (qty == null || selectedAssetId.isBlank()) {
                        showError = true
                    } else {
                        val avgBuy = if (buyPriceText.isBlank()) null else parsePositiveNumber(buyPriceText)
                        onSave(selectedAssetId, qty, noteText.trim(), avgBuy)
                    }
                },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("portfolio_save_button")
            ) {
                Text(text = pStrings.saveHoldingButton)
            }
        }
    }
}
