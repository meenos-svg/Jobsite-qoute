package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.R
import com.example.data.PhotoSyncStatus
import com.example.data.ProjectPhotoCategory
import com.example.data.ProjectPhotoEntity
import com.example.domain.JobPhotoCompressor
import com.example.ui.theme.MonoNumberSmall
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Identifies whether a newly captured/picked photo attaches to the Job Overview
 * (`lineItemId == null`) or to a specific Estimate Line Item.
 */
data class PhotoAttachmentTarget(
    val lineItemId: Long? = null,
    val lineItemName: String = ""
) {
    val displayLabel: String
        get() = if (lineItemId != null && lineItemName.isNotBlank()) {
            "Line Item: $lineItemName"
        } else {
            "Job Overview"
        }
}

private enum class CrewGalleryScopeFilter(val label: String) {
    ALL("All"),
    JOB_OVERVIEW("Job Overview"),
    LINE_ITEMS("Line Items")
}

/**
 * Unified Capture / Gallery Picker + Caption dialog for adding job-site photos to either
 * the Job Overview or an individual Estimate Line Item.
 * Uses Android's zero-permission Photo Picker (`PickVisualMedia`) and FileProvider `TakePicture`.
 */
@Composable
fun AddJobPhotoDialog(
    target: PhotoAttachmentTarget,
    initialCategory: ProjectPhotoCategory = ProjectPhotoCategory.BEFORE,
    onConfirmPhoto: (
        uri: Uri,
        category: ProjectPhotoCategory,
        caption: String,
        target: PhotoAttachmentTarget,
        tempCameraFile: File?
    ) -> Unit,
    onNotify: (String) -> Unit,
    onDismiss: () -> Unit,
    estimateTitle: String = ""
) {
    val context = LocalContext.current
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var tempCameraFile by remember { mutableStateOf<File?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }
    var selectedCategory by remember { mutableStateOf(initialCategory) }
    var captionText by remember { mutableStateOf("") }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        val file = pendingCameraFile
        pendingCameraUri = null
        pendingCameraFile = null
        if (success && uri != null) {
            runCatching { tempCameraFile?.delete() }
            selectedUri = uri
            tempCameraFile = file
        } else {
            runCatching { file?.delete() }
        }
    }

    fun launchCamera() {
        runCatching {
            val captureDir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
            val tempFile = File(captureDir, "jobsite_photo_${UUID.randomUUID()}.jpg")
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                tempFile
            )
            pendingCameraFile = tempFile
            pendingCameraUri = contentUri
            takePictureLauncher.launch(contentUri)
        }.onFailure {
            pendingCameraFile = null
            pendingCameraUri = null
            onNotify("Unable to open camera right now.")
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCamera()
        } else {
            onNotify("Camera permission is needed to take job-site photos.")
        }
    }

    fun requestCamera() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            launchCamera()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // Play-Policy compliant zero-permission Android Photo Picker
    val pickPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            runCatching { tempCameraFile?.delete() }
            tempCameraFile = null
            selectedUri = uri
        }
    }

    AlertDialog(
        onDismissRequest = {
            runCatching { tempCameraFile?.delete() }
            onDismiss()
        },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.job_photos_dialog_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
                if (estimateTitle.isNotBlank()) {
                    Text(
                        text = "Saving to: $estimateTitle",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("add_photo_saving_to_label")
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Link,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = target.displayLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Source picker buttons (Camera or Gallery)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = { requestCamera() },
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("add_photo_camera_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoCamera,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.job_photos_take_camera),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            pickPhotoLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("add_photo_gallery_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.job_photos_pick_gallery),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Selected Photo Preview
                if (selectedUri != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    ) {
                        AsyncImage(
                            model = selectedUri,
                            contentDescription = "Selected job-site photo preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Surface(
                            color = Color.Black.copy(alpha = 0.62f),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(8.dp)
                        ) {
                            Text(
                                text = "Ready to compress & upload",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AddAPhoto,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = "Capture a site photo or pick from your gallery above.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Phase Tag
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Photo Tag",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ProjectPhotoCategory.ALL, key = { "add_cat_${it.wireValue}" }) { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = cat },
                                label = { Text(cat.label) },
                                modifier = Modifier.testTag("add_photo_category_${cat.wireValue}")
                            )
                        }
                    }
                }

                // Short Caption / Field Note
                OutlinedTextField(
                    value = captionText,
                    onValueChange = { captionText = it },
                    label = { Text(stringResource(R.string.job_photos_caption_label)) },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.job_photos_caption_placeholder),
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_photo_caption_input")
                )

                Text(
                    text = stringResource(R.string.job_photos_compression_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val uri = selectedUri ?: return@Button
                    val fileToPass = tempCameraFile
                    tempCameraFile = null
                    onConfirmPhoto(uri, selectedCategory, captionText.trim(), target, fileToPass)
                },
                enabled = selectedUri != null,
                modifier = Modifier.testTag("add_photo_save_button")
            ) {
                Icon(
                    imageVector = Icons.Default.CloudUpload,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.job_photos_save_upload))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    runCatching { tempCameraFile?.delete() }
                    onDismiss()
                }
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

