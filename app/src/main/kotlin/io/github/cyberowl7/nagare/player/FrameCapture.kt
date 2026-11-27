package io.github.cyberowl7.nagare.player

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume

/** Saves the video frame on screen as a PNG: in Pictures/Nagare (Android 10+), else in the app's own pictures folder. */
object FrameCapture {
    /** Copies the frame [surface] shows at the video's own resolution ([width] × [height], capped at 4K). */
    suspend fun grab(surface: SurfaceView, width: Int, height: Int): Bitmap {
        val scale = minOf(1f, 3840f / maxOf(width, height).coerceAtLeast(1))
        val w = (width * scale).toInt().coerceAtLeast(1)
        val h = (height * scale).toInt().coerceAtLeast(1)
        val bitmap = createBitmap(w, h)
        val result = suspendCancellableCoroutine { cont ->
            PixelCopy.request(surface, bitmap, { cont.resume(it) }, Handler(Looper.getMainLooper()))
        }
        if (result != PixelCopy.SUCCESS) {
            bitmap.recycle()
            throw IOException("Couldn't copy the frame (error $result)")
        }
        return bitmap
    }

    /** Writes [bitmap] and returns a shareable URI for it. */
    suspend fun save(context: Context, bitmap: Bitmap, name: String): Uri = withContext(Dispatchers.IO) {
        val fileName = safeName(name) + ".png"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Nagare")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException("No space for the picture")
            try {
                resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: throw IOException("Couldn't write the picture")
                resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            uri
        } else {
            // Android 8-9 would need the storage permission for the shared Pictures folder.
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir, "Nagare").apply { mkdirs() }
            val file = File(dir, fileName)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            FileProvider.getUriForFile(context, context.packageName + ".files", file)
        }
    }

    fun shareIntent(uri: Uri): Intent = Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        null,
    )

    /** "Show · Episode 3 12m04s" without characters file systems refuse. */
    fun safeName(name: String): String = name.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_").trim().take(120).ifEmpty { "Nagare" }
}
