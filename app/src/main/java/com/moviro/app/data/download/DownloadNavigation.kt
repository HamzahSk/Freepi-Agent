package com.moviro.app.data.download

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.moviro.app.MainActivity

internal object DownloadNavigation {
    private const val ACTION_DETAILS = "com.moviro.app.action.DOWNLOAD_DETAILS"
    private const val EXTRA_DOWNLOAD_ID = "com.moviro.app.extra.DOWNLOAD_ID"

    fun pendingDetails(context: Context, id: String): PendingIntent = PendingIntent.getActivity(
        context,
        id.hashCode(),
        Intent(context, MainActivity::class.java)
            .setAction(ACTION_DETAILS)
            .setData(Uri.parse("moviro://download/${downloadHash(id)}"))
            .putExtra(EXTRA_DOWNLOAD_ID, id)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun detailsId(intent: Intent?): String? = intent?.takeIf { it.action == ACTION_DETAILS }
        ?.getStringExtra(EXTRA_DOWNLOAD_ID)?.takeIf { it.isNotBlank() && it.length <= MAX_ID_LENGTH }

    private const val MAX_ID_LENGTH = 8_192
}
