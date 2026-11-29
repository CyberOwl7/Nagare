package io.github.cyberowl7.nagare.debug

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** Shares [file] (from [DebugMode.export]) through the app's FileProvider, with [text] as the message, if any. */
fun shareDebugFile(context: Context, file: File, text: String? = null) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, "Nagare debug log")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .apply { text?.let { putExtra(Intent.EXTRA_TEXT, it) } }
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(file.name, uri)
    context.startActivity(Intent.createChooser(send, "Share debug log"))
}
