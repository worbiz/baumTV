package de.baumtv.app.data.settings

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties

import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class ThemeMode { SYSTEM, LIGHT, DARK, NEON }
enum class ProxyType { NONE, HTTP, HTTPS, SOCKS4, SOCKS5 }
enum class DnsProvider { SYSTEM, QUAD9, MULLVAD, ADGUARD, DIGITALCOURAGE }
enum class SecurityLevel { L80, L112, L128, L192, L256 }
enum class KeyAlgorithm { RSA, ECDH }

data class ProxySettings(
    val type: ProxyType = ProxyType.NONE,
    val host: String = "",
    val port: Int = 8080,
)

@Serializable
data class PersistedSettings(
    val theme: String = "SYSTEM",
    val proxyType: String = "NONE",
    val proxyHost: String = "",
    val proxyPort: Int = 8080,
    val dns: String = "SYSTEM",
    val securityLevel: String = "L128",
    val algorithm: String = "RSA",
    val passphrase: String = "baumTV",
    val keyFingerprint: String = "",
    val armoredPrivateKey: String = "",
    val armoredPublicKey: String = "",
    val appLockEnabled: Boolean = false,
    val httpsOnly: Boolean = true,
    val adBlockEnabled: Boolean = true,
)

// Single parsing seam for PersistedSettings (enum fields are stored as strings).
fun PersistedSettings.proxyTypeOrDefault(): ProxyType =
    runCatching { ProxyType.valueOf(proxyType) }.getOrDefault(ProxyType.NONE)

fun PersistedSettings.dnsOrDefault(): DnsProvider =
    runCatching { DnsProvider.valueOf(dns) }.getOrDefault(DnsProvider.SYSTEM)

fun PersistedSettings.securityLevelOrDefault(): SecurityLevel =
    runCatching { SecurityLevel.valueOf(securityLevel) }.getOrDefault(SecurityLevel.L128)

fun PersistedSettings.algorithmOrDefault(): KeyAlgorithm =
    runCatching { KeyAlgorithm.valueOf(algorithm) }.getOrDefault(KeyAlgorithm.RSA)

class SettingsRepository(private val context: Context) {
    private val file = File(context.filesDir, "settings.enc")
    private val legacyFile = File(context.filesDir, "settings.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<PersistedSettings> = _settings

    private fun load(): PersistedSettings {
        // Legacy plaintext migration
        try {
            if (legacyFile.exists()) {
                val parsed = json.decodeFromString(PersistedSettings.serializer(), legacyFile.readText())
                legacyFile.delete()
                persist(parsed)
                return parsed
            }
        } catch (_: Throwable) {}
        return try {
            if (!file.exists()) PersistedSettings()
            else {
                val bytes = file.readBytes()
                val plain = decrypt(bytes)
                json.decodeFromString(PersistedSettings.serializer(), plain.toString(Charsets.UTF_8))
            }
        } catch (_: Throwable) {
            PersistedSettings()
        }
    }

    private fun persist(s: PersistedSettings) {
        try {
            file.parentFile?.mkdirs()
            val data = json.encodeToString(PersistedSettings.serializer(), s).toByteArray(Charsets.UTF_8)
            file.writeBytes(encrypt(data))
        } catch (_: Throwable) {}
    }

    fun update(transform: (PersistedSettings) -> PersistedSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        persist(next)
    }

    fun setTheme(mode: ThemeMode) = update { it.copy(theme = mode.name) }
    fun setProxy(p: ProxySettings) = update { it.copy(proxyType = p.type.name, proxyHost = p.host, proxyPort = p.port) }
    fun setDns(d: DnsProvider) = update { it.copy(dns = d.name) }
    fun setSecurityLevel(s: SecurityLevel) = update { it.copy(securityLevel = s.name) }
    fun setAlgorithm(a: KeyAlgorithm) = update { it.copy(algorithm = a.name) }
    fun setPassphrase(p: String) = update { it.copy(passphrase = p) }
    fun setKey(fingerprint: String, pub: String, priv: String) = update {
        it.copy(keyFingerprint = fingerprint, armoredPublicKey = pub, armoredPrivateKey = priv)
    }
    fun setAppLock(enabled: Boolean) = update { it.copy(appLockEnabled = enabled) }
    fun setHttpsOnly(enabled: Boolean) = update { it.copy(httpsOnly = enabled) }
    fun setAdBlockEnabled(enabled: Boolean) = update { it.copy(adBlockEnabled = enabled) }

    // --- Keystore-backed AES-GCM ---
    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    private fun encrypt(plain: ByteArray): ByteArray {
        val key = getOrCreateKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val nonce = cipher.iv
        val ct = cipher.doFinal(plain)
        return nonce + ct
    }

    private fun decrypt(blob: ByteArray): ByteArray {
        require(blob.size > 12)
        val key = getOrCreateKey()
        val nonce = blob.copyOfRange(0, 12)
        val ct = blob.copyOfRange(12, blob.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, nonce))
        return cipher.doFinal(ct)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "baumtv.settings.v1"
    }
}
