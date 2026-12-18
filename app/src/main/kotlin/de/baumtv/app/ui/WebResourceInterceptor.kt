package de.baumtv.app.ui

import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse

/**
 * Subresource request interception: cross-site requests are checked against
 * the adblock policy; first-party GET/HEAD subresources are proxied through
 * the OkHttp client (proxy/DNS override). Media/range requests stay native.
 */
class WebResourceInterceptor(
    private val adBlocker: de.baumtv.app.adblock.AdBlocker?,
    private val okHttpClientProvider: (() -> okhttp3.OkHttpClient)?,
    private val httpsOnly: Boolean,
    private val currentPageUrl: java.util.concurrent.atomic.AtomicReference<String?>,
) {
    fun intercept(request: WebResourceRequest?): WebResourceResponse? {
        val url = request?.url?.toString() ?: return null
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
        val client = okHttpClientProvider?.invoke() ?: return null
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
            // OkHttp transparently decompresses body; remove hop-by-head/length/encoding headers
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
