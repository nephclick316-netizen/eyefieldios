package com.nephclick.eyefield.crypto

/**
 * Device-only secret storage for the end-to-end encryption private key.
 * Android: wrapped with a non-exportable Android Keystore key. iOS: Keychain (this device only).
 * A backup restored onto another device cannot unwrap the key, so a new key pair is created there.
 */
expect object E2EKeyStore {
    fun save(alias: String, value: ByteArray)
    fun load(alias: String): ByteArray?
    fun delete(alias: String)
}
