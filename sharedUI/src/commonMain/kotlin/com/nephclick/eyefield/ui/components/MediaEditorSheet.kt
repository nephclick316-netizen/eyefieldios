package com.nephclick.eyefield.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import eyefield.sharedui.generated.resources.Res
import eyefield.sharedui.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.nephclick.eyefield.utils.applyImageAdjustments
import com.nephclick.eyefield.utils.trimVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class StudioPhotoPreset(
    val id: String,
    val label: String,
    val badgeColor: Color
)

val EyeFieldPhotoPresets = listOf(
    StudioPhotoPreset("original", "Original", Color(0xFF6B7280)),
    StudioPhotoPreset("skin_smooth", "Skin Smooth", Color(0xFFF4A261)),
    StudioPhotoPreset("rose_pink", "Rosé Pink", Color(0xFFEC4899)),
    StudioPhotoPreset("golden_hour", "Golden", Color(0xFFF59E0B)),
    StudioPhotoPreset("bw_noir", "B&W Noir", Color(0xFF1F2937)),
    StudioPhotoPreset("cinematic", "Cinematic", Color(0xFF0EA5E9)),
    StudioPhotoPreset("vivid", "Vivid Pop", Color(0xFF10B981)),
    StudioPhotoPreset("vintage", "Vintage", Color(0xFF92400E)),
    StudioPhotoPreset("cool_ice", "Cool Ice", Color(0xFF3B82F6))
)

/**
 * Reusable Pro Photo Editor for Echoes, Pulse, and Cascadea Products.
 * - Full mode (basicMode = false): Snapchat/TikTok filter presets, Brightness, Contrast,
 *   Saturation, Warmth, Hue, Skin Smooth, Vignette, Crop, Auto-Enhance & Reset.
 * - Basic mode (basicMode = true): Crop + Lighting (Brightness, Contrast, Auto-Enhance) for products.
 */
