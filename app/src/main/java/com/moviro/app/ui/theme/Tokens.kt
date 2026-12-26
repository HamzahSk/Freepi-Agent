package com.moviro.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object Space {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val gutter = 16.dp
    val lg = 24.dp
    val xl = 32.dp
    val target = 48.dp
    val chipHeight = 40.dp
    val icon = 20.dp
    val pickerHeight = 288.dp
    val downloadPickerHeight = 440.dp
    val previewMaxWidth = 560.dp
    val splashLogo = 252.dp
    val splashStage = 308.dp
    /** Horizontal inset that lets neighbouring hero-deck cards peek in. */
    val deckPeek = 40.dp
    val deckCardHeight = 372.dp
    val bentoTileHeight = 204.dp
    val languagePillMinWidth = 76.dp
    /** Compact detail page: poster, square action buttons, episode tiles. */
    val detailPosterWidth = 80.dp
    val detailActionSize = 48.dp
    val detailEpisodeTileHeight = 48.dp
    val detailProviderAvatar = 24.dp
    /** Peeking donation cat overlay on Home. */
    val catPeekSize = 87.dp
}

internal object Stroke {
    val border = 1.dp
    val hairline = 0.75.dp
}

internal object MiniPlayerMetrics {
    val width = 234.dp
    val margin = Space.sm
    val shadowPadding = Space.sm
    val elevation = Space.sm
    val controlBackground = Space.xl
}

internal object PlayerGestureMetrics {
    val trackWidth = 140.dp
    val trackHeight = 4.dp
    val valueWidth = 40.dp
}

internal object PlayerChromeMetrics {
    val glassButton = 40.dp
    val glassIcon = 22.dp
    val playButton = 64.dp
    val seekRing = 40.dp
    val seekRingStroke = 2.5.dp
    val seekTrack = 3.dp
    val seekTrackActive = 4.dp
    val seekThumb = 10.dp
    val seekThumbActive = 18.dp
    val controlBadge = 36.dp
    val controlIcon = 22.dp
}

internal val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

internal val CinemaInk = Color(0xFF101824)
internal val CinemaText = Color(0xFFF1F5FA)
internal val CinemaMuted = Color(0xFFC6D3E2)
internal val CinemaGold = Color(0xFFFFD588)
internal val CinemaControl = Color(0xD6243042)
internal val CinemaGlass = Color(0xA6162030)
internal val CinemaGlassBorder = Color(0x2EFFFFFF)
internal val CinemaScrimTop = Color(0xCC0A0F18)
internal val CinemaScrimBottom = Color(0xFA0A0F18)
/** Dim layer drawn behind player overlays such as the episode sidebar. */
internal val CinemaScrimDim = Color(0x66000000)
/** Stronger dim behind the fullscreen player error overlay. */
internal val CinemaScrimSolid = Color(0xCC000000)
internal val CinemaAccent = Color(0xFFA6CEF8)
/** Midnight Cinema teal: bright accent for dark surfaces and glows. */
internal val CinemaTeal = Color(0xFF14B98A)
/** Deeper teal that keeps white label text at AA contrast on filled controls. */
internal val CinemaTealDeep = Color(0xFF0B7C66)
internal val CinemaTealBright = Color(0xFF2DD4BF)
internal val CinemaDanger = Color(0xFFFF6B6B)
internal const val PosterRatio = 2f / 3f
internal const val VideoAspectRatio = 16f / 9f
