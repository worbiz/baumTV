package de.baumtv.app

import android.content.Context
import de.baumtv.app.adblock.AdBlocker
import de.baumtv.app.data.settings.SettingsRepository
import de.baumtv.app.data.vault.VaultRepository

class AppContainer(context: Context) {
    val settings = SettingsRepository(context)
    val vault = VaultRepository(context, settings)
    val adBlocker = AdBlocker(context).apply { loadFromDisk() }
}
