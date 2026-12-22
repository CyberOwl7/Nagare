package io.github.cyberowl7.nagare.ui.settings

import io.github.cyberowl7.nagare.ui.components.HintIconButton
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import io.github.cyberowl7.nagare.ui.components.SlideAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.cyberowl7.nagare.core.model.Capacity
import io.github.cyberowl7.nagare.core.model.NetworkKind
import io.github.cyberowl7.nagare.core.model.NetworkOutlook
import io.github.cyberowl7.nagare.core.model.NetworkProfile
import io.github.cyberowl7.nagare.core.model.SpeedSample
import io.github.cyberowl7.nagare.core.sources.SpeedTestClient
import io.github.cyberowl7.nagare.net.SpeedTestState
import io.github.cyberowl7.nagare.ui.components.formatRate

/** Settings → Networks & speed: what's measured on each network, how streams will play on it, and its own limits. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworksScreen(onBack: () -> Unit, vm: NetworksViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var confirmTest by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<NetworkProfile?>(null) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Networks & speed") },
            navigationIcon = { HintIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack) },
        )
        val scroll = rememberScrollState()
        BarLine(scroll.canScrollBackward)
        Column(Modifier.fillMaxSize().verticalScroll(scroll).navigationBarsPadding()) {
            val current = state.current
            val profile = state.profile
            val outlook = state.outlook
            if (current == null || profile == null || outlook == null) {
                SectionCard("This network") { Text("Not connected", modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            } else {
                SectionCard("This network") {
                    Row(
                        Modifier.fillMaxWidth().clickable { editing = profile }.padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(profile.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                kindLabel(profile.kind) + if (current.metered) " · metered" else " · unmetered",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { editing = profile }) { Text("Rename") }
                    }
                    Speeds(outlook.capacity, profile, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    SpeedTest(
                        state.test,
                        streaming = state.streaming,
                        onRun = { if (current.metered) confirmTest = true else vm.runTest() },
                        onCancel = vm::cancelTest,
                    )
                }
                SectionCard("Streaming on this network") {
                    state.smoothSeeders.forEach { (quality, seeders) ->
                        Text(
                            "${quality.label}: " + (seeders?.let { "smooth with $it+ seeders" } ?: "too much for this network"),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                        )
                    }
                    Hint(
                        "From the network's speed and what streams reached on it; seeders as the stream list shows them. " +
                            "Each torrent stream also gets its own estimate there.",
                    )
                }
                SectionCard("Limits on this network") {
                    state.suggestion?.let { s ->
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            Text("Suggested: download ${limitLabel(s.downloadKiBps)}, upload ${limitLabel(s.uploadKiBps)}")
                            s.reasons.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            val applied = (profile.downloadLimitKiBps ?: 0) == s.downloadKiBps && (profile.uploadLimitKiBps ?: -1) == s.uploadKiBps
                            Button(
                                onClick = { vm.setLimits(profile.id, s.downloadKiBps, s.uploadKiBps) },
                                enabled = !applied,
                                modifier = Modifier.padding(top = 4.dp),
                            ) { Text(if (applied) "Applied" else "Apply") }
                        }
                    }
                    PresetRow(
                        "Download limit",
                        DOWNLOAD_PRESETS,
                        profile.downloadLimitKiBps ?: 0,
                        format = ::limitLabel,
                        customUnit = "KiB/s",
                        toCustom = { it.toString() },
                        fromCustom = { it.trim().toIntOrNull()?.takeIf { v -> v >= 0 } },
                    ) { v -> vm.setLimits(profile.id, v, profile.uploadLimitKiBps) }
                    PresetRow(
                        "Upload limit",
                        UPLOAD_PRESETS,
                        profile.uploadLimitKiBps ?: SETTINGS_DEFAULT,
                        format = { if (it == SETTINGS_DEFAULT) "As in Settings" else limitLabel(it) },
                        customUnit = "KiB/s",
                        toCustom = { if (it == SETTINGS_DEFAULT) "" else it.toString() },
                        fromCustom = { it.trim().toIntOrNull()?.takeIf { v -> v >= 0 } },
                    ) { v -> vm.setLimits(profile.id, profile.downloadLimitKiBps, v.takeIf { it != SETTINGS_DEFAULT }) }
                    Hint("These apply whenever this network is in use, background downloads included.")
                }
            }

            if (state.others.isNotEmpty()) {
                SectionCard("Other networks") {
                    state.others.forEach { p ->
                        Column(Modifier.fillMaxWidth().clickable { editing = p }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text(p.name)
                            val capacity = NetworkOutlook.of(p, System.currentTimeMillis()).capacity
                            val limits = listOfNotNull(
                                p.downloadLimitKiBps?.takeIf { it > 0 }?.let { "↓ ${limitLabel(it)}" },
                                p.uploadLimitKiBps?.let { "↑ ${limitLabel(it)}" },
                            )
                            Text(
                                listOfNotNull(
                                    kindLabel(p.kind),
                                    speedSummary(capacity),
                                    limits.takeIf { it.isNotEmpty() }?.joinToString(" ", prefix = "limits "),
                                    "seen " + DateUtils.getRelativeTimeSpanString(p.lastSeenMs),
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Hint(
                "Networks are told apart without location access: Wi-Fi by its router's address and DNS, mobile data by " +
                    "carrier. Two networks with identical router settings can look the same.",
            )
        }
    }

    if (confirmTest) {
        SlideAlertDialog(
            onDismissRequest = { confirmTest = false },
            title = { Text("Test on a metered network?") },
            text = { Text("The test moves about ${(SpeedTestClient.DOWNLOAD_BUDGET + SpeedTestClient.UPLOAD_BUDGET) / 1_000_000} MB, which counts towards your data plan.") },
            confirmButton = { TextButton(onClick = { confirmTest = false; vm.runTest() }) { Text("Test") } },
            dismissButton = { TextButton(onClick = { confirmTest = false }) { Text("Cancel") } },
        )
    }
    editing?.let { p -> EditNetwork(p, onDismiss = { editing = null }, onRename = { vm.rename(p.id, it) }, onForget = { vm.forget(p.id) }) }
}

@Composable
private fun Speeds(capacity: Capacity, profile: NetworkProfile, modifier: Modifier) {
    Column(modifier) {
        Text(speedSummary(capacity) ?: "Speed not measured yet")
        val basis = when (capacity.basis) {
            Capacity.Basis.TEST -> profile.samples.lastOrNull { it.source == SpeedSample.Source.TEST }
                ?.let { "Speed test " + DateUtils.getRelativeTimeSpanString(it.atMs) } ?: "Speed test"
            Capacity.Basis.STREAMS -> "The best a stream reached here; the line may be faster"
            Capacity.Basis.SYSTEM -> "Android's rough estimate for the link"
            Capacity.Basis.NONE -> "Play a torrent or test the speed"
        }
        val streams = profile.samples.count { it.source == SpeedSample.Source.STREAM }
        Text(
            basis + if (streams > 0) " · $streams stream(s) measured" else "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SpeedTest(state: SpeedTestState, streaming: Boolean, onRun: () -> Unit, onCancel: () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state is SpeedTestState.Running) {
                OutlinedButton(onClick = onCancel) { Text("Cancel") }
                Text((if (state.uploading) "Uploading… " else "Downloading… ") + formatRate(state.bytesPerSec))
            } else {
                Button(onClick = onRun, enabled = !streaming) { Text("Test speed") }
                when (state) {
                    is SpeedTestState.Done -> Text("↓ ${formatRate(state.sample.downBytesPerSec)} · ↑ ${formatRate(state.sample.upBytesPerSec)}")
                    is SpeedTestState.Failed -> Text(state.message, color = MaterialTheme.colorScheme.error)
                    else -> if (streaming) Text("Stop the stream to test", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Text(
            "Downloads about ${SpeedTestClient.DOWNLOAD_BUDGET / 1_000_000} MB and uploads about ${SpeedTestClient.UPLOAD_BUDGET / 1_000_000} MB " +
                "from Cloudflare's speed-test servers (speed.cloudflare.com), which see your IP address.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun EditNetwork(profile: NetworkProfile, onDismiss: () -> Unit, onRename: (String) -> Unit, onForget: () -> Unit) {
    var name by remember(profile.id) { mutableStateOf(profile.name) }
    SlideAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(kindLabel(profile.kind)) },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Name") })
                TextButton(onClick = { onForget(); onDismiss() }) { Text("Forget this network", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onRename(name); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** "↓ 94.2 MB/s · ↑ 11.3 MB/s", or null when nothing is known. */
