package de.baumtv.app.ui

import android.os.Bundle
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
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as BaumTvApp).container
        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle()
            val scope = rememberCoroutineScope()
            var currentUrl by remember { mutableStateOf("https://www.whoer.net") }
            var history by remember { mutableStateOf(listOf<String>()) }
            var showSettings by remember { mutableStateOf(false) }
            var unlocked by remember { mutableStateOf(!settings.appLockEnabled) }

            val themeMode = runCatching { ThemeMode.valueOf(settings.theme) }.getOrDefault(ThemeMode.SYSTEM)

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
                        onThemeChange = { scope.launch { container.settings.setTheme(it) } },
                        onProxyChange = { t, h, p -> scope.launch { container.settings.setProxy(de.baumtv.app.data.settings.ProxySettings(t, h, p)) } },
                        onDnsChange = { scope.launch { container.settings.setDns(it) } },
                        onSecurityLevelChange = { scope.launch { container.settings.setSecurityLevel(it) } },
                        onAlgorithmChange = { scope.launch { container.settings.setAlgorithm(it) } },
                        onPassphraseChange = { scope.launch { container.settings.setPassphrase(it) } },
                        onGenerateKey = { scope.launch {
                            container.vault.generateKey(
                                runCatching { de.baumtv.app.data.settings.SecurityLevel.valueOf(settings.securityLevel) }.getOrDefault(de.baumtv.app.data.settings.SecurityLevel.L128),
                                runCatching { de.baumtv.app.data.settings.KeyAlgorithm.valueOf(settings.algorithm) }.getOrDefault(de.baumtv.app.data.settings.KeyAlgorithm.RSA)
                            )
                        } },
                        onAppLockChange = { scope.launch { container.settings.setAppLock(it) } },
                        onBack = { showSettings = false },
                    )
                } else {
                    BrowserScreen(
                        initialUrl = currentUrl,
                        onUrlChanged = { u ->
                            currentUrl = u
                            if (u.isNotBlank()) {
                                history = (history + u).takeLast(50)
                                scope.launch(Dispatchers.IO) { container.vault.encryptAndStore(VaultData(settings, history)) }
                            }
                        },
                        onOpenSettings = { showSettings = true },
                    )
                }
            }
        }
    }
}
