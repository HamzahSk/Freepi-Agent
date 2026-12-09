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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import com.moviro.app.R
import com.moviro.app.data.subtitle.OnlineSubtitleResult
import com.moviro.app.data.subtitle.SubtitleLanguage
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.viewmodel.SubtitleSearchState
import java.util.Locale

@Composable
internal fun SubtitleSearchDialog(
    state: SubtitleSearchState,
    onQueryChange: (String) -> Unit,
    onLanguageChange: (SubtitleLanguage?) -> Unit,
    onSearch: () -> Unit,
    onSelect: (OnlineSubtitleResult) -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = LocalFocusManager.current
    val search: () -> Unit = { focus.clearFocus(); onSearch() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.subtitle_search_online)) },
        text = {
            KeepPlayerDialogImmersive()
            LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                item {
                    OutlinedTextField(
                        value = state.query.title,
                        onValueChange = onQueryChange,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.subtitle_search_title)) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { search() }),
                        singleLine = true,
                    )
                }
                item {
                    SettingMenu(R.string.subtitle_search_language, SubtitleLanguage.fromCode(state.query.languageCode),
                        listOf(null) + SubtitleLanguage.entries, onLanguageChange) {
                        stringResource(it?.label ?: R.string.subtitle_all_languages)
                    }
                }
                item {
                    Button(
                        onClick = search,
                        enabled = state.query.title.isNotBlank() && !state.searching && state.downloadingId == null,
                        modifier = Modifier.fillMaxWidth().heightIn(min = Space.target),
                    ) { Text(stringResource(if (state.searchError != null) R.string.retry else R.string.search)) }
                }
                if (state.searching || state.downloadingId != null) item {
                    Text(stringResource(if (state.searching) R.string.subtitle_search_loading else R.string.subtitle_downloading))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                state.searchError?.let { message -> item { Text(stringResource(message), color = MaterialTheme.colorScheme.error) } }
                state.downloadError?.let { message ->
                    item { Text(stringResource(message), color = MaterialTheme.colorScheme.error) }
                    state.failedDownload?.let { failed ->
                        item { TextButton(onClick = { onSelect(failed) }, modifier = Modifier.heightIn(min = Space.target)) {
                            Text(stringResource(R.string.retry))
                        } }
                    }
                }
                if (state.searched && state.results.isEmpty()) item { Text(stringResource(R.string.subtitle_no_results)) }
                items(state.results, key = { it.id }) { item ->
                    val locale = LocalResources.current.configuration.locales[0]
                    val language = SubtitleLanguage.fromTrack(item.languageCode, null)?.let { stringResource(it.label) }
                        ?: Locale.forLanguageTag(item.languageCode).getDisplayLanguage(locale).ifBlank { item.languageCode }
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
                            .clickable(enabled = state.downloadingId == null, role = Role.Button) { focus.clearFocus(); onSelect(item) },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.close)) } },
    )
}
