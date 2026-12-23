package io.github.cyberowl7.nagare.ui.settings

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.cyberowl7.nagare.core.anilist.AniListLoginPages
import io.github.cyberowl7.nagare.core.anilist.AniListLoginPages.Step
import io.github.cyberowl7.nagare.ui.components.ScreenBar

/**
 * AniList's login and authorization pages, inside the app. When AniList redirects with the token, the page catches
 * it, whatever redirect URL the client has (`nagare://anilist-auth`, AniList's token page, or anything else), so the
 * login works without the browser handing the redirect back to the right app.
 *
 * It shows AniList's own pages only. There's no address bar to tell another site by, and a page elsewhere could send
 * the app a token of its own, logging it into someone else's account. A link on AniList's pages can carry such a token
 * too, so only AniList's answer to this login is taken ([AniListLoginPages]).
 */
@Composable
fun AniListLoginScreen(onDone: () -> Unit, vm: AniListViewModel = hiltViewModel()) {
    val login by vm.login.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Saveable, like the page itself (webState): rotating mustn't send the user back to the start of the login.
    var url by rememberSaveable { mutableStateOf<String?>(null) }
    var missingClient by rememberSaveable { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    // Bumped to load the authorization page again after a failure.
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    val webState = rememberSaveable(attempt) { Bundle() }

    // Once per login (this screen's view model starts idle): not again when the screen is recreated, which would
    // reset a token exchange that's running.
    LaunchedEffect(Unit) {
        if (url == null && !missingClient) {
            url = vm.loginUrl()
            missingClient = url == null
        }
    }
    LaunchedEffect(login) {
        (login as? LoginState.Done)?.let {
            Toast.makeText(context, "Logged in as ${it.name}", Toast.LENGTH_SHORT).show()
            onDone()
        }
    }
    BackHandler(enabled = canGoBack) { webView?.goBack() }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        ScreenBar("Log in to AniList", onDone, Icons.Filled.Close, "Cancel")
        if (progress in 1..99 && login !is LoginState.Working) LinearProgressIndicator({ progress / 100f }, Modifier.fillMaxWidth())
        Box(Modifier.fillMaxSize()) {
            when {
                missingClient -> Message(
                    "Logging in needs an AniList client ID. Set one up on the AniList screen (Your AniList client), then try again.",
                    action = "Back" to onDone,
                )
                login is LoginState.Failed -> Message(
                    (login as LoginState.Failed).message,
                    action = "Try again" to { vm.resetLogin(); attempt++ },
                    secondary = "Cancel" to onDone,
                )
                url != null -> key(attempt) {
                    LoginWebView(
                        url = url!!,
                        state = webState,
                        onCreated = { webView = it },
                        onProgress = { progress = it },
                        onHistory = { canGoBack = it },
                        onRedirect = { redirect -> vm.completeLogin(redirect) },
                        onRefused = vm::refuseLogin,
                    )
                }
            }
            if (login is LoginState.Working) {
                Column(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator()
                    Text("Checking the login with AniList…", Modifier.padding(16.dp))
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun LoginWebView(
    url: String,
    /** The page's history, kept across recreation (rotation), so the login carries on where it was. */
    state: Bundle,
    onCreated: (WebView) -> Unit,
    onProgress: (Int) -> Unit,
    onHistory: (canGoBack: Boolean) -> Unit,
    onRedirect: (String) -> Unit,
    onRefused: () -> Unit,
) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true // AniList's pages need it
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                val pages = AniListLoginPages(url)
                var ended = false
                // Returns true when the address isn't to be loaded: it ended the login, or isn't AniList's page.
                fun handle(target: String, step: Step): Boolean {
                    if (step == Step.SHOW) return false
                    if (step != Step.LEAVE && !ended) {
                        ended = true
                        stopLoading()
                        if (step == Step.FINISH) onRedirect(target) else onRefused()
                    }
                    return true
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val target = request.url.toString()
                        if (!request.isForMainFrame || !handle(target, pages.onNavigate(target, request.isRedirect))) return false
                        // A link that leaves AniList: the browser shows it, if it was tapped.
                        if (!ended && request.hasGesture() && target.startsWith("https://")) openInBrowser(context, target)
                        return true
                    }

                    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                        // A redirect that only changes the fragment doesn't go through shouldOverrideUrlLoading.
                        if (handle(url, pages.onShown(url))) view.stopLoading()
                    }

                    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                        onHistory(view.canGoBack())
                        handle(url, pages.onShown(url))
                    }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView, newProgress: Int) = onProgress(newProgress)
                }
                onCreated(this)
                if (state.isEmpty || restoreState(state) == null) loadUrl(url)
            }
        },
        onRelease = {
            it.saveState(state)
            it.destroy()
        },
    )
}

@Composable
private fun Message(text: String, action: Pair<String, () -> Unit>, secondary: Pair<String, () -> Unit>? = null) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
        Button(onClick = action.second, modifier = Modifier.padding(top = 16.dp)) { Text(action.first) }
        secondary?.let { TextButton(onClick = it.second) { Text(it.first) } }
    }
}
