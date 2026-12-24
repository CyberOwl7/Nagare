package io.github.cyberowl7.nagare.ui.settings

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.cyberowl7.nagare.core.anilist.AniListAuth
import io.github.cyberowl7.nagare.core.model.ListImport
import io.github.cyberowl7.nagare.ui.components.Artwork
import io.github.cyberowl7.nagare.ui.components.HintIconButton
import io.github.cyberowl7.nagare.ui.components.QuietText
import io.github.cyberowl7.nagare.ui.components.ScreenBar
import io.github.cyberowl7.nagare.ui.components.SlideAlertDialog
import io.github.cyberowl7.nagare.ui.components.changesWaiting
import io.github.cyberowl7.nagare.ui.components.copyToClipboard
import io.github.cyberowl7.nagare.ui.components.readableInset
import io.github.cyberowl7.nagare.ui.components.relativeLabel
import kotlinx.coroutines.launch

/** The full guide, for what doesn't fit on the screen. */
const val ANILIST_GUIDE_URL = "https://github.com/CyberOwl7/Nagare/blob/main/docs/guides/anilist.md"

/**
 * AniList: the account and its sync, the ways to log in (in-app page, browser, pasted token), setting up a client
 * id, and importing a public list without logging in.
 */
@Composable
fun AniListScreen(onBack: () -> Unit, onOpenLogin: () -> Unit, vm: AniListViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val login by vm.login.collectAsStateWithLifecycle()
    val message by vm.messages.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            vm.consumeMessage()
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenBar("AniList", onBack) {
            HintIconButton(Icons.AutoMirrored.Outlined.HelpOutline, "Guide", { openInBrowser(context, ANILIST_GUIDE_URL) })
        }
        val scroll = rememberScrollState()
        BarLine(scroll.canScrollBackward)
        Column(Modifier.fillMaxSize().verticalScroll(scroll).navigationBarsPadding().padding(horizontal = readableInset())) {
            AccountCard(state, vm)
            if (!state.loggedIn) {
                LoginOptions(state, login, onOpenLogin, vm)
            }
            ImportSection(state, vm)
            ClientIdSection(state, vm)
            SectionCard("Sync") {
                SwitchRow(
                    "Sync automatically",
                    state.syncEnabled,
                    hint = "Right after each change when online, and every few hours to pick up edits from the website or other devices",
                ) { vm.setSyncEnabled(it) }
            }
            TextButton(onClick = { openInBrowser(context, ANILIST_GUIDE_URL) }, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text("Read the full AniList guide")
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun AccountCard(state: AniListUiState, vm: AniListViewModel) {
    val account = state.account
    var confirmDownload by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    Card(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (account?.avatarUrl != null) {
                    Artwork(account.avatarUrl, Modifier.size(44.dp).clip(CircleShape))
                    Spacer(Modifier.size(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            account == null -> "Not connected"
                            account.needsReauth -> "${account.name}: log in again"
                            else -> account.name
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    QuietText(statusLine(state))
                }
            }
            state.status.lastError?.takeIf { state.status.lastErrorAt > state.status.lastSuccessAt }?.let {
                QuietText("Last attempt failed: $it", color = MaterialTheme.colorScheme.error)
            }
            state.status.notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (account?.needsReauth == true) {
                Text(
                    "AniList rejected the saved login (tokens last a year, and can be revoked on the website). " +
                        "Log in again below: that sends your list changes too (${changesWaiting(state.pendingSync)}).",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (state.busy != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(state.busy, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium)
                }
            } else if (state.loggedIn) {
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = vm::syncNow) { Text("Sync now") }
                    OutlinedButton(onClick = { confirmDownload = true }) { Text("Download list") }
                    TextButton(onClick = { confirmLogout = true }) { Text("Log out") }
                }
            }
        }
    }
    if (confirmDownload) {
        SlideAlertDialog(
            onDismissRequest = { confirmDownload = false },
            title = { Text("Download your AniList list") },
            text = {
                Text(
                    "Merge: brings in AniList's changes and sends yours, like a normal sync.\n\n" +
                        "Replace: makes this device's library an exact copy of AniList. Changes not yet sent are dropped, " +
                        "and shows that aren't on your AniList list are removed. Watch positions stay, and a copy of the " +
                        "library as it was goes to Settings, Backup and history, Automatic copies.",
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmDownload = false; vm.download(ListImport.Mode.REPLACE) }) { Text("Replace") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDownload = false; vm.download(ListImport.Mode.MERGE) }) { Text("Merge") }
            },
        )
    }
    if (confirmLogout) {
        SlideAlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("Log out of AniList?") },
            text = { Text("Your library and history stay on this device. Logging in again later merges them with AniList.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = false
                    // Also forget the login page's session, so the next login can use another account.
                    runCatching {
                        CookieManager.getInstance().removeAllCookies(null)
                        WebStorage.getInstance().deleteAllData()
                    }
                    vm.logout()
                }) { Text("Log out") }
            },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Cancel") } },
        )
    }
}

