package de.baumtv.app.ui

import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * Navigation seam over the underlying WebView.
 * The UI talks to this interface; tests can use a fake adapter.
 */
interface BrowserWebView {
    /** The underlying WebView, needed to attach the view to the window. */
    val view: WebView
    fun loadUrl(url: String, extraHeaders: Map<String, String>?)
    fun goBack()
    fun goForward()
    fun reload()
    fun canGoBack(): Boolean
    fun canGoForward(): Boolean
    val currentUrl: String?
}

class WebViewAdapter(private val webView: WebView) : BrowserWebView {
    override val view: WebView
        get() = webView

    override fun loadUrl(url: String, extraHeaders: Map<String, String>?) {
        if (extraHeaders != null) {
            webView.loadUrl(url, extraHeaders)
        } else {
            webView.loadUrl(url)
        }
    }

    override fun goBack() { webView.goBack() }
    override fun goForward() { webView.goForward() }
    override fun reload() { webView.reload() }
    override fun canGoBack(): Boolean = webView.canGoBack()
    override fun canGoForward(): Boolean = webView.canGoForward()
    override val currentUrl: String?
        get() = webView.url
}

/**
 * Creates the BrowserWebView for the BaumTV WebView (settings, JS snippets,
 * navigation policy, resource interception) and wraps it in the adapter.
 */
@Composable
fun rememberConfiguredBrowserWebView(
    adBlocker: de.baumtv.app.adblock.AdBlocker? = null,
    okHttpClientProvider: (() -> okhttp3.OkHttpClient)? = null,
    httpsOnly: Boolean = false,
    onUrlChanged: (String) -> Unit = {},
): BrowserWebView {
    val webView = rememberConfiguredWebView(
        adBlocker = adBlocker,
        okHttpClientProvider = okHttpClientProvider,
        httpsOnly = httpsOnly,
        onUrlChanged = onUrlChanged,
    )
    return remember(webView) { WebViewAdapter(webView) }
}
