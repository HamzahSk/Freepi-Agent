package com.moviro.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.moviro.app.R
import com.moviro.app.data.ActiveSourceHeader
import com.moviro.app.data.IMAGE_CACHE_GENERATION
import com.moviro.app.ui.theme.Space

@Composable
internal fun ActiveSourceIcon(
    source: ActiveSourceHeader?,
    onOpenSettings: (() -> Unit)?,
    settingsEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val action = onOpenSettings.takeIf { source?.settings != null }
    val interaction = if (source != null && action != null) {
        val label = stringResource(R.string.source_settings_open, source.name)
        Modifier.clickable(enabled = settingsEnabled, role = Role.Button, onClick = action)
            .semantics { contentDescription = label }
    } else Modifier
    val colors = MaterialTheme.colorScheme
    Box(modifier.size(Space.target).clip(MaterialTheme.shapes.medium).then(interaction), contentAlignment = Alignment.Center) {
        Box(Modifier.size(Space.xl).clip(MaterialTheme.shapes.small).background(colors.surfaceVariant)) {
            val launcher = painterResource(R.mipmap.ic_launcher)
            val url = source?.iconUrl
            if (source == null || url == null) {
                Image(launcher, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            } else {
                val context = LocalContext.current
                val revision = LocalImageCacheRevision.current
                key(source.registration, revision) {
                    val request = remember(context, url) {
                        ImageRequest.Builder(context).data(url)
                            .setParameter(IMAGE_CACHE_GENERATION, revision, memoryCacheKey = null).build()
                    }
                    AsyncImage(model = request, contentDescription = null, modifier = Modifier.fillMaxSize(),
                        placeholder = launcher, error = launcher, fallback = launcher, contentScale = ContentScale.Fit)
                }
            }
        }
        if (action != null) {
            Box(Modifier.align(Alignment.BottomEnd).size(Space.icon).background(colors.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(Space.md),
                    tint = colors.onPrimaryContainer)
            }
        }
    }
}
