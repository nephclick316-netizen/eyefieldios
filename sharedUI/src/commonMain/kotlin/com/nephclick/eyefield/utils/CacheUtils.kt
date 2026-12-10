package com.nephclick.eyefield.utils

expect fun getAppCacheDir(): String

expect fun saveTempPreviewFile(bytes: ByteArray, extension: String): String?
