package com.moviro.app.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.moviro.app.R
import com.moviro.app.data.SourceLanguage
import com.moviro.app.data.subtitle.SubtitleLanguage
import com.moviro.app.ui.theme.Space
import java.text.Collator
import java.util.Locale

@Composable
internal fun SourceLanguage.label(): String {
    val locale = LocalResources.current.configuration.locales[0]
    val name = when (key) {
        "id" -> stringResource(R.string.language_indonesian)
        "en" -> stringResource(R.string.language_english)
        "mul" -> stringResource(R.string.language_multiple)
        "zxx" -> stringResource(R.string.language_no_content)
        "und", "mis" -> stringResource(R.string.language_unknown)
        else -> if (key.startsWith("unknown:")) stringResource(R.string.language_unknown) else Locale.forLanguageTag(key).getDisplayName(locale)
    }
    val identity = if (code.isEmpty()) name else stringResource(R.string.language_name_code, name, code)
    return stringResource(R.string.language_flag_label, flag ?: "🌐", identity)
}

@Composable
internal fun SourceLanguageMenu(
    languages: List<SourceLanguage>,
    selectedKey: String?,
    onSelect: (String?) -> Unit,
    compact: Boolean = false,
) {
    val selectedLanguage = selectedKey?.let { key -> languages.firstOrNull { it.key == key } ?: SourceLanguage.fromKey(key) }
    val all = stringResource(R.string.all_source_languages)
    val description = stringResource(R.string.filter_value, stringResource(R.string.source_language_filter), selectedLanguage?.label() ?: all)
    val collator = Collator.getInstance(LocalResources.current.configuration.locales[0])
    val options = languages.distinctBy { it.key }.map { it.key to it.label() }.sortedWith { left, right ->
        collator.compare(left.second.substringAfter(' '), right.second.substringAfter(' ')).takeUnless { it == 0 }
            ?: left.first.compareTo(right.first)
    }
    FilterMenu(
        options = listOf(null to all) + options,
        selectedValue = selectedKey,
        description = description,
        onSelect = onSelect,
        // Header pill: globe + short language code (e.g. ID), never a flag emoji.
        compactVector = if (compact) Icons.Filled.Language else null,
        compactLabel = if (compact) {
            selectedLanguage?.key?.takeIf { it.length in 2..3 }?.uppercase()
        } else null,
    )
}

@Composable
internal fun <T> FilterMenu(
    options: List<Pair<T, String>>,
    selectedValue: T,
    description: String,
    onSelect: (T) -> Unit,
    compactVector: ImageVector? = null,
    compactLabel: String? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    val compact = compactVector != null
    Box(if (compact) Modifier else Modifier.fillMaxWidth()) {
        if (compact) {
            AnimatedFilledTonalIconButton(
                onClick = { expanded = true },
                modifier = Modifier.height(Space.target).widthIn(min = Space.languagePillMinWidth)
                    .semantics { contentDescription = description },
                shape = MaterialTheme.shapes.small,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
            ) {
                Row(
                    Modifier.padding(horizontal = Space.sm),
                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    compactVector?.let { Icon(it, contentDescription = null, modifier = Modifier.size(Space.icon)) }
                    compactLabel?.let {
                        Text(it, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(Space.gutter))
                }
            }
        } else {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min = Space.target)) {
                Text(description, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
            }
        }
        DropdownMenu(expanded, { expanded = false }, modifier = Modifier.heightIn(max = Space.pickerHeight)) {
            options.forEach { (value, label) ->
                val active = value == selectedValue
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = { expanded = false; onSelect(value) },
                    modifier = Modifier.heightIn(min = Space.target).semantics { selected = active },
                    trailingIcon = if (active) ({ Icon(Icons.Filled.Check, contentDescription = null) }) else null,
                )
            }
        }
    }
}

@Composable
internal fun SubtitleLanguage.languageLabel(): String {
    val locale = LocalResources.current.configuration.locales[0]
    val name = when (code) {
        "id" -> stringResource(R.string.language_indonesian)
        "en" -> stringResource(R.string.language_english)
        else -> displayName(locale)
    }
    return stringResource(R.string.language_name_code, name, code)
}

@Composable
internal fun SubtitleLanguagePicker(
    @StringRes title: Int,
    @StringRes noLanguage: Int,
    language: SubtitleLanguage?,
    onSelect: (SubtitleLanguage?) -> Unit,
    enabled: Boolean = true,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val heading = stringResource(title)
    val none = stringResource(noLanguage)
    OutlinedButton(
        onClick = { open = true }, enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = Space.target),
    ) {
        Text(stringResource(R.string.filter_value, heading, language?.languageLabel() ?: none), Modifier.weight(1f))
        Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
    }
    if (!open) return

    var search by rememberSaveable { mutableStateOf("") }
    val locale = LocalResources.current.configuration.locales[0]
    val indonesian = stringResource(R.string.language_indonesian)
    val english = stringResource(R.string.language_english)
    val options = remember(locale, language, indonesian, english) {
        val collator = Collator.getInstance(locale)
        (SubtitleLanguage.entries + listOfNotNull(language)).distinctBy { it.code }.map { option ->
            option to when (option.code) { "id" -> indonesian; "en" -> english; else -> option.displayName(locale) }
        }.sortedWith { left, right -> collator.compare(left.second, right.second).takeUnless { it == 0 } ?: left.first.code.compareTo(right.first.code) }
    }
    val matches = remember(options, search) {
        val query = search.trim()
        val canonical = SubtitleLanguage.fromCode(query)?.code
        options.filter { (option, name) -> name.contains(query, ignoreCase = true) ||
            option.code.contains(query, ignoreCase = true) || option.code == canonical }
    }
    fun choose(option: SubtitleLanguage?) { open = false; onSelect(option) }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(heading) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                OutlinedTextField(search, { search = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.search_languages)) })
                LazyColumn(Modifier.heightIn(max = Space.pickerHeight).selectableGroup()) {
                    if (search.isBlank()) item(key = "none") { LanguageChoice(none, language == null) { choose(null) } }
                    if (matches.isEmpty()) item(key = "empty") { Text(stringResource(R.string.language_no_matches), Modifier.padding(Space.sm)) }
                    items(matches, key = { it.first.code }) { (option, name) ->
                        LanguageChoice(stringResource(R.string.language_name_code, name, option.code), option == language) { choose(option) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun LanguageChoice(label: String, active: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Space.target).selectable(active, role = Role.RadioButton, onClick = onClick).padding(Space.sm),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (active) Icon(Icons.Filled.Check, contentDescription = null)
    }
}
