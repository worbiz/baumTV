package de.baumtv.app.data.vault

import android.content.Context
import de.baumtv.app.crypto.PgpCryptoService
import de.baumtv.app.crypto.PgpKey
import de.baumtv.app.data.settings.PersistedSettings
import de.baumtv.app.data.settings.SettingsRepository
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class VaultData(
    val settings: PersistedSettings? = null,
    val history: List<String> = emptyList(),
)

class VaultRepository(
    private val context: Context,
    private val settings: SettingsRepository,
) {
    private val pgp = PgpCryptoService()
    private val vaultFile = File(context.filesDir, "vault.pgp")
    private val json = Json { ignoreUnknownKeys = true }

    fun encryptAndStore(data: VaultData) {
        val s = settings.settings.value
        if (s.armoredPublicKey.isBlank()) return
        val bytes = json.encodeToString(VaultData.serializer(), data).toByteArray(Charsets.UTF_8)
        val enc = pgp.encrypt(bytes, s.armoredPublicKey)
        vaultFile.writeBytes(enc)
    }

    fun load(): VaultData? {
        val s = settings.settings.value
        if (!vaultFile.exists() || s.armoredPrivateKey.isBlank()) return null
        return try {
            val dec = pgp.decrypt(vaultFile.readBytes(), s.armoredPrivateKey, s.passphrase)
            json.decodeFromString(VaultData.serializer(), dec.toString(Charsets.UTF_8))
        } catch (_: Throwable) {
            null
        }
    }

    fun generateKey(level: de.baumtv.app.data.settings.SecurityLevel, algo: de.baumtv.app.data.settings.KeyAlgorithm) {
        val s = settings.settings.value
        val key = when (algo) {
            de.baumtv.app.data.settings.KeyAlgorithm.RSA -> {
                val size = when (level) {
                    de.baumtv.app.data.settings.SecurityLevel.L80 -> 1024
                    de.baumtv.app.data.settings.SecurityLevel.L112 -> 2048
                    de.baumtv.app.data.settings.SecurityLevel.L128 -> 3072
                    de.baumtv.app.data.settings.SecurityLevel.L192 -> 7680
                    de.baumtv.app.data.settings.SecurityLevel.L256 -> 15360
                }
                pgp.generateRsa("baumTV", size, s.passphrase)
            }
            de.baumtv.app.data.settings.KeyAlgorithm.ECDH -> {
                val curve = when (level) {
                    de.baumtv.app.data.settings.SecurityLevel.L80,
                    de.baumtv.app.data.settings.SecurityLevel.L112,
                    de.baumtv.app.data.settings.SecurityLevel.L128 -> org.pgpainless.key.generation.type.ecc.EllipticCurve._P256
                    de.baumtv.app.data.settings.SecurityLevel.L192 -> org.pgpainless.key.generation.type.ecc.EllipticCurve._P384
                    de.baumtv.app.data.settings.SecurityLevel.L256 -> org.pgpainless.key.generation.type.ecc.EllipticCurve._P521
                }
                pgp.generateEcdh("baumTV", curve, s.passphrase)
            }
        }
        settings.setKey(key.fingerprint, key.armoredPublicKey, key.armoredPrivateKey)
    }
}
