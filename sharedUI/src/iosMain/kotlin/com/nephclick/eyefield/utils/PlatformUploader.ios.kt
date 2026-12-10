@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nephclick.eyefield.utils

import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionTaskDelegateProtocol
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.darwin.NSObject
import kotlin.coroutines.resume

actual suspend fun platformUploadPut(
    uploadUrl: String,
    bytes: ByteArray,
    contentType: String,
    progressCallback: ((Long, Long) -> Unit)?
): Boolean = suspendCancellableCoroutine { cont ->
    val url = NSURL.URLWithString(uploadUrl)
    if (url == null) {
        cont.resume(false)
        return@suspendCancellableCoroutine
    }

    val request = NSMutableURLRequest.requestWithURL(url).apply {
        setHTTPMethod("PUT")
        setValue(contentType, forHTTPHeaderField = "Content-Type")
        setValue(bytes.size.toString(), forHTTPHeaderField = "Content-Length")
    }

    val delegate = object : NSObject(), NSURLSessionTaskDelegateProtocol {
        override fun URLSession(
            session: NSURLSession,
            task: NSURLSessionTask,
            didSendBodyData: Long,
            totalBytesSent: Long,
            totalBytesExpectedToSend: Long
        ) {
            val expected = if (totalBytesExpectedToSend > 0L) totalBytesExpectedToSend else bytes.size.toLong()
            progressCallback?.invoke(totalBytesSent, expected)
        }

        override fun URLSession(
            session: NSURLSession,
            task: NSURLSessionTask,
            didCompleteWithError: NSError?
        ) {
            val code = (task.response as? NSHTTPURLResponse)?.statusCode?.toInt() ?: -1
            session.finishTasksAndInvalidate()
            if (cont.isActive) {
                cont.resume(didCompleteWithError == null && code in 200..299)
            }
        }
    }

    val config = NSURLSessionConfiguration.defaultSessionConfiguration()
    val session = NSURLSession.sessionWithConfiguration(config, delegate = delegate, delegateQueue = null)
    val uploadTask = session.uploadTaskWithRequest(request, fromData = bytes.toIosNSData())

    cont.invokeOnCancellation {
        uploadTask.cancel()
        session.invalidateAndCancel()
    }
    uploadTask.resume()
}
