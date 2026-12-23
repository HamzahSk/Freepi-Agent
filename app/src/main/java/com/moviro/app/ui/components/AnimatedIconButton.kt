package com.moviro.app.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import com.moviro.app.ui.theme.pressBounce

/**
 * Material icon buttons with spring press feedback: the button shrinks
 * while pressed and bounces back with a slight overshoot on release
 * (see [pressBounce]). Drop-in replacement for `IconButton` — same
 * semantics, colors and 48dp minimum touch target; no-op animation when
 * the user or the system disables motion.
 */
@Composable
internal fun AnimatedIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val remembered = remember { MutableInteractionSource() }
    val source = interactionSource ?: remembered
    IconButton(
        onClick = onClick,
        modifier = modifier.pressBounce(source, enabled),
        enabled = enabled,
        colors = colors,
        interactionSource = source,
        content = content,
    )
}

/** [FilledTonalIconButton] with the same spring press feedback as [AnimatedIconButton]. */
@Composable
internal fun AnimatedFilledTonalIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = CircleShape,
    colors: IconButtonColors = IconButtonDefaults.filledTonalIconButtonColors(),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val remembered = remember { MutableInteractionSource() }
    val source = interactionSource ?: remembered
    FilledTonalIconButton(
        onClick = onClick,
        modifier = modifier.pressBounce(source, enabled),
        enabled = enabled,
        shape = shape,
        colors = colors,
        interactionSource = source,
        content = content,
    )
}
