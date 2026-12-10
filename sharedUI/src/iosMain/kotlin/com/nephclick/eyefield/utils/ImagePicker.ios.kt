@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.nephclick.eyefield.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.cinterop.useContents
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionRecordPermissionGranted
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.CoreGraphics.CGImageCreateWithImageInRect
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreImage.CIContext
import platform.CoreImage.CIFilter
import platform.CoreImage.CIImage
import platform.CoreImage.CIVector
import platform.CoreImage.createCGImage
import platform.CoreImage.filterWithName
import platform.CoreLocation.CLGeocoder
import platform.CoreLocation.CLLocation
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.CLPlacemark
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.CoreLocation.kCLAuthorizationStatusNotDetermined
import platform.CoreLocation.kCLLocationAccuracyBest
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.dataWithContentsOfURL
import platform.Foundation.setValue
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIDocumentInteractionController
import platform.UIKit.UIDocumentInteractionControllerDelegateProtocol
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIGraphicsBeginImageContextWithOptions
import platform.UIKit.UIGraphicsEndImageContext
import platform.UIKit.UIGraphicsGetImageFromCurrentImageContext
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerMediaURL
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UIImagePickerControllerQualityTypeMedium
import platform.UIKit.UIImagePickerControllerSourceType
import platform.UIKit.UINavigationControllerDelegateProtocol
import platform.UIKit.UIViewController
import platform.UniformTypeIdentifiers.UTTypeAudio
import platform.UniformTypeIdentifiers.UTTypeContent
import platform.UniformTypeIdentifiers.UTTypeData
import platform.UniformTypeIdentifiers.UTTypeImage
import platform.UniformTypeIdentifiers.UTTypeItem
import platform.UniformTypeIdentifiers.UTTypeMovie
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.math.PI
import kotlin.math.min

// Retain active Objective-C delegates until presentation completes (delegates are weak in UIKit/CoreLocation).
private var retainedPickerDelegate: Any? = null
private var retainedLocationManager: CLLocationManager? = null
private var retainedLocationDelegate: Any? = null
private var retainedDocController: UIDocumentInteractionController? = null

private fun requestCameraPermission(onResult: (Boolean) -> Unit) {
    when (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)) {
        AVAuthorizationStatusAuthorized -> onResult(true)
        AVAuthorizationStatusNotDetermined -> {
            AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
                dispatch_async(dispatch_get_main_queue()) { onResult(granted) }
            }
        }
        else -> onResult(false)
    }
}

@Composable
actual fun rememberCameraLauncher(onImagePicked: (ByteArray?) -> Unit): () -> Unit {
    val latestCallback by rememberUpdatedState(onImagePicked)
    return remember {
        {
            dispatch_async(dispatch_get_main_queue()) {
                if (!UIImagePickerController.isSourceTypeAvailable(UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera)) {
                    latestCallback(null)
                    return@dispatch_async
                }
                requestCameraPermission { granted ->
                    if (!granted) {
                        latestCallback(null)
                        return@requestCameraPermission
                    }
                    val vc = iosTopViewController()
                    if (vc == null) {
                        latestCallback(null)
                        return@requestCameraPermission
                    }
                    val picker = UIImagePickerController().apply {
                        sourceType = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera
                        mediaTypes = listOf("public.image")
                    }
                    val delegate = object : NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {
                        override fun imagePickerController(
                            picker: UIImagePickerController,
                            didFinishPickingMediaWithInfo: Map<Any?, *>
                        ) {
                            val image = didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage
                            val bytes = image?.let { UIImageJPEGRepresentation(it, 0.90)?.toIosByteArray() }
                            picker.dismissViewControllerAnimated(true) {
                                retainedPickerDelegate = null
                                latestCallback(bytes)
                            }
                        }

                        override fun imagePickerControllerDidCancel(picker: UIImagePickerController) {
                            picker.dismissViewControllerAnimated(true) {
                                retainedPickerDelegate = null
                                latestCallback(null)
                            }
                        }
                    }
                    retainedPickerDelegate = delegate
                    picker.delegate = delegate
                    vc.presentViewController(picker, animated = true, completion = null)
                }
            }
        }
    }
}

