package ir.thepoo7an.chand.ui.viewmodel

import ir.thepoo7an.chand.model.MarketUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The converter's state (the two sides and the typed amount) and its actions, extracted from
 * [MarketViewModel]. It reads the market list only to resolve which pair is usable; it never changes it.
 */
internal class MarketConverterController(
    private val scope: CoroutineScope,
    private val uiState: StateFlow<MarketUiState>
) {
    private val _fromAssetId = MutableStateFlow("USD")
    val fromAssetId: StateFlow<String> = _fromAssetId.asStateFlow()

    private val _toAssetId = MutableStateFlow(MarketViewModel.TOMAN_ASSET_ID)
    val toAssetId: StateFlow<String> = _toAssetId.asStateFlow()

    private val _converterInput = MutableStateFlow("100")
    val converterInput: StateFlow<String> = _converterInput.asStateFlow()

    /**
     * The pair the converter shows and acts on. A saved id that is no longer usable (asset dropped
     * from the list or priceless) resolves through [ConverterAssetResolver]; while nothing usable is
     * loaded the saved ids pass through unchanged. Once the prices settle, [reconcileSelection]
     * writes the resolved pair back into [fromAssetId]/[toAssetId], so both always agree.
     */
    val converterAssetIds: StateFlow<ConverterAssetIds> = combine(
        _fromAssetId,
        _toAssetId,
        uiState
    ) { from, to, state ->
        ConverterAssetResolver.resolve(from, to, usableConverterIds(state)) ?: ConverterAssetIds(from, to)
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = ConverterAssetIds(_fromAssetId.value, _toAssetId.value)
    )

    /**
     * Persists the resolved converter pair once real prices have settled (a Ready list with priced
     * assets that is not mid-refresh). Loading, error and empty states never touch the saved ids,
     * and a cached snapshot that is still being revalidated waits for the fresh list first.
     * Only the market state is observed and ids are written only when they change, so this cannot loop.
     */
    fun observeSelection() {
        scope.launch {
            uiState.collect { state ->
                if (state is MarketUiState.Ready && !state.isRefreshing) {
                    reconcileSelection(state)
                }
            }
        }
    }

    fun setFromAsset(assetId: String) {
        val current = effectiveConverterIds()
        _toAssetId.value = if (assetId == current.toId) current.fromId else current.toId
        _fromAssetId.value = assetId
    }

    fun setToAsset(assetId: String) {
        val current = effectiveConverterIds()
        _fromAssetId.value = if (assetId == current.fromId) current.toId else current.fromId
        _toAssetId.value = assetId
    }

    fun prepareForAsset(assetId: String) {
        _fromAssetId.value = assetId
        _toAssetId.value = MarketViewModel.TOMAN_ASSET_ID
        _converterInput.value = "1"
    }

    fun swapAssets() {
        val current = effectiveConverterIds()
        _fromAssetId.value = current.toId
        _toAssetId.value = current.fromId
    }

    fun setPreset(value: String) {
        _converterInput.value = value
    }

    fun onKeypadPress(key: String) {
        _converterInput.value = ConverterKeypad.apply(_converterInput.value, key) ?: return
    }

    private fun usableConverterIds(state: MarketUiState): List<String> =
        (state as? MarketUiState.Ready)?.assets.orEmpty()
            .filter { it.priceToman > 0.0 }
            .map { it.id }

    /** The pair the converter currently shows; actions start from it, never from a hidden saved id. */
    private fun effectiveConverterIds(): ConverterAssetIds =
        ConverterAssetResolver.resolve(_fromAssetId.value, _toAssetId.value, usableConverterIds(uiState.value))
            ?: ConverterAssetIds(_fromAssetId.value, _toAssetId.value)

    private fun reconcileSelection(state: MarketUiState) {
        val resolved = ConverterAssetResolver.resolve(
            _fromAssetId.value,
            _toAssetId.value,
            usableConverterIds(state)
        ) ?: return
        if (resolved.fromId != _fromAssetId.value) _fromAssetId.value = resolved.fromId
        if (resolved.toId != _toAssetId.value) _toAssetId.value = resolved.toId
    }
}

/**
 * The converter keypad's editing rules: what the typed amount becomes after one key. Pure, so the rules
 * are pinned by plain unit tests.
 */
internal object ConverterKeypad {

    /** Longest amount the keypad builds, in characters. */
    private const val MAX_LENGTH = 16

    /** A decimal point is accepted only while the amount is shorter than this. */
    private const val MAX_LENGTH_FOR_DECIMAL_POINT = 15

    /**
     * @return the new amount, or `null` when the key changes nothing (an unknown key, a digit past the
     *   length limit) - the caller then leaves the current value untouched.
     */
    fun apply(current: String, key: String): String? = when (key) {
        "C" -> "0"
        "BACKSPACE" -> if (current.length <= 1) "0" else current.dropLast(1)
        "." -> if (!current.contains(".") && current.length < MAX_LENGTH_FOR_DECIMAL_POINT) {
            if (current.isEmpty()) "0." else "$current."
        } else {
            null
        }
        "000" -> when {
            current.isEmpty() || current == "0" -> "0"
            current.length + 3 <= MAX_LENGTH -> current + "000"
            else -> null
        }
        else -> when {
            key.length != 1 || !key[0].isDigit() -> null
            current.length >= MAX_LENGTH -> null
            current.isEmpty() || current == "0" -> key
            else -> current + key
        }
    }
}
