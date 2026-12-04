package com.drivetest.lte5g.ui.qos

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivetest.lte5g.R
import com.drivetest.lte5g.model.ActiveQosConfig
import com.drivetest.lte5g.model.ActiveQosMode
import com.drivetest.lte5g.qos.ActiveQosEngine
import com.drivetest.lte5g.qos.QosConnectionTestResult
import com.drivetest.lte5g.qos.QosEndpointSource
import com.drivetest.lte5g.qos.QosEndpointState
import com.drivetest.lte5g.qos.QosUrlValidationError
import com.drivetest.lte5g.qos.QosUrlValidationResult
import com.drivetest.lte5g.ui.map.formatLocaleDecimal
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Redesigned Settings "ACTIVE QoS & THROUGHPUT TEST" card with single-line URI field,
 * paste/clear actions, inline HTTPS validation, connection ping tester, unsaved-changes indicator,
 * Snackbar save feedback, and equal-width/equal-height 48dp segmented option selectors.
 */
@Composable
fun QosSettingsCard(
    activeQosConfig: ActiveQosConfig,
    endpointState: QosEndpointState,
    onUpdateConfig: (ActiveQosConfig) -> Unit,
    onSaveBaseUrl: (String) -> QosUrlValidationResult,
    onTestConnection: suspend (String) -> QosConnectionTestResult,
    onShowFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) { configuration.locales[0] ?: Locale.getDefault() }
    val scope = rememberCoroutineScope()

    var urlInput by remember(activeQosConfig.customBaseUrl) {
        mutableStateOf(activeQosConfig.customBaseUrl)
    }
    var isTestingConnection by remember { mutableStateOf(false) }
    var connectionResult by remember { mutableStateOf<QosConnectionTestResult?>(null) }

    val cleanedInput = remember(urlInput) { ActiveQosEngine.normalizeInputUrl(urlInput) }
    val inputValidation = remember(cleanedInput) {
        if (cleanedInput.isEmpty()) null else ActiveQosEngine.validateBaseUrl(cleanedInput)
    }
    val hasUnsavedChanges = remember(urlInput, activeQosConfig.customBaseUrl) {
        hasUnsavedQosUrlChanges(urlInput, activeQosConfig.customBaseUrl)
    }
    val canSaveUrl = hasUnsavedChanges && (cleanedInput.isEmpty() || inputValidation is QosUrlValidationResult.Valid)
    val testTargetUrl = when {
        cleanedInput.isNotEmpty() -> cleanedInput
        endpointState.resolvedUrl != null -> endpointState.resolvedUrl
        else -> ""
    }
    val canTestConnection = !isTestingConnection &&
        testTargetUrl.isNotEmpty() &&
        (cleanedInput.isEmpty() || inputValidation is QosUrlValidationResult.Valid)

    fun performSave() {
        val result = onSaveBaseUrl(urlInput)
        when (result) {
            is QosUrlValidationResult.Valid -> {
                urlInput = result.normalizedUrl
                val msg = if (result.normalizedUrl.isEmpty()) {
                    resources.getString(R.string.qos_snackbar_cleared)
                } else {
                    resources.getString(R.string.qos_snackbar_saved, result.normalizedUrl)
                }
                onShowFeedback(msg)
            }
            is QosUrlValidationResult.Invalid -> {
                val msg = resources.getString(
                    when (result.error) {
                        QosUrlValidationError.INVALID_SCHEME -> R.string.qos_url_error_https_required
                        QosUrlValidationError.INVALID_URL -> R.string.qos_url_error_invalid
                        QosUrlValidationError.EMPTY -> R.string.qos_warning_configure_url
                    }
                )
                onShowFeedback(msg)
            }
        }
    }

    fun pasteFromClipboard() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clipText = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        if (!clipText.isNullOrBlank()) {
            urlInput = ActiveQosEngine.normalizeInputUrl(clipText)
            connectionResult = null
        } else {
            onShowFeedback(resources.getString(R.string.qos_snackbar_clipboard_empty))
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = QosTokens.CardBg),
        shape = QosTokens.CardShape,
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, QosTokens.CardBorder, QosTokens.CardShape)
    ) {
        Column(
            modifier = Modifier.padding(QosTokens.Space16),
            verticalArrangement = Arrangement.spacedBy(QosTokens.Space12)
        ) {
            // Card Header
            Column(verticalArrangement = Arrangement.spacedBy(QosTokens.Space6)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QosTokens.Space8)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Speed,
                        contentDescription = null,
                        tint = QosTokens.AccentCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.qos_settings_title),
                        style = QosTokens.CardTitleStyle
                    )
                }
                Text(
                    text = stringResource(R.string.qos_settings_subtitle),
                    style = QosTokens.BodyStyle
                )
            }

            // Test Mode (short non-truncating labels)
            val modeOptions = listOf(
                SegmentedOption(ActiveQosMode.OFF, stringResource(R.string.qos_mode_off)),
                SegmentedOption(ActiveQosMode.PING_ONLY, stringResource(R.string.qos_mode_ping_short)),
                SegmentedOption(ActiveQosMode.PING_AND_THROUGHPUT, stringResource(R.string.qos_mode_ping_dl_ul_short))
            )
            QosSegmentedOptionGroup(
                title = stringResource(R.string.qos_settings_test_mode),
                options = modeOptions,
                selectedValue = activeQosConfig.mode,
                onSelect = { mode -> onUpdateConfig(activeQosConfig.copy(mode = mode)) }
            )

            // QoS Server Base URL section
            Column(verticalArrangement = Arrangement.spacedBy(QosTokens.Space6)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.qos_settings_url_label),
                        style = QosTokens.SectionLabelStyle,
                        modifier = Modifier.weight(1f)
                    )
                    if (hasUnsavedChanges) {
                        Surface(
                            color = QosTokens.FairBg,
                            shape = QosTokens.BadgeShape,
                            border = BorderStroke(1.dp, QosTokens.FairBorder)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(QosTokens.Space4),
                                modifier = Modifier.padding(horizontal = QosTokens.Space8, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Warning,
                                    contentDescription = null,
                                    tint = QosTokens.FairFg,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = stringResource(R.string.qos_unsaved_badge),
                                    style = QosTokens.BadgeStyle,
                                    color = QosTokens.FairFg,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                // Dynamic Active/Default/Unconfigured status line (never says "Default: Not configured" when a value exists)
                val (statusIcon, statusColor, statusLabel) = when (endpointState.source) {
                    QosEndpointSource.CUSTOM -> Triple(
                        Icons.Filled.CheckCircle,
                        QosTokens.GoodFg,
                        stringResource(R.string.qos_url_status_active, endpointState.resolvedUrl.orEmpty())
                    )
                    QosEndpointSource.WORKER_DEFAULT -> Triple(
                        Icons.Filled.CheckCircle,
                        QosTokens.AccentCyan,
                        stringResource(R.string.qos_url_status_default, endpointState.resolvedUrl.orEmpty())
                    )
                    QosEndpointSource.NONE -> Triple(
                        Icons.Filled.Warning,
                        QosTokens.FairFg,
                        stringResource(R.string.qos_url_status_not_configured)
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QosTokens.Space4)
                ) {
                    Icon(
                        imageVector = statusIcon,
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = statusLabel,
                        style = QosTokens.TileSubStyle,
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val isInvalidInput = inputValidation is QosUrlValidationResult.Invalid
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { raw ->
                        // Strip accidental newlines immediately so the URI field stays cleanly single-line
                        urlInput = raw.replace("\r", "").replace("\n", "")
                        connectionResult = null
                    },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.qos_url_placeholder),
                            style = QosTokens.BodyStyle,
                            color = QosTokens.TextPlaceholder,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    maxLines = 1,
                    isError = isInvalidInput,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                        autoCorrectEnabled = false
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (canSaveUrl) performSave()
                        }
                    ),
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { pasteFromClipboard() },
                                modifier = Modifier.size(QosTokens.MinTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ContentPaste,
                                    contentDescription = stringResource(R.string.qos_action_paste_url),
                                    tint = QosTokens.TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            if (urlInput.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        urlInput = ""
                                        connectionResult = null
                                    },
                                    modifier = Modifier.size(QosTokens.MinTouchTarget)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.qos_action_clear_url),
                                        tint = QosTokens.TextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = QosTokens.TextPrimary,
                        unfocusedTextColor = QosTokens.TextPrimary,
                        focusedContainerColor = QosTokens.InputBg,
                        unfocusedContainerColor = QosTokens.InputBg,
                        focusedBorderColor = QosTokens.SegmentSelectedBorder,
                        unfocusedBorderColor = QosTokens.TileBorder,
                        errorBorderColor = QosTokens.PoorFg,
                        cursorColor = QosTokens.AccentCyan
                    ),
                    textStyle = TextStyle(fontSize = 13.sp, color = QosTokens.TextPrimary),
                    shape = QosTokens.TileShape,
                    modifier = Modifier.fillMaxWidth()
                )

                // Inline validation feedback
                when (inputValidation) {
                    is QosUrlValidationResult.Invalid -> {
                        val errorRes = when (inputValidation.error) {
                            QosUrlValidationError.INVALID_SCHEME -> R.string.qos_url_error_https_required
                            QosUrlValidationError.INVALID_URL -> R.string.qos_url_error_invalid
                            QosUrlValidationError.EMPTY -> R.string.qos_warning_configure_url
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(QosTokens.Space4),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Error,
                                contentDescription = null,
                                tint = QosTokens.PoorFg,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(errorRes),
                                style = QosTokens.TileSubStyle,
                                color = QosTokens.PoorFg
                            )
                        }
                    }
                    is QosUrlValidationResult.Valid -> {
                        if (hasUnsavedChanges) {
                            Text(
                                text = stringResource(R.string.qos_url_valid_unsaved, inputValidation.normalizedUrl),
                                style = QosTokens.TileSubStyle,
                                color = QosTokens.AccentBlue,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    null -> Unit
                }

                // Action Row: Test connection + Save (>= 48dp height)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(QosTokens.Space8)
                ) {
                    OutlinedButton(
                        onClick = {
                            if (!canTestConnection) return@OutlinedButton
                            isTestingConnection = true
                            connectionResult = null
                            scope.launch {
                                val res = onTestConnection(testTargetUrl)
                                connectionResult = res
                                isTestingConnection = false
                            }
                        },
                        enabled = canTestConnection,
                        shape = QosTokens.ButtonShape,
                        border = BorderStroke(
                            1.dp,
                            if (canTestConnection) QosTokens.SegmentSelectedBorder else QosTokens.SegmentUnselectedBorder
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = QosTokens.SegmentUnselectedBg,
                            contentColor = QosTokens.TextPrimary,
                            disabledContentColor = QosTokens.ActionDisabledFg
                        ),
                        contentPadding = PaddingValues(horizontal = QosTokens.Space10, vertical = QosTokens.Space8),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = QosTokens.MinTouchTarget)
                    ) {
                        if (isTestingConnection) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(15.dp),
                                strokeWidth = 2.dp,
                                color = QosTokens.AccentCyan
                            )
                            Spacer(modifier = Modifier.width(QosTokens.Space6))
                            QosAutoSizeSingleLineText(
                                text = stringResource(R.string.qos_action_testing),
                                style = QosTokens.SegmentTextStyle,
                                color = QosTokens.AccentCyan
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.NetworkCheck,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(QosTokens.Space6))
                            QosAutoSizeSingleLineText(
                                text = stringResource(R.string.qos_action_test_connection),
                                style = QosTokens.SegmentTextStyle,
                                color = if (canTestConnection) QosTokens.TextPrimary else QosTokens.ActionDisabledFg
                            )
                        }
                    }

                    Button(
                        onClick = { performSave() },
                        enabled = canSaveUrl,
                        shape = QosTokens.ButtonShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = QosTokens.ActionPrimaryBg,
                            contentColor = Color.White,
                            disabledContainerColor = QosTokens.ActionDisabledBg,
                            disabledContentColor = QosTokens.ActionDisabledFg
                        ),
                        contentPadding = PaddingValues(horizontal = QosTokens.Space12, vertical = QosTokens.Space8),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = QosTokens.MinTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Save,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(QosTokens.Space6))
                        QosAutoSizeSingleLineText(
                            text = stringResource(R.string.qos_action_save),
                            style = QosTokens.SegmentTextStyle.copy(fontWeight = FontWeight.Bold),
                            color = if (canSaveUrl) Color.White else QosTokens.ActionDisabledFg
                        )
                    }
                }

                // Connection test result banner
                connectionResult?.let { res ->
                    val bg = if (res.ok) QosTokens.GoodBg else QosTokens.PoorBg
                    val border = if (res.ok) QosTokens.GoodBorder else QosTokens.PoorBorder
                    val fg = if (res.ok) QosTokens.GoodFg else QosTokens.PoorFg
                    val msg = if (res.ok) {
                        val msTxt = res.latencyMs?.let { formatLocaleDecimal(it, 1, locale) } ?: "--"
                        stringResource(R.string.qos_test_conn_success, msTxt, res.host.orEmpty())
                    } else {
                        val reason = res.error ?: res.validationError?.name ?: "-"
                        stringResource(R.string.qos_test_conn_failed, reason)
                    }
                    Surface(
                        color = bg,
                        shape = QosTokens.BadgeShape,
                        border = BorderStroke(1.dp, border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Polite }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(QosTokens.Space6),
                            modifier = Modifier.padding(horizontal = QosTokens.Space10, vertical = QosTokens.Space6)
                        ) {
                            Icon(
                                imageVector = if (res.ok) Icons.Filled.CheckCircle else Icons.Filled.Error,
                                contentDescription = null,
                                tint = fg,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = msg,
                                style = QosTokens.TileSubStyle,
                                color = QosTokens.TextPrimary
                            )
                        }
                    }
                }
            }

            // Segmented Option Rows (equal-width, equal-height, >= 48dp, responsive 2-col fallback)
            val secUnit = stringResource(R.string.qos_unit_sec_short)
            val mbUnit = stringResource(R.string.qos_unit_mb)

            QosSegmentedOptionGroup(
                title = stringResource(R.string.qos_settings_ping_interval),
                options = listOf(5, 10, 15, 30).map { sec ->
                    SegmentedOption(sec, "$sec$secUnit")
                },
                selectedValue = activeQosConfig.pingIntervalSec,
                onSelect = { sec -> onUpdateConfig(activeQosConfig.copy(pingIntervalSec = sec)) }
            )

            QosSegmentedOptionGroup(
                title = stringResource(R.string.qos_settings_throughput_interval),
                options = listOf(15, 30, 60, 120).map { sec ->
                    SegmentedOption(sec, "$sec$secUnit")
                },
                selectedValue = activeQosConfig.throughputIntervalSec,
                onSelect = { sec -> onUpdateConfig(activeQosConfig.copy(throughputIntervalSec = sec)) }
            )

            QosSegmentedOptionGroup(
                title = stringResource(R.string.qos_settings_burst_size),
                options = listOf(1 to 1, 2 to 1, 5 to 2, 10 to 5).map { pair ->
                    SegmentedOption(pair, "${pair.first}/${pair.second} $mbUnit")
                },
                selectedValue = activeQosConfig.downloadSizeMb to activeQosConfig.uploadSizeMb,
                onSelect = { (dl, ul) ->
                    onUpdateConfig(activeQosConfig.copy(downloadSizeMb = dl, uploadSizeMb = ul))
                }
            )

            QosSegmentedOptionGroup(
                title = stringResource(R.string.qos_settings_session_cap),
                options = listOf(50, 100, 250, 500).map { cap ->
                    SegmentedOption(cap, "$cap $mbUnit")
                },
                selectedValue = activeQosConfig.sessionDataCapMb,
                onSelect = { cap -> onUpdateConfig(activeQosConfig.copy(sessionDataCapMb = cap)) }
            )
        }
    }
}