@Composable
actual fun rememberGalleryLauncher(onImagePicked: (ByteArray?) -> Unit): () -> Unit {
    val latestCallback by rememberUpdatedState(onImagePicked)
    return remember {
        {
            dispatch_async(dispatch_get_main_queue()) {
                val vc = iosTopViewController()
                if (vc == null) {
                    latestCallback(null)
                    return@dispatch_async
                }
                val config = PHPickerConfiguration().apply {
                    selectionLimit = 1
                    filter = PHPickerFilter.imagesFilter
                }
                val picker = PHPickerViewController(configuration = config)
                val delegate = object : NSObject(), PHPickerViewControllerDelegateProtocol {
                    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
                        val result = didFinishPicking.firstOrNull() as? PHPickerResult
                        picker.dismissViewControllerAnimated(true, completion = null)
                        if (result == null) {
                            retainedPickerDelegate = null
                            latestCallback(null)
                            return
                        }
                        val provider = result.itemProvider
                        val typeId = UTTypeImage.identifier
                        provider.loadDataRepresentationForTypeIdentifier(typeId) { data, _ ->
                            val bytes = data?.toIosByteArray()
                            dispatch_async(dispatch_get_main_queue()) {
                                retainedPickerDelegate = null
                                latestCallback(bytes)
                            }
                        }
                    }
                }
                retainedPickerDelegate = delegate
                picker.delegate = delegate
                vc.presentViewController(picker, animated = true, completion = null)
            }
        }
    }
}

@Composable
actual fun rememberMediaGalleryLauncher(onMediaPicked: (ByteArray?, String?) -> Unit): () -> Unit {
    val latestCallback by rememberUpdatedState(onMediaPicked)
    return remember {
        {
            dispatch_async(dispatch_get_main_queue()) {
                val vc = iosTopViewController()
                if (vc == null) {
                    latestCallback(null, null)
                    return@dispatch_async
                }
                val config = PHPickerConfiguration().apply {
                    selectionLimit = 1
                    filter = PHPickerFilter.anyFilterMatchingSubfilters(
                        listOf(PHPickerFilter.imagesFilter, PHPickerFilter.videosFilter)
                    )
                }
                val picker = PHPickerViewController(configuration = config)
                val delegate = object : NSObject(), PHPickerViewControllerDelegateProtocol {
                    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
                        val result = didFinishPicking.firstOrNull() as? PHPickerResult
                        picker.dismissViewControllerAnimated(true, completion = null)
                        if (result == null) {
                            retainedPickerDelegate = null
                            latestCallback(null, null)
                            return
                        }
                        val provider = result.itemProvider
                        if (provider.hasItemConformingToTypeIdentifier(UTTypeMovie.identifier)) {
                            provider.loadFileRepresentationForTypeIdentifier(UTTypeMovie.identifier) { url, _ ->
                                val bytes = url?.let { NSData.dataWithContentsOfURL(it)?.toIosByteArray() }
                                val ext = url?.pathExtension?.lowercase()?.ifBlank { "mp4" } ?: "mp4"
                                dispatch_async(dispatch_get_main_queue()) {
                                    retainedPickerDelegate = null
                                    latestCallback(bytes, if (bytes != null) ext else null)
                                }
                            }
                        } else {
                            provider.loadDataRepresentationForTypeIdentifier(UTTypeImage.identifier) { data, _ ->
                                val bytes = data?.toIosByteArray()
                                dispatch_async(dispatch_get_main_queue()) {
                                    retainedPickerDelegate = null
                                    latestCallback(bytes, if (bytes != null) "jpg" else null)
                                }
                            }
                        }
                    }
                }
                retainedPickerDelegate = delegate
                picker.delegate = delegate
                vc.presentViewController(picker, animated = true, completion = null)
            }
        }
    }
}

