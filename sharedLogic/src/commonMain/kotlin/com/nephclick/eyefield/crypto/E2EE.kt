package com.nephclick.eyefield.crypto

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.BinarySize.Companion.bits
import dev.whyoleg.cryptography.algorithms.AES
import dev.whyoleg.cryptography.algorithms.EC
import dev.whyoleg.cryptography.algorithms.ECDH
import dev.whyoleg.cryptography.algorithms.HKDF
import dev.whyoleg.cryptography.algorithms.SHA256
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * End-to-end encryption for 1:1 chat messages (mobile apps only).
 *
 * Each device has a P-256 key pair. The private key never leaves the device ([E2EKeyStore]); the public
 * key is published in `profiles.e2e_public_key`. A message key is derived with ECDH + HKDF-SHA256 from
 * the sender's and recipient's keys, and the text is sealed with AES-256-GCM. The room and sender are
 * bound as associated data, so a ciphertext can't be moved to another chat or attributed to someone else.
 *
 * Wire format stored in the database (no plaintext):
 *   e2e1.<sender public key>.<recipient public key>.<iv | ciphertext | tag>   (each part Base64)
 * Both public keys are included so either side can decrypt even after the other installs on a new phone.
 */
@OptIn(ExperimentalEncodingApi::class)
object E2EE {
    const val PREFIX = "e2e1."
    private const val INFO = "eyefield-e2e-v1"

    private val provider by lazy { CryptographyProvider.Default }
    private val ecdh by lazy { provider.get(ECDH) }
    private val aesGcm by lazy { provider.get(AES.GCM) }
    private val hkdf by lazy { provider.get(HKDF) }

    private class DeviceKey(val userId: String, val privateKey: ECDH.PrivateKey, val publicRaw: ByteArray, val isNew: Boolean)

    /** Where the device key pair is kept. Replaced with an in-memory store in unit tests. */
    internal interface KeyStorage {
        fun save(alias: String, value: ByteArray)
        fun load(alias: String): ByteArray?
    }
    internal var keyStorage: KeyStorage = object : KeyStorage {
        override fun save(alias: String, value: ByteArray) = E2EKeyStore.save(alias, value)
        override fun load(alias: String): ByteArray? = E2EKeyStore.load(alias)
    }

    private val mutex = Mutex()
    private var deviceKey: DeviceKey? = null

    fun isEncrypted(value: String?): Boolean = value?.startsWith(PREFIX) == true

    private fun privAlias(userId: String) = "e2e_priv_$userId"
    private fun pubAlias(userId: String) = "e2e_pub_$userId"

    /** Loads this device's key pair for [userId], creating (and storing) one on first use. */
    private suspend fun deviceKey(userId: String): DeviceKey = mutex.withLock {
        deviceKey?.takeIf { it.userId == userId }?.let { return it }
        val storedPriv = keyStorage.load(privAlias(userId))
        val storedPub = keyStorage.load(pubAlias(userId))
        val key = if (storedPriv != null && storedPub != null) {
            try {
                DeviceKey(
                    userId,
                    ecdh.privateKeyDecoder(EC.Curve.P256).decodeFromByteArray(EC.PrivateKey.Format.DER, storedPriv),
                    storedPub,
                    isNew = false
                )
            } catch (_: Exception) { null }
        } else null
        val result = key ?: run {
            val pair = ecdh.keyPairGenerator(EC.Curve.P256).generateKey()
            val privDer = pair.privateKey.encodeToByteArray(EC.PrivateKey.Format.DER)
            val pubRaw = pair.publicKey.encodeToByteArray(EC.PublicKey.Format.RAW)
            keyStorage.save(privAlias(userId), privDer)
            keyStorage.save(pubAlias(userId), pubRaw)
            DeviceKey(userId, pair.privateKey, pubRaw, isNew = true)
        }
        deviceKey = result
        result
    }

    /** This device's public key (Base64) and whether it was just created and still needs publishing. */
    suspend fun myPublicKey(userId: String): Pair<String, Boolean> {
        val key = deviceKey(userId)
        return Base64.encode(key.publicRaw) to key.isNew
    }

    private suspend fun messageKey(privateKey: ECDH.PrivateKey, otherPublicRaw: ByteArray, pubA: ByteArray, pubB: ByteArray): AES.GCM.Key {
        val otherPublic = ecdh.publicKeyDecoder(EC.Curve.P256).decodeFromByteArray(EC.PublicKey.Format.RAW, otherPublicRaw)
        val shared = privateKey.sharedSecretGenerator().generateSharedSecretToByteArray(otherPublic)
        // Order-independent context so sender and recipient derive the same key
        val (first, second) = if (Base64.encode(pubA) <= Base64.encode(pubB)) pubA to pubB else pubB to pubA
        val keyBytes = hkdf.secretDerivation(SHA256, 256.bits, salt = null, info = INFO.encodeToByteArray() + first + second)
            .deriveSecretToByteArray(shared)
        return aesGcm.keyDecoder().decodeFromByteArray(AES.Key.Format.RAW, keyBytes)
    }

    private fun associatedData(roomId: String, senderId: String) = "$INFO|$roomId|$senderId".encodeToByteArray()

    /** Encrypts [plaintext] from [senderId] to the holder of [recipientPublicKeyB64]. */
    suspend fun encrypt(
        plaintext: String,
        senderId: String,
        roomId: String,
        recipientPublicKeyB64: String,
        aadSender: String = senderId
    ): String {
        val me = deviceKey(senderId)
        val recipientRaw = Base64.decode(recipientPublicKeyB64)
        val key = messageKey(me.privateKey, recipientRaw, me.publicRaw, recipientRaw)
        val sealed = key.cipher().encrypt(plaintext.encodeToByteArray(), associatedData(roomId, aadSender))
        return PREFIX + listOf(me.publicRaw, recipientRaw, sealed).joinToString(".") { Base64.encode(it) }
    }

    /**
     * Decrypts a stored payload. Returns null if it wasn't encrypted for this device
     * (e.g. sent to a previous phone) or has been tampered with.
     */
    suspend fun decrypt(payload: String, roomId: String, senderId: String, myUserId: String): String? {
        if (!isEncrypted(payload)) return payload
        return try {
            val parts = payload.removePrefix(PREFIX).split(".")
            if (parts.size != 3) return null
            val senderPub = Base64.decode(parts[0])
            val recipientPub = Base64.decode(parts[1])
            val sealed = Base64.decode(parts[2])
            val me = deviceKey(myUserId)
            val otherPub = when {
                me.publicRaw.contentEquals(senderPub) -> recipientPub
                me.publicRaw.contentEquals(recipientPub) -> senderPub
                else -> return null // encrypted for another device's key
            }
            val key = messageKey(me.privateKey, otherPub, senderPub, recipientPub)
            key.cipher().decrypt(sealed, associatedData(roomId, senderId)).decodeToString()
        } catch (_: Exception) {
            null
        }
    }
}
