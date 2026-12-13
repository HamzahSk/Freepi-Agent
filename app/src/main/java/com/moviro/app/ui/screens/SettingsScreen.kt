package com.moviro.app.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.moviro.app.BuildConfig
import com.moviro.app.R
import com.moviro.app.data.AppLanguage
import com.moviro.app.data.ThemeMode
import com.moviro.app.data.network.DnsProvider
import com.moviro.app.ui.Routes
import com.moviro.app.ui.components.IconWell
import com.moviro.app.ui.components.OptionRow
import com.moviro.app.ui.components.PageHeading
import com.moviro.app.ui.components.SectionCard
import com.moviro.app.ui.components.StatusTag
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.Stroke
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.theme.pressScale

data class SettingsSummary(
    val themeMode: ThemeMode? = null,
    val language: AppLanguage? = null,
    val activeSourcesCount: Int? = null,
    val playbackQuality: Int? = null,
    val dnsProvider: DnsProvider? = null,
)

private enum class SettingsCategory(
    val route: String,
    @field:StringRes val title: Int,
    @field:StringRes val summary: Int,
    val icon: ImageVector,
) {
    APPEARANCE(Routes.APPEARANCE, R.string.appearance, R.string.appearance_body, Icons.Filled.Palette),
    EXTENSIONS(Routes.EXTENSIONS, R.string.extensions_title, R.string.extensions_subtitle, Icons.Filled.Extension),
    PLAYBACK(Routes.PLAYBACK_SETTINGS, R.string.playback, R.string.playback_body, Icons.Filled.PlayCircle),
    STORAGE(Routes.STORAGE_SETTINGS, R.string.storage, R.string.storage_body, Icons.Filled.Folder),
    NETWORK(Routes.NETWORK_SETTINGS, R.string.network_settings, R.string.network_settings_body, Icons.Filled.Dns),
    ABOUT(Routes.ABOUT, R.string.about, R.string.about_body, Icons.Filled.Info),
}

private data class SettingsGroup(
    @field:StringRes val title: Int,
    val items: List<SettingsCategory>,
)

private val settingsGroups = listOf(
    SettingsGroup(R.string.settings_group_personalization, listOf(SettingsCategory.APPEARANCE)),
    SettingsGroup(R.string.settings_group_playback, listOf(SettingsCategory.EXTENSIONS, SettingsCategory.PLAYBACK)),
    SettingsGroup(R.string.settings_group_system, listOf(SettingsCategory.STORAGE, SettingsCategory.NETWORK)),
    SettingsGroup(R.string.settings_group_about, listOf(SettingsCategory.ABOUT)),
)

