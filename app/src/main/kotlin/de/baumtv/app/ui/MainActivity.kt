package de.baumtv.app.ui

import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import de.baumtv.app.BaumTvApp
import de.baumtv.app.data.settings.ThemeMode
import de.baumtv.app.data.vault.VaultData
import de.baumtv.app.ui.theme.BaumTvTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : FragmentActivity() {
    private var snowflakeWebView: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as BaumTvApp).container

        // Snowflake: load snowflake badge page in a hidden WebView to contribute as proxy.
        snowflakeWebView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            webViewClient = android.webkit.WebViewClient()
            webChromeClient = android.webkit.WebChromeClient()
            loadUrl("https://snowflake.torproject.org/embed.html")
        }

        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle()
            val adBlockRuleCount by container.adBlocker.ruleCountFlow.collectAsStateWithLifecycle()
            val adBlockUpdating by container.adBlocker.isUpdatingFlow.collectAsStateWithLifecycle()
            val scope = rememberCoroutineScope()
            var currentUrl by remember { mutableStateOf("https://www.whoer.net") }
            var history by remember { mutableStateOf(listOf<String>()) }
            var showSettings by remember { mutableStateOf(false) }
            var unlocked by remember { mutableStateOf(!settings.appLockEnabled) }
            var snowflakeUsers by remember { mutableStateOf(0) }
            var snowflakeRunning by remember { mutableStateOf(true) }

            androidx.compose.runtime.LaunchedEffect(Unit) {
                kotlinx.coroutines.withContext(Dispatchers.IO) {
                    container.adBlocker.loadFromDisk()
                    if (container.adBlocker.ruleCount == 0) {
                        container.adBlocker.updateAll()
                    }
                }
            }
            androidx.compose.runtime.LaunchedEffect(settings.adBlockEnabled) {
                container.adBlocker.enabled = settings.adBlockEnabled
            }
            androidx.compose.runtime.LaunchedEffect(snowflakeRunning) {
                while (snowflakeRunning) {
                    try {
                        snowflakeWebView?.evaluateJavascript(
                            "(function(){var t=document.body?document.body.innerText:''; var m=t.match(/(\\d+)\\s+user/); return m?m[1]:'0';})()"
                        ) { value ->
                            val n = value?.trim('"')?.toIntOrNull() ?: 0
                            if (n > 0) snowflakeUsers = n
                        }
                    } catch (_: Throwable) {}
                    delay(5000)
                }
            }

            val themeMode = runCatching { ThemeMode.valueOf(settings.theme) }.getOrDefault(ThemeMode.SYSTEM)
            val dnsClientProvider = remember(settings.dns, settings.proxyType, settings.proxyHost, settings.proxyPort) {
                val client = de.baumtv.app.net.ProxyDnsConfig.buildClient(settings)
                ; { client }
            }

            androidx.compose.runtime.LaunchedEffect(settings.proxyType, settings.proxyHost, settings.proxyPort) {
                applyProxyToWebView(this@MainActivity, settings.proxyHost, settings.proxyPort, settings.proxyType)
            }

            // App-Lock
            androidx.compose.runtime.LaunchedEffect(settings.appLockEnabled) {
                if (settings.appLockEnabled && !unlocked) {
                    val bm = BiometricManager.from(this@MainActivity)
                    if (bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS) {
                        val executor = ContextCompat.getMainExecutor(this@MainActivity)
                        val prompt = BiometricPrompt(this@MainActivity, executor, object : BiometricPrompt.AuthenticationCallback() {
                            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                                unlocked = true
                            }
                            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                                // keep locked
                            }
                        })
                        val info = BiometricPrompt.PromptInfo.Builder()
                            .setTitle("baumTV entsperren")
                            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                            .build()
                        prompt.authenticate(info)
                    } else {
                        unlocked = true
                    }
                }
            }

            if (settings.appLockEnabled && !unlocked) {
                BaumTvTheme(themeMode = themeMode) {
                    androidx.compose.foundation.layout.Box(
                        modifier = androidx.compose.ui.Modifier.fillMaxSize(),
                        contentAlignment = androidx.compose.ui.Alignment.Center,
                    ) {
                        androidx.compose.material3.Text("Gesperrt")
                    }
                }
                return@setContent
            }

            BaumTvTheme(themeMode = themeMode) {
                if (showSettings) {
                    SettingsScreen(
                        settings = settings,
                        adBlockRuleCount = adBlockRuleCount,
                        adBlockUpdating = adBlockUpdating,
                        onThemeChange = { scope.launch { container.settings.setTheme(it) } },
                        onProxyChange = { t, h, p -> scope.launch { container.settings.setProxy(de.baumtv.app.data.settings.ProxySettings(t, h, p)) } },
                        onDnsChange = { scope.launch { container.settings.setDns(it) } },
                        onSecurityLevelChange = { scope.launch { container.settings.setSecurityLevel(it) } },
                        onAlgorithmChange = { scope.launch { container.settings.setAlgorithm(it) } },
                        onPassphraseChange = { scope.launch { container.settings.setPassphrase(it) } },
                        onGenerateKey = { scope.launch(Dispatchers.IO) {
                            container.vault.generateKey(
                                runCatching { de.baumtv.app.data.settings.SecurityLevel.valueOf(settings.securityLevel) }.getOrDefault(de.baumtv.app.data.settings.SecurityLevel.L128),
                                runCatching { de.baumtv.app.data.settings.KeyAlgorithm.valueOf(settings.algorithm) }.getOrDefault(de.baumtv.app.data.settings.KeyAlgorithm.RSA)
                            )
                        } },
                        onAppLockChange = { scope.launch { container.settings.setAppLock(it) } },
                        onHttpsOnlyChange = { scope.launch { container.settings.setHttpsOnly(it) } },
                        onAdBlockEnabledChange = { scope.launch { container.settings.setAdBlockEnabled(it) } },
                        onAdBlockUpdate = { scope.launch(Dispatchers.IO) { container.adBlocker.updateAll() } },
                        onBack = { showSettings = false },
                    )
                } else {
                    BrowserScreen(
                        initialUrl = currentUrl,
                        adBlocker = container.adBlocker,
                        okHttpClientProvider = dnsClientProvider,
                        httpsOnly = settings.httpsOnly,
                        snowflakeUsers = snowflakeUsers,
                        snowflakeRunning = snowflakeRunning,
                        onUrlChanged = { u ->
                            currentUrl = u
                            if (u.isNotBlank() && (history.lastOrNull() != u)) {
                                history = (history + u).takeLast(50)
                                scope.launch(Dispatchers.IO) {
                                    kotlinx.coroutines.delay(800)
                                    container.vault.encryptAndStore(VaultData(settings, history))
                                }
                            }
                        },
                        onOpenSettings = { showSettings = true },
                    )
                }
            }
        }
    }

    override fun onStop() {
        if (isFinishing) clearBrowsingData()
        super.onStop()
    }

    override fun onDestroy() {
        clearBrowsingData()
        super.onDestroy()
    }

    private fun clearBrowsingData() {
        try {
            snowflakeWebView?.stopLoading()
            snowflakeWebView?.destroy()
            snowflakeWebView = null
        } catch (_: Throwable) {}
        try {
            val cookieManager = CookieManager.getInstance()
            cookieManager.removeAllCookies(null)
            cookieManager.flush()
            WebStorage.getInstance().deleteAllData()
        } catch (_: Throwable) {}
        try {
            val w = WebView(this)
            w.clearCache(true)
            w.clearHistory()
            w.destroy()
        } catch (_: Throwable) {}
        try { cacheDir.deleteRecursively() } catch (_: Throwable) {}
        try { File(filesDir, "webview").deleteRecursively() } catch (_: Throwable) {}
        try { File(filesDir, "app_webview").deleteRecursively() } catch (_: Throwable) {}
    }
}
