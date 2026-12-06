package de.baumtv.app.ui

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import okhttp3.OkHttpClient

@Composable
fun rememberConfiguredWebView(client: OkHttpClient): WebView {
    val context = LocalContext.current
    return remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            settings.loadsImagesAutomatically = true
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            webViewClient = InterceptingWebViewClient(client)
            webChromeClient = object : WebChromeClient() {
                private var customView: View? = null
                private var customCallback: CustomViewCallback? = null

                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (view == null) return
                    val activity = context as? Activity ?: return
                    val decor = activity.window?.decorView as? FrameLayout ?: return
                    customView?.let { decor.removeView(it) }
                    customView = view
                    customCallback = callback
                    decor.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    this@apply.visibility = View.GONE
                }

                override fun onHideCustomView() {
                    val activity = context as? Activity ?: return
                    val decor = activity.window?.decorView as? FrameLayout ?: return
                    customView?.let { decor.removeView(it) }
                    customView = null
                    customCallback?.onCustomViewHidden()
                    customCallback = null
                    this@apply.visibility = View.VISIBLE
                }
            }
        }
    }
}

class InterceptingWebViewClient(private val client: OkHttpClient) : WebViewClient() {
    // Requests handled by WebView; proxy applied via ProxyController.
}

fun applyProxyToWebView(activity: Activity, host: String, port: Int, type: String) {
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return
    val controller = ProxyController.getInstance()
    val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
    if (type == "NONE" || host.isBlank()) {
        controller.clearProxyOverride(executor, Runnable {})
        return
    }
    val proxyUrl = when (type) {
        "HTTP" -> "http://$host:$port"
        "HTTPS" -> "https://$host:$port"
        "SOCKS4", "SOCKS5" -> "socks://$host:$port"
        else -> null
    } ?: return
    val builder = ProxyConfig.Builder()
    builder.addProxyRule(proxyUrl)
    val proxyConfig = builder.build()
    controller.setProxyOverride(proxyConfig, executor, Runnable {})
}
