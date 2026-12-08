package rofil.movie.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Shared source control stays available through loading, empty and error states. */
@Composable
fun SourceSelector(selectedId: String, options: List<Pair<String, String>>, onSelect: (String) -> Unit) {
    val list = rememberLazyListState()
    LaunchedEffect(selectedId, options) {
        val index = options.indexOfFirst { it.first == selectedId }
        if (index >= 0) list.scrollToItem(index)
    }
    LazyRow(
        state = list,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(options, key = { it.first }) { (id, name) ->
            FilterChip(
                selected = id == selectedId,
                shape = rofil.movie.app.ui.theme.DesignTokens.controlShape,
                border = androidx.compose.foundation.BorderStroke(1.dp,
                    androidx.compose.material3.MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                onClick = { if (id != selectedId) onSelect(id) },
                label = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.heightIn(min = 48.dp).widthIn(max = 240.dp),
            )
        }
    }
}
