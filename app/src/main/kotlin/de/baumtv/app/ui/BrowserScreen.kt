package de.baumtv.app.ui

import android.webkit.WebView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import de.baumtv.app.data.settings.ThemeMode

fun normalizeUrl(input: String): String {
    val t = input.trim()
    return if (t.startsWith("http://") || t.startsWith("https://")) t else "https://$t"
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    url: String,
    onUrlChange: (String) -> Unit,
    onNavigate: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    var input by remember(url) { mutableStateOf(url) }
    val context = LocalContext.current
    val okHttpClient = remember { okhttp3.OkHttpClient() }
    val webView = rememberConfiguredWebView(okHttpClient)
    androidx.compose.runtime.DisposableEffect(webView) {
        onDispose { webView.destroy() }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Go),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = { val u = normalizeUrl(input); webView.loadUrl(u); onNavigate(u) }),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("URL") },
                )
            },
            navigationIcon = {
                IconButton(onClick = { if (webView.canGoBack()) webView.goBack() }) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Zurück")
                }
            },
            actions = {
                IconButton(onClick = { if (webView.canGoForward()) webView.goForward() }) {
                    Icon(Icons.Default.ArrowForward, contentDescription = "Vor")
                }
                IconButton(onClick = { webView.reload() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Neu laden")
                }
                IconButton(onClick = { val u = normalizeUrl(input); webView.loadUrl(u); onNavigate(u) }) {
                    Icon(Icons.Default.ArrowForward, contentDescription = "Los")
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Default.Settings, contentDescription = "Einstellungen")
                }
            },
        )
        AndroidView(
            factory = { webView },
            modifier = Modifier.fillMaxSize(),
            update = { w ->
                if (w.url != url && url.isNotBlank()) w.loadUrl(url)
            },
        )
    }
}
