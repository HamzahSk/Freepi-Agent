package com.moviro.app.ui.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import com.moviro.app.ui.theme.VideoAspectRatio
import kotlin.math.roundToInt

internal fun miniPlayerSafeArea(window: IntSize, insets: IntRect, bottomBarHeight: Int, margin: Int): IntRect {
    val left = (insets.left + margin).coerceIn(0, window.width)
    val top = (insets.top + margin).coerceIn(0, window.height)
    val right = (window.width - insets.right - margin).coerceIn(left, window.width)
    val bottom = (window.height - maxOf(insets.bottom, bottomBarHeight) - margin).coerceIn(top, window.height)
    return IntRect(left, top, right, bottom)
}

internal fun miniPlayerVideoWidth(area: IntRect, preferredWidth: Int, shadowPadding: Int): Int = minOf(
    preferredWidth,
    area.width - shadowPadding * 2,
    ((area.height - shadowPadding * 2) * VideoAspectRatio).toInt(),
).coerceAtLeast(0)

internal class MiniPlayerBounds(private val area: IntRect, popupSize: IntSize) {
    private val travelX = (area.width - popupSize.width).coerceAtLeast(0)
    private val travelY = (area.height - popupSize.height).coerceAtLeast(0)

    fun position(fraction: Offset) = IntOffset(
        area.left + (fraction.x.coerceIn(0f, 1f) * travelX).roundToInt(),
        area.top + (fraction.y.coerceIn(0f, 1f) * travelY).roundToInt(),
    )

    fun drag(fraction: Offset, delta: Offset) = Offset(
        if (travelX == 0) fraction.x else (fraction.x + delta.x / travelX).coerceIn(0f, 1f),
        if (travelY == 0) fraction.y else (fraction.y + delta.y / travelY).coerceIn(0f, 1f),
    )
}
