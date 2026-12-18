package de.baumtv.app.ui

import android.app.Activity
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

@Composable
fun rememberConfiguredWebView(
    adBlocker: de.baumtv.app.adblock.AdBlocker? = null,
    okHttpClientProvider: (() -> okhttp3.OkHttpClient)? = null,
    httpsOnly: Boolean = false,
    onUrlChanged: (String) -> Unit = {},
): WebView {
    val context = LocalContext.current
    return remember {
        val view = WebView(context)
        // Settings (incl. cookie store) and the document-start window.open
        // stub injection used to live here.
        view.applyWebSettings()
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            runCatching {
                WebViewCompat.addDocumentStartJavaScript(view, NEW_WINDOW_BLOCKER_JS, setOf("*"))
            }
        }
        val currentPageUrl = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val navigation = WebViewNavigation(
            adBlocker = adBlocker,
            okHttpClientProvider = okHttpClientProvider,
            httpsOnly = httpsOnly,
            currentPageUrl = currentPageUrl,
            onUrlChanged = onUrlChanged
        )
        view.webViewClient = navigation
        view.webChromeClient = WebChromeHost(context, view)
        view
    }
}

val NEW_WINDOW_BLOCKER_JS = """
(function(){
  try {
    var stub = function(){
      var w = {
        closed: false, opener: window, name: '',
        focus: function(){}, blur: function(){}, close: function(){ w.closed = true; },
        postMessage: function(){}, alert: function(){}, print: function(){},
        moveTo: function(){}, resizeTo: function(){}, scrollTo: function(){},
        location: { href: 'about:blank', assign: function(){}, replace: function(){}, toString: function(){ return 'about:blank'; } },
        document: { write: function(){}, writeln: function(){}, open: function(){}, close: function(){}, body: {}, documentElement: {} },
        addEventListener: function(){}, removeEventListener: function(){}
      };
      return w;
    };
    Object.defineProperty(window, 'open', { value: stub, writable: true, configurable: true });
  } catch (e) {}
})();
""".trimIndent()

private val proxyExecutor by lazy { java.util.concurrent.Executors.newSingleThreadExecutor() }

fun applyProxyToWebView(activity: Activity, host: String, port: Int, type: String) {
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return
    val controller = ProxyController.getInstance()
    if (type == "NONE" || host.isBlank()) {
        runCatching { controller.clearProxyOverride(proxyExecutor, Runnable {}) }
        return
    }
    val proxyUrl = when (type) {
        "HTTP" -> "http://$host:$port"
        "HTTPS" -> "https://$host:$port"
        "SOCKS4", "SOCKS5" -> "socks://$host:$port"
        else -> null
    } ?: return
    val proxyConfig = ProxyConfig.Builder().addProxyRule(proxyUrl).build()
    runCatching { controller.setProxyOverride(proxyConfig, proxyExecutor, Runnable {}) }
}