/**
 * Clean Shared Crew Photo Gallery & Field Notes card displayed inside both the Estimate view
 * and the crew's Field Scope Summary. Shows thumbnails with uploader attribution, timestamp,
 * line-item links, captions, and tap-to-zoom full-screen inspection.
 */
@Composable
fun SharedCrewPhotoGalleryCard(
    title: String,
    subtitle: String,
    photos: List<ProjectPhotoEntity>,
    onAddJobPhoto: () -> Unit,
    onOpenPhoto: (ProjectPhotoEntity) -> Unit,
    testTagPrefix: String,
    modifier: Modifier = Modifier
) {
    var scopeFilter by remember { mutableStateOf(CrewGalleryScopeFilter.ALL) }
    val hasLineItemPhotos = remember(photos) { photos.any { it.isLineItemAttachment } }
    val hasJobOverviewPhotos = remember(photos) { photos.any { !it.isLineItemAttachment } }
    val filteredPhotos = remember(photos, scopeFilter) {
        when (scopeFilter) {
            CrewGalleryScopeFilter.ALL -> photos
            CrewGalleryScopeFilter.JOB_OVERVIEW -> photos.filter { !it.isLineItemAttachment }
            CrewGalleryScopeFilter.LINE_ITEMS -> photos.filter { it.isLineItemAttachment }
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("${testTagPrefix}_shared_photo_gallery_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.PhotoLibrary,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "$title (${photos.size})",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = onAddJobPhoto,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .height(44.dp)
                        .testTag("${testTagPrefix}_add_job_photo_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.AddAPhoto,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.job_photos_add_cta),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1
                    )
                }
            }

            if (hasLineItemPhotos && hasJobOverviewPhotos) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(CrewGalleryScopeFilter.entries, key = { "${testTagPrefix}_${it.name}" }) { filter ->
                        val count = when (filter) {
                            CrewGalleryScopeFilter.ALL -> photos.size
                            CrewGalleryScopeFilter.JOB_OVERVIEW -> photos.count { !it.isLineItemAttachment }
                            CrewGalleryScopeFilter.LINE_ITEMS -> photos.count { it.isLineItemAttachment }
                        }
                        FilterChip(
                            selected = scopeFilter == filter,
                            onClick = { scopeFilter = filter },
                            label = { Text("${filter.label} ($count)") },
                            modifier = Modifier.testTag("${testTagPrefix}_photo_filter_${filter.name.lowercase()}")
                        )
                    }
                }
            }

            if (filteredPhotos.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.job_photos_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(
                        items = filteredPhotos,
                        key = { "${testTagPrefix}_photo_${it.id}_${it.remotePhotoId}" }
                    ) { photo ->
                        SharedCrewPhotoThumbCard(
                            photo = photo,
                            onClick = { onOpenPhoto(photo) },
                            testTag = "${testTagPrefix}_photo_thumb_${photo.id}"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SharedCrewPhotoThumbCard(
    photo: ProjectPhotoEntity,
    onClick: () -> Unit,
    testTag: String
) {
    val imageModel = remember(photo.filePath, photo.downloadUrl, photo.thumbnailBase64) {
        JobPhotoCompressor.resolveImageModel(photo)
    }
    val category = photo.photoCategory()
    val syncStatus = photo.photoSyncStatus()
    val timestamp = remember(photo.takenAt) { formatSharedPhotoTimestamp(photo.takenAt) }
    val uploaderLabel = photo.uploadedByName.trim().ifBlank { "Crew" }

    Card(
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier
            .width(172.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (imageModel != null) {
                    AsyncImage(
                        model = imageModel,
                        contentDescription = photo.caption.ifBlank { "${category.label} job-site photo" },
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Top scrim
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.48f), Color.Transparent)
                            )
                        )
                )

                // Phase badge
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                ) {
                    Text(
                        text = category.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                // Cloud / Zoom icon badge
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.56f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(24.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = when (syncStatus) {
                                PhotoSyncStatus.SYNCED -> Icons.Default.CloudDone
                                PhotoSyncStatus.UPLOADING -> Icons.Default.CloudSync
                                else -> Icons.Default.ZoomIn
                            },
                            contentDescription = syncStatus.label,
                            tint = Color.White,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }

                // Line-item tag pill at bottom of thumbnail if linked to a line item
                if (photo.isLineItemAttachment && photo.lineItemName.isNotBlank()) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.68f),
                        shape = RoundedCornerShape(5.dp),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(6.dp)
                    ) {
                        Text(
                            text = photo.lineItemName,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = photo.caption.ifBlank { "Tap to view or add note…" },
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = if (photo.caption.isNotBlank()) FontWeight.Medium else FontWeight.Normal,
                        fontStyle = if (photo.caption.isNotBlank()) FontStyle.Normal else FontStyle.Italic
                    ),
                    color = if (photo.caption.isNotBlank()) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = "$uploaderLabel • $timestamp",
                        style = MonoNumberSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Compact inline attachment row shown on each Estimate line item (with "+ Add Photo" button
 * and clickable thumbnails) and in read-only mode on Field Scope Summary line items.
 */
@Composable
fun LineItemPhotoAttachmentRow(
    lineItemId: Long,
    photos: List<ProjectPhotoEntity>,
    onOpenPhoto: (ProjectPhotoEntity) -> Unit,
    onAddPhoto: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (photos.isEmpty() && onAddPhoto == null) return

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (photos.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(photos, key = { "li_${lineItemId}_photo_${it.id}_${it.remotePhotoId}" }) { photo ->
                    val model = remember(photo.filePath, photo.downloadUrl, photo.thumbnailBase64) {
                        JobPhotoCompressor.resolveImageModel(photo)
                    }
                    Surface(
                        onClick = { onOpenPhoto(photo) },
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.testTag("line_item_photo_thumb_${lineItemId}_${photo.id}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(end = if (photo.caption.isNotBlank()) 8.dp else 0.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                if (model != null) {
                                    AsyncImage(
                                        model = model,
                                        contentDescription = photo.caption.ifBlank { "Line item photo" },
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                            if (photo.caption.isNotBlank()) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = photo.caption,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.width(110.dp)
                                )
                            }
                        }
                    }
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }

        if (onAddPhoto != null) {
            Surface(
                onClick = onAddPhoto,
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .height(40.dp)
                    .testTag("line_item_add_photo_button_$lineItemId")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AddAPhoto,
                        contentDescription = "Add photo to line item",
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (photos.isEmpty()) stringResource(R.string.job_photos_add_cta) else "+ Photo",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Full-screen tap-to-zoom & pinch-to-zoom photo inspection dialog for estimators and field crew.
 * Displays uploader name, timestamp, attached line-item chip, caption/field note, cloud sync status,
 * prev/next navigation, and quick Edit / Delete controls.
 */
@Composable
fun FullScreenZoomablePhotoDialog(
    photos: List<ProjectPhotoEntity>,
    initialPhotoId: Long,
    onUpdatePhoto: ((photo: ProjectPhotoEntity, category: ProjectPhotoCategory, caption: String) -> Unit)? = null,
    onDeletePhoto: ((photo: ProjectPhotoEntity) -> Unit)? = null,
    onRetryUpload: ((photo: ProjectPhotoEntity) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    if (photos.isEmpty()) {
        onDismiss()
        return
    }

    var currentPhotoId by remember(initialPhotoId) { mutableStateOf(initialPhotoId) }
    val resolvedIndex = photos.indexOfFirst { it.id == currentPhotoId }.let { if (it >= 0) it else 0 }
    val photo = photos[resolvedIndex]

    var scale by remember(photo.id) { mutableFloatStateOf(1f) }
    var offset by remember(photo.id) { mutableStateOf(Offset.Zero) }
    var showEditNoteDialog by remember(photo.id) { mutableStateOf(false) }
    var photoPendingDelete by remember(photo.id) { mutableStateOf<ProjectPhotoEntity?>(null) }

    val imageModel = remember(photo.filePath, photo.downloadUrl, photo.thumbnailBase64) {
        JobPhotoCompressor.resolveImageModel(photo)
    }
    val category = photo.photoCategory()
    val syncStatus = photo.photoSyncStatus()
    val uploaderName = photo.uploadedByName.trim().ifBlank { "Team Member" }
    val timestamp = remember(photo.takenAt) { formatSharedPhotoTimestamp(photo.takenAt) }
    val sizeInfo = remember(photo.widthPx, photo.heightPx, photo.sizeBytes) {
        buildList {
            if (photo.widthPx > 0 && photo.heightPx > 0) add("${photo.widthPx}×${photo.heightPx}")
            val sz = JobPhotoCompressor.formatFileSize(photo.sizeBytes)
            if (sz.isNotBlank()) add(sz)
        }.joinToString(" • ")
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("fullscreen_zoomable_photo_dialog")
        ) {
            // Zoomable / Pannable Image Surface
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(photo.id) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(1f, 5f)
                            scale = newScale
                            offset = if (newScale > 1.01f) {
                                Offset(
                                    x = (offset.x + pan.x).coerceIn(-900f * (newScale - 1f), 900f * (newScale - 1f)),
                                    y = (offset.y + pan.y).coerceIn(-900f * (newScale - 1f), 900f * (newScale - 1f))
                                )
                            } else {
                                Offset.Zero
                            }
                        }
                    }
                    .pointerInput(photo.id) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.15f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                if (imageModel != null) {
                    AsyncImage(
                        model = imageModel,
                        contentDescription = photo.caption.ifBlank { "${category.label} job-site photo" },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y
                            )
                    )
                }
            }

            // Top Controls Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("zoom_viewer_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close full-screen photo viewer",
                            tint = Color.White
                        )
                    }
                    Column {
                        Text(
                            text = if (photos.size > 1) "${resolvedIndex + 1} / ${photos.size}" else category.label,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                        Text(
                            text = if (scale > 1.05f) {
                                "Zoom ${String.format(Locale.US, "%.1fx", scale)} • Double-tap to reset"
                            } else {
                                stringResource(R.string.job_photos_zoom_hint)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.78f)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (scale > 1.05f) {
                        IconButton(
                            onClick = {
                                scale = 1f
                                offset = Offset.Zero
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ZoomOutMap,
                                contentDescription = "Reset zoom",
                                tint = Color.White
                            )
                        }
                    }
                    if (onUpdatePhoto != null) {
                        IconButton(
                            onClick = { showEditNoteDialog = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("zoom_viewer_edit_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit photo note",
                                tint = Color.White
                            )
                        }
                    }
                    if (onDeletePhoto != null) {
                        IconButton(
                            onClick = { photoPendingDelete = photo },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("zoom_viewer_delete_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Delete photo",
                                tint = Color(0xFFFF8A80)
                            )
                        }
                    }
                }
            }

            // Prev / Next Gallery Navigation Arrows
            if (resolvedIndex > 0) {
                Surface(
                    onClick = { currentPhotoId = photos[resolvedIndex - 1].id },
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.56f),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 12.dp)
                        .size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Previous photo",
                            tint = Color.White
                        )
                    }
                }
            }
            if (resolvedIndex < photos.lastIndex) {
                Surface(
                    onClick = { currentPhotoId = photos[resolvedIndex + 1].id },
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.56f),
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 12.dp)
                        .size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Next photo",
                            tint = Color.White
                        )
                    }
                }
            }

            // Bottom Caption, Line-Item Link, Uploader & Sync Attribution Overlay
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                        )
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = category.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }

                    if (photo.isLineItemAttachment && photo.lineItemName.isNotBlank()) {
                        Surface(
                            color = Color.White.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Link,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = photo.lineItemName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    val canRetry = onRetryUpload != null &&
                        (syncStatus == PhotoSyncStatus.ERROR || syncStatus == PhotoSyncStatus.LOCAL_ONLY || syncStatus == PhotoSyncStatus.STORAGE_PENDING)
                    Surface(
                        onClick = { if (canRetry) onRetryUpload(photo) },
                        enabled = canRetry,
                        color = when (syncStatus) {
                            PhotoSyncStatus.SYNCED -> Color(0xFF1B5E20).copy(alpha = 0.85f)
                            PhotoSyncStatus.ERROR -> Color(0xFFB71C1C).copy(alpha = 0.85f)
                            else -> Color.White.copy(alpha = 0.18f)
                        },
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (syncStatus == PhotoSyncStatus.SYNCED) {
                                    Icons.Default.CloudDone
                                } else {
                                    Icons.Default.CloudUpload
                                },
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = syncStatus.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                }

                Text(
                    text = photo.caption.ifBlank { "No field note added yet." },
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (photo.caption.isNotBlank()) FontWeight.Medium else FontWeight.Normal,
                        fontStyle = if (photo.caption.isNotBlank()) FontStyle.Normal else FontStyle.Italic
                    ),
                    color = if (photo.caption.isNotBlank()) Color.White else Color.White.copy(alpha = 0.72f)
                )

                Text(
                    text = buildString {
                        append("Uploaded by $uploaderName • $timestamp")
                        if (sizeInfo.isNotBlank()) append(" • $sizeInfo")
                    },
                    style = MonoNumberSmall,
                    color = Color.White.copy(alpha = 0.76f)
                )
            }
        }
    }

    if (showEditNoteDialog && onUpdatePhoto != null) {
        var editedCategory by remember(photo.id, photo.category) { mutableStateOf(photo.photoCategory()) }
        var editedCaption by remember(photo.id, photo.caption) { mutableStateOf(photo.caption) }

        AlertDialog(
            onDismissRequest = { showEditNoteDialog = false },
            title = { Text("Edit Photo Note & Tag") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ProjectPhotoCategory.ALL, key = { "zoom_edit_${it.wireValue}" }) { cat ->
                            FilterChip(
                                selected = editedCategory == cat,
                                onClick = { editedCategory = cat },
                                label = { Text(cat.label) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = editedCaption,
                        onValueChange = { editedCaption = it },
                        label = { Text(stringResource(R.string.job_photos_caption_label)) },
                        placeholder = { Text(stringResource(R.string.job_photos_caption_placeholder)) },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdatePhoto(photo, editedCategory, editedCaption)
                        showEditNoteDialog = false
                    }
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditNoteDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    photoPendingDelete?.let { target ->
        val photoLabel = target.caption.trim().ifBlank {
            "${target.photoCategory().label} job photo"
        }
        DeleteConfirmationDialog(
            entityLabel = "Job Photo",
            itemName = photoLabel,
            consequenceDetail = "This photo will be removed from the shared job gallery.",
            testTagPrefix = "zoom_viewer_photo",
            onConfirm = {
                val nextPhoto = photos.getOrNull(resolvedIndex + 1)
                    ?: photos.getOrNull(resolvedIndex - 1)
                photoPendingDelete = null
                onDeletePhoto?.invoke(target)
                if (nextPhoto != null) {
                    currentPhotoId = nextPhoto.id
                } else {
                    onDismiss()
                }
            },
            onDismiss = { photoPendingDelete = null }
        )
    }
}

internal fun formatSharedPhotoTimestamp(epochMs: Long): String {
    if (epochMs <= 0L) return "Just now"
    return SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(epochMs))
}