@Composable
fun ProPhotoEditorDialog(
    imageBytes: ByteArray,
    basicMode: Boolean = false,
    onDismiss: () -> Unit,
    onApply: (ByteArray) -> Unit
) {
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableStateOf(if (basicMode) 1 else 0) } // 0: Filters, 1: Adjust, 2: Crop
    var selectedPreset by remember { mutableStateOf("original") }
    var brightness by remember { mutableStateOf(0f) }       // -0.4f..0.4f
    var contrast by remember { mutableStateOf(1f) }         // 0.6f..1.6f
    var saturation by remember { mutableStateOf(1f) }       // 0f..2f
    var warmth by remember { mutableStateOf(0f) }           // -1f..1f
    var hue by remember { mutableStateOf(0f) }              // -90f..90f
    var skinSmooth by remember { mutableStateOf(0f) }       // 0f..1f
    var vignette by remember { mutableStateOf(0f) }         // 0f..1f
    var cropAspect by remember { mutableStateOf<Float?>(null) }
    var isProcessing by remember { mutableStateOf(false) }

    // Pinch-to-zoom, pan, and draggable Free-Crop box state (normalized 0f..1f)
    var zoomScale by remember { mutableStateOf(1f) }
    var panX by remember { mutableStateOf(0f) }
    var panY by remember { mutableStateOf(0f) }
    var cropLeft by remember { mutableStateOf(0.06f) }
    var cropTop by remember { mutableStateOf(0.06f) }
    var cropRight by remember { mutableStateOf(0.94f) }
    var cropBottom by remember { mutableStateOf(0.94f) }
    var freeCropTouched by remember { mutableStateOf(false) }
    var previewSize by remember { mutableStateOf(IntSize(1, 1)) }
    var activeHandle by remember { mutableStateOf(0) } // 1=TL, 2=TR, 3=BL, 4=BR, 5=MOVE

    // Live Compose ColorMatrix preview matching applyImageAdjustments
    val previewColorFilter = remember(selectedPreset, brightness, contrast, saturation, warmth) {
        val m = ColorMatrix()
        when (selectedPreset) {
            "bw_noir" -> m.setToSaturation(0f)
            "vivid" -> m.setToSaturation(1.4f)
            "rose_pink" -> m.timesAssign(ColorMatrix(floatArrayOf(
                1.12f, 0.06f, 0f, 0f, 14f,
                0f, 0.96f, 0.04f, 0f, 4f,
                0.08f, 0.02f, 1.06f, 0f, 12f,
                0f, 0f, 0f, 1f, 0f
            )))
            "skin_smooth" -> m.timesAssign(ColorMatrix(floatArrayOf(
                1.05f, 0.02f, 0f, 0f, 10f,
                0f, 1.03f, 0f, 0f, 8f,
                0f, 0f, 1.01f, 0f, 6f,
                0f, 0f, 0f, 1f, 0f
            )))
            "golden_hour" -> m.timesAssign(ColorMatrix(floatArrayOf(
                1.16f, 0.04f, 0f, 0f, 12f,
                0f, 1.04f, 0f, 0f, 4f,
                0f, 0f, 0.84f, 0f, -8f,
                0f, 0f, 0f, 1f, 0f
            )))
            "cinematic" -> m.timesAssign(ColorMatrix(floatArrayOf(
                1.08f, 0f, -0.04f, 0f, 4f,
                0f, 1.02f, 0.02f, 0f, 0f,
                -0.02f, 0.06f, 1.12f, 0f, 6f,
                0f, 0f, 0f, 1f, 0f
            )))
            "vintage" -> m.timesAssign(ColorMatrix(floatArrayOf(
                0.95f, 0.14f, 0.05f, 0f, 16f,
                0.04f, 0.92f, 0.04f, 0f, 12f,
                0.02f, 0.06f, 0.78f, 0f, 14f,
                0f, 0f, 0f, 1f, 0f
            )))
            "cool_ice" -> m.timesAssign(ColorMatrix(floatArrayOf(
                0.90f, 0f, 0.04f, 0f, -4f,
                0f, 1.02f, 0.04f, 0f, 4f,
                0.04f, 0.06f, 1.16f, 0f, 12f,
                0f, 0f, 0f, 1f, 0f
            )))
        }
        val satM = ColorMatrix().apply { setToSaturation(saturation) }
        m.timesAssign(satM)
        if (warmth != 0f) {
            m.timesAssign(ColorMatrix(floatArrayOf(
                1f + warmth * 0.18f, 0f, 0f, 0f, warmth * 14f,
                0f, 1f + warmth * 0.04f, 0f, 0f, 0f,
                0f, 0f, 1f - warmth * 0.18f, 0f, -warmth * 14f,
                0f, 0f, 0f, 1f, 0f
            )))
        }
        val t = (-.5f * contrast + .5f) * 255f + (brightness * 255f)
        m.timesAssign(ColorMatrix(floatArrayOf(
            contrast, 0f, 0f, 0f, t,
            0f, contrast, 0f, 0f, t,
            0f, 0f, contrast, 0f, t,
            0f, 0f, 0f, 1f, 0f
        )))
        ColorFilter.colorMatrix(m)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        text = if (basicMode) "Edit Product Photo" else "Photo Studio",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Button(
                        onClick = {
                            if (!isProcessing) {
                                isProcessing = true
                                scope.launch {
                                    // Compute exact normalized source crop rectangle combining zoom, pan, and free-crop box
                                    val vw = previewSize.width.coerceAtLeast(1).toFloat()
                                    val vh = previewSize.height.coerceAtLeast(1).toFloat()
                                    val useBox = (activeTab == 2 && cropAspect == null && freeCropTouched) || zoomScale > 1.01f
                                    val boxL = if (activeTab == 2 && cropAspect == null && freeCropTouched) cropLeft else 0f
                                    val boxT = if (activeTab == 2 && cropAspect == null && freeCropTouched) cropTop else 0f
                                    val boxR = if (activeTab == 2 && cropAspect == null && freeCropTouched) cropRight else 1f
                                    val boxB = if (activeTab == 2 && cropAspect == null && freeCropTouched) cropBottom else 1f

                                    val finalL = if (useBox) (((boxL - 0.5f) - (panX / vw)) / zoomScale + 0.5f).coerceIn(0f, 0.95f) else 0f
                                    val finalT = if (useBox) (((boxT - 0.5f) - (panY / vh)) / zoomScale + 0.5f).coerceIn(0f, 0.95f) else 0f
                                    val finalR = if (useBox) (((boxR - 0.5f) - (panX / vw)) / zoomScale + 0.5f).coerceIn(finalL + 0.05f, 1f) else 1f
                                    val finalB = if (useBox) (((boxB - 0.5f) - (panY / vh)) / zoomScale + 0.5f).coerceIn(finalT + 0.05f, 1f) else 1f

                                    val edited = withContext(Dispatchers.Default) {
                                        applyImageAdjustments(
                                            bytes = imageBytes,
                                            brightness = brightness,
                                            contrast = contrast,
                                            saturation = saturation,
                                            cropAspect = if (useBox && cropAspect == null) null else cropAspect,
                                            warmth = warmth,
                                            hue = hue,
                                            vignette = vignette,
                                            skinSmooth = skinSmooth,
                                            presetId = selectedPreset,
                                            cropLeft = finalL,
                                            cropTop = finalT,
                                            cropRight = finalR,
                                            cropBottom = finalB
                                        )
                                    }
                                    isProcessing = false
                                    onApply(edited)
                                }
                            }
                        },
                        enabled = !isProcessing,
                        shape = RoundedCornerShape(20.dp),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp)
                    ) {
                        if (isProcessing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                        } else {
                            Text("Apply", fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Live Preview with Pinch-to-Zoom, Pan, and Interactive Free-Crop Box
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    val aspectMod = if (cropAspect != null) {
                        Modifier.fillMaxWidth().aspectRatio(cropAspect!!)
                    } else {
                        Modifier.fillMaxSize()
                    }
                    Box(
                        modifier = aspectMod
                            .clip(RoundedCornerShape(14.dp))
                            .onSizeChanged { previewSize = it }
                            .pointerInput(Unit) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val newScale = (zoomScale * zoom).coerceIn(1f, 4f)
                                    val maxPanX = (previewSize.width * (newScale - 1f)) / 2f
                                    val maxPanY = (previewSize.height * (newScale - 1f)) / 2f
                                    zoomScale = newScale
                                    panX = (panX + pan.x).coerceIn(-maxPanX, maxPanX)
                                    panY = (panY + pan.y).coerceIn(-maxPanY, maxPanY)
                                }
                            }
                    ) {
                        AsyncImage(
                            model = imageBytes,
                            contentDescription = "Preview",
                            contentScale = if (cropAspect != null) ContentScale.Crop else ContentScale.Fit,
                            colorFilter = previewColorFilter,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(
                                    scaleX = zoomScale,
                                    scaleY = zoomScale,
                                    translationX = panX,
                                    translationY = panY
                                )
                        )
                        if (vignette > 0.05f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.radialGradient(
                                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = (vignette * 0.72f).coerceIn(0f, 0.8f)))
                                        )
                                    )
                            )
                        }

                        // Interactive Free-Crop Draggable Overlay (active in Crop tab when Free mode is chosen)
                        if (activeTab == 2 && cropAspect == null) {
                            Canvas(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(previewSize) {
                                        detectDragGestures(
                                            onDragStart = { start ->
                                                val w = size.width.coerceAtLeast(1).toFloat()
                                                val h = size.height.coerceAtLeast(1).toFloat()
                                                val lx = cropLeft * w
                                                val ty = cropTop * h
                                                val rx = cropRight * w
                                                val by = cropBottom * h
                                                val tol = 72f
                                                activeHandle = when {
                                                    kotlin.math.hypot((start.x - lx).toDouble(), (start.y - ty).toDouble()) < tol -> 1
                                                    kotlin.math.hypot((start.x - rx).toDouble(), (start.y - ty).toDouble()) < tol -> 2
                                                    kotlin.math.hypot((start.x - lx).toDouble(), (start.y - by).toDouble()) < tol -> 3
                                                    kotlin.math.hypot((start.x - rx).toDouble(), (start.y - by).toDouble()) < tol -> 4
                                                    start.x in lx..rx && start.y in ty..by -> 5
                                                    else -> 0
                                                }
                                            },
                                            onDragEnd = { activeHandle = 0 },
                                            onDragCancel = { activeHandle = 0 },
                                            onDrag = { change, dragAmount ->
                                                if (activeHandle != 0) {
                                                    change.consume()
                                                    freeCropTouched = true
                                                    val dx = dragAmount.x / size.width.coerceAtLeast(1).toFloat()
                                                    val dy = dragAmount.y / size.height.coerceAtLeast(1).toFloat()
                                                    val minSize = 0.18f
                                                    when (activeHandle) {
                                                        1 -> {
                                                            cropLeft = (cropLeft + dx).coerceIn(0f, cropRight - minSize)
                                                            cropTop = (cropTop + dy).coerceIn(0f, cropBottom - minSize)
                                                        }
                                                        2 -> {
                                                            cropRight = (cropRight + dx).coerceIn(cropLeft + minSize, 1f)
                                                            cropTop = (cropTop + dy).coerceIn(0f, cropBottom - minSize)
                                                        }
                                                        3 -> {
                                                            cropLeft = (cropLeft + dx).coerceIn(0f, cropRight - minSize)
                                                            cropBottom = (cropBottom + dy).coerceIn(cropTop + minSize, 1f)
                                                        }
                                                        4 -> {
                                                            cropRight = (cropRight + dx).coerceIn(cropLeft + minSize, 1f)
                                                            cropBottom = (cropBottom + dy).coerceIn(cropTop + minSize, 1f)
                                                        }
                                                        5 -> {
                                                            val bw = cropRight - cropLeft
                                                            val bh = cropBottom - cropTop
                                                            val nl = (cropLeft + dx).coerceIn(0f, 1f - bw)
                                                            val nt = (cropTop + dy).coerceIn(0f, 1f - bh)
                                                            cropLeft = nl
                                                            cropRight = nl + bw
                                                            cropTop = nt
                                                            cropBottom = nt + bh
                                                        }
                                                    }
                                                }
                                            }
                                        )
                                    }
                            ) {
                                val l = cropLeft * size.width
                                val t = cropTop * size.height
                                val r = cropRight * size.width
                                val b = cropBottom * size.height
                                val dim = Color.Black.copy(alpha = 0.52f)
                                // Dim exterior outside crop box
                                drawRect(dim, Offset(0f, 0f), Size(size.width, t))
                                drawRect(dim, Offset(0f, b), Size(size.width, size.height - b))
                                drawRect(dim, Offset(0f, t), Size(l, b - t))
                                drawRect(dim, Offset(r, t), Size(size.width - r, b - t))
                                // Crop frame border
                                drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(width = 3f))
                                // Rule-of-thirds grid lines
                                val thirdW = (r - l) / 3f
                                val thirdH = (b - t) / 3f
                                val gridColor = Color.White.copy(alpha = 0.45f)
                                drawLine(gridColor, Offset(l + thirdW, t), Offset(l + thirdW, b), strokeWidth = 1.5f)
                                drawLine(gridColor, Offset(l + thirdW * 2, t), Offset(l + thirdW * 2, b), strokeWidth = 1.5f)
                                drawLine(gridColor, Offset(l, t + thirdH), Offset(r, t + thirdH), strokeWidth = 1.5f)
                                drawLine(gridColor, Offset(l, t + thirdH * 2), Offset(r, t + thirdH * 2), strokeWidth = 1.5f)
                                // Corner handles
                                val handleRadius = 11f
                                listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b)).forEach { pt ->
                                    drawCircle(Color.White, radius = handleRadius, center = pt)
                                }
                            }
                        }
                    }

                    // Helper badge when zoomed or in Free Crop mode
                    if (activeTab == 2 || zoomScale > 1.02f) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.Black.copy(alpha = 0.6f),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 10.dp)
                                .clickable {
                                    zoomScale = 1f
                                    panX = 0f
                                    panY = 0f
                                    cropLeft = 0.06f
                                    cropTop = 0.06f
                                    cropRight = 0.94f
                                    cropBottom = 0.94f
                                    freeCropTouched = false
                                }
                        ) {
                            Text(
                                text = if (zoomScale > 1.02f || freeCropTouched)
                                    "Zoom ${(zoomScale * 100).toInt()}% · Tap to reset"
                                else
                                    "Pinch to zoom · Drag corners to free crop",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                    }

                    // Quick Auto-Enhance & Reset floating pills
                    Row(
                        modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.Black.copy(alpha = 0.6f),
                            modifier = Modifier.clickable {
                                brightness = 0.06f
                                contrast = 1.14f
                                saturation = 1.15f
                                warmth = 0.08f
                                if (!basicMode) skinSmooth = 0.25f
                            }
                        ) {
                            Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(AppIcons.Sparkles, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Auto", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.Black.copy(alpha = 0.6f),
                            modifier = Modifier.clickable {
                                selectedPreset = "original"
                                brightness = 0f; contrast = 1f; saturation = 1f
                                warmth = 0f; hue = 0f; skinSmooth = 0f; vignette = 0f; cropAspect = null
                            }
                        ) {
                            Text("Reset", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Mode Tabs
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val editorTabs = if (basicMode) listOf(1 to "Lighting", 2 to "Crop") else listOf(0 to "Filters", 1 to "Adjust", 2 to "Crop")
                    editorTabs.forEach { (tabId, label) ->
                        val isSel = activeTab == tabId
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.weight(1f).clickable { activeTab = tabId }
                        ) {
                            Text(
                                text = label,
                                color = if (isSel) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(vertical = 10.dp).wrapContentWidth(Alignment.CenterHorizontally)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Controls Area
                Box(modifier = Modifier.fillMaxWidth().height(215.dp).padding(horizontal = 16.dp)) {
                    when (activeTab) {
                        0 -> {
                            // Snapchat / TikTok Style Filter Presets
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                EyeFieldPhotoPresets.forEach { preset ->
                                    val sel = selectedPreset == preset.id
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = if (sel) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(if (sel) 2.dp else 1.dp, if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier.width(86.dp).clickable { selectedPreset = preset.id }
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(8.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(56.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(preset.badgeColor.copy(alpha = 0.25f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                AsyncImage(
                                                    model = imageBytes,
                                                    contentDescription = preset.label,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                                Box(modifier = Modifier.fillMaxSize().background(preset.badgeColor.copy(alpha = if (preset.id == "original") 0f else 0.22f)))
                                            }
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Text(
                                                text = preset.label,
                                                fontSize = 11.sp,
                                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                                color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        1 -> {
                            Column(
                                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                EditorSliderRow("Brightness", brightness, -0.4f..0.4f) { brightness = it }
                                EditorSliderRow("Contrast", contrast, 0.5f..1.7f) { contrast = it }
                                if (!basicMode) {
                                    EditorSliderRow("Saturation", saturation, 0f..2f) { saturation = it }
                                    EditorSliderRow("Warmth", warmth, -1f..1f) { warmth = it }
                                    EditorSliderRow("Hue", hue, -90f..90f) { hue = it }
                                    EditorSliderRow("Skin Smooth", skinSmooth, 0f..1f) { skinSmooth = it }
                                    EditorSliderRow("Vignette", vignette, 0f..1f) { vignette = it }
                                }
                            }
                        }
                        2 -> {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                listOf(
                                    null to "Free",
                                    1f to "1:1",
                                    4f / 5f to "4:5",
                                    4f / 3f to "4:3",
                                    16f / 9f to "16:9"
                                ).forEach { (aspect, label) ->
                                    val sel = cropAspect == aspect
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.clickable { cropAspect = aspect }
                                    ) {
                                        Text(
                                            text = label,
                                            color = if (sel) Color.White else MaterialTheme.colorScheme.onSurface,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorSliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.width(86.dp)
        )
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * Video Studio shown before posting a video to Echoes or Pulse.
 * - Real playback preview (loops inside the selected range, tap to pause/play)
 * - Trim with a range slider sized to the actual clip duration
 * - Mute removes the audio track from the uploaded file
 * Trim + mute are applied losslessly on-device (no re-encode) before upload.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProVideoEditorDialog(
    videoBytes: ByteArray,
    maxDurationSeconds: Float = 60f,
    onDismiss: () -> Unit,
    onApply: (ByteArray) -> Unit
) {
    val scope = rememberCoroutineScope()
    var previewPath by remember { mutableStateOf<String?>(null) }
    var previewFailed by remember { mutableStateOf(false) }
    var durationSec by remember { mutableStateOf(maxDurationSeconds) }
    var range by remember { mutableStateOf(0f..maxDurationSeconds) }
    var isMuted by remember { mutableStateOf(false) }
    var activeTab by remember { mutableStateOf(0) } // 0: Trim, 1: Filters, 2: Adjust, 3: Text
    var selectedFilter by remember { mutableStateOf("original") }
    var brightness by remember { mutableStateOf(0f) }
    var contrast by remember { mutableStateOf(1f) }
    var saturation by remember { mutableStateOf(1f) }
    var warmth by remember { mutableStateOf(0f) }
    var vignette by remember { mutableStateOf(0f) }
    var overlayText by remember { mutableStateOf("") }
    var overlayColorIndex by remember { mutableStateOf(0) }
    var overlayStyleIndex by remember { mutableStateOf(1) } // 0: Clean, 1: Pill, 2: Box
    var overlayPosition by remember { mutableStateOf(1) }   // 0: Top, 1: Center, 2: Bottom
    var overlayFontSize by remember { mutableStateOf(20f) }
    val textColors = listOf(
        Color.White, Color.Black, Color(0xFFFACC15),
        Color(0xFFEC4899), Color(0xFF22D3EE), Color(0xFFFF9800)
    )
    var isProcessing by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val editFailedStr = stringResource(Res.string.video_edit_failed)

    val filterOverlayColor = remember(selectedFilter, brightness, warmth) {
        when (selectedFilter) {
            "rose_pink" -> Color(0xFFEC4899).copy(alpha = 0.16f)
            "skin_smooth" -> Color(0xFFFFE4D6).copy(alpha = 0.14f)
            "golden_hour" -> Color(0xFFF59E0B).copy(alpha = 0.18f)
            "bw_noir" -> Color(0xFF111827).copy(alpha = 0.38f)
            "cinematic" -> Color(0xFF0E7490).copy(alpha = 0.18f)
            "vivid" -> Color(0xFF10B981).copy(alpha = 0.10f)
            "vintage" -> Color(0xFF92400E).copy(alpha = 0.24f)
            "cool_ice" -> Color(0xFF3B82F6).copy(alpha = 0.18f)
            else -> when {
                warmth > 0.1f -> Color(0xFFF59E0B).copy(alpha = (warmth * 0.22f).coerceIn(0f, 0.28f))
                warmth < -0.1f -> Color(0xFF3B82F6).copy(alpha = (-warmth * 0.22f).coerceIn(0f, 0.28f))
                brightness > 0.08f -> Color.White.copy(alpha = (brightness * 0.4f).coerceIn(0f, 0.25f))
                brightness < -0.08f -> Color.Black.copy(alpha = (-brightness * 0.55f).coerceIn(0f, 0.4f))
                else -> Color.Transparent
            }
        }
    }

    LaunchedEffect(videoBytes) {
        val path = com.nephclick.eyefield.utils.writeTempVideoFile(videoBytes)
        if (path == null) {
            previewFailed = true
        } else {
            val d = com.nephclick.eyefield.utils.localVideoDurationSeconds(path)
            if (d != null && d > 0.5f) {
                durationSec = d
                range = 0f..minOf(d, maxDurationSeconds)
            }
            previewPath = path
        }
    }

    fun fmt(sec: Float): String {
        val total = sec.toInt()
        val m = total / 60
        val s = total % 60
        return "$m:${if (s < 10) "0" else ""}$s"
    }

    val clipLen = range.endInclusive - range.start
    val tooLong = clipLen > maxDurationSeconds + 0.5f

    Dialog(
        onDismissRequest = { if (!isProcessing) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.Black
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss, enabled = !isProcessing) {
                        Text(stringResource(Res.string.cancel), color = Color.White.copy(alpha = 0.8f))
                    }
                    Text(
                        text = stringResource(Res.string.video_studio),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                    Button(
                        onClick = {
                            if (isProcessing || tooLong) return@Button
                            isProcessing = true
                            errorText = null
                            scope.launch {
                                val needsTrim = range.start > 0.2f || range.endInclusive < durationSec - 0.2f
                                val result = if (needsTrim || isMuted) {
                                    try {
                                        trimVideo(videoBytes, range.start, range.endInclusive, removeAudio = isMuted)
                                    } catch (_: Exception) { null }
                                } else videoBytes
                                isProcessing = false
                                if (result != null) {
                                    onApply(result)
                                } else {
                                    errorText = editFailedStr
                                }
                            }
                        },
                        enabled = !isProcessing && !tooLong && (previewPath != null || previewFailed),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        if (isProcessing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                        } else {
                            Text(stringResource(Res.string.use_video), fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Preview stage — real playback with live Filter, Color Adjust, Vignette & Text Overlay
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xFF111111)),
                    contentAlignment = Alignment.Center
                ) {
                    val path = previewPath
                    when {
                        path != null -> com.nephclick.eyefield.utils.VideoClipPreview(
                            path = path,
                            clipStartMs = (range.start * 1000).toLong(),
                            clipEndMs = (range.endInclusive * 1000).toLong(),
                            muted = isMuted,
                            modifier = Modifier.fillMaxSize()
                        )
                        previewFailed -> Text(
                            stringResource(Res.string.video_preview_unavailable),
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 13.sp
                        )
                        else -> CircularProgressIndicator(color = Color.White)
                    }
                    if (filterOverlayColor != Color.Transparent) {
                        Box(modifier = Modifier.fillMaxSize().background(filterOverlayColor))
                    }
                    if (vignette > 0.04f) {
                        Box(
                            modifier = Modifier.fillMaxSize().background(
                                Brush.radialGradient(
                                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = (vignette * 0.72f).coerceIn(0f, 0.82f)))
                                )
                            )
                        )
                    }
                    if (overlayText.isNotBlank()) {
                        val textAlign = when (overlayPosition) {
                            0 -> Alignment.TopCenter
                            2 -> Alignment.BottomCenter
                            else -> Alignment.Center
                        }
                        val chosenColor = textColors.getOrElse(overlayColorIndex) { Color.White }
                        val textBg = when (overlayStyleIndex) {
                            1 -> Color.Black.copy(alpha = 0.65f)
                            2 -> if (chosenColor == Color.Black) Color.White.copy(alpha = 0.9f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.88f)
                            else -> Color.Transparent
                        }
                        Surface(
                            color = textBg,
                            shape = RoundedCornerShape(if (overlayStyleIndex == 1) 20.dp else 8.dp),
                            modifier = Modifier.align(textAlign).padding(horizontal = 20.dp, vertical = 24.dp)
                        ) {
                            Text(
                                text = overlayText,
                                color = chosenColor,
                                fontSize = overlayFontSize.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // 4 Video Studio Tabs: Trim, Filters, Adjust, Text
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0 to "Trim", 1 to "Filters", 2 to "Adjust", 3 to "Text").forEach { (tabId, label) ->
                        val sel = activeTab == tabId
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (sel) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.12f),
                            modifier = Modifier.weight(1f).clickable { activeTab = tabId }
                        ) {
                            Text(
                                text = label,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(vertical = 8.dp).wrapContentWidth(Alignment.CenterHorizontally)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                when (activeTab) {
                    0 -> {
                        // Trim
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(Res.string.trim), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color.White)
                            Text(
                                "${fmt(range.start)} – ${fmt(range.endInclusive)}  •  ${fmt(clipLen)}",
                                fontSize = 12.sp,
                                color = if (tooLong) Color(0xFFFF8A80) else Color.White.copy(alpha = 0.75f)
                            )
                        }
                        RangeSlider(
                            value = range,
                            onValueChange = { r ->
                                range = if (r.endInclusive - r.start < 1f) range else r
                            },
                            valueRange = 0f..durationSec.coerceAtLeast(1f),
                            enabled = previewPath != null && !isProcessing,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (tooLong) {
                            Text(
                                stringResource(Res.string.video_too_long, maxDurationSeconds.toInt()),
                                color = Color(0xFFFF8A80),
                                fontSize = 12.sp
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${(videoBytes.size / (1024 * 1024.0)).let { ((it * 10).toInt() / 10.0) }} MB original",
                                color = Color.White.copy(alpha = 0.6f),
                                fontSize = 11.sp
                            )
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isMuted) Color(0xFFEF4444).copy(alpha = 0.22f) else Color.White.copy(alpha = 0.12f),
                                modifier = Modifier.clickable(enabled = !isProcessing) { isMuted = !isMuted }
                            ) {
                                Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (isMuted) AppIcons.SpeakerOff else AppIcons.SpeakerOn,
                                        contentDescription = null,
                                        tint = if (isMuted) Color(0xFFFF8A80) else Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (isMuted) stringResource(Res.string.sound_removed) else stringResource(Res.string.original_sound),
                                        color = if (isMuted) Color(0xFFFF8A80) else Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                    1 -> {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            EyeFieldPhotoPresets.forEach { preset ->
                                val sel = selectedFilter == preset.id
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (sel) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.08f),
                                    border = BorderStroke(if (sel) 2.dp else 1.dp, if (sel) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.18f)),
                                    modifier = Modifier.width(84.dp).clickable { selectedFilter = preset.id }
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Box(modifier = Modifier.size(44.dp).clip(CircleShape).background(preset.badgeColor))
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = preset.label,
                                            fontSize = 11.sp,
                                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                    2 -> {
                        Column(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 185.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = {
                                    brightness = 0f; contrast = 1f; saturation = 1f; warmth = 0f; vignette = 0f; selectedFilter = "original"
                                }) { Text("Reset Colors", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp) }
                            }
                            DarkVideoSliderRow("Brightness", brightness, -0.4f..0.4f) { brightness = it }
                            DarkVideoSliderRow("Contrast", contrast, 0.5f..1.7f) { contrast = it }
                            DarkVideoSliderRow("Saturation", saturation, 0f..2f) { saturation = it }
                            DarkVideoSliderRow("Warmth", warmth, -1f..1f) { warmth = it }
                            DarkVideoSliderRow("Vignette", vignette, 0f..1f) { vignette = it }
                        }
                    }
                    3 -> {
                        Column(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 185.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = overlayText,
                                onValueChange = { overlayText = it },
                                placeholder = { Text("Add text to video...", color = Color.White.copy(alpha = 0.5f)) },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.3f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    textColors.forEachIndexed { idx, col ->
                                        Surface(
                                            shape = CircleShape,
                                            color = col,
                                            border = BorderStroke(if (overlayColorIndex == idx) 2.5.dp else 1.dp, if (overlayColorIndex == idx) MaterialTheme.colorScheme.primary else Color.Gray),
                                            modifier = Modifier.size(26.dp).clickable { overlayColorIndex = idx }
                                        ) {}
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    listOf(0 to "Top", 1 to "Mid", 2 to "Bot").forEach { (pos, lbl) ->
                                        val sel = overlayPosition == pos
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (sel) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.15f),
                                            modifier = Modifier.clickable { overlayPosition = pos }
                                        ) {
                                            Text(lbl, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                                        }
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                listOf(0 to "Clean", 1 to "Pill", 2 to "Box").forEach { (st, lbl) ->
                                    val sel = overlayStyleIndex == st
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (sel) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.15f),
                                        modifier = Modifier.clickable { overlayStyleIndex = st }
                                    ) {
                                        Text(lbl, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                                    }
                                }
                                Slider(
                                    value = overlayFontSize,
                                    onValueChange = { overlayFontSize = it },
                                    valueRange = 14f..34f,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                errorText?.let { msg ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(msg, color = Color(0xFFFF8A80), fontSize = 12.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { onApply(videoBytes) }) { Text(stringResource(Res.string.use_original)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DarkVideoSliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            modifier = Modifier.width(82.dp)
        )
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.weight(1f)
        )
    }
}
