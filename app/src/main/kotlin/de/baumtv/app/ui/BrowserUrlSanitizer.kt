package de.baumtv.app.ui

import android.webkit.WebView
import java.net.URL

/**
 * Single seam for URL handling of WebView loads.
 *
 * Every load path (address bar, initial load, redirect-clean reload)
 * normalizes the URL and strips tracking parameters through this seam,
 * and initial/manual loads carry the DNT headers.
 */
object BrowserUrlSanitizer {
    fun normalize(input: String): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return trimmed
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        return "https://$trimmed"
    }

    fun cleanTrackingParams(url: String): String {
        return try {
            val u = URL(url)
            val q = u.query ?: return url
            val params = q.split("&").filter { p ->
                val name = p.substringBefore("=").lowercase()
                !(name.startsWith("utm_") || name == "fbclid" || name == "gclid" || name == "yclid" ||
                    name == "mc_cid" || name == "mc_eid" || name == "igshid" || name == "vero_id" ||
                    name == "ref_src" || name == "_hsenc" || name == "_hsmi" || name == "mkt_tok" ||
                    name.startsWith("trk") || name == "spm")
            }
            val newQuery = params.joinToString("&").ifEmpty { null }
            val base = url.substringBefore("?")
            val frag = if (u.ref != null) "#${u.ref}" else ""
            if (newQuery == null) base + frag else "$base?$newQuery$frag"
        } catch (_: Throwable) {
            url
        }
    }

    fun sanitize(url: String): String = cleanTrackingParams(normalize(url))

    fun upgradeHttpToHttps(url: String): String =
        if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url

    /**
     * Loads [url]. When [withDntFlags] is true the load carries the
     * DNT headers (initial/manual loads); redirect-clean reloads do not.
     */
    fun loadUrl(view: WebView, url: String, withDntFlags: Boolean): Boolean {
        val headers = if (withDntFlags) mapOf("DNT" to "1", "X-Do-Not-Track" to "1") else emptyMap()
        view.loadUrl(url, headers)
        return true
    }
}
