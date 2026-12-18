package de.baumtv.app.ui

import android.app.Activity
import android.content.Context
import android.os.Message
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebChromeClient.CustomViewCallback
import android.widget.FrameLayout

/**
 * Blocks JavaScript popups/popovers and shows/hides the WebView custom view.
 * Video hosts (VOE etc.) use window.open() for ads; allowing a new window
 * here would either replace the player (single-window mode) or open ad tabs.
 */
class WebChromeHost(private val context: Context?, private val webView: android.webkit.WebView) : WebChromeClient() {
    private var customView: View? = null
    private var customCallback: CustomViewCallback? = null

    override fun onCreateWindow(
        view: android.webkit.WebView?,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message?
    ): Boolean {
        Log.d("baumTV", "blocked-popup: gesture=$isUserGesture")
        return false
    }

    override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
        callback?.invoke(origin, false, false)
    }

    override fun onPermissionRequest(request: PermissionRequest?) {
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
        webView.visibility = View.GONE
    }

    override fun onHideCustomView() {
        val activity = context as? Activity ?: return
        val decor = activity.window?.decorView as? FrameLayout ?: return
        customView?.let { decor.removeView(it) }
        customView = null
        customCallback?.onCustomViewHidden()
        customCallback = null
        webView.visibility = View.VISIBLE
    }
}
