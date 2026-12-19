package com.moviro.app.ui.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.os.Build
import android.util.Rational
import androidx.annotation.RequiresApi
import androidx.media3.common.VideoSize
import kotlin.math.roundToInt

fun canEnterPip(activity: Activity?): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
    activity?.packageManager?.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) == true

fun enterPlayerPip(activity: Activity, size: VideoSize) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && canEnterPip(activity)) {
        runCatching { activity.enterPictureInPictureMode(playerPipParams(size)) }
    }
}

fun updatePlayerPipAspect(activity: Activity, size: VideoSize, autoEnter: Boolean = false) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && canEnterPip(activity)) {
        runCatching { activity.setPictureInPictureParams(playerPipParams(size, autoEnter)) }
    }
}

@RequiresApi(Build.VERSION_CODES.O)
private fun playerPipParams(size: VideoSize, autoEnter: Boolean? = null): PictureInPictureParams {
    val ratio = size.width.toDouble() * size.pixelWidthHeightRatio / size.height
    val aspect = if (ratio.isFinite() && ratio > 0) Rational((ratio.coerceIn(0.42, 2.39) * 10_000).roundToInt(), 10_000)
    else Rational(16, 9)
    return PictureInPictureParams.Builder().setAspectRatio(aspect).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && autoEnter != null) setAutoEnterEnabled(autoEnter)
    }.build()
}
