package rofil.movie.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import rofil.movie.app.ui.theme.Space

/** Shared source control stays available through loading, empty and error states. */
@Composable
fun SourceSelector(selectedId: String, options: List<Pair<String, String>>, onSelect: (String) -> Unit) {
    val list = rememberLazyListState()
    if (options.isEmpty()) return
    LaunchedEffect(selectedId, options) {
        val index = options.indexOfFirst { it.first == selectedId }
        if (index >= 0) list.scrollToItem(index)
    }
    LazyRow(
        state = list,
        contentPadding = PaddingValues(horizontal = Space.gutter),
        horizontalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        items(options, key = { it.first }) { (id, name) ->
            FilterChip(
                selected = id == selectedId,
                onClick = { if (id != selectedId) onSelect(id) },
                label = { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                leadingIcon = if (id == selectedId) {
                    { Icon(Icons.Filled.Check, null, modifier = Modifier.size(Space.gutter)) }
                } else null,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
                border = FilterChipDefaults.filterChipBorder(true, id == selectedId, borderColor = MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.heightIn(min = Space.target).widthIn(max = 220.dp),
            )
        }
    }
}
