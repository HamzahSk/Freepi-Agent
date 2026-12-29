package com.moviro.app.ui.player

enum class PlayerRotation { Landscape, Portrait, Auto;
    fun next() = entries[(ordinal + 1) % entries.size]
}

/**
 * Orientation that matches the video itself: portrait videos play in
 * portrait, everything else in landscape. Unknown sizes default to
 * landscape because most catalogue videos are horizontal, so the screen
 * does not flip while the first frames are still loading.
 */
fun rotationForVideo(
    width: Int,
    height: Int,
    pixelWidthHeightRatio: Float = 1f,
    unappliedRotationDegrees: Int = 0,
): PlayerRotation {
    if (width <= 0 || height <= 0) return PlayerRotation.Landscape
    var displayWidth = width * pixelWidthHeightRatio
    var displayHeight = height.toFloat()
    if (unappliedRotationDegrees == 90 || unappliedRotationDegrees == 270) {
        val swap = displayWidth
        displayWidth = displayHeight
        displayHeight = swap
    }
    return if (displayHeight > displayWidth) PlayerRotation.Portrait else PlayerRotation.Landscape
}

/** [PlayerRotation.Auto] follows the video; manual choices stay as picked. */
fun PlayerRotation.effectiveForVideo(
    width: Int,
    height: Int,
    pixelWidthHeightRatio: Float = 1f,
    unappliedRotationDegrees: Int = 0,
): PlayerRotation = if (this == PlayerRotation.Auto) {
    rotationForVideo(width, height, pixelWidthHeightRatio, unappliedRotationDegrees)
} else {
    this
}

/** Pure interaction state shared by Compose and unit tests. */
data class FullscreenControls(
    val visible: Boolean = true,
    val locked: Boolean = false,
    // Default follows the video orientation; the rotation button still
    // cycles through manual landscape/portrait overrides.
    val rotation: PlayerRotation = PlayerRotation.Auto,
    val interaction: Long = 0,
) {
    fun touch() = copy(visible = if (locked) true else !visible, interaction = interaction + 1)
    fun interact() = copy(visible = true, interaction = interaction + 1)
    fun lock() = copy(locked = true, visible = true, interaction = interaction + 1)
    fun unlock() = copy(locked = false, visible = true, interaction = interaction + 1)
    fun rotate() = if (locked) this else copy(rotation = rotation.next(), interaction = interaction + 1)
    fun timeout(playing: Boolean, busy: Boolean) =
        if (locked || (playing && !busy)) copy(visible = false) else this
}

/** Switching servers keeps the exact position; a new episode always starts at zero. */
fun playbackSwitchPosition(positionMs: Long, sameEpisode: Boolean): Long =
    if (sameEpisode) positionMs.coerceAtLeast(0) else 0L

/** Values match Media3 AspectRatioFrameLayout; UI changes never rebuild the player. */
enum class VideoResizeMode(val value: Int) {
    Fit(0), Fill(3), Zoom(4);
    fun next() = entries[(ordinal + 1) % entries.size]
}

val playbackSpeeds = listOf(0.5f, 0.75f, 1f, 1.15f, 1.25f, 1.5f, 2f)
