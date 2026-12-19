@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.moviro.app.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import com.moviro.app.R
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.core.userMessage
import com.moviro.app.data.network.DEFAULT_USER_AGENT
import com.moviro.app.data.network.DnsProvider
import com.moviro.app.data.network.MAX_USER_AGENT_LENGTH
import com.moviro.app.data.network.NetworkSettings
import com.moviro.app.data.network.normalizeUserAgent
import com.moviro.app.data.remote.DnsResolutionException
import com.moviro.app.ui.components.PageHeading
import com.moviro.app.ui.components.SectionCard
import com.moviro.app.ui.components.StatusTag
import com.moviro.app.ui.theme.Primary
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.Stroke
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.theme.pressScale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

@Composable
internal fun NetworkSettingsScreen(
    settings: NetworkSettings,
    dnsFailure: DnsResolutionException?,
    onSave: (NetworkSettings) -> Unit,
    onCheckDns: suspend (Long) -> Result<Unit>?,
    onBack: () -> Unit,
) {
    var provider by rememberSaveable(settings.dnsProvider) { mutableStateOf(settings.dnsProvider) }
    var userAgent by rememberSaveable(settings.userAgent) { mutableStateOf(settings.userAgent) }
    val normalizedAgent = normalizeUserAgent(userAgent)
    val draft = normalizedAgent?.let { settings.copy(dnsProvider = provider, userAgent = it) }
    val focus = LocalFocusManager.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val savedMessage = stringResource(R.string.network_saved)
    var checkAttempt by remember(settings.dnsRevision) { mutableIntStateOf(0) }
    var checking by remember(settings.dnsRevision, checkAttempt) { mutableStateOf(true) }
    var checkResult by remember(settings.dnsRevision, checkAttempt) { mutableStateOf<Result<Unit>?>(null) }
    var saveFailed by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    LaunchedEffect(settings.dnsRevision, checkAttempt) {
        val result = onCheckDns(settings.dnsRevision)
        ensureActive()
        checkResult = result
        checking = false
    }

    fun save(value: NetworkSettings) {
        try {
            onSave(value)
            saveFailed = false
            focus.clearFocus()
            scope.launch { snackbar.showSnackbar(savedMessage) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            DiagnosticLog.record(DiagnosticArea.NETWORK_SETTINGS, error)
            saveFailed = true
        }
    }

    Box(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = settingsPadding,
            verticalArrangement = Arrangement.spacedBy(Space.gutter),
        ) {
            item {
                PageHeading(
                    stringResource(R.string.network_settings),
                    stringResource(R.string.network_scope),
                    Icons.Filled.Wifi,
                    onBack = onBack,
                )
            }
            item {
                SectionCard(Icons.Filled.Dns, stringResource(R.string.network_dns_title), stringResource(R.string.network_dns_body)) {
                    DnsProviderMenu(provider, onSelect = { provider = it })
                    val problem = checkResult?.exceptionOrNull()?.takeUnless { it is DnsResolutionException } ?: dnsFailure
                    val failed = problem != null
                    val status = when {
                        checking -> R.string.network_dns_checking
                        problem != null -> problem.userMessage()
                        checkResult?.isSuccess == true -> R.string.network_dns_check_succeeded
                        else -> null
                    }
                    Surface(
                        color = colors.surfaceContainerLow,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(Stroke.hairline, colors.outlineVariant.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(Space.md), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                            StatusTag(
                                label = stringResource(R.string.network_dns_active, stringResource(settings.dnsProvider.label)),
                                containerColor = if (!checking && failed) colors.errorContainer else colors.secondaryContainer,
                                contentColor = if (!checking && failed) colors.onErrorContainer else colors.onSecondaryContainer,
                            )
                            status?.let {
                                Text(
                                    stringResource(it),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (!checking && failed) colors.error else TextSecondary,
                                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                )
                            }
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        TextButton(
                            onClick = { checkAttempt++ },
                            enabled = !checking,
                            modifier = Modifier.heightIn(min = Space.target),
                        ) {
                            Text(stringResource(if (failed) R.string.retry else R.string.network_dns_check))
                        }
                        if (failed && settings.dnsProvider != DnsProvider.SYSTEM) {
                            TextButton(
                                onClick = { save(settings.copy(dnsProvider = DnsProvider.SYSTEM)) },
                                modifier = Modifier.heightIn(min = Space.target),
                            ) {
                                Text(stringResource(R.string.network_use_system_dns))
                            }
                        }
                    }
                }
            }
            item {
                SectionCard(Icons.Filled.Badge, stringResource(R.string.network_user_agent), stringResource(R.string.network_user_agent_body)) {
                    OutlinedTextField(
                        value = userAgent,
                        onValueChange = { userAgent = it },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        label = { Text(stringResource(R.string.network_user_agent)) },
                        minLines = 3,
                        maxLines = 6,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
                        isError = normalizedAgent == null,
                        supportingText = if (normalizedAgent == null) {
                            { Text(stringResource(R.string.network_user_agent_error, MAX_USER_AGENT_LENGTH)) }
                        } else null,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Primary,
                            unfocusedBorderColor = colors.outlineVariant,
                            focusedContainerColor = colors.surfaceContainerLow,
                            unfocusedContainerColor = colors.surfaceContainerLow,
                        ),
                    )
                    TextButton(
                        onClick = { userAgent = DEFAULT_USER_AGENT },
                        enabled = userAgent != DEFAULT_USER_AGENT,
                        modifier = Modifier.heightIn(min = Space.target),
                    ) { Text(stringResource(R.string.network_reset_user_agent)) }
                }
            }
            if (saveFailed) item {
                Text(stringResource(R.string.network_save_failed), color = colors.error)
            }
            item {
                val saveInteractions = remember { MutableInteractionSource() }
                val saveEnabled = draft != null && draft != settings
                Button(
                    onClick = { draft?.let(::save) },
                    enabled = saveEnabled,
                    interactionSource = saveInteractions,
                    modifier = Modifier.fillMaxWidth().heightIn(min = Space.target).pressScale(saveInteractions, enabled = saveEnabled),
                ) { Text(stringResource(R.string.network_save)) }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(horizontal = Space.gutter))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DnsProviderMenu(provider: DnsProvider, onSelect: (DnsProvider) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = stringResource(provider.label),
            onValueChange = {},
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
            readOnly = true,
            shape = MaterialTheme.shapes.medium,
            label = { Text(stringResource(R.string.network_dns_provider)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Primary,
                unfocusedBorderColor = colors.outlineVariant,
                focusedContainerColor = colors.surfaceContainerLow,
                unfocusedContainerColor = colors.surfaceContainerLow,
            ),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DnsProvider.entries.forEach { option ->
                val selected = option == provider
                DropdownMenuItem(
                    text = { Text(stringResource(option.label)) },
                    trailingIcon = if (selected) {
                        { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(Space.icon)) }
                    } else null,
                    onClick = {
                        onSelect(option)
                        expanded = false
                    },
                    modifier = Modifier.heightIn(min = Space.target),
                )
            }
        }
    }
}

@get:StringRes
internal val DnsProvider.label: Int get() = when (this) {
    DnsProvider.SYSTEM -> R.string.network_dns_system
    DnsProvider.CLOUDFLARE -> R.string.network_dns_cloudflare
    DnsProvider.GOOGLE -> R.string.network_dns_google
    DnsProvider.ADGUARD -> R.string.network_dns_adguard
    DnsProvider.QUAD9 -> R.string.network_dns_quad9
}
