package io.github.cyberowl7.nagare.update

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.cyberowl7.nagare.ui.components.SlideAlertDialog

/** "Nagare X is out": the release notes, Download (the APK, else the release page), Skip this version or Later. */
@Composable
fun UpdateDialog(update: UpdateCheck.Available, onDismiss: (skip: Boolean) -> Unit) {
    val context = LocalContext.current
    SlideAlertDialog(
        onDismissRequest = { onDismiss(false) },
        title = { Text("Nagare ${update.version} is out") },
        text = {
            val notes = update.release.notes.trim().take(MAX_NOTES)
            Text(
                notes.ifEmpty { "A new version is on GitHub." },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(onClick = {
                openRelease(context, update)
                onDismiss(false)
            }) { Text("Download") }
        },
        dismissButton = {
            TextButton(onClick = { onDismiss(true) }) { Text("Skip this version") }
        },
    )
}

/** Opens the APK's download (the browser asks to install it once downloaded), else the release page. */
fun openRelease(context: Context, update: UpdateCheck.Available) {
    val url = update.release.apkUrl ?: update.release.pageUrl
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { Toast.makeText(context, "No browser to open $url", Toast.LENGTH_LONG).show() }
}

private const val MAX_NOTES = 2_000
