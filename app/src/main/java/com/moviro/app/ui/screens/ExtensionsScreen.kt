package com.moviro.app.ui.screens

import com.moviro.app.ui.components.AnimatedIconButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import com.moviro.app.BuildConfig
import com.moviro.app.R
import com.moviro.app.data.cloudstream.CsRepositorySnapshot
import com.moviro.app.core.userMessage
import com.moviro.app.data.cloudstream.ExtensionRepositories
import com.moviro.app.ui.components.PageHeading
import com.moviro.app.ui.components.SectionCard
import com.moviro.app.ui.components.StatusTag
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.Stroke
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.theme.pressScale
import com.moviro.app.ui.viewmodel.ExtensionsUiState

@Composable
fun ExtensionsScreen(
    state: ExtensionsUiState,
    onBack: () -> Unit,
    onSync: () -> Unit,
    validateUrl: (String) -> Int?,
    onAdd: (String) -> Unit,
    onClearAddError: () -> Unit,
    onRemove: (String) -> Unit,
    onOpenRepository: (String) -> Unit,
    onSyncRepository: (String) -> Unit,
    onNoticeShown: () -> Unit,
    onAllowAdultExtensions: (Boolean) -> Unit,
    onClearExtensionCache: () -> Unit,
) {
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var confirmAdult by rememberSaveable { mutableStateOf(false) }
    var confirmClearCache by rememberSaveable { mutableStateOf(false) }
    var url by rememberSaveable { mutableStateOf("") }
    var removeId by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val notice = state.notice?.let { stringResource(it) }
    LaunchedEffect(state.notice) {
        if (state.notice == R.string.repo_added) {
            showAdd = false
            url = ""
        }
        if (notice != null) {
            snackbar.showSnackbar(notice)
            onNoticeShown()
        }
    }

    Box(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(
            state = rememberLazyListState(),
            modifier = Modifier.fillMaxSize().testTag("extension-repositories"),
            contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, top = Space.gutter, bottom = Space.xl + Space.target),
            verticalArrangement = Arrangement.spacedBy(Space.gutter),
        ) {
            item(key = "heading") {
                Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PageHeading(
                            stringResource(R.string.extensions_title), stringResource(R.string.extensions_subtitle),
                            Icons.Filled.Extension, modifier = Modifier.weight(1f), onBack = onBack,
                        )
                        AnimatedIconButton(onClick = onSync, enabled = !state.busy, modifier = Modifier.size(Space.target)) {
                            Icon(Icons.Filled.CloudSync, contentDescription = stringResource(R.string.registry_sync))
                        }
                    }
                    Text(
                        stringResource(if (state.syncing) R.string.registry_syncing else state.syncStatus),
                        style = MaterialTheme.typography.bodyMedium, color = TextSecondary,
                    )
                    if (state.syncing) LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape))
                    if (state.conflictCount > 0) Text(stringResource(R.string.extensions_conflicts, state.conflictCount),
                        style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }
            if (BuildConfig.ADULT_EXTENSIONS_SUPPORTED) {
                item(key = "adult-policy") {
                    SectionCard(Icons.Filled.Extension, stringResource(R.string.settings_extension_visibility), "") {
                        SettingsSwitch(R.string.settings_allow_adult, R.string.settings_allow_adult_scope, state.allowAdultExtensions,
                            onChange = { if (it) confirmAdult = true else onAllowAdultExtensions(false) }, enabled = !state.busy)
                    }
                }
            }
            item(key = "repositories") {
                SectionCard(Icons.Filled.Extension, stringResource(R.string.repo_section_title), stringResource(R.string.repo_section_body)) {
                    if (state.repositories.isEmpty() && !state.syncing) {
                        Text(stringResource(R.string.extensions_empty_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.extensions_empty_body), color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                    }
                    FilledTonalButton(onClick = { onClearAddError(); showAdd = true }, enabled = !state.busy,
                        modifier = Modifier.heightIn(min = Space.target)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Add, null, Modifier.size(Space.icon))
                            Text(stringResource(R.string.repo_add))
                        }
                    }
                }
            }
            items(state.repositories, key = { it.repository.id }) { snapshot ->
                val id = snapshot.repository.id
                RepositoryRow(snapshot, state.syncing && (state.syncRepoId == null || state.syncRepoId == id), !state.busy,
                    onOpen = { onOpenRepository(id) }, onSync = { onSyncRepository(id) }, onRemove = { removeId = id })
            }
            item(key = "extension-cache") {
                SectionCard(
                    Icons.Filled.DeleteSweep,
                    stringResource(R.string.settings_clear_extension_cache),
                    stringResource(R.string.settings_clear_extension_cache_body),
                ) {
                    val interactions = remember { MutableInteractionSource() }
                    FilledTonalButton(
                        onClick = { confirmClearCache = true },
                        enabled = !state.busy,
                        interactionSource = interactions,
                        modifier = Modifier.fillMaxWidth().heightIn(min = Space.target).pressScale(interactions, enabled = !state.busy),
                    ) {
                        Text(stringResource(R.string.settings_clear_extension_cache))
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(horizontal = Space.gutter))
    }

    if (BuildConfig.ADULT_EXTENSIONS_SUPPORTED && confirmAdult) SettingsConfirmation(R.string.settings_allow_adult, R.string.settings_allow_adult_confirm,
        R.string.settings_allow, onConfirm = { confirmAdult = false; onAllowAdultExtensions(true) }, onDismiss = { confirmAdult = false })
    if (confirmClearCache) SettingsConfirmation(R.string.settings_clear_extension_cache, R.string.settings_clear_extension_cache_body,
        R.string.clear, onConfirm = { confirmClearCache = false; onClearExtensionCache() }, onDismiss = { confirmClearCache = false })

    if (showAdd) {
        val validationError = remember(url, state.repositories) { if (url.isBlank()) null else validateUrl(url) }
        AddRepositoryDialog(
            url, state, validationError,
            onChange = { url = it; onClearAddError() },
            onAdd = { onAdd(url) },
            onDismiss = { showAdd = false; url = ""; onClearAddError() },
        )
    }
    state.repositories.firstOrNull { it.repository.id == removeId && !it.repository.builtIn }?.repository?.let { repository ->
        AlertDialog(
            onDismissRequest = { removeId = null },
            title = { Text(stringResource(R.string.repo_remove_confirm)) },
            text = {
                Text(
                    stringResource(R.string.repo_remove_body, repository.displayAddress),
                    Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { removeId = null; onRemove(repository.id) },
                    enabled = !state.busy, modifier = Modifier.heightIn(min = Space.target),
                ) { Text(stringResource(R.string.repo_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { removeId = null }, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun RepositoryRow(snapshot: CsRepositorySnapshot, syncing: Boolean, canEdit: Boolean,
    onOpen: () -> Unit, onSync: () -> Unit, onRemove: () -> Unit) {
    val (repository, plugins) = snapshot
    val title = if (repository.builtIn) stringResource(R.string.repo_builtin_name) else snapshot.title
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainer,
        border = BorderStroke(Stroke.hairline, colors.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Button, onClickLabel = stringResource(R.string.repo_open_sources), onClick = onOpen)
                .padding(Space.md), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (!repository.builtIn && repository.displayAddress != title) {
                    Text(repository.displayAddress, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text(stringResource(R.string.repo_plugin_count, plugins.orEmpty().size), style = MaterialTheme.typography.bodyMedium)
                if (repository.builtIn) StatusTag(stringResource(R.string.repo_builtin), colors.secondaryContainer, colors.onSecondaryContainer)
                RepositorySyncStatus(snapshot, syncing)
            }
            Column(Modifier.padding(Space.xs)) {
                AnimatedIconButton(onClick = onSync, enabled = canEdit, modifier = Modifier.size(Space.target)) {
                    Icon(Icons.Filled.CloudSync, stringResource(R.string.repo_sync_named, if (repository.builtIn) title else repository.displayAddress))
                }
                if (!repository.builtIn) AnimatedIconButton(onClick = onRemove, enabled = canEdit, modifier = Modifier.size(Space.target)) {
                    Icon(Icons.Outlined.Delete, stringResource(R.string.repo_remove_named, repository.displayAddress))
                }
            }
        }
    }
}

@Composable
internal fun RepositorySyncStatus(snapshot: CsRepositorySnapshot, syncing: Boolean) {
    val error = snapshot.error
    val status = when {
        syncing -> R.string.registry_syncing
        error != null && snapshot.plugins != null -> R.string.repo_sync_cached
        error != null -> R.string.repo_sync_failed
        snapshot.plugins != null && snapshot.fromCache -> R.string.repo_sync_saved
        snapshot.plugins != null -> R.string.repo_sync_current
        else -> R.string.repo_sync_pending
    }
    val color = if (error == null || syncing) TextSecondary else MaterialTheme.colorScheme.error
    Text(stringResource(status), color = color, style = MaterialTheme.typography.bodySmall)
    if (syncing) LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape))
    else error?.userMessage()?.takeUnless { it == R.string.error_source || it == R.string.error_unexpected }?.let {
        Text(stringResource(it), color = color, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun AddRepositoryDialog(
    url: String,
    state: ExtensionsUiState,
    validationError: Int?,
    onChange: (String) -> Unit,
    onAdd: () -> Unit,
    onDismiss: () -> Unit,
) {
    val canAdd = url.isNotBlank() && validationError == null && !state.busy
    val error = state.addError ?: validationError
    AlertDialog(
        modifier = Modifier.imePadding(),
        onDismissRequest = { if (!state.verifying) onDismiss() },
        title = { Text(stringResource(R.string.repo_add)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Text(stringResource(R.string.repo_add_trust))
                OutlinedTextField(
                    value = url, onValueChange = onChange, readOnly = state.verifying, singleLine = true,
                    label = { Text(stringResource(R.string.repo_url)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (canAdd) onAdd() }),
                    modifier = Modifier.fillMaxWidth(), isError = error != null,
                    supportingText = {
                        val message = when (error) {
                            null -> stringResource(R.string.repo_add_hint)
                            R.string.repo_add_limit -> stringResource(error, ExtensionRepositories.MAX_COUNT)
                            else -> stringResource(error)
                        }
                        Text(message)
                    },
                )
                if (state.verifying) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.repo_add_verifying), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onAdd, enabled = canAdd, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.repo_add)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !state.verifying, modifier = Modifier.heightIn(min = Space.target)) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
