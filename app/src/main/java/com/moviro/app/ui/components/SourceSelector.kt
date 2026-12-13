package com.moviro.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.moviro.app.ui.theme.Motion
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.pressScale

/** Shared source control stays available through loading, empty and error states. */
@Composable
fun SourceSelector(selectedId: String, options: List<Pair<String, String>>, onSelect: (String) -> Unit) {
    val list = rememberLazyListState()
    if (options.isEmpty()) return
    LaunchedEffect(selectedId, options) {
        val index = options.indexOfFirst { it.first == selectedId }
        if (index >= 0) list.animateScrollToItem(index)
    }
    LazyRow(
        state = list,
        contentPadding = PaddingValues(horizontal = Space.gutter),
        horizontalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        items(options, key = { it.first }) { (id, name) ->
            val selected = id == selectedId
            val colors = MaterialTheme.colorScheme
            val interactions = remember { MutableInteractionSource() }
            val containerColor by animateColorAsState(
                targetValue = if (selected) colors.primaryContainer else colors.surfaceContainer,
                animationSpec = Motion.contentTween(Motion.FastMs),
                label = "Source chip container",
            )
            val borderColor by animateColorAsState(
                targetValue = if (selected) colors.primary.copy(alpha = 0.6f) else colors.outlineVariant.copy(alpha = 0.65f),
                animationSpec = Motion.contentTween(Motion.FastMs),
                label = "Source chip border",
            )
            FilterChip(
                selected = selected,
                onClick = { if (!selected) onSelect(id) },
                interactionSource = interactions,
                shape = CircleShape,
                label = { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                leadingIcon = if (selected) {
                    { Icon(Icons.Filled.Check, null, modifier = Modifier.size(Space.gutter)) }
                } else null,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = containerColor,
                    selectedContainerColor = containerColor,
                    selectedLabelColor = colors.onPrimaryContainer,
                    selectedLeadingIconColor = colors.onPrimaryContainer,
                ),
                border = FilterChipDefaults.filterChipBorder(true, selected, borderColor = borderColor),
                modifier = Modifier
                    .heightIn(min = Space.target)
                    .widthIn(max = 220.dp)
                    .pressScale(interactions, targetScale = 0.96f)
                    .animateContentSize(Motion.contentTween(Motion.FastMs)),
            )
        }
    }
}
