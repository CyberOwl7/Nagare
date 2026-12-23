package io.github.cyberowl7.nagare.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.cyberowl7.nagare.ui.components.SlideSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The files the build puts in the APK's assets (`licenceAssets` in app/build.gradle.kts), in the order shown. */
internal val LICENCE_FILES = listOf("THIRD-PARTY-NOTICES.txt", "LICENSE")

/** The licences of what Nagare contains, then its own: they have to come with every copy of the app. */
@Composable
internal fun LicencesSheet(visible: Boolean, onDismiss: () -> Unit) {
    SlideSheet(visible, onDismiss = onDismiss) {
        val context = LocalContext.current
        val paragraphs by produceState(emptyList<String>()) { value = withContext(Dispatchers.IO) { readLicences(context) } }
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f)) {
            Text("Licences", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))
            LazyColumn(contentPadding = PaddingValues(16.dp)) {
                items(paragraphs) { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp)) }
            }
        }
    }
}

/** Split into paragraphs, so the list lays out only what's on screen. */
internal fun readLicences(context: Context): List<String> =
    LICENCE_FILES.flatMap { name -> context.assets.open(name).bufferedReader().use { it.readText() }.split(Regex("\n{2,}")) }
        // The rules around headings are drawn for a fixed-width file.
        .map { paragraph -> paragraph.lines().filterNot { it.startsWith("====") }.joinToString("\n") }
        .filter { it.isNotBlank() }
