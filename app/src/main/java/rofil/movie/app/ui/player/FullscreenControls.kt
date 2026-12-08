package rofil.movie.app.ui.player

enum class PlayerRotation { Landscape, Portrait, Auto;
    fun next() = entries[(ordinal + 1) % entries.size]
}

/** Pure interaction state shared by Compose and unit tests. */
data class FullscreenControls(
    val visible: Boolean = true,
    val locked: Boolean = false,
    val rotation: PlayerRotation = PlayerRotation.Landscape,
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
enum class VideoResizeMode(val label: String, val value: Int) {
    Fit("Sesuaikan", 0), Fill("Isi layar", 3), Zoom("Perbesar", 4);
    fun next() = entries[(ordinal + 1) % entries.size]
}

val playbackSpeeds = listOf(0.5f, 0.75f, 1f, 1.15f, 1.25f, 1.5f, 2f)