@Composable
fun SettingsScreen(
    summary: SettingsSummary = SettingsSummary(),
    onOpen: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = settingsPadding,
        verticalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        item(key = "heading") {
            PageHeading(
                stringResource(R.string.nav_settings),
                stringResource(R.string.settings_subtitle),
                Icons.Filled.Settings,
            )
        }
        settingsGroups.forEach { group ->
            item(key = group.title) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Text(
                        stringResource(group.title),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.primary,
                        modifier = Modifier
                            .padding(horizontal = Space.xs, vertical = Space.xs)
                            .semantics { heading() },
                    )
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = colors.surfaceContainer,
                        border = BorderStroke(Stroke.hairline, colors.outlineVariant.copy(alpha = 0.6f)),
                    ) {
                        Column {
                            group.items.forEachIndexed { index, category ->
                                val badge = categoryBadge(category, summary)
                                SettingsCategoryRow(
                                    category = category,
                                    badge = badge,
                                    onClick = { onOpen(category.route) },
                                )
                                if (index < group.items.lastIndex) {
                                    HorizontalDivider(
                                        color = colors.outlineVariant.copy(alpha = 0.45f),
                                        modifier = Modifier.padding(horizontal = Space.md),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCategoryRow(
    category: SettingsCategory,
    badge: String?,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = interactions,
        color = colors.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Space.target)
            .pressScale(interactions, targetScale = 0.985f),
    ) {
        Row(
            Modifier.padding(horizontal = Space.md, vertical = Space.md),
            horizontalArrangement = Arrangement.spacedBy(Space.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconWell(category.icon)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(category.title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!badge.isNullOrBlank()) {
                        Surface(
                            color = colors.surfaceContainerHigh,
                            shape = CircleShape,
                            border = BorderStroke(Stroke.hairline, colors.outlineVariant.copy(alpha = 0.5f)),
                        ) {
                            Text(
                                badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = Space.sm, vertical = 2.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Text(
                    stringResource(category.summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = TextSecondary,
                modifier = Modifier.size(Space.icon),
            )
        }
    }
}

@Composable
private fun categoryBadge(category: SettingsCategory, summary: SettingsSummary): String? = when (category) {
    SettingsCategory.APPEARANCE -> listOfNotNull(
        summary.themeMode?.let {
            stringResource(
                when (it) {
                    ThemeMode.SYSTEM -> R.string.theme_system
                    ThemeMode.LIGHT -> R.string.theme_light
                    ThemeMode.DARK -> R.string.theme_dark
                },
            )
        },
        summary.language?.tag?.uppercase(),
    ).joinToString(" · ").takeIf { it.isNotBlank() }
    SettingsCategory.EXTENSIONS -> summary.activeSourcesCount?.takeIf { it > 0 }?.let {
        stringResource(R.string.settings_sources_active_count, it)
    }
    SettingsCategory.PLAYBACK -> summary.playbackQuality?.let {
        stringResource(R.string.settings_resolution, it)
    }
    SettingsCategory.NETWORK -> summary.dnsProvider?.let { stringResource(it.label) }
    SettingsCategory.ABOUT -> "v${BuildConfig.VERSION_NAME}"
    SettingsCategory.STORAGE -> null
}

@Composable
fun AppearanceSettingsScreen(
    themeMode: ThemeMode,
    language: AppLanguage,
    onThemeChange: (ThemeMode) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    animationsEnabled: Boolean = true,
    onAnimationsChange: (Boolean) -> Unit = {},
    onBack: () -> Unit,
) {
    SettingsPage(
        title = R.string.appearance,
        onBack = onBack,
        icon = Icons.Filled.Palette,
        subtitle = stringResource(R.string.appearance_body),
    ) {
        SectionCard(Icons.Filled.Palette, stringResource(R.string.settings_theme), "") {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                ThemeMode.entries.forEach { mode ->
                    val label = when (mode) {
                        ThemeMode.SYSTEM -> R.string.theme_system
                        ThemeMode.LIGHT -> R.string.theme_light
                        ThemeMode.DARK -> R.string.theme_dark
                    }
                    OptionRow(stringResource(label), mode == themeMode, { onThemeChange(mode) })
                }
            }
        }
        SectionCard(Icons.Filled.Language, stringResource(R.string.language), stringResource(R.string.language_body)) {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                AppLanguage.entries.forEach { option ->
                    val name = if (option == AppLanguage.INDONESIAN) R.string.language_indonesian else R.string.language_english
                    val preview = if (option == AppLanguage.INDONESIAN) R.string.language_preview_id else R.string.language_preview_en
                    OptionRow(stringResource(name), option == language, { onLanguageChange(option) }, stringResource(preview))
                }
            }
        }
        SectionCard(Icons.Filled.AutoAwesome, stringResource(R.string.settings_motion_title), stringResource(R.string.settings_motion_body)) {
            SettingsSwitch(
                title = R.string.settings_animations,
                description = R.string.settings_animations_body,
                checked = animationsEnabled,
                onChange = onAnimationsChange,
            )
        }
    }
}

@Composable
fun AboutSettingsScreen(onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    SettingsPage(
        title = R.string.about,
        onBack = onBack,
        icon = Icons.Filled.Info,
        subtitle = stringResource(R.string.about_body),
    ) {
        SectionCard(
            Icons.Filled.Movie,
            stringResource(R.string.app_name),
            stringResource(R.string.settings_build, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
        ) {
            StatusTag(
                label = stringResource(R.string.version, BuildConfig.VERSION_NAME),
                containerColor = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer,
            )
            Text(stringResource(R.string.settings_frontend), style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        }
        SectionCard(Icons.Filled.FavoriteBorder, stringResource(R.string.settings_credits), stringResource(R.string.settings_licenses_scope)) {
            val credits = listOf(
                R.string.settings_credit_cloudstream,
                R.string.settings_credit_nonton_indo,
                R.string.settings_credit_media3,
            )
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                credits.forEachIndexed { index, creditRes ->
                    Text(stringResource(creditRes), style = MaterialTheme.typography.bodyMedium)
                    if (index < credits.lastIndex) {
                        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.45f))
                    }
                }
            }
        }
    }
}

internal val settingsPadding = PaddingValues(start = Space.gutter, end = Space.gutter, top = Space.gutter, bottom = Space.xl)

@Composable
internal fun SettingsPage(
    @StringRes title: Int,
    onBack: () -> Unit,
    icon: ImageVector = Icons.Filled.Settings,
    subtitle: String = "",
    content: @Composable ColumnScope.() -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = settingsPadding,
        verticalArrangement = Arrangement.spacedBy(Space.gutter),
    ) {
        item { PageHeading(stringResource(title), subtitle, icon, onBack = onBack) }
        item { Column(verticalArrangement = Arrangement.spacedBy(Space.gutter), content = content) }
    }
}

@Composable
internal fun SettingsSwitch(
    @StringRes title: Int,
    @StringRes description: Int,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val interactions = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Space.target)
            .pressScale(interactions, enabled = enabled, targetScale = 0.985f)
            .clip(MaterialTheme.shapes.small)
            .toggleable(
                value = checked,
                enabled = enabled,
                interactionSource = interactions,
                indication = ripple(),
                role = Role.Switch,
                onValueChange = onChange,
            )
            .padding(horizontal = Space.xs, vertical = Space.sm),
        horizontalArrangement = Arrangement.spacedBy(Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(description), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
internal fun SettingsConfirmation(
    @StringRes title: Int,
    @StringRes description: Int,
    @StringRes confirm: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(description), Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.cancel)) }
        },
    )
}