@Composable
actual fun rememberVideoCameraLauncher(onVideoPicked: (ByteArray?, String?) -> Unit): () -> Unit {
    val latestCallback by rememberUpdatedState(onVideoPicked)
    return remember {
        {
            dispatch_async(dispatch_get_main_queue()) {
                if (!UIImagePickerController.isSourceTypeAvailable(UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera)) {
                    latestCallback(null, null)
                    return@dispatch_async
                }
                requestCameraPermission { granted ->
                    if (!granted) {
                        latestCallback(null, null)
                        return@requestCameraPermission
                    }
                    val vc = iosTopViewController()
                    if (vc == null) {
                        latestCallback(null, null)
                        return@requestCameraPermission
                    }
                    val picker = UIImagePickerController().apply {
                        sourceType = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera
                        mediaTypes = listOf("public.movie")
                        videoMaximumDuration = 30.0
                        videoQuality = UIImagePickerControllerQualityTypeMedium
                    }
                    val delegate = object : NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {
                        override fun imagePickerController(
                            picker: UIImagePickerController,
                            didFinishPickingMediaWithInfo: Map<Any?, *>
                        ) {
                            val url = didFinishPickingMediaWithInfo[UIImagePickerControllerMediaURL] as? NSURL
                            val bytes = url?.let { NSData.dataWithContentsOfURL(it)?.toIosByteArray() }
                            val ext = url?.pathExtension?.lowercase()?.ifBlank { "mp4" } ?: "mp4"
                            picker.dismissViewControllerAnimated(true) {
                                retainedPickerDelegate = null
                                latestCallback(bytes, if (bytes != null) ext else null)
                            }
                        }

                        override fun imagePickerControllerDidCancel(picker: UIImagePickerController) {
                            picker.dismissViewControllerAnimated(true) {
                                retainedPickerDelegate = null
                                latestCallback(null, null)
                            }
                        }
                    }
                    retainedPickerDelegate = delegate
                    picker.delegate = delegate
                    vc.presentViewController(picker, animated = true, completion = null)
                }
            }
        }
    }
}

@Composable
actual fun rememberVideoGalleryLauncher(onVideoPicked: (ByteArray?, String?) -> Unit): () -> Unit {
    val latestCallback by rememberUpdatedState(onVideoPicked)
    return remember {
        {
            dispatch_async(dispatch_get_main_queue()) {
                val vc = iosTopViewController()
                if (vc == null) {
                    latestCallback(null, null)
                    return@dispatch_async
                }
                val config = PHPickerConfiguration().apply {
                    selectionLimit = 1
                    filter = PHPickerFilter.videosFilter
                }
                val picker = PHPickerViewController(configuration = config)
                val delegate = object : NSObject(), PHPickerViewControllerDelegateProtocol {
                    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
                        val result = didFinishPicking.firstOrNull() as? PHPickerResult
                        picker.dismissViewControllerAnimated(true, completion = null)
                        if (result == null) {
                            retainedPickerDelegate = null
                            latestCallback(null, null)
                            return
                        }
                        result.itemProvider.loadFileRepresentationForTypeIdentifier(UTTypeMovie.identifier) { url, _ ->
                            val bytes = url?.let { NSData.dataWithContentsOfURL(it)?.toIosByteArray() }
                            val ext = url?.pathExtension?.lowercase()?.ifBlank { "mp4" } ?: "mp4"
                            dispatch_async(dispatch_get_main_queue()) {
                                retainedPickerDelegate = null
                                latestCallback(bytes, if (bytes != null) ext else null)
                            }
                        }
                    }
                }
                retainedPickerDelegate = delegate
                picker.delegate = delegate
                vc.presentViewController(picker, animated = true, completion = null)
            }
        }
    }
}

@Composable
actual fun rememberDocumentPickerLauncher(onDocumentPicked: (ByteArray?, String?, String?) -> Unit): () -> Unit {
    val latestCallback by rememberUpdatedState(onDocumentPicked)
    return remember {
        {
            dispatch_async(dispatch_get_main_queue()) {
                val vc = iosTopViewController()
                if (vc == null) {
                    latestCallback(null, null, null)
                    return@dispatch_async
                }
                val picker = UIDocumentPickerViewController(
                    forOpeningContentTypes = listOf(UTTypeItem, UTTypeContent, UTTypeData),
                    asCopy = true
                )
                picker.allowsMultipleSelection = false
                val delegate = object : NSObject(), UIDocumentPickerDelegateProtocol {
                    override fun documentPicker(
                        controller: UIDocumentPickerViewController,
                        didPickDocumentsAtURLs: List<*>
                    ) {
                        val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL
                        retainedPickerDelegate = null
                        if (url == null) {
                            latestCallback(null, null, null)
                            return
                        }
                        val scoped = url.startAccessingSecurityScopedResource()
                        val bytes = try {
                            NSData.dataWithContentsOfURL(url)?.toIosByteArray()
                        } finally {
                            if (scoped) url.stopAccessingSecurityScopedResource()
                        }
                        val ext = url.pathExtension?.lowercase()?.ifBlank { "bin" } ?: "bin"
                        val mime = when (ext) {
                            "pdf" -> "application/pdf"
                            "doc" -> "application/msword"
                            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                            "xls" -> "application/vnd.ms-excel"
                            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                            "txt" -> "text/plain"
                            "png" -> "image/png"
                            "jpg", "jpeg" -> "image/jpeg"
                            "mp4" -> "video/mp4"
                            "mp3" -> "audio/mpeg"
                            else -> "application/octet-stream"
                        }
                        latestCallback(bytes, mime, ext)
                    }

                    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
                        retainedPickerDelegate = null
                        latestCallback(null, null, null)
                    }
                }
                retainedPickerDelegate = delegate
                picker.delegate = delegate
                vc.presentViewController(picker, animated = true, completion = null)
            }
        }
    }
}

