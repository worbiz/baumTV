package de.baumtv.app.ui

import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * WebViewClient for the BaumTV WebView: navigation policy (intent/market,
 * HTTPS-only upgrade, tracking-param cleaning, main-frame adblock),
 * page lifecycle hooks and subresource interception with the proxy.
 */
class WebViewNavigation(
    private val adBlocker: de.baumtv.app.adblock.AdBlocker?,
    private val okHttpClientProvider: (() -> okhttp3.OkHttpClient)?,
    private val httpsOnly: Boolean,
    private val currentPageUrl: java.util.concurrent.atomic.AtomicReference<String?>,
    private val onUrlChanged: (String) -> Unit,
) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        val url = request?.url?.toString() ?: return false
        val lower = url.lowercase()
        if (lower.startsWith("intent:") || lower.startsWith("vnd.youtube:") || lower.startsWith("market:")) {
            return true
        }
        if (httpsOnly && url.startsWith("http://")) {
            val upgraded = BrowserUrlSanitizer.upgradeHttpToHttps(url)
            view?.let { BrowserUrlSanitizer.loadUrl(it, upgraded, false) }
            return true
        }
        val cleaned = BrowserUrlSanitizer.cleanTrackingParams(url)
        if (cleaned != url) {
            view?.let { BrowserUrlSanitizer.loadUrl(it, cleaned, false) }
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

    private val webResourceInterceptor = WebResourceInterceptor(adBlocker, okHttpClientProvider, httpsOnly, currentPageUrl)

    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): android.webkit.WebResourceResponse? {
        if (request == null) return null
        return webResourceInterceptor.intercept(request)
    }
}
