package com.nephclick.eyefield.utils

/**
 * Saved copies of server data, so screens keep showing the last data they had when the phone is
 * offline. Android plugs in a file-based [Backend] (large lists don't belong in key-value
 * settings); elsewhere it falls back to [PersistentCache].
 */
object OfflineStore {
    interface Backend {
        fun write(key: String, value: String)
        fun read(key: String): String?
        fun clear()
    }

    var backend: Backend? = null

    fun write(key: String, value: String) {
        try {
            backend?.write(key, value) ?: PersistentCache.saveString("offline_$key", value)
        } catch (e: Throwable) {
            println("OfflineStore write failed for $key: ${e.message}")
        }
    }

    fun read(key: String): String? = try {
        backend?.read(key) ?: PersistentCache.getString("offline_$key")
    } catch (e: Throwable) {
        null
    }

    /** On sign-out: the next account on this phone must not see the previous account's data. */
    fun clear() {
        try { backend?.clear() } catch (_: Throwable) {}
    }
}
