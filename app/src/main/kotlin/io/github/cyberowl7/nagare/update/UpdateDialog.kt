package io.github.cyberowl7.nagare.update

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.withResumed
import io.github.cyberowl7.nagare.ui.components.SlideAlertDialog
import java.io.File
import kotlin.math.roundToInt

/**
 * "Nagare X is out": the release notes, and Update, which downloads the APK here and then opens Android's installer. A
 * release without an APK opens its page instead.
 */
@Composable
fun UpdateDialog(update: UpdateCheck.Available, installer: UpdateInstaller, onDismiss: (skip: Boolean) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val download by installer.download.collectAsStateWithLifecycle()
    // Saved, so turning the phone doesn't ask to install again.
    var asked by rememberSaveable(update.version) { mutableStateOf(false) }

    fun start() {
        if (update.release.apkUrl == null) {
            openRelease(context, update)
            onDismiss(false)
        } else {
            asked = false
            installer.start(update)
        }
    }

    fun install(apk: File) {
        // Android may have emptied the cache since.
        if (!apk.isFile) start() else if (!installer.install(context, apk)) openRelease(context, update)
    }

    (download as? UpdateDownload.Ready)?.let { ready ->
        LaunchedEffect(ready) {
            // Android lets no app open a screen from the background: wait until Nagare is in front.
            if (!asked) lifecycle.withResumed {
                asked = true
                install(ready.apk)
            }
        }
    }

    SlideAlertDialog(
        // A tap outside doesn't close it while it downloads; Cancel does.
        onDismissRequest = {
            if (download !is UpdateDownload.Running) {
                installer.cancel()
                onDismiss(false)
            }
        },
        title = { Text("Nagare ${update.version} is out") },
        text = {
            Column {
                val notes = plainNotes(update.release.notes).take(MAX_NOTES)
                Text(
                    notes.ifEmpty { "A new version is on GitHub." },
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f, fill = false).heightIn(max = 280.dp).verticalScroll(rememberScrollState()),
                )
                val line = Modifier.fillMaxWidth().padding(top = 16.dp)
                when (val d = download) {
                    UpdateDownload.None -> Unit
                    is UpdateDownload.Running -> {
                        Text(
                            d.progress?.let { "Downloading… ${(it * 100).roundToInt()}%" } ?: "Downloading…",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = line,
                        )
                        val bar = Modifier.fillMaxWidth().padding(top = 8.dp)
                        if (d.progress != null) {
                            LinearProgressIndicator(progress = { d.progress }, modifier = bar, gapSize = 0.dp, drawStopIndicator = {})
                        } else {
                            LinearProgressIndicator(bar)
                        }
                    }
                    is UpdateDownload.Ready -> Text("Downloaded.", style = MaterialTheme.typography.bodyMedium, modifier = line)
                    is UpdateDownload.Failed -> Text(
                        if (d.refused) d.message else "Couldn't download it: ${d.message}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = line,
                    )
                }
            }
        },
        confirmButton = {
            when (val d = download) {
                UpdateDownload.None -> TextButton(onClick = ::start) { Text("Update") }
                is UpdateDownload.Running -> TextButton(onClick = installer::cancel) { Text("Cancel") }
                is UpdateDownload.Ready -> TextButton(onClick = { install(d.apk) }) { Text("Install") }
                is UpdateDownload.Failed -> TextButton(onClick = ::start) { Text("Try again") }
            }
        },
        dismissButton = {
            when (val d = download) {
                UpdateDownload.None -> TextButton(onClick = { onDismiss(true) }) { Text("Skip this version") }
                is UpdateDownload.Failed -> if (!d.refused) TextButton(onClick = { openRelease(context, update) }) { Text("Open in browser") }
                else -> Unit
            }
        },
    )
}

/** The way around a download that fails here: the APK in the browser, else the release page. */
private fun openRelease(context: Context, update: UpdateCheck.Available) {
    val url = update.release.apkUrl ?: update.release.pageUrl
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { Toast.makeText(context, "No browser to open $url", Toast.LENGTH_LONG).show() }
}

/** Release notes without the Markdown they're written in: no heading marks or bold, and bullets as dots. */
internal fun plainNotes(markdown: String): String = markdown.trim()
    .replace(Regex("(?m)^#+\\s+"), "")
    .replace(Regex("(?m)^(\\s*)[-*] "), "$1• ")
    .replace("**", "")

private const val MAX_NOTES = 2_000