private fun speedSummary(capacity: Capacity): String? {
    val down = capacity.downBytesPerSec ?: return null
    val prefix = if (capacity.basis == Capacity.Basis.STREAMS) "at least " else ""
    return "↓ $prefix${formatRate(down)}" + (capacity.upBytesPerSec?.let { " · ↑ ${formatRate(it)}" } ?: "")
}

private fun kindLabel(kind: NetworkKind) = when (kind) {
    NetworkKind.WIFI -> "Wi-Fi"
    NetworkKind.MOBILE -> "Mobile data"
    NetworkKind.ETHERNET -> "Ethernet"
    NetworkKind.VPN -> "VPN"
    NetworkKind.OTHER -> "Network"
}

/** KiB/s: "Unlimited", "512 KiB/s", "2.5 MiB/s". */
private fun limitLabel(kib: Int): String = when {
    kib <= 0 -> "Unlimited"
    kib < 1024 -> "$kib KiB/s"
    kib % 1024 == 0 -> "${kib / 1024} MiB/s"
    else -> "%.1f MiB/s".format(kib / 1024.0)
}

/** "As in Settings" for a network without an upload limit of its own. */
private const val SETTINGS_DEFAULT = -1
private val DOWNLOAD_PRESETS = listOf(0, 1024, 2560, 5120, 10240, 25600, 51200)
private val UPLOAD_PRESETS = listOf(SETTINGS_DEFAULT, 0, 64, 256, 1024, 5120)