private fun statusLine(state: AniListUiState): String {
    val parts = mutableListOf<String>()
    when {
        state.loggedIn -> parts += if (state.pendingSync > 0) "${changesWaiting(state.pendingSync)} to sync" else "Everything sent"
        state.status.followedUser != null -> parts += "Importing ${state.status.followedUser}'s list"
        state.account == null -> parts += "Progress is kept on this device"
    }
    if (state.status.lastSuccessAt > 0) {
        parts += "last synced " + relativeLabel(state.status.lastSuccessAt / 1000).lowercase()
    }
    return parts.joinToString(" · ")
}

@Composable
private fun LoginOptions(state: AniListUiState, login: LoginState, onOpenLogin: () -> Unit, vm: AniListViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    SectionCard("Log in") {
        CardNote(
            "Logging in sends what you watch to your AniList list and brings your list here: progress, statuses and scores, " +
                "both ways. Without it, everything still works on this device.",
        )
        if (state.canLogIn) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onOpenLogin) { Text("Log in with AniList") }
                TextButton(
                    onClick = {
                        scope.launch {
                            // Not launchUrl directly: without a browser, that throws and closes the app.
                            vm.browserLoginUrl()?.let { openInBrowser(context, it) }
                        }
                    },
                    modifier = Modifier.padding(start = 8.dp),
                ) { Text("Use the browser") }
            }
            CardNote(
                "The login page opens inside Nagare and works with any client. \"Use the browser\" needs the client's redirect " +
                    "URL to be ${AniListAuth.REDIRECT_URI}, and is handy when you're already logged in to AniList there.",
            )
        } else {
            CardNote(
                "This build has no AniList client ID, so set one up first (it takes two minutes, see \"Your AniList client\" " +
                    "below). Or import your list by user name without logging in.",
                color = MaterialTheme.colorScheme.error,
            )
        }

        var showPaste by rememberSaveable { mutableStateOf(false) }
        TextButton(onClick = { showPaste = !showPaste }, modifier = Modifier.padding(horizontal = 4.dp)) {
            Text(if (showPaste) "Hide token login" else "Log in with a token instead")
        }
        if (showPaste) {
            // Not saveable: that would hand the token to Android with the screen's state.
            var token by remember { mutableStateOf("") }
            Step(1, "Open AniList's authorization page and approve Nagare.") {
                OutlinedButton(
                    onClick = { scope.launch { vm.browserLoginUrl()?.let { openInBrowser(context, it) } } },
                    enabled = state.canLogIn,
                ) { Text("Get a token") }
            }
            Step(
                2,
                "With a client whose redirect URL is ${AniListAuth.PIN_REDIRECT_URI}, AniList shows a long token. Copy all " +
                    "of it. (With another redirect URL, copy the whole address you land on.)",
            )
            Step(3, "Paste it here.")
            OutlinedTextField(
                value = token,
                onValueChange = { token = it; if (login is LoginState.Failed) vm.resetLogin() },
                label = { Text("Token") },
                singleLine = true,
                isError = login is LoginState.Failed,
                supportingText = (login as? LoginState.Failed)?.let { { Text(it.message) } },
                // As a password, so the keyboard neither learns it nor offers it later.
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { vm.loginWithToken(token) }, enabled = token.isNotBlank() && login != LoginState.Working) {
                    Text("Log in")
                }
                if (login == LoginState.Working) CircularProgressIndicator(Modifier.padding(start = 12.dp).size(20.dp), strokeWidth = 2.dp)
            }
        }
    }
}