@Composable
actual fun rememberAudioPickerLauncher(onAudioPicked: (ByteArray?, String?, String?) -> Unit): () -> Unit {
    val latestCallback by rememberUpdatedState(onAudioPicked)
    return remember {
        {
            dispatch_async(dispatch_get_main_queue()) {
                val vc = iosTopViewController()
                if (vc == null) {
                    latestCallback(null, null, null)
                    return@dispatch_async
                }
                val picker = UIDocumentPickerViewController(
                    forOpeningContentTypes = listOf(UTTypeAudio),
                    asCopy = true
                )
                picker.allowsMultipleSelection = false
                val delegate = object : NSObject(), UIDocumentPickerDelegateProtocol {
                    override fun documentPicker(
                        controller: UIDocumentPickerViewController,
                        didPickDocumentsAtURLs: List<*>
                    ) {
                        val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL
                        retainedPickerDelegate = null
                        if (url == null) {
                            latestCallback(null, null, null)
                            return
                        }
                        val scoped = url.startAccessingSecurityScopedResource()
                        val bytes = try {
                            NSData.dataWithContentsOfURL(url)?.toIosByteArray()
                        } finally {
                            if (scoped) url.stopAccessingSecurityScopedResource()
                        }
                        val displayName = url.lastPathComponent ?: "audio"
                        val ext = url.pathExtension?.lowercase()?.ifBlank { "m4a" } ?: "m4a"
                        latestCallback(bytes, displayName, ext)
                    }

                    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
                        retainedPickerDelegate = null
                        latestCallback(null, null, null)
                    }
                }
                retainedPickerDelegate = delegate
                picker.delegate = delegate
                vc.presentViewController(picker, animated = true, completion = null)
            }
        }
    }
}

@Composable
actual fun rememberLocationPickerLauncher(onLocationPicked: (Double?, Double?, String?) -> Unit): () -> Unit {
    val latestCallback by rememberUpdatedState(onLocationPicked)
    return remember {
        {
            dispatch_async(dispatch_get_main_queue()) {
                val manager = CLLocationManager()
                manager.desiredAccuracy = kCLLocationAccuracyBest

                var delivered = false
                fun finish(lat: Double?, lng: Double?, label: String?) {
                    if (delivered) return
                    delivered = true
                    manager.stopUpdatingLocation()
                    retainedLocationManager = null
                    retainedLocationDelegate = null
                    dispatch_async(dispatch_get_main_queue()) {
                        latestCallback(lat, lng, label)
                    }
                }

                fun deliverLocation(loc: CLLocation) {
                    val (lat, lng) = loc.coordinate.useContents { latitude to longitude }
                    CLGeocoder().reverseGeocodeLocation(loc) { placemarks, _ ->
                        val pm = placemarks?.firstOrNull() as? CLPlacemark
                        val label = listOfNotNull(pm?.thoroughfare, pm?.locality, pm?.country)
                            .joinToString(", ")
                            .ifBlank { "Shared Location" }
                        finish(lat, lng, label)
                    }
                }

                val delegate = object : NSObject(), CLLocationManagerDelegateProtocol {
                    override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
                        val loc = didUpdateLocations.lastOrNull() as? CLLocation
                        if (loc != null) deliverLocation(loc) else finish(null, null, null)
                    }

                    override fun locationManager(manager: CLLocationManager, didFailWithError: NSError) {
                        finish(null, null, null)
                    }

                    override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
                        when (manager.authorizationStatus) {
                            kCLAuthorizationStatusAuthorizedWhenInUse,
                            kCLAuthorizationStatusAuthorizedAlways -> manager.requestLocation()
                            kCLAuthorizationStatusNotDetermined -> Unit
                            else -> finish(null, null, null)
                        }
                    }
                }

                retainedLocationManager = manager
                retainedLocationDelegate = delegate
                manager.delegate = delegate

                when (manager.authorizationStatus) {
                    kCLAuthorizationStatusAuthorizedWhenInUse,
                    kCLAuthorizationStatusAuthorizedAlways -> manager.requestLocation()
                    kCLAuthorizationStatusNotDetermined -> manager.requestWhenInUseAuthorization()
                    else -> finish(null, null, null)
                }
            }
        }
    }
}

