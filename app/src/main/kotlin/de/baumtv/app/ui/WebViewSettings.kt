package de.baumtv.app.ui

import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

/**
 * Applies the BaumTV WebSettings to a WebView's settings and wires the
 * WebView cookie store (DNT/cookie handling).
 */
fun WebView.applyWebSettings() {
    val settings = settings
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
}
