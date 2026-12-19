package com.moviro.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.moviro.app.R
import com.moviro.app.data.RemoteSourceOption
import com.moviro.app.data.RepoSourceFilters
import com.moviro.app.data.RepoSourceStatus
import com.moviro.app.data.SourceLanguage
import com.moviro.app.ui.components.FilterMenu
import com.moviro.app.ui.components.PageHeading
import com.moviro.app.ui.components.SourceLanguageMenu
import com.moviro.app.ui.components.SourcePreference
import com.moviro.app.ui.theme.Primary
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.viewmodel.ExtensionsUiState

@Composable
internal fun RepositorySourcesScreen(
    repoId: String,
    state: ExtensionsUiState,
    filters: RepoSourceFilters,
    onFilter: (RepoSourceFilters) -> Unit,
    onBack: () -> Unit,
    onSync: () -> Unit,
    onInstall: (RemoteSourceOption) -> Unit,
    onRemove: (RemoteSourceOption) -> Unit,
    onToggle: (RemoteSourceOption, Boolean) -> Unit,
    onSelect: (RemoteSourceOption) -> Unit,
    onNoticeShown: () -> Unit,
) {
    val snapshot = state.repositories.firstOrNull { it.repository.id == repoId }
    val sources = remember(state.sources, repoId) { state.catalog.sourcesIn(repoId) }
    val matching = remember(sources, filters) { sources.filter(filters::matches) }
    var removeKey by rememberSaveable(repoId) { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val notice = state.notice?.let { stringResource(it) }
    LaunchedEffect(notice) { if (notice != null) { snackbar.showSnackbar(notice); onNoticeShown() } }

    Box(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("repository-sources"),
            contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, top = Space.gutter, bottom = Space.xl + Space.target),
            verticalArrangement = Arrangement.spacedBy(Space.gutter),
        ) {
            item(key = "heading") {
                val repo = snapshot?.repository
                Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    val title = if (repo?.builtIn == true) stringResource(R.string.repo_builtin_name)
                    else snapshot?.title ?: stringResource(R.string.extensions_sources_title)
                    PageHeading(title, repo?.takeUnless { it.builtIn }?.displayAddress.orEmpty(),
                        Icons.Filled.Extension, onBack = onBack)
                    if (snapshot == null) Text(stringResource(if (state.catalog.initialized) R.string.repo_missing else R.string.repo_sync_pending))
                    else {
                        RepositorySyncStatus(snapshot, state.syncing && (state.syncRepoId == null || state.syncRepoId == repoId))
                        FilledTonalButton(onClick = onSync, enabled = !state.busy, modifier = Modifier.heightIn(min = Space.target)) {
                            Text(stringResource(R.string.repo_sync_one))
                        }
                        state.syncError?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
            if (snapshot != null && (sources.isNotEmpty() || filters != RepoSourceFilters())) {
                item(key = "filters") { RepositoryFilters(sources, filters, onFilter) }
            }
            if (snapshot != null && matching.isEmpty() && !state.syncing) item(key = "empty") {
                Text(stringResource(if (sources.isEmpty()) R.string.repo_sources_empty else R.string.source_no_matches), color = TextSecondary)
            }
            items(matching, key = { it.key }) { source ->
                SourcePreference(
                    source = source,
                    selected = source.usable && source.id == state.selectedSource,
                    status = state.runtimeStatus(source),
                    editable = !state.busy,
                    working = state.workingSource == source.key,
                    error = state.sourceError?.takeIf { it.first == source.key }?.second,
                    conflictOrigin = if (state.repositories.any { it.repository.builtIn && it.repository.displayAddress == source.conflictOrigin })
                        stringResource(R.string.repo_builtin_name) else source.conflictOrigin,
                    onInstall = { onInstall(source) },
                    onRemove = { removeKey = source.key },
                    onToggle = { onToggle(source, it) },
                    onSelect = { onSelect(source) },
                )
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(horizontal = Space.gutter))
    }
    sources.firstOrNull { it.key == removeKey && it.installed != null }?.let { source ->
        AlertDialog(
            onDismissRequest = { removeKey = null },
            title = { Text(stringResource(R.string.bundle_remove_title, source.name)) },
            text = { Text(stringResource(R.string.bundle_remove_message), Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(onClick = { removeKey = null; onRemove(source) }, enabled = !state.busy,
                    modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.bundle_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { removeKey = null }, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun RepositoryFilters(sources: List<RemoteSourceOption>, filters: RepoSourceFilters, onFilter: (RepoSourceFilters) -> Unit) {
    val languages = remember(sources) { SourceLanguage.options(sources.map { it.language }) }
    val categories = remember(sources) {
        sources.flatMap { it.categories }.map(String::trim).filter(String::isNotEmpty)
            .map { RepoSourceFilters.categoryKey(it) to it }.distinctBy { it.first }.sortedBy { it.first }
    }
    val statuses = RepoSourceStatus.entries.filter { it != RepoSourceStatus.UPDATE || sources.any { it.updateAvailable } || filters.status == it }
    Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        OutlinedTextField(
            filters.query,
            { onFilter(filters.copy(query = it.take(160))) },
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            label = { Text(stringResource(R.string.source_filter)) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        SourceLanguageMenu(languages, filters.language, { onFilter(filters.copy(language = it)) })
        val allCategories = stringResource(R.string.source_all_categories)
        val categoryTitle = stringResource(R.string.filter_value, stringResource(R.string.source_category_filter),
            categories.firstOrNull { it.first == filters.category }?.second
                ?: if (filters.category == null) allCategories else stringResource(R.string.source_filter_unavailable))
        FilterMenu(listOf(null to allCategories) + categories, filters.category, categoryTitle, { onFilter(filters.copy(category = it)) })
        val statusTitle = stringResource(R.string.filter_value, stringResource(R.string.source_status_filter), stringResource(filters.status.label))
        FilterMenu(statuses.map { it to stringResource(it.label) }, filters.status, statusTitle, { onFilter(filters.copy(status = it)) })
        if (filters != RepoSourceFilters()) TextButton(onClick = { onFilter(RepoSourceFilters()) }, modifier = Modifier.heightIn(min = Space.target)) {
            Text(stringResource(R.string.source_reset_filters))
        }
    }
}

private val RepoSourceStatus.label: Int get() = when (this) {
    RepoSourceStatus.ALL -> R.string.source_all_statuses
    RepoSourceStatus.INSTALLED -> R.string.bundle_installed
    RepoSourceStatus.NOT_INSTALLED -> R.string.bundle_not_installed
    RepoSourceStatus.ENABLED -> R.string.bundle_enabled
    RepoSourceStatus.DISABLED -> R.string.plugin_disabled
    RepoSourceStatus.UPDATE -> R.string.bundle_update_available
}
