package com.moviro.app.ui.player

/** Buffering may continue an existing video, but an idle/resolving session is not PiP content. */
internal fun shouldAutoEnterPip(
    sdk: Int,
    supported: Boolean,
    backgroundPlayback: Boolean,
    hasVideo: Boolean,
    playWhenReady: Boolean,
    readyOrBuffering: Boolean,
    activityFinishing: Boolean,
): Boolean = sdk >= 26 && supported && backgroundPlayback && hasVideo && playWhenReady &&
    readyOrBuffering && !activityFinishing