@Composable
private fun ImportSection(state: AniListUiState, vm: AniListViewModel) {
    SectionCard(if (state.loggedIn) "Import another list" else "Import without logging in") {
        val followed = state.status.followedUser
        if (followed != null && !state.loggedIn) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Importing $followed's public list every few hours.",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = { vm.stopFollowing() }) { Text("Stop") }
            }
        }
        CardNote(
            if (state.loggedIn) {
                "Copies someone's public list into your library. Logged in, the changes are also saved to your AniList account."
            } else {
                "Downloads a public AniList list (yours, or anyone's) into your library, with each show's progress. Nothing is " +
                    "sent to AniList. Lists are public unless hidden in AniList's settings."
            },
        )
        var user by rememberSaveable { mutableStateOf(followed.orEmpty()) }
        var replace by rememberSaveable { mutableStateOf(false) }
        var follow by rememberSaveable { mutableStateOf(!state.loggedIn) }
        // The followed user loads after the first frame: fill it in then, unless something was typed already.
        LaunchedEffect(followed) { followed?.let { if (user.isEmpty()) user = it } }
        OutlinedTextField(
            value = user,
            onValueChange = { user = it },
            label = { Text("AniList user name") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !replace, onClick = { replace = false }, label = { Text("Merge") })
            FilterChip(selected = replace, onClick = { replace = true }, label = { Text("Replace my library") })
        }
        CardNote(
            if (replace) {
                "Replace: the library becomes a copy of that list; shows not on it are removed."
            } else {
                "Merge: adds missing shows and moves entries forward. Nothing is removed or rolled back."
            },
        )
        if (!state.loggedIn) {
            SwitchRow("Keep importing every few hours", follow) { follow = it }
        }
        var confirmReplace by remember { mutableStateOf(false) }
        fun import(mode: ListImport.Mode) = vm.import(user, mode, follow && !state.loggedIn)
        Button(
            onClick = { if (replace) confirmReplace = true else import(ListImport.Mode.MERGE) },
            enabled = user.isNotBlank() && state.busy == null,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        ) { Text("Import") }
        if (confirmReplace) {
            SlideAlertDialog(
                onDismissRequest = { confirmReplace = false },
                title = { Text("Replace your library?") },
                text = {
                    Text(
                        "It becomes a copy of ${user.trim()}'s list, and shows that aren't on it are removed" +
                            (if (state.loggedIn) ", from your AniList account too. " else ". ") +
                            "A copy of the library as it is now goes to Settings, Backup and history, Automatic copies.",
                    )
                },
                confirmButton = { TextButton(onClick = { confirmReplace = false; import(ListImport.Mode.REPLACE) }) { Text("Replace") } },
                dismissButton = { TextButton(onClick = { confirmReplace = false }) { Text("Cancel") } },
            )
        }
    }
}

@Composable
private fun ClientIdSection(state: AniListUiState, vm: AniListViewModel) {
    val context = LocalContext.current
    SectionCard("Your AniList client") {
        CardNote(
            if (state.hasBuiltInClientId) {
                "This build comes with a client, so logging in needs no setup. Set your own only if the built-in one stops working."
            } else {
                "AniList only lets registered apps log in. Register Nagare once under your account; it's free and takes two minutes."
            },
        )
        Step(1, "Open AniList's developer settings (log in there if asked) and choose \"Create New Client\".") {
            OutlinedButton(onClick = { openInBrowser(context, AniListAuth.DEVELOPER_SETTINGS_URL) }) { Text("Open developer settings") }
        }
        Step(2, "Name it anything (e.g. Nagare). As the redirect URL, enter:")
        CopyRow(AniListAuth.REDIRECT_URI)
        CardNote("Or, to log in by pasting a token, AniList's own page:")
        CopyRow(AniListAuth.PIN_REDIRECT_URI)
        Step(3, "Save. AniList shows the client's ID, a number. Enter it below.")
        val invalid = state.userClientId.isNotBlank() && !AniListAuth.isValidClientId(state.userClientId)
        TextSetting(
            "Client ID",
            state.userClientId,
            hint = when {
                invalid -> "A client ID is a number"
                state.hasBuiltInClientId -> "Optional: overrides the built-in one"
                else -> null
            },
        ) { vm.setClientId(it) }
    }
}

@Composable
private fun Step(number: Int, text: String, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text("$number.", Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            action?.invoke()
        }
    }
}

@Composable
private fun CopyRow(value: String) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(start = 40.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace))
        HintIconButton(Icons.Outlined.ContentCopy, "Copy $value", { copyToClipboard(context, "AniList", value) })
    }
}

internal fun openInBrowser(context: Context, url: String) {
    runCatching { CustomTabsIntent.Builder().build().launchUrl(context, url.toUri()) }
        .onFailure { Toast.makeText(context, "No browser to open $url", Toast.LENGTH_LONG).show() }
}
