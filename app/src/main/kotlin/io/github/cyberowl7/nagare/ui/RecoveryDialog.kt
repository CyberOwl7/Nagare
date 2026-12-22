package io.github.cyberowl7.nagare.ui

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.cyberowl7.nagare.core.data.backup.AutoBackups
import io.github.cyberowl7.nagare.core.data.backup.Recovery
import io.github.cyberowl7.nagare.ui.components.AppFormats
import io.github.cyberowl7.nagare.ui.components.LocalFormats
import io.github.cyberowl7.nagare.ui.components.SlideAlertDialog
import io.github.cyberowl7.nagare.ui.settings.restartNagare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Tells the user, once, what was damaged and went back to an automatic copy; or that a restart is needed for that. */
@Composable
fun RecoveryDialogs(backups: AutoBackups) {
    val recovered by backups.log.pending.collectAsStateWithLifecycle(emptyList())
    val restartNeeded by backups.database.restartNeeded.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    if (restartNeeded) {
        SlideAlertDialog(
            onDismissRequest = {},
            title = { Text("Nagare's library is damaged") },
            text = { Text("Nagare restarts to go back to its last automatic copy.") },
            confirmButton = { TextButton(onClick = { restartNagare(context) }) { Text("Restart now") } },
        )
    } else if (recovered.isNotEmpty()) {
        val done = { scope.launch(Dispatchers.IO) { backups.log.dismiss() }; Unit }
        SlideAlertDialog(
            onDismissRequest = done,
            title = { Text("Nagare repaired its data") },
            text = { Text(recoveryText(recovered, LocalFormats.current)) },
            confirmButton = { TextButton(onClick = done) { Text("OK") } },
        )
    }
}

/** One sentence for each thing recovered, then what may be missing. */
internal fun recoveryText(recovered: List<Recovery>, formats: AppFormats): String {
    val lines = recovered.map { r ->
        val copy = r.copyMadeAt
        if (copy == null) "Your ${r.what}: damaged, with no copy to go back to, so it starts empty."
        else "Your ${r.what}: damaged, now back to the automatic copy from ${formats.dateTime(copy)}."
    }
    val after = if (recovered.any { it.copyMadeAt != null }) "\n\nChanges made after a copy may be missing. With AniList connected, your list catches up at the next sync." else ""
    return lines.joinToString("\n\n") + after
}
