package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/** Takes a picture of a receipt and has it read. The review that follows asks which job it goes on. */
@Composable
internal fun rememberReceiptScanner(isOnline: Boolean, viewModel: JobSiteViewModel): () -> Unit {
    val context = LocalContext.current
    // Saved, because the phone can close the app while the camera is open
    var pendingPath by rememberSaveable { mutableStateOf<String?>(null) }
    fun uriOf(file: File) = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val file = pendingPath?.let(::File)
        pendingPath = null
        if (success && file != null) viewModel.scanReceiptImage(uriOf(file), tempFileToDelete = file)
        else runCatching { file?.delete() }
    }

    fun openCamera() {
        runCatching {
            val captureDir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
            val file = File(captureDir, "receipt_capture_${UUID.randomUUID()}.jpg")
            pendingPath = file.path
            takePhoto.launch(uriOf(file))
        }.onFailure {
            viewModel.notifyMessage("Camera unavailable on this device. Try scanning from Price Book > Photos.")
        }
    }

    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) openCamera()
        else viewModel.notifyMessage("Camera permission denied. Enable camera access or scan receipts from Price Book.")
    }

    return {
        when {
            !isOnline -> viewModel.notifyMessage("You're offline. Connect to the internet to scan receipts with AI.")
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED -> openCamera()
            else -> askPermission.launch(Manifest.permission.CAMERA)
        }
    }
}
