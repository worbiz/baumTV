package de.baumtv.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.baumtv.app.data.settings.DnsProvider
import de.baumtv.app.data.settings.algorithmOrDefault
import de.baumtv.app.data.settings.dnsOrDefault
import de.baumtv.app.data.settings.securityLevelOrDefault
import de.baumtv.app.data.settings.proxyTypeOrDefault
import de.baumtv.app.data.settings.KeyAlgorithm
import de.baumtv.app.data.settings.PersistedSettings
import de.baumtv.app.data.settings.ProxyType
import de.baumtv.app.data.settings.SecurityLevel
import de.baumtv.app.data.settings.ThemeMode

@Composable
fun SettingsScreen(
    settings: PersistedSettings,
    adBlockRuleCount: Int = 0,
    adBlockUpdating: Boolean = false,
    onThemeChange: (ThemeMode) -> Unit,
    onProxyChange: (ProxyType, String, Int) -> Unit,
    onDnsChange: (DnsProvider) -> Unit,
    onSecurityLevelChange: (SecurityLevel) -> Unit,
    onAlgorithmChange: (KeyAlgorithm) -> Unit,
    onPassphraseChange: (String) -> Unit,
    onGenerateKey: () -> Unit,
    onAppLockChange: (Boolean) -> Unit,
    onHttpsOnlyChange: (Boolean) -> Unit,
    onAdBlockEnabledChange: (Boolean) -> Unit,
    onAdBlockUpdate: () -> Unit,
    onBack: () -> Unit,
) {
    // Stateless: the settings flow is the single source of truth.
    val proxyType = settings.proxyTypeOrDefault()
    val host = settings.proxyHost
    val port = settings.proxyPort
    val dns = settings.dnsOrDefault()
    val level = settings.securityLevelOrDefault()
    val algo = settings.algorithmOrDefault()
    val pass = settings.passphrase

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .padding(bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack) { Text("Zurück") }

        Text("Design")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { m ->
                Button(onClick = { onThemeChange(m) }) { Text(m.name) }
            }
        }

        Text("Proxy")
        DropdownSelector("Typ", ProxyType.entries.map { it.name }, proxyType.name) { selected ->
            onProxyChange(ProxyType.valueOf(selected), host, port)
        }
        OutlinedTextField(value = host, onValueChange = { onProxyChange(proxyType, it, port) }, label = { Text("Host") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = port.toString(), onValueChange = { onProxyChange(proxyType, host, it.toIntOrNull() ?: port) }, label = { Text("Port") }, modifier = Modifier.fillMaxWidth())

        Text("DNS")
        DropdownSelector("Server", DnsProvider.entries.map { it.name }, dns.name) { selected ->
            onDnsChange(DnsProvider.valueOf(selected))
        }

        Text("OpenPGP-Vault")
        OutlinedTextField(value = pass, onValueChange = { onPassphraseChange(it) }, label = { Text("Passphrase") }, modifier = Modifier.fillMaxWidth())
        DropdownSelector("Sicherheitsniveau", SecurityLevel.entries.map { it.name }, level.name) { selected ->
            onSecurityLevelChange(SecurityLevel.valueOf(selected))
        }
        DropdownSelector("Algorithmus", KeyAlgorithm.entries.map { it.name }, algo.name) { selected ->
            onAlgorithmChange(KeyAlgorithm.valueOf(selected))
        }
        Button(onClick = onGenerateKey) { Text("Schlüssel generieren") }
        if (settings.keyFingerprint.isNotBlank()) {
            Text("Fingerabdruck: ${settings.keyFingerprint}")
        } else {
            Text("Noch kein Schlüssel vorhanden")
        }

        Text("App-Sperre")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(checked = settings.appLockEnabled, onCheckedChange = { onAppLockChange(it) })
            Text(if (settings.appLockEnabled) "Aktiviert" else "Deaktiviert")
        }

        Text("Adblock / Datenschutz")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(checked = settings.adBlockEnabled, onCheckedChange = { onAdBlockEnabledChange(it) })
            Text(if (settings.adBlockEnabled) "Adblock: an" else "Adblock: aus")
        }
        Text("Regeln aktiv: $adBlockRuleCount (uBlock-Origin-Listen)")
        Text("DNS aktiv: ${dns.name}")
        Text("Hinweis: DNS-Override gilt für GET/HEAD-Requests (WebView-Limit).")
        Button(onClick = onAdBlockUpdate, enabled = !adBlockUpdating) { Text(if (adBlockUpdating) "Update läuft..." else "Adblock-Update (alle Listen)") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(checked = settings.httpsOnly, onCheckedChange = { onHttpsOnlyChange(it) })
            Text(if (settings.httpsOnly) "Nur HTTPS: an" else "Nur HTTPS: aus")
        }
        Text("Do Not Track: an")
        Text("Tracking-Parameter werden entfernt, Tracker/Ads blockiert.")
        Text("Kamera/Mikrofon/Standort: blockiert.")
        Text("Cookies/Cache/Verlauf: werden beim Schließen gelöscht.")
    }
}

@Composable
private fun DropdownSelector(label: String, items: List<String>, selected: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label)
        TextButton(onClick = { expanded = true }) { Text(selected) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            items.forEach { item ->
                DropdownMenuItem(text = { Text(item) }, onClick = { onSelect(item); expanded = false })
            }
        }
    }
}
