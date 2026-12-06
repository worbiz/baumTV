package de.baumtv.app.crypto

import org.bouncycastle.openpgp.PGPSecretKeyRing
import org.bouncycastle.openpgp.api.bc.BcOpenPGPKeyGenerator
import org.pgpainless.PGPainless
import org.pgpainless.decryption_verification.ConsumerOptions
import org.pgpainless.encryption_signing.ProducerOptions
import org.pgpainless.key.generation.KeySpec
import org.pgpainless.key.generation.type.KeyType
import org.pgpainless.key.generation.type.ecc.EllipticCurve
import org.pgpainless.key.protection.SecretKeyRingProtector
import org.pgpainless.util.Passphrase
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.UUID

data class PgpKey(
    val id: String = UUID.randomUUID().toString(),
    val fingerprint: String,
    val armoredPublicKey: String,
    val armoredPrivateKey: String,
    val createdAt: Long = System.currentTimeMillis(),
)

class PgpCryptoService {
    fun generateRsa(name: String, size: Int, passphrase: String): PgpKey {
        val userId = "$name <$name>"
        val gen = BcOpenPGPKeyGenerator(4)
        val ring = gen.singletonRSAKey(size, userId).build(passphrase.toCharArray()).pgpSecretKeyRing
        return toKey(ring)
    }

    fun generateEcdh(name: String, curve: EllipticCurve, passphrase: String): PgpKey {
        val userId = "$name <$name>"
        val primarySpec = KeySpec.getBuilder(KeyType.ECDSA(curve),
            org.pgpainless.algorithm.KeyFlag.CERTIFY_OTHER,
            org.pgpainless.algorithm.KeyFlag.SIGN_DATA)
        val encSpec = KeySpec.getBuilder(KeyType.ECDH(curve),
            org.pgpainless.algorithm.KeyFlag.ENCRYPT_COMMS,
            org.pgpainless.algorithm.KeyFlag.ENCRYPT_STORAGE)
        val ring = PGPainless.buildKeyRing()
            .setPrimaryKey(primarySpec)
            .addSubkey(encSpec)
            .addUserId(userId)
            .setPassphrase(Passphrase.fromPassword(passphrase))
            .build()
            .pgpSecretKeyRing
        return toKey(ring)
    }

    private fun toKey(ring: PGPSecretKeyRing): PgpKey {
        val fingerprint = ring.publicKey.fingerprint.joinToString("") { "%02X".format(it) }
        val publicRing = PGPainless.extractCertificate(ring)
        return PgpKey(
            fingerprint = fingerprint,
            armoredPublicKey = PGPainless.asciiArmor(publicRing),
            armoredPrivateKey = PGPainless.asciiArmor(ring),
        )
    }

    fun encrypt(data: ByteArray, publicKeyArmored: String): ByteArray {
        val pubRing = PGPainless.readKeyRing().publicKeyRing(publicKeyArmored)!!
        val out = ByteArrayOutputStream()
        val enc = PGPainless.encryptAndOrSign()
            .onOutputStream(out)
            .withOptions(ProducerOptions.encrypt(org.pgpainless.encryption_signing.EncryptionOptions.get().addRecipient(pubRing)).setAsciiArmor(false))
        enc.write(data)
        enc.close()
        return out.toByteArray()
    }

    fun decrypt(data: ByteArray, privateKeyArmored: String, passphrase: String): ByteArray {
        val secRing = PGPainless.readKeyRing().secretKeyRing(privateKeyArmored)!!
        val protector = SecretKeyRingProtector.unlockAnyKeyWith(Passphrase.fromPassword(passphrase))
        val input = ByteArrayInputStream(data)
        val dec = PGPainless.decryptAndOrVerify()
            .onInputStream(input)
            .withOptions(ConsumerOptions.get().addDecryptionKey(secRing, protector))
        val out = dec.readAllBytes()
        dec.close()
        return out
    }
}
