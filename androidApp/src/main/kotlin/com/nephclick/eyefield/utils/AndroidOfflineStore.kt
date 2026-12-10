package com.nephclick.eyefield.utils

import android.content.Context
import java.io.File

/**
 * Saves offline copies of server data as files in the app's private storage (large lists don't
 * belong in SharedPreferences, which are loaded entirely into memory).
 */
class AndroidOfflineStore(context: Context) : OfflineStore.Backend {
    private val dir = File(context.applicationContext.filesDir, "offline_data").apply { mkdirs() }

    private fun fileFor(key: String): File {
        val safe = key.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80)
        return File(dir, "${safe}_${key.hashCode().toUInt()}.json")
    }

    override fun write(key: String, value: String) {
        val target = fileFor(key)
        val tmp = File(dir, target.name + ".tmp")
        tmp.writeText(value)
        if (!tmp.renameTo(target)) {
            target.writeText(value)
            tmp.delete()
        }
    }

    override fun read(key: String): String? = fileFor(key).takeIf { it.exists() }?.readText()

    override fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }
}
