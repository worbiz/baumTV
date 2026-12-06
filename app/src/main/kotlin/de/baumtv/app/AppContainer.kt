package de.baumtv.app

import android.content.Context
import de.baumtv.app.data.settings.SettingsRepository
import de.baumtv.app.data.vault.VaultRepository
import de.baumtv.app.net.ProxyDnsConfig
import okhttp3.OkHttpClient

class AppContainer(private val context: Context) {
    val settings = SettingsRepository(context)
    val vault = VaultRepository(context, settings)
    val okHttpClient: OkHttpClient by lazy { ProxyDnsConfig.buildClient(settings) }
}
