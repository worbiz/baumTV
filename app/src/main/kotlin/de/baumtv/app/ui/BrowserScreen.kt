package de.baumtv.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.viewinterop.AndroidView

fun normalizeUrl(input: String): String {
    val t = input.trim()
    if (t.isEmpty()) return t
    return if (t.startsWith("http://") || t.startsWith("https://")) t else "https://$t"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    initialUrl: String,
    adBlocker: de.baumtv.app.adblock.AdBlocker? = null,
    okHttpClientProvider: (() -> okhttp3.OkHttpClient)? = null,
    httpsOnly: Boolean = false,
    snowflakeUsers: Int = 0,
    snowflakeRunning: Boolean = false,
    onUrlChanged: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    var input by remember { mutableStateOf(initialUrl) }
    var lastLoaded by remember { mutableStateOf("") }

    var canGoBack by remember { mutableStateOf(false) }
    val holder = remember { arrayOfNulls<android.webkit.WebView>(1) }
    val webView = rememberConfiguredWebView(adBlocker = adBlocker, okHttpClientProvider = okHttpClientProvider, httpsOnly = httpsOnly, onUrlChanged = { newUrl ->
        input = newUrl
        canGoBack = holder[0]?.canGoBack() == true
        onUrlChanged(newUrl)
    })
    holder[0] = webView
    DisposableEffect(webView) {
        onDispose {
            try { webView.stopLoading(); webView.destroy() } catch (_: Throwable) {}
        }
    }

    BackHandler(enabled = canGoBack) {
        if (webView.canGoBack()) webView.goBack() else { /* no-op */ }
    }

    fun go() {
        val u = normalizeUrl(input)
        if (u.isBlank()) return
        input = u
        if (webView.url != u) {
            webView.loadUrl(u, mapOf("DNT" to "1", "X-Do-Not-Track" to "1"))
            lastLoaded = u
            onUrlChanged(u)
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { go() }),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("URL") },
                )
            },
            navigationIcon = {
                IconButton(onClick = { if (webView.canGoBack()) webView.goBack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zurück")
                }
            },
            actions = {
                // Snowflake indicator
                androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.AcUnit,
                        contentDescription = "Snowflake",
                        tint = if (snowflakeRunning) androidx.compose.ui.graphics.Color(0xFF7DD3FC) else androidx.compose.ui.graphics.Color.Gray
                    )
                    Text(text = snowflakeUsers.toString(), style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
                }
                IconButton(onClick = { if (webView.canGoForward()) webView.goForward() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Vor")
                }
                IconButton(onClick = { webView.reload() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Neu laden")
                }
                IconButton(onClick = { go() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Los")
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Default.Settings, contentDescription = "Einstellungen")
                }
            },
        )
        AndroidView(
            factory = {
                if (lastLoaded.isBlank()) {
                    val u = normalizeUrl(initialUrl)
                    webView.loadUrl(u, mapOf("DNT" to "1", "X-Do-Not-Track" to "1"))
                    lastLoaded = u
                }
                webView
            },
            modifier = Modifier.fillMaxSize(),
            update = { /* no-op: navigation is driven by user actions and webview callbacks */ },
        )
    }
}
