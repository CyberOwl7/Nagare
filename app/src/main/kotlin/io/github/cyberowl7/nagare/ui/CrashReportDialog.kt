package io.github.cyberowl7.nagare.ui

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.cyberowl7.nagare.ui.components.SlideAlertDialog
import io.github.cyberowl7.nagare.ui.components.copyToClipboard

/** Shows how the last run ended, from [io.github.cyberowl7.nagare.CrashLog], with ways to pass it on. */
@Composable
fun CrashReportDialog(report: String, onDismiss: () -> Unit, onShare: (() -> Unit)? = null) {
    val context = LocalContext.current
    SlideAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nagare closed unexpectedly last time") },
        text = {
            Column {
                Text("This is about an earlier run, not this one. Share or copy it so the problem can be fixed; Close hides it.", style = MaterialTheme.typography.bodyMedium)
                SelectionContainer(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    Text(report, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onShare ?: {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "Nagare crash report")
                    .putExtra(Intent.EXTRA_TEXT, report)
                context.startActivity(Intent.createChooser(send, "Share crash report"))
            }) { Text("Share") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { copyToClipboard(context, "Nagare crash report", report) }) { Text("Copy") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
    )
}