actual fun openLocationInMaps(context: Any?, lat: Double, lng: Double, label: String) {
    val encoded = label.replace(" ", "%20")
    openIosUrl("http://maps.apple.com/?ll=$lat,$lng&q=$encoded")
}

@Composable
actual fun rememberAudioPermissionLauncher(onGranted: () -> Unit, onDenied: () -> Unit): () -> Unit {
    val latestGranted by rememberUpdatedState(onGranted)
    val latestDenied by rememberUpdatedState(onDenied)
    return remember {
        {
            AVAudioSession.sharedInstance().requestRecordPermission { granted ->
                dispatch_async(dispatch_get_main_queue()) {
                    if (granted) latestGranted() else latestDenied()
                }
            }
        }
    }
}

@Composable
actual fun rememberHasAudioPermission(): Boolean {
    return remember {
        AVAudioSession.sharedInstance().recordPermission == AVAudioSessionRecordPermissionGranted
    }
}

@Composable
actual fun rememberOpenDocumentWithChooser(): (String, String) -> Unit {
    return remember {
        { url, _ ->
            dispatch_async(dispatch_get_main_queue()) {
                if (url.startsWith("/") && NSFileManager.defaultManager.fileExistsAtPath(url)) {
                    val fileUrl = NSURL.fileURLWithPath(url)
                    val controller = UIDocumentInteractionController.interactionControllerWithURL(fileUrl)
                    val delegate = object : NSObject(), UIDocumentInteractionControllerDelegateProtocol {
                        override fun documentInteractionControllerViewControllerForPreview(
                            controller: UIDocumentInteractionController
                        ): UIViewController = iosTopViewController() ?: UIViewController()
                    }
                    controller.delegate = delegate
                    retainedDocController = controller
                    if (!controller.presentPreviewAnimated(true)) {
                        val view = iosTopViewController()?.view
                        if (view != null) {
                            controller.presentOptionsMenuFromRect(view.bounds, inView = view, animated = true)
                        }
                    }
                } else {
                    openIosUrl(url)
                }
            }
        }
    }
}

actual fun compressImage(bytes: ByteArray, maxWidth: Int, maxHeight: Int, quality: Int): ByteArray {
    return try {
        val normalized = normalizeIosImage(bytes, maxOf(maxWidth, maxHeight)) ?: return bytes
        val (w, h) = normalized.size.useContents { width to height }
        val scaleW = if (w > maxWidth) maxWidth.toDouble() / w else 1.0
        val scaleH = if (h > maxHeight) maxHeight.toDouble() / h else 1.0
        val scale = min(scaleW, scaleH)
        val finalImage = if (scale < 0.999) {
            val targetW = (w * scale).coerceAtLeast(1.0)
            val targetH = (h * scale).coerceAtLeast(1.0)
            UIGraphicsBeginImageContextWithOptions(CGSizeMake(targetW, targetH), true, 1.0)
            normalized.drawInRect(CGRectMake(0.0, 0.0, targetW, targetH))
            val scaled = UIGraphicsGetImageFromCurrentImageContext()
            UIGraphicsEndImageContext()
            scaled ?: normalized
        } else {
            normalized
        }
        val q = (quality.coerceIn(1, 100)) / 100.0
        UIImageJPEGRepresentation(finalImage, q)?.toIosByteArray() ?: bytes
    } catch (_: Throwable) {
        bytes
    }
}

