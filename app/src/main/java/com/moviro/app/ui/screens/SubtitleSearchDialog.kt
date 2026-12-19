package com.moviro.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.moviro.app.R
import com.moviro.app.data.SourceLanguage
import com.moviro.app.data.subtitle.OnlineSubtitleQuery
import com.moviro.app.data.subtitle.SubtitleLanguage
import com.moviro.app.data.subtitle.SubtitleSearchHit
import com.moviro.app.ui.components.SubtitleLanguagePicker
import com.moviro.app.ui.components.label
import com.moviro.app.ui.components.languageLabel
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.viewmodel.SubtitleSearchState

@Composable
internal fun SubtitleSearchDialog(
    state: SubtitleSearchState,
    canApply: Boolean,
    onQueryChange: ((OnlineSubtitleQuery) -> OnlineSubtitleQuery) -> Unit,
    onSearch: () -> Unit,
    onSelect: (SubtitleSearchHit) -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = LocalFocusManager.current
    var showDetails by rememberSaveable(state.content) { mutableStateOf(false) }
    val canSearch = state.query.title.isNotBlank() && !state.searching && state.downloadingId == null
    val search: () -> Unit = { if (canSearch) { focus.clearFocus(); onSearch() } }
    val status = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.subtitle_search_online)) },
        text = {
            KeepPlayerDialogImmersive()
            LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                item { Text(stringResource(R.string.subtitle_search_requirements), style = MaterialTheme.typography.bodySmall) }
                if (!canApply) item { Text(stringResource(R.string.subtitle_live_unavailable), status) }
                item {
                    OutlinedTextField(
                        value = state.query.title,
                        onValueChange = { title -> onQueryChange { it.copy(title = title) } },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.subtitle_search_title)) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { search() }),
                        singleLine = true,
                    )
                }
                item {
                    SubtitleLanguagePicker(R.string.subtitle_search_language, R.string.subtitle_all_languages,
                        SubtitleLanguage.fromCode(state.query.languageCode),
                        onSelect = { language -> onQueryChange { it.copy(languageCode = language?.code) } },
                        enabled = state.downloadingId == null)
                }
                item {
                    TextButton(onClick = { showDetails = !showDetails }, modifier = Modifier.heightIn(min = Space.target)) {
                        Text(stringResource(if (showDetails) R.string.subtitle_hide_details else R.string.subtitle_edit_details))
                    }
                }
                if (showDetails) {
                    item { SubtitleNumberField(R.string.subtitle_search_year, state.query.year) { year -> onQueryChange { it.copy(year = year) } } }
                    item { SubtitleNumberField(R.string.subtitle_search_season, state.query.season, maxDigits = 3) { season -> onQueryChange { it.copy(season = season) } } }
                    item { SubtitleNumberField(R.string.subtitle_search_episode, state.query.episode) { episode -> onQueryChange { it.copy(episode = episode) } } }
                }
                item {
                    Button(
                        onClick = search,
                        enabled = canSearch,
                        modifier = Modifier.fillMaxWidth().heightIn(min = Space.target),
                    ) { Text(stringResource(if (state.searchError != null) R.string.retry else R.string.search)) }
                }
                if (state.searching || state.downloadingId != null) item {
                    Text(stringResource(if (state.searching) R.string.subtitle_search_loading else R.string.subtitle_downloading), status)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                state.searchError?.let { message -> item { Text(stringResource(message), status, color = MaterialTheme.colorScheme.error) } }
                state.downloadError?.let { message ->
                    item { Text(stringResource(message), status, color = MaterialTheme.colorScheme.error) }
                    state.failedDownload?.let { failed ->
                        item { TextButton(onClick = { onSelect(failed) }, modifier = Modifier.heightIn(min = Space.target)) {
                            Text(stringResource(R.string.retry))
                        } }
                    }
                }
                if (state.searched && state.results.isEmpty()) item {
                    Text(stringResource(if (state.query.languageCode == null) R.string.subtitle_no_results else R.string.subtitle_no_language_results), status)
                }
                items(state.results, key = { it.result.id }) { hit ->
                    val item = hit.result
                    val language = SubtitleLanguage.fromCode(item.languageCode)?.languageLabel()
                        ?: SourceLanguage.fromMetadata(item.languageCode).label()
                    val episode = when {
                        item.season != null && item.episode != null -> stringResource(R.string.subtitle_season_episode, item.season, item.episode)
                        item.season != null -> stringResource(R.string.subtitle_season, item.season)
                        item.episode != null -> stringResource(R.string.subtitle_episode, item.episode)
                        else -> null
                    }
                    ListItem(
                        headlineContent = { Text(item.title) },
                        supportingContent = {
                            Text(if (episode == null) language else stringResource(R.string.subtitle_result_metadata, language, episode))
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = Space.target).clip(MaterialTheme.shapes.small)
                            .clickable(enabled = canApply && state.downloadingId == null, role = Role.Button) { focus.clearFocus(); onSelect(hit) },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun SubtitleNumberField(label: Int, value: Int?, maxDigits: Int = 4, onChange: (Int?) -> Unit) {
    OutlinedTextField(
        value = value?.toString().orEmpty(),
        onValueChange = { text ->
            if (text.length <= maxDigits && text.all { it in '0'..'9' }) onChange(text.toIntOrNull())
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
    )
}
