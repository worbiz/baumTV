package de.baumtv.app.ui

import android.app.Activity
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebSettingsCompat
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
        val currentPageUrl = java.util.concurrent.atomic.AtomicReference<String?>(null)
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
            settings.javaScriptCanOpenWindowsAutomatically = false
            // Single-window mode. Popunders are neutralised in JavaScript at document
            // start (see NEW_WINDOW_BLOCKER_JS) so window.open() never navigates this
            // WebView away from the page the user is watching.
            settings.setSupportMultipleWindows(false)
            settings.allowContentAccess = false
            settings.allowFileAccess = false
            settings.allowFileAccessFromFileURLs = false
            settings.allowUniversalAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            settings.databaseEnabled = false
            if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
                WebSettingsCompat.setSafeBrowsingEnabled(settings, true)
            }
            settings.userAgentString = settings.userAgentString
                .replace("; wv", "")
                .replace("Version/4.0 ", "")

            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(this, true)

            // Neutralise window.open() before any page script runs. Video hosts (VOE,
            // S.to, ...) use popunder scripts that call window.open() on page load and
            // on the play click. With single-window mode that navigation replaces the
            // player page with an ad, so the video never starts.
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                runCatching {
                    WebViewCompat.addDocumentStartJavaScript(this, NEW_WINDOW_BLOCKER_JS, setOf("*"))
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString() ?: return false
                    val lower = url.lowercase()
                    if (lower.startsWith("intent:") || lower.startsWith("vnd.youtube:") || lower.startsWith("market:")) {
                        return true
                    }
                    if (httpsOnly && url.startsWith("http://")) {
                        val upgraded = "https://" + url.removePrefix("http://")
                        view?.loadUrl(upgraded)
                        return true
                    }
                    val cleaned = adBlocker?.cleanTrackingParams(url) ?: url
                    if (cleaned != url) {
                        view?.loadUrl(cleaned)
                        return true
                    }
                    val currentHost = try { java.net.URL(currentPageUrl.get() ?: "").host } catch (_: Throwable) { null }
                    val hasGesture = request.hasGesture()
                    if (adBlocker?.shouldBlockMainFrame(url, currentHost, hasGesture) == true) {
                        android.util.Log.d("baumTV", "blocked-mainframe: $url")
                        return true
                    }
                    return false
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    if (!url.isNullOrBlank()) {
                        currentPageUrl.set(url)
                        onUrlChanged(url)
                    }
                    view?.evaluateJavascript(
                        "(function(){try{Object.defineProperty(Navigator.prototype,'doNotTrack',{get:function(){return '1';},configurable:true});}catch(e){}})();",
                        null
                    )
                }

                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                    if (!url.isNullOrBlank()) {
                        currentPageUrl.set(url)
                        onUrlChanged(url)
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    val host = try { java.net.URI(url ?: return).host?.lowercase() ?: "" } catch (_: Throwable) { "" }
                    if (host.contains("youtube.com") || host.contains("youtube-nocookie.com")) {
                        val js = """
                            (function(){
                              function dismiss(){
                                try {
                                  var texts = ['app öffnen','jetzt öffnen','open app','get the app','no thanks','nein danke','ablehnen','später','later','not now','weiter ohne app','continue'];
                                  var nodes = Array.from(document.querySelectorAll('button, a, tp-yt-paper-button, yt-button-shape button, [role="button"]'));
                                  for (var i=0;i<nodes.length;i++){
                                    var t=(nodes[i].innerText||nodes[i].textContent||'').trim().toLowerCase();
                                    if(!t) continue;
                                    for (var j=0;j<texts.length;j++){
                                      if(t === texts[j] || (t.includes(texts[j]) && t.length < 40)) { nodes[i].click(); }
                                    }
                                  }
                                  var sels = ['ytm-bottom-sheet-renderer','bottom-sheet-container','tp-yt-iron-overlay-backdrop','.consent-bump-v2-lightbox','ytd-consent-bump-v2-lightbox','#consent-bump'];
                                  sels.forEach(function(s){ document.querySelectorAll(s).forEach(function(el){ el.remove(); }); });
                                  document.documentElement.style.overflow='auto';
                                  document.body.style.overflow='auto';
                                } catch(e) {}
                              }
                              dismiss();
                              setTimeout(dismiss, 800);
                              setTimeout(dismiss, 2000);
                              setTimeout(dismiss, 4000);
                              // This WebView build reports "orientation: landscape" to CSS
                              // media queries even in portrait (a device/WebView bug).
                              // YouTube therefore applies
                              //   @media (max-width:930px) and (orientation:landscape)
                              // which shrinks the inline player to calc(56.25% - 96px).
                              // Force the normal 16:9 portrait height while we are really
                              // portrait and not in fullscreen.
                              function fixPlayerSize(){
                                try {
                                  var portrait = window.innerWidth < window.innerHeight;
                                  var fullscreen = !!document.fullscreenElement;
                                  var st = document.getElementById('baum-player-size-fix');
                                  if (portrait && !fullscreen) {
                                    if (!st) {
                                      st = document.createElement('style');
                                      st.id = 'baum-player-size-fix';
                                      st.textContent = '.player-container .player-size, ytm-watch .player-size { padding-bottom: 56.25% !important; }';
                                      (document.head || document.documentElement).appendChild(st);
                                    }
                                  } else if (st) {
                                    st.remove();
                                  }
                                } catch(e) {}
                              }
                              fixPlayerSize();
                              window.addEventListener('resize', fixPlayerSize);
                              document.addEventListener('fullscreenchange', fixPlayerSize);
                            })();
                        """.trimIndent()
                        view?.evaluateJavascript(js, null)
                    }
                }

                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): android.webkit.WebResourceResponse? {
                    val url = request?.url?.toString() ?: return super.shouldInterceptRequest(view, request)
                    if (httpsOnly && url.startsWith("http://")) {
                        return android.webkit.WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                    }
                    // Let WebView handle main-frame navigations natively (redirect/cookie flows are fragile when proxied).
                    if (request.isForMainFrame) return null
                    val pageHost = try { java.net.URI(currentPageUrl.get() ?: "").host?.lowercase() } catch (_: Throwable) { null }
                    val reqHost = request.url?.host?.lowercase()
                    val refHost = request.requestHeaders?.entries
                        ?.firstOrNull { it.key.equals("Referer", true) || it.key.equals("Referrer", true) }
                        ?.value?.let { try { java.net.URI(it).host?.lowercase() } catch (_: Throwable) { null } }
                    fun sameSite(a: String?, b: String?): Boolean {
                        if (a.isNullOrBlank() || b.isNullOrBlank()) return false
                        return a == b || a.endsWith(".$b") || b.endsWith(".$a")
                    }
                    val isFirstParty = sameSite(reqHost, pageHost) || sameSite(reqHost, refHost)
                    if (!isFirstParty && adBlocker?.shouldBlock(url) == true) {
                        android.util.Log.d("baumTV", "blocked: $url")
                        return android.webkit.WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                    }
                    val client = okHttpClientProvider?.invoke() ?: return super.shouldInterceptRequest(view, request)
                    val scheme = request.url?.scheme?.lowercase() ?: return null
                    if (scheme != "http" && scheme != "https") return null
                    val method = request.method?.uppercase() ?: "GET"
                    if (method != "GET" && method != "HEAD") return null
                    // Don't proxy media/range requests; let WebView handle them directly.
                    val host = request.url?.host?.lowercase() ?: ""
                    val hasRange = request.requestHeaders?.keys?.any { it.equals("Range", true) } == true
                    val path = request.url?.encodedPath?.lowercase() ?: ""
                    val isMediaHost = host.contains("googlevideo.com") || host.contains("youtube.com") ||
                        host.contains("ytimg.com") || host.contains("ggpht.com") ||
                        host.contains("gstatic.com") || host.contains("googleapis.com") ||
                        host.contains("youtube-nocookie.com") || host.contains("googleusercontent.com")
                    val isMedia = hasRange || isMediaHost || path.endsWith(".mp4") || path.endsWith(".webm") || path.endsWith(".m3u8") || path.endsWith(".ts") || path.endsWith(".mpd")
                    if (isMedia) return null
                    return try {
                        val reqBuilder = okhttp3.Request.Builder().url(url).method(method, null)
                        // copy headers
                        request.requestHeaders?.forEach { (k, v) ->
                            val lk = k.lowercase()
                            if (lk != "host" && lk != "content-length" && lk != "x-requested-with") reqBuilder.header(k, v)
                        }
                        // attach cookies from WebView cookie store
                        val cookies = CookieManager.getInstance().getCookie(url)
                        if (!cookies.isNullOrBlank()) reqBuilder.header("Cookie", cookies)
                        if (request.requestHeaders?.keys?.none { it.equals("DNT", true) } != false) {
                            reqBuilder.header("DNT", "1")
                        }
                        val resp = client.newCall(reqBuilder.build()).execute()
                        val contentType = resp.header("Content-Type") ?: "application/octet-stream"
                        val mime = contentType.substringBefore(";").trim().ifBlank { "application/octet-stream" }
                        val encoding = contentType.substringAfter("charset=", "").substringBefore(";").trim().ifBlank { "utf-8" }
                        val headers = resp.headers.toMultimap().mapValues { it.value.joinToString(",") }
                            .toMutableMap()
                        // OkHttp transparently decompresses body; remove hop-by-hop/length/encoding headers
                        // to avoid WebView truncation or hanging on mismatched lengths.
                        listOf(
                            "content-encoding", "transfer-encoding", "connection", "content-length",
                            "x-frame-options"
                        ).forEach { headers.remove(it) }
                        val respCookies = resp.headers("Set-Cookie")
                        if (respCookies.isNotEmpty()) {
                            val cm = CookieManager.getInstance()
                            respCookies.forEach { cm.setCookie(url, it) }
                            cm.flush()
                        }
                        headers.remove("set-cookie")
                        val bodyStream = resp.body?.byteStream() ?: java.io.ByteArrayInputStream(ByteArray(0))
                        android.webkit.WebResourceResponse(mime, encoding, resp.code, resp.message.ifBlank { "OK" }, headers, bodyStream)
                    } catch (t: Throwable) {
                        android.util.Log.d("baumTV", "intercept-err: $url :: ${t.javaClass.simpleName}: ${t.message}")
                        null
                    }
                }
            }
            webChromeClient = object : WebChromeClient() {
                private var customView: View? = null
                private var customCallback: CustomViewCallback? = null

                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?
                ): Boolean {
                    // Block JavaScript popups/popunders. Video hosts (VOE etc.) use
                    // window.open() for ads; allowing a new window here would either
                    // replace the player (single-window mode) or open ad tabs.
                    android.util.Log.d("baumTV", "blocked-popup: gesture=$isUserGesture")
                    return false
                }

                override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: android.webkit.GeolocationPermissions.Callback?) {
                    callback?.invoke(origin, false, false)
                }

                override fun onPermissionRequest(request: android.webkit.PermissionRequest?) {
                    request?.deny()
                }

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

private val proxyExecutor by lazy { java.util.concurrent.Executors.newSingleThreadExecutor() }

/**
 * Returns a harmless fake window so popunder scripts believe they opened an ad tab.
 * Setting location/document/window properties on the stub is a no-op, which keeps the
 * current page (and its video player) alive.
 */
private val NEW_WINDOW_BLOCKER_JS = """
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
