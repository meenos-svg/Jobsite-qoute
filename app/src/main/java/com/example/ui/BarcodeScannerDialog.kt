package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.util.Log
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.BarcodeScanDestination
import com.example.data.BarcodeScanDraft
import com.example.data.ConstructionCategories
import com.example.data.GroundingSource
import com.example.domain.EstimateCalculator
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private const val SCANNER_TAG = "BarcodeScannerDialog"

/**
 * Full-screen CameraX + ML Kit real-time QR & Barcode scanner dialog with
 * flashlight toggle, animated viewfinder, runtime CAMERA permission handling,
 * and a manual code entry fallback for damaged labels or camera-less devices.
 */
@Composable
fun BarcodeScannerDialog(
    onCodeDetected: (rawValue: String, formatLabel: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequestedOnce by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var torchEnabled by remember { mutableStateOf(false) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var showManualEntry by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        permissionRequestedOnce = true
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission && !permissionRequestedOnce) {
            permissionRequestedOnce = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("barcode_scanner_screen")
        ) {
            when {
                !hasCameraPermission -> {
                    CameraPermissionPrompt(
                        onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        onManualEntry = { showManualEntry = true },
                        onDismiss = onDismiss
                    )
                }
                cameraError != null -> {
                    CameraUnavailableFallback(
                        errorMessage = cameraError.orEmpty(),
                        onManualEntry = { showManualEntry = true },
                        onDismiss = onDismiss
                    )
                }
                else -> {
                    CameraXBarcodePreview(
                        onCameraReady = { camera ->
                            boundCamera = camera
                            hasFlashUnit = camera.cameraInfo.hasFlashUnit()
                        },
                        onCameraError = { err ->
                            cameraError = err
                        },
                        onBarcodeFound = { raw, format ->
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onCodeDetected(raw, format)
                        }
                    )

                    ScannerViewfinderOverlay(
                        accentColor = MaterialTheme.colorScheme.primary
                    )

                    // Top controls bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .safeDrawingPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = onDismiss,
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.56f),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("scanner_close_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.action_close),
                                    tint = Color.White
                                )
                            }
                        }

                        Surface(
                            color = Color.Black.copy(alpha = 0.56f),
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.QrCodeScanner,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.scanner_title),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color.White
                                )
                            }
                        }

                        if (hasFlashUnit) {
                            Surface(
                                onClick = {
                                    val next = !torchEnabled
                                    torchEnabled = next
                                    boundCamera?.cameraControl?.enableTorch(next)
                                },
                                shape = CircleShape,
                                color = if (torchEnabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.Black.copy(alpha = 0.56f)
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("scanner_torch_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (torchEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                                        contentDescription = stringResource(R.string.scanner_torch_toggle),
                                        tint = if (torchEnabled) MaterialTheme.colorScheme.onPrimary else Color.White
                                    )
                                }
                            }
                        } else {
                            Spacer(Modifier.size(48.dp))
                        }
                    }

                    // Bottom guidance + manual code fallback
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .safeDrawingPadding()
                            .padding(horizontal = 24.dp, vertical = 24.dp)
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.64f),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.scanner_instruction),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }

                        Surface(
                            color = Color.Black.copy(alpha = 0.52f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = "Supports UPC-A • EAN-13 • Code 128 • QR Product Labels",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.8f),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }

                        FilledTonalButton(
                            onClick = { showManualEntry = true },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("scanner_manual_entry_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Keyboard,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.scanner_manual_entry))
                        }
                    }
                }
            }
        }
    }

    if (showManualEntry) {
        ManualCodeEntryDialog(
            onSubmit = { entered ->
                showManualEntry = false
                onCodeDetected(entered, "Manual Code")
            },
            onDismiss = { showManualEntry = false }
        )
    }
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraXBarcodePreview(
    onCameraReady: (Camera) -> Unit,
    onCameraError: (String) -> Unit,
    onBarcodeFound: (rawValue: String, formatLabel: String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
    }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val barcodeScanner = remember {
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
            .build()
        BarcodeScanning.getClient(options)
    }
    val hasEmitted = remember { AtomicBoolean(false) }

    DisposableEffect(lifecycleOwner) {
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        var boundProvider: ProcessCameraProvider? = null

        cameraProviderFuture.addListener({
            runCatching {
                val cameraProvider = cameraProviderFuture.get()
                boundProvider = cameraProvider

                val preview = Preview.Builder().build().apply {
                    surfaceProvider = previewView.surfaceProvider
                }

                val imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                    if (hasEmitted.get()) {
                        imageProxy.close()
                        return@setAnalyzer
                    }
                    val mediaImage = imageProxy.image
                    if (mediaImage == null) {
                        imageProxy.close()
                        return@setAnalyzer
                    }
                    val inputImage = InputImage.fromMediaImage(
                        mediaImage,
                        imageProxy.imageInfo.rotationDegrees
                    )
                    barcodeScanner.process(inputImage)
                        .addOnSuccessListener { barcodes ->
                            val firstValid = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }
                            if (firstValid != null && hasEmitted.compareAndSet(false, true)) {
                                val raw = firstValid.rawValue.orEmpty().trim()
                                val fmt = formatBarcodeType(firstValid.format)
                                mainExecutor.execute {
                                    onBarcodeFound(raw, fmt)
                                }
                            }
                        }
                        .addOnFailureListener { e ->
                            Log.w(SCANNER_TAG, "ML Kit barcode frame analysis warning", e)
                        }
                        .addOnCompleteListener {
                            imageProxy.close()
                        }
                }

                val selector = when {
                    cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                    cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                    else -> throw IllegalStateException("No camera hardware detected on this device.")
                }

                cameraProvider.unbindAll()
                val camera = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    selector,
                    preview,
                    imageAnalysis
                )
                onCameraReady(camera)
            }.onFailure { err ->
                Log.e(SCANNER_TAG, "Failed to start CameraX barcode scanner", err)
                onCameraError(err.localizedMessage ?: "Camera preview could not be initialized.")
            }
        }, mainExecutor)

        onDispose {
            runCatching { boundProvider?.unbindAll() }
            runCatching { barcodeScanner.close() }
            runCatching { analysisExecutor.shutdown() }
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
private fun ScannerViewfinderOverlay(accentColor: Color) {
    val infiniteTransition = rememberInfiniteTransition(label = "scanner_laser")
    val laserProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "laser_y"
    )

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    ) {
        val frameWidth = (size.width * 0.78f).coerceAtMost(size.height * 0.62f)
        val frameHeight = frameWidth * 0.68f
        val left = (size.width - frameWidth) / 2f
        val top = (size.height - frameHeight) / 2f - size.height * 0.04f
        val rect = Rect(left, top, left + frameWidth, top + frameHeight)
        val cornerPx = 18.dp.toPx()

        // Dim outer area
        drawRect(color = Color.Black.copy(alpha = 0.56f))

        // Clear viewfinder cutout
        drawRoundRect(
            color = Color.Transparent,
            topLeft = Offset(rect.left, rect.top),
            size = Size(rect.width, rect.height),
            cornerRadius = CornerRadius(cornerPx, cornerPx),
            blendMode = BlendMode.Clear
        )

        // Subtle inner border
        drawRoundRect(
            color = Color.White.copy(alpha = 0.35f),
            topLeft = Offset(rect.left, rect.top),
            size = Size(rect.width, rect.height),
            cornerRadius = CornerRadius(cornerPx, cornerPx),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx())
        )

        // Bright corner brackets
        val bracketLen = 28.dp.toPx()
        val strokeW = 4.dp.toPx()

        // Top-left
        drawLine(accentColor, Offset(rect.left, rect.top + bracketLen), Offset(rect.left, rect.top), strokeW, StrokeCap.Round)
        drawLine(accentColor, Offset(rect.left, rect.top), Offset(rect.left + bracketLen, rect.top), strokeW, StrokeCap.Round)
        // Top-right
        drawLine(accentColor, Offset(rect.right - bracketLen, rect.top), Offset(rect.right, rect.top), strokeW, StrokeCap.Round)
        drawLine(accentColor, Offset(rect.right, rect.top), Offset(rect.right, rect.top + bracketLen), strokeW, StrokeCap.Round)
        // Bottom-left
        drawLine(accentColor, Offset(rect.left, rect.bottom - bracketLen), Offset(rect.left, rect.bottom), strokeW, StrokeCap.Round)
        drawLine(accentColor, Offset(rect.left, rect.bottom), Offset(rect.left + bracketLen, rect.bottom), strokeW, StrokeCap.Round)
        // Bottom-right
        drawLine(accentColor, Offset(rect.right - bracketLen, rect.bottom), Offset(rect.right, rect.bottom), strokeW, StrokeCap.Round)
        drawLine(accentColor, Offset(rect.right, rect.bottom), Offset(rect.right, rect.bottom - bracketLen), strokeW, StrokeCap.Round)

        // Animated scan line
        val scanY = rect.top + 14.dp.toPx() + (rect.height - 28.dp.toPx()) * laserProgress
        drawLine(
            color = accentColor.copy(alpha = 0.85f),
            start = Offset(rect.left + 12.dp.toPx(), scanY),
            end = Offset(rect.right - 12.dp.toPx(), scanY),
            strokeWidth = 2.5.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun CameraPermissionPrompt(
    onRequestPermission: () -> Unit,
    onManualEntry: () -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(24.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.CameraAlt,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp)
                )
                Text(
                    text = stringResource(R.string.scanner_permission_title),
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = stringResource(R.string.scanner_permission_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("scanner_grant_permission_button")
                ) {
                    Text(stringResource(R.string.scanner_permission_grant))
                }
                OutlinedButton(
                    onClick = onManualEntry,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(Icons.Default.Keyboard, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.scanner_manual_entry))
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    }
}

