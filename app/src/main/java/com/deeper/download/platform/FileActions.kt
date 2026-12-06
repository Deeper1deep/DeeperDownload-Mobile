package com.deeper.download.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.deeper.download.engine.DownloadItem
import java.io.File

/** Builds the intents that open or share a finished download. */
object FileActions {
    fun uriFor(context: Context, saved: String): Uri =
        if (saved.startsWith("content://")) {
            Uri.parse(saved)
        } else {
            FileProvider.getUriForFile(context, "${context.packageName}.files", File(saved))
        }

    private fun mimeOf(item: DownloadItem): String =
        item.mimeType?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: FileSaver.guessMime(item.fileName)
            ?: "*/*"

    fun openIntent(context: Context, item: DownloadItem): Intent? {
        val saved = item.savedUri ?: return null
        if (com.deeper.download.core.PlaybackLogic.isPlayable(item.category)) {
            return com.deeper.download.PlayerActivity.intent(
                context,
                uriFor(context, saved),
                item.fileName,
                item.category == com.deeper.download.core.FileCategory.AUDIO,
            )
        }
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uriFor(context, saved), mimeOf(item))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun shareIntent(context: Context, item: DownloadItem): Intent? {
        val saved = item.savedUri ?: return null
        val send = Intent(Intent.ACTION_SEND)
            .setType(mimeOf(item))
            .putExtra(Intent.EXTRA_STREAM, uriFor(context, saved))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