actual fun applyImageAdjustments(
    bytes: ByteArray,
    brightness: Float,
    contrast: Float,
    saturation: Float,
    cropAspect: Float?,
    warmth: Float,
    hue: Float,
    vignette: Float,
    skinSmooth: Float,
    presetId: String,
    cropLeft: Float,
    cropTop: Float,
    cropRight: Float,
    cropBottom: Float
): ByteArray {
    return try {
        val decoded = normalizeIosImage(bytes, 1600) ?: return bytes
        val cg = decoded.CGImage ?: return bytes
        val (w, h) = decoded.size.useContents { width to height }

        // 1. Crop (custom rect or aspect ratio)
        val hasCustomCrop = cropLeft > 0.005f || cropTop > 0.005f || cropRight < 0.995f || cropBottom < 0.995f
        val croppedCg = if (hasCustomCrop) {
            val l = (cropLeft.coerceIn(0f, 0.95f) * w).coerceIn(0.0, (w - 1.0).coerceAtLeast(0.0))
            val t = (cropTop.coerceIn(0f, 0.95f) * h).coerceIn(0.0, (h - 1.0).coerceAtLeast(0.0))
            val r = (cropRight.coerceIn(0.05f, 1f) * w).coerceIn(l + 1.0, w)
            val b = (cropBottom.coerceIn(0.05f, 1f) * h).coerceIn(t + 1.0, h)
            CGImageCreateWithImageInRect(cg, CGRectMake(l, t, (r - l).coerceAtLeast(1.0), (b - t).coerceAtLeast(1.0))) ?: cg
        } else if (cropAspect != null && cropAspect > 0f) {
            val currentAspect = (w / h).toFloat()
            val (cropW, cropH) = if (currentAspect > cropAspect) {
                (h * cropAspect).coerceAtLeast(1.0) to h
            } else {
                w to (w / cropAspect).coerceAtLeast(1.0)
            }
            val startX = ((w - cropW) / 2.0).coerceAtLeast(0.0)
            val startY = ((h - cropH) / 2.0).coerceAtLeast(0.0)
            CGImageCreateWithImageInRect(cg, CGRectMake(startX, startY, cropW, cropH)) ?: cg
        } else {
            cg
        }

        var ciImage = CIImage.imageWithCGImage(croppedCg)

        // 2. Preset filter
        when (presetId) {
            "bw_noir" -> {
                CIFilter.filterWithName("CIPhotoEffectNoir")?.apply {
                    setValue(ciImage, forKey = "inputImage")
                    outputImage?.let { ciImage = it }
                }
            }
            "rose_pink" -> {
                CIFilter.filterWithName("CIColorMatrix")?.apply {
                    setValue(ciImage, forKey = "inputImage")
                    setValue(CIVector.vectorWithX(1.12, Y = 0.06, Z = 0.0, W = 0.0), forKey = "inputRVector")
                    setValue(CIVector.vectorWithX(0.0, Y = 0.96, Z = 0.04, W = 0.0), forKey = "inputGVector")
                    setValue(CIVector.vectorWithX(0.08, Y = 0.02, Z = 1.06, W = 0.0), forKey = "inputBVector")
                    setValue(CIVector.vectorWithX(0.05, Y = 0.015, Z = 0.045, W = 0.0), forKey = "inputBiasVector")
                    outputImage?.let { ciImage = it }
                }
            }
            "skin_smooth" -> {
                CIFilter.filterWithName("CIColorControls")?.apply {
                    setValue(ciImage, forKey = "inputImage")
                    setValue(NSNumber(double = 0.04), forKey = "inputBrightness")
                    setValue(NSNumber(double = 1.03), forKey = "inputContrast")
                    outputImage?.let { ciImage = it }
                }
            }
            "golden_hour" -> {
                CIFilter.filterWithName("CITemperatureAndTint")?.apply {
                    setValue(ciImage, forKey = "inputImage")
                    setValue(CIVector.vectorWithX(7800.0, Y = 0.0), forKey = "inputNeutral")
                    setValue(CIVector.vectorWithX(6500.0, Y = 0.0), forKey = "inputTargetNeutral")
                    outputImage?.let { ciImage = it }
                }
            }
            "cinematic" -> {
                CIFilter.filterWithName("CIPhotoEffectChrome")?.apply {
                    setValue(ciImage, forKey = "inputImage")
                    outputImage?.let { ciImage = it }
                }
            }
            "vivid" -> {
                CIFilter.filterWithName("CIColorControls")?.apply {
                    setValue(ciImage, forKey = "inputImage")
                    setValue(NSNumber(double = 1.42), forKey = "inputSaturation")
                    outputImage?.let { ciImage = it }
                }
            }
            "vintage" -> {
                CIFilter.filterWithName("CIPhotoEffectInstant")?.apply {
                    setValue(ciImage, forKey = "inputImage")
                    outputImage?.let { ciImage = it }
                }
            }
            "cool_ice" -> {
                CIFilter.filterWithName("CITemperatureAndTint")?.apply {
                    setValue(ciImage, forKey = "inputImage")
                    setValue(CIVector.vectorWithX(5000.0, Y = 0.0), forKey = "inputNeutral")
                    setValue(CIVector.vectorWithX(6500.0, Y = 0.0), forKey = "inputTargetNeutral")
                    outputImage?.let { ciImage = it }
                }
            }
        }

        // 3. Color controls (saturation, brightness, contrast)
        if (saturation != 1f || brightness != 0f || contrast != 1f) {
            CIFilter.filterWithName("CIColorControls")?.apply {
                setValue(ciImage, forKey = "inputImage")
                setValue(NSNumber(float = saturation), forKey = "inputSaturation")
                setValue(NSNumber(float = brightness), forKey = "inputBrightness")
                setValue(NSNumber(float = contrast), forKey = "inputContrast")
                outputImage?.let { ciImage = it }
            }
        }

        // 4. Warmth
        if (warmth != 0f) {
            val wShift = warmth.coerceIn(-1f, 1f) * 1800.0
            CIFilter.filterWithName("CITemperatureAndTint")?.apply {
                setValue(ciImage, forKey = "inputImage")
                setValue(CIVector.vectorWithX(6500.0 + wShift, Y = 0.0), forKey = "inputNeutral")
                setValue(CIVector.vectorWithX(6500.0, Y = 0.0), forKey = "inputTargetNeutral")
                outputImage?.let { ciImage = it }
            }
        }

        // 5. Hue rotation
        if (hue != 0f) {
            val radians = (hue.toDouble() * PI) / 180.0
            CIFilter.filterWithName("CIHueAdjust")?.apply {
                setValue(ciImage, forKey = "inputImage")
                setValue(NSNumber(double = radians), forKey = "inputAngle")
                outputImage?.let { ciImage = it }
            }
        }

        // 6. Skin smooth / soft glow
        val effectiveSmooth = if (presetId == "skin_smooth") maxOf(skinSmooth, 0.45f) else skinSmooth
        if (effectiveSmooth > 0.02f) {
            CIFilter.filterWithName("CIGaussianBlur")?.apply {
                setValue(ciImage, forKey = "inputImage")
                setValue(NSNumber(double = (effectiveSmooth * 3.5).toDouble()), forKey = "inputRadius")
                val blurred = outputImage
                if (blurred != null) {
                    CIFilter.filterWithName("CISourceOverCompositing")?.apply {
                        // Blend softly via alpha
                        CIFilter.filterWithName("CIColorMatrix")?.apply {
                            setValue(blurred, forKey = "inputImage")
                            setValue(
                                CIVector.vectorWithX(0.0, Y = 0.0, Z = 0.0, W = (effectiveSmooth.coerceIn(0f, 1f) * 0.4).toDouble()),
                                forKey = "inputAVector"
                            )
                            val translucentBlur = outputImage
                            if (translucentBlur != null) {
                                val comp = CIFilter.filterWithName("CISourceOverCompositing")
                                comp?.setValue(translucentBlur, forKey = "inputImage")
                                comp?.setValue(ciImage, forKey = "inputBackgroundImage")
                                comp?.outputImage?.imageByCroppingToRect(ciImage.extent)?.let { ciImage = it }
                            }
                        }
                    }
                }
            }
        }

        // 7. Vignette
        if (vignette > 0.02f) {
            CIFilter.filterWithName("CIVignette")?.apply {
                setValue(ciImage, forKey = "inputImage")
                setValue(NSNumber(double = (vignette.coerceIn(0f, 1f) * 2.0).toDouble()), forKey = "inputIntensity")
                setValue(NSNumber(double = 1.5), forKey = "inputRadius")
                outputImage?.let { ciImage = it }
            }
        }

        val ciContext = CIContext.contextWithOptions(null)
        val outCg = ciContext.createCGImage(ciImage, fromRect = ciImage.extent) ?: return bytes
        val outUiImage = UIImage.imageWithCGImage(outCg)
        UIImageJPEGRepresentation(outUiImage, 0.88)?.toIosByteArray() ?: bytes
    } catch (_: Throwable) {
        bytes
    }
}