@Composable
private fun CameraUnavailableFallback(
    errorMessage: String,
    onManualEntry: () -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(24.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(42.dp)
                )
                Text(
                    text = "Camera Unavailable",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = errorMessage.ifBlank { "Unable to open the device camera. You can still enter a Lowe's Item #, barcode, or UPC manually." },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = onManualEntry,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(Icons.Default.Keyboard, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.scanner_manual_entry))
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_close))
                }
            }
        }
    }
}

@Composable
private fun ManualCodeEntryDialog(
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var codeText by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enter Lowe's Item #, Barcode, or UPC") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Type a Lowe's Item # (leading zeros preserved), product UPC, or label QR text to match your Price Book or look it up online.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = codeText,
                    onValueChange = { codeText = it },
                    label = { Text("Lowe's Item # / Barcode / QR Text") },
                    placeholder = { Text("e.g. 00142891 or 044315101105") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_barcode_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(codeText.trim()) },
                enabled = codeText.isNotBlank(),
                modifier = Modifier.testTag("manual_barcode_submit_button")
            ) {
                Text("Identify")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

/**
 * Post-scan material identification & destination review dialog.
 * Lets the contractor verify/edit the scanned product details, optionally run a grounded
 * Gemini retail lookup for unknown labels, adjust quantity, and save directly to the
 * active Estimate and/or Price Book.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannedBarcodeReviewDialog(
    draft: BarcodeScanDraft,
    hasActiveEstimate: Boolean,
    isOnline: Boolean,
    lookupAiState: AiTaskState,
    lookupSources: List<GroundingSource>,
    onLookupOnline: (BarcodeScanDraft) -> Unit,
    onDismissLookupError: () -> Unit,
    onSaveToPriceBookOnly: (BarcodeScanDraft, Boolean) -> Unit,
    onAddToEstimateAndPriceBook: (BarcodeScanDraft, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val uriHandler = LocalUriHandler.current

    var lowesItemNumber by remember(draft.rawCode, draft.lowesItemNumber, draft.aiLookupApplied) {
        mutableStateOf(draft.lowesItemNumber)
    }
    var name by remember(draft.rawCode, draft.itemName, draft.aiLookupApplied) { mutableStateOf(draft.itemName) }
    var category by remember(draft.rawCode, draft.category, draft.aiLookupApplied) { mutableStateOf(draft.category) }
    var catExpanded by remember { mutableStateOf(false) }
    var unit by remember(draft.rawCode, draft.unit, draft.aiLookupApplied) { mutableStateOf(draft.unit) }
    var unitExpanded by remember { mutableStateOf(false) }
    var unitCostText by remember(draft.rawCode, draft.unitCost, draft.aiLookupApplied) {
        mutableStateOf(if (draft.unitCost > 0.0) EstimateCalculator.formatDecimal(draft.unitCost) else "")
    }
    var laborText by remember(draft.rawCode, draft.defaultLaborHrs, draft.aiLookupApplied) {
        mutableStateOf(EstimateCalculator.formatDecimal(draft.defaultLaborHrs))
    }
    var qtyText by remember(draft.rawCode, draft.qty) {
        mutableStateOf(EstimateCalculator.formatDecimal(draft.qty.coerceAtLeast(1.0)))
    }

    fun buildEditedDraft(): BarcodeScanDraft = draft.copy(
        lowesItemNumber = lowesItemNumber.trim(),
        itemName = name.trim(),
        category = category.trim().ifBlank { "General" },
        unit = unit.trim().ifBlank { "each" },
        unitCost = (unitCostText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
        defaultLaborHrs = (laborText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
        qty = (qtyText.toDoubleOrNull() ?: 1.0).coerceAtLeast(1.0)
    )

    val isLookingUp = lookupAiState is AiTaskState.Loading
    val isEstimateFirst = hasActiveEstimate && draft.destinationHint == BarcodeScanDestination.ESTIMATE_PREFERRED

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.QrCodeScanner,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = if (draft.matchedExistingItemId != null) "Material Matched" else "Scanned Product Label",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Scanned code summary badge
                Surface(
                    color = if (draft.matchedExistingItemId != null) {
                        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (draft.matchedExistingItemId != null) {
                                Icons.Default.CheckCircle
                            } else {
                                Icons.Default.Inventory2
                            },
                            contentDescription = null,
                            tint = if (draft.matchedExistingItemId != null) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    draft.matchedExistingItemId != null -> "Matched in Price Book (${draft.formatLabel})"
                                    draft.aiLookupApplied -> "Identified Online (${draft.formatLabel})"
                                    else -> "New Label • ${draft.formatLabel}"
                                },
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = if (draft.matchedExistingItemId != null) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                }
                            )
                            Text(
                                text = draft.rawCode,
                                style = MonoNumberSmall,
                                color = if (draft.matchedExistingItemId != null) {
                                    MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                                },
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Online retail lookup button for unrecognized or unpriced barcodes
                if (draft.matchedExistingItemId == null || (unitCostText.toDoubleOrNull() ?: 0.0) <= 0.0) {
                    FilledTonalButton(
                        onClick = { onLookupOnline(buildEditedDraft()) },
                        enabled = !isLookingUp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("barcode_lookup_online_button")
                    ) {
                        if (isLookingUp) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(lookupAiState.statusMessage, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else {
                            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (isOnline) {
                                    stringResource(R.string.barcode_lookup_online)
                                } else {
                                    "Offline — Enter Details Manually"
                                }
                            )
                        }
                    }
                }

                if (isLookingUp) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                AnimatedVisibility(visible = lookupAiState is AiTaskState.Error) {
                    val errMsg = (lookupAiState as? AiTaskState.Error)?.message.orEmpty()
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = "Lookup error",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = errMsg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = onDismissLookupError, modifier = Modifier.size(32.dp)) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Dismiss error",
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = lowesItemNumber,
                    onValueChange = { lowesItemNumber = it },
                    label = { Text("Lowe's Item # (Primary ID)") },
                    placeholder = { Text("e.g. 00142891 (blank for CUSTOM-XXXX)") },
                    supportingText = {
                        Text("Leading zeros preserved. Leave blank to auto-generate CUSTOM-XXXX.")
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("barcode_review_lowes_item_input")
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Material Name") },
                    placeholder = { Text("e.g. 2x4x8 Kiln-Dried SPF Stud") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("barcode_review_name_input")
                )

                ExposedDropdownMenuBox(
                    expanded = catExpanded,
                    onExpandedChange = { catExpanded = it }
                ) {
                    OutlinedTextField(
                        value = category,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Category") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = catExpanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(
                        expanded = catExpanded,
                        onDismissRequest = { catExpanded = false }
                    ) {
                        ConstructionCategories.ALL.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat) },
                                onClick = {
                                    category = cat
                                    catExpanded = false
                                }
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExposedDropdownMenuBox(
                        expanded = unitExpanded,
                        onExpandedChange = { unitExpanded = it },
                        modifier = Modifier.weight(1.1f)
                    ) {
                        OutlinedTextField(
                            value = unit,
                            onValueChange = { unit = it },
                            label = { Text("Unit") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = unitExpanded) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(MenuAnchorType.PrimaryEditable)
                        )
                        ExposedDropdownMenu(
                            expanded = unitExpanded,
                            onDismissRequest = { unitExpanded = false }
                        ) {
                            ConstructionCategories.UNITS.forEach { u ->
                                DropdownMenuItem(
                                    text = { Text(u) },
                                    onClick = {
                                        unit = u
                                        unitExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = unitCostText,
                        onValueChange = { unitCostText = it },
                        label = { Text("Unit Cost $") },
                        placeholder = { Text("0.00") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .weight(0.9f)
                            .testTag("barcode_review_cost_input")
                    )
                }

                OutlinedTextField(
                    value = laborText,
                    onValueChange = { laborText = it },
                    label = { Text("Default Labor Hrs / Unit") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (hasActiveEstimate) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Quantity for Estimate",
                                style = MaterialTheme.typography.labelLarge
                            )
                            val unitPrice = unitCostText.toDoubleOrNull() ?: 0.0
                            val qtyVal = (qtyText.toDoubleOrNull() ?: 1.0).coerceAtLeast(1.0)
                            Text(
                                text = "Est. material: ${EstimateCalculator.formatCurrency(unitPrice * qtyVal)}",
                                style = MonoNumberSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilledTonalIconButton(
                                onClick = {
                                    val cur = (qtyText.toDoubleOrNull() ?: 1.0)
                                    qtyText = EstimateCalculator.formatDecimal((cur - 1.0).coerceAtLeast(1.0))
                                },
                                modifier = Modifier
                                    .size(40.dp)
                                    .testTag("barcode_qty_minus_button")
                            ) {
                                Icon(Icons.Default.Remove, contentDescription = "Decrease quantity", modifier = Modifier.size(18.dp))
                            }
                            OutlinedTextField(
                                value = qtyText,
                                onValueChange = { qtyText = it },
                                textStyle = MonoNumberMedium.copy(textAlign = TextAlign.Center),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier
                                    .width(72.dp)
                                    .testTag("barcode_review_qty_input")
                            )
                            FilledTonalIconButton(
                                onClick = {
                                    val cur = (qtyText.toDoubleOrNull() ?: 1.0)
                                    qtyText = EstimateCalculator.formatDecimal(cur + 1.0)
                                },
                                modifier = Modifier
                                    .size(40.dp)
                                    .testTag("barcode_qty_plus_button")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Increase quantity", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                if (lookupSources.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("Retail Lookup Sources", style = MaterialTheme.typography.labelMedium)
                    lookupSources.take(3).forEach { src ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { runCatching { uriHandler.openUri(src.uri) } }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = "Open source",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = src.title,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isEstimateFirst) {
                    Button(
                        onClick = { onAddToEstimateAndPriceBook(buildEditedDraft(), false) },
                        enabled = !isLookingUp,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("barcode_add_to_estimate_button")
                    ) {
                        Text(stringResource(R.string.barcode_add_to_estimate))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { onSaveToPriceBookOnly(buildEditedDraft(), false) },
                            enabled = !isLookingUp,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("barcode_save_pricebook_button")
                        ) {
                            Text("Price Book Only", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { onAddToEstimateAndPriceBook(buildEditedDraft(), true) },
                            enabled = !isLookingUp,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("barcode_add_and_scan_another_button")
                        ) {
                            Text("Add & Scan Next", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else {
                    Button(
                        onClick = { onSaveToPriceBookOnly(buildEditedDraft(), false) },
                        enabled = !isLookingUp,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("barcode_save_pricebook_button")
                    ) {
                        Text(stringResource(R.string.barcode_save_pricebook_only))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (hasActiveEstimate) {
                            FilledTonalButton(
                                onClick = { onAddToEstimateAndPriceBook(buildEditedDraft(), false) },
                                enabled = !isLookingUp,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("barcode_add_to_estimate_button")
                            ) {
                                Text(stringResource(R.string.barcode_add_to_estimate), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        OutlinedButton(
                            onClick = { onSaveToPriceBookOnly(buildEditedDraft(), true) },
                            enabled = !isLookingUp,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("barcode_save_and_scan_another_button")
                        ) {
                            Text(stringResource(R.string.barcode_scan_another), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

private fun formatBarcodeType(format: Int): String = when (format) {
    Barcode.FORMAT_QR_CODE -> "QR Code"
    Barcode.FORMAT_UPC_A -> "UPC-A"
    Barcode.FORMAT_UPC_E -> "UPC-E"
    Barcode.FORMAT_EAN_13 -> "EAN-13"
    Barcode.FORMAT_EAN_8 -> "EAN-8"
    Barcode.FORMAT_CODE_128 -> "Code 128"
    Barcode.FORMAT_CODE_39 -> "Code 39"
    Barcode.FORMAT_CODE_93 -> "Code 93"
    Barcode.FORMAT_ITF -> "ITF"
    Barcode.FORMAT_CODABAR -> "Codabar"
    Barcode.FORMAT_DATA_MATRIX -> "Data Matrix"
    Barcode.FORMAT_PDF417 -> "PDF417"
    Barcode.FORMAT_AZTEC -> "Aztec"
    else -> "Barcode"
}
