package com.example.ui

import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Folder
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.R
import com.example.data.ProjectPhotoCategory
import com.example.data.ProjectPhotoEntity
import com.example.domain.BeforeAfterPhotoPair
import com.example.domain.JobPhotoCompressor
import com.example.domain.ProjectPhotoGalleryOrganizer
import com.example.ui.theme.MonoNumberSmall
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Dedicated per-estimate Project Photo Gallery component for documenting job progress across
 * categories (Before, During, After, Issue / Punch) with captions, timestamps, full-screen
 * inspection, and Before vs. After comparison.
 */
@Composable
fun ProjectPhotoGalleryCard(
    estimateId: Long?,
    photos: List<ProjectPhotoEntity>,
    onAddPhotos: (
        uris: List<Uri>,
        category: ProjectPhotoCategory,
        caption: String,
        tempFileToDelete: File?,
        onSaved: ((List<ProjectPhotoEntity>) -> Unit)?
    ) -> Unit,
    onUpdatePhoto: (photo: ProjectPhotoEntity, category: ProjectPhotoCategory, caption: String) -> Unit,
    onDeletePhoto: (photo: ProjectPhotoEntity) -> Unit,
    onNotify: (String) -> Unit,
    isAdmin: Boolean = true,
    onOpenZoomViewer: ((ProjectPhotoEntity) -> Unit)? = null,
    scopeAiState: AiTaskState = AiTaskState.Idle,
    hasFieldNotes: Boolean = false,
    legacyPhotoCount: Int = 0,
    onGenerateScope: (() -> Unit)? = null,
    onDismissScopeError: (() -> Unit)? = null,
    /** Name of the estimate new photos are saved to, shown so it's never a guess. */
    estimateTitle: String = "",
    /** Other estimates a photo can be moved to (id to display name). */
    moveTargets: List<Pair<Long, String>> = emptyList(),
    onMovePhoto: ((ProjectPhotoEntity, Long) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    // Null = All categories
    var selectedFilter by remember(estimateId) { mutableStateOf<ProjectPhotoCategory?>(null) }
    // Category automatically tagged onto newly captured/picked photos
    var uploadCategory by remember(estimateId) { mutableStateOf(ProjectPhotoCategory.BEFORE) }

    var activePhotoForViewer by remember(estimateId) { mutableStateOf<ProjectPhotoEntity?>(null) }
    var photoPendingDelete by remember(estimateId) { mutableStateOf<ProjectPhotoEntity?>(null) }
    var showFullGallerySheet by remember(estimateId) { mutableStateOf(false) }
    var showBeforeAfterDialog by remember(estimateId) { mutableStateOf(false) }

    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }

    val stats = remember(photos) { ProjectPhotoGalleryOrganizer.computeStats(photos) }
    val filteredPhotos = remember(photos, selectedFilter) {
        ProjectPhotoGalleryOrganizer.filterPhotos(photos, selectedFilter)
    }
    val beforeAfterPair = remember(photos) {
        ProjectPhotoGalleryOrganizer.buildBeforeAfterPair(photos)
    }

    val takeGalleryPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        val file = pendingCameraFile
        pendingCameraUri = null
        pendingCameraFile = null
        if (success && uri != null) {
            onAddPhotos(listOf(uri), uploadCategory, "", file) { savedList ->
                savedList.firstOrNull()?.let { newlySaved ->
                    activePhotoForViewer = newlySaved
                }
            }
        } else {
            runCatching { file?.delete() }
        }
    }

    fun launchCameraCapture() {
        runCatching {
            val captureDir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
            val tempFile = File(captureDir, "gallery_capture_${UUID.randomUUID()}.jpg")
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                tempFile
            )
            pendingCameraFile = tempFile
            pendingCameraUri = contentUri
            takeGalleryPhotoLauncher.launch(contentUri)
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
            launchCameraCapture()
        } else {
            onNotify("Camera permission is needed to capture progress photos.")
        }
    }

    fun requestCameraAndCapture() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            launchCameraCapture()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // Zero-permission Android Photo Picker (Play Policy compliant)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 12)
    ) { uris ->
        if (uris.isNotEmpty()) {
            onAddPhotos(uris, uploadCategory, "", null) { savedList ->
                if (savedList.size == 1) {
                    activePhotoForViewer = savedList.first()
                }
            }
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("project_photo_gallery_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header Row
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${stringResource(R.string.gallery_title)} (${stats.totalCount})",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            InfoTip(HelpTopics.PhotoGallery)
                        }
                        Text(
                            text = stringResource(R.string.gallery_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (stats.hasBeforeAndAfter) {
                    TextButton(
                        onClick = { showBeforeAfterDialog = true },
                        modifier = Modifier.testTag("gallery_compare_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Compare,
                            contentDescription = "Compare Before and After",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.gallery_compare_before_after))
                    }
                }
            }

            // Phase Filter Chips (All / Before / During / After / Issue)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item(key = "filter_all") {
                    FilterChip(
                        selected = selectedFilter == null,
                        onClick = { selectedFilter = null },
                        label = { Text("All (${stats.totalCount})") },
                        modifier = Modifier.testTag("gallery_filter_all")
                    )
                }
                items(ProjectPhotoCategory.ALL, key = { it.wireValue }) { cat ->
                    val count = stats.countFor(cat)
                    FilterChip(
                        selected = selectedFilter == cat,
                        onClick = {
                            selectedFilter = cat
                            uploadCategory = cat
                        },
                        label = { Text("${cat.label} ($count)") },
                        modifier = Modifier.testTag("gallery_filter_${cat.wireValue}")
                    )
                }
            }

            // Capture / Import Target Phase Selector + Buttons
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (estimateTitle.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.testTag("gallery_saving_to_label")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Saving to: $estimateTitle",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Tag new photos as:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            items(ProjectPhotoCategory.ALL, key = { "tag_${it.wireValue}" }) { cat ->
                                val isTarget = uploadCategory == cat
                                val (bg, fg) = categoryColors(cat)
                                Surface(
                                    onClick = { uploadCategory = cat },
                                    color = if (isTarget) bg else MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(
                                        width = if (isTarget) 1.5.dp else 1.dp,
                                        color = if (isTarget) fg else MaterialTheme.colorScheme.outlineVariant
                                    ),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.testTag("gallery_target_phase_${cat.wireValue}")
                                ) {
                                    Text(
                                        text = cat.label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (isTarget) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (isTarget) fg else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { requestCameraAndCapture() },
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("gallery_take_photo_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.PhotoCamera,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.gallery_take_photo),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("gallery_pick_photos_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.AddPhotoAlternate,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.gallery_pick_photos),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Photo Grid or Empty State
            if (filteredPhotos.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = if (selectedFilter == null) {
                                stringResource(R.string.gallery_empty_state)
                            } else {
                                "No \"${selectedFilter!!.label}\" photos yet. Tap Take Photo or From Library above to add progress documentation."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                val previewPhotos = filteredPhotos.take(6)
                val rows = previewPhotos.chunked(2)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows.forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            pair.forEach { photo ->
                                GalleryPhotoTile(
                                    photo = photo,
                                    onClick = { activePhotoForViewer = photo },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }

                if (filteredPhotos.size > 6 || stats.totalCount > 2) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${stats.captionedCount} of ${stats.totalCount} captioned • Tap any photo to edit",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { showFullGallerySheet = true },
                            modifier = Modifier.testTag("gallery_open_full_sheet_button")
                        ) {
                            Text(
                                text = if (filteredPhotos.size > 6) {
                                    "View All (${filteredPhotos.size})"
                                } else {
                                    stringResource(R.string.gallery_view_all)
                                }
                            )
                        }
                    }
                }
            }

            // Unified AI Scope Takeoff CTA (Admin / Estimator only)
            if (isAdmin && onGenerateScope != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val totalUsablePhotos = (stats.totalCount + legacyPhotoCount).coerceAtLeast(0)
                val isAiLoading = scopeAiState is AiTaskState.Loading
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = when {
                            totalUsablePhotos > 0 && hasFieldNotes ->
                                "Ready to analyze ${totalUsablePhotos.coerceAtMost(8)} gallery photo(s) + field notes and match Company Price Book items."
                            totalUsablePhotos > 0 ->
                                "Ready to analyze ${totalUsablePhotos.coerceAtMost(8)} gallery photo(s) and match Company Price Book items."
                            hasFieldNotes ->
                                "Ready to extract scope items from your field notes and match Company Price Book items."
                            else ->
                                "Add photos above or field notes below to auto-generate line items into the Quote tab."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = onGenerateScope,
                        enabled = !isAiLoading,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        shape = MaterialTheme.shapes.medium,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("generate_scope_button")
                    ) {
                        if (isAiLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.5.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = scopeAiState.statusMessage,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 2,
                                textAlign = TextAlign.Center,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.estimate_generate_scope),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 2,
                                textAlign = TextAlign.Center,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (isAiLoading) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    AnimatedVisibility(visible = scopeAiState is AiTaskState.Error) {
                        val errMsg = (scopeAiState as? AiTaskState.Error)?.message.orEmpty()
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = "Scope extraction error",
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = errMsg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                if (onDismissScopeError != null) {
                                    TextButton(onClick = onDismissScopeError) {
                                        Text("Dismiss")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Full-screen Photo Detail & Caption/Category Editor Dialog
    activePhotoForViewer?.let { currentSelected ->
        // Keep synced with latest DB entity in case user edits/navigates
        val activeList = if (filteredPhotos.any { it.id == currentSelected.id }) filteredPhotos else photos
        val resolvedIndex = activeList.indexOfFirst { it.id == currentSelected.id }
        val latestPhoto = activeList.getOrNull(resolvedIndex) ?: currentSelected

        ProjectPhotoDetailDialog(
            photo = latestPhoto,
            positionIndex = resolvedIndex.coerceAtLeast(0),
            totalInSet = activeList.size.coerceAtLeast(1),
            onNavigatePrevious = if (resolvedIndex > 0) {
                { activePhotoForViewer = activeList[resolvedIndex - 1] }
            } else null,
            onNavigateNext = if (resolvedIndex >= 0 && resolvedIndex < activeList.lastIndex) {
                { activePhotoForViewer = activeList[resolvedIndex + 1] }
            } else null,
            onSave = { newCategory, newCaption ->
                onUpdatePhoto(latestPhoto, newCategory, newCaption)
                activePhotoForViewer = latestPhoto.copy(
                    category = newCategory.wireValue,
                    caption = newCaption.trim()
                )
            },
            onDelete = if (isAdmin) {
                { photoPendingDelete = latestPhoto }
            } else null,
            moveTargets = if (isAdmin && onMovePhoto != null) moveTargets else emptyList(),
            onMove = { targetId ->
                onMovePhoto?.invoke(latestPhoto, targetId)
                activePhotoForViewer = null
            },
            onOpenZoom = onOpenZoomViewer?.let { openZoom ->
                {
                    activePhotoForViewer = null
                    openZoom(latestPhoto)
                }
            },
            onDismiss = { activePhotoForViewer = null }
        )
    }

    if (isAdmin) {
        photoPendingDelete?.let { pending ->
            val photoLabel = pending.caption.trim().ifBlank {
                "${pending.photoCategory().label} Job Photo"
            }
            DeleteConfirmationDialog(
                entityLabel = "Job Photo",
                itemName = photoLabel,
                consequenceDetail = "This permanently removes the photo from the shared job gallery.",
                testTagPrefix = "delete_photo_${pending.id}",
                onConfirm = {
                    onDeletePhoto(pending)
                    photoPendingDelete = null
                    activePhotoForViewer = null
                },
                onDismiss = { photoPendingDelete = null }
            )
        }
    }

    // Full Gallery Modal Bottom Sheet (Searchable + Organized by Phase)
    if (showFullGallerySheet) {
        FullProjectGallerySheet(
            photos = photos,
            initialFilter = selectedFilter,
            onSelectPhoto = { photo ->
                showFullGallerySheet = false
                activePhotoForViewer = photo
            },
            onOpenCompare = if (stats.hasBeforeAndAfter) {
                {
                    showFullGallerySheet = false
                    showBeforeAfterDialog = true
                }
            } else null,
            onDismiss = { showFullGallerySheet = false }
        )
    }

    // Before vs. After Side-by-Side Comparison Dialog
    if (showBeforeAfterDialog && beforeAfterPair != null) {
        BeforeAfterComparisonDialog(
            pair = beforeAfterPair,
            onDismiss = { showBeforeAfterDialog = false }
        )
    }
}

@Composable
private fun GalleryPhotoTile(
    photo: ProjectPhotoEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val category = photo.photoCategory()
    val (badgeBg, badgeFg) = categoryColors(category)
    val timestamp = remember(photo.takenAt) { formatPhotoTimestamp(photo.takenAt) }
    val uploaderLabel = photo.uploadedByName.trim().ifBlank { "Crew" }
    val imageModel = remember(photo.filePath, photo.downloadUrl, photo.thumbnailBase64) {
        JobPhotoCompressor.resolveImageModel(photo)
    }

    Card(
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag("gallery_photo_tile_${photo.id}")
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                AsyncImage(
                    model = imageModel,
                    contentDescription = photo.caption.ifBlank { "${category.label} project photo" },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )

                // Top scrim for badge legibility
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent)
                            )
                        )
                )

                // Category badge
                Surface(
                    color = badgeBg,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                ) {
                    Text(
                        text = category.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = badgeFg,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }

                // Edit indicator badge
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.52f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(26.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit photo caption and category",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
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
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = photo.caption.ifBlank { "Tap to add caption…" },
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FullProjectGallerySheet(
    photos: List<ProjectPhotoEntity>,
    initialFilter: ProjectPhotoCategory?,
    onSelectPhoto: (ProjectPhotoEntity) -> Unit,
    onOpenCompare: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(initialFilter) }

    val stats = remember(photos) { ProjectPhotoGalleryOrganizer.computeStats(photos) }
    val filtered = remember(photos, activeFilter, searchQuery) {
        ProjectPhotoGalleryOrganizer.filterPhotos(photos, activeFilter, searchQuery)
    }
    val phaseGroups = remember(filtered) {
        ProjectPhotoGalleryOrganizer.groupByPhase(filtered)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${stringResource(R.string.gallery_title)} (${photos.size})",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "${stats.captionedCount} captioned • Grouped by project phase",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (onOpenCompare != null) {
                    FilledTonalButton(
                        onClick = onOpenCompare,
                        modifier = Modifier.height(44.dp)
                    ) {
                        Icon(Icons.Default.Compare, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.gallery_compare_before_after))
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search captions") },
                placeholder = { Text("Search captions or phase (Before, During, After)…") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("gallery_sheet_search_input")
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = activeFilter == null,
                        onClick = { activeFilter = null },
                        label = { Text("All (${stats.totalCount})") }
                    )
                }
                items(ProjectPhotoCategory.ALL, key = { "sheet_${it.wireValue}" }) { cat ->
                    FilterChip(
                        selected = activeFilter == cat,
                        onClick = { activeFilter = cat },
                        label = { Text("${cat.label} (${stats.countFor(cat)})") }
                    )
                }
            }

            if (phaseGroups.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No photos match your current filter or caption search.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    phaseGroups.forEach { group ->
                        item(key = "header_${group.category.wireValue}") {
                            val (bg, fg) = categoryColors(group.category)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    color = bg,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = group.category.label,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = fg,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                                Text(
                                    text = "${group.photos.size} photo(s)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        val chunkedRows = group.photos.chunked(2)
                        items(
                            items = chunkedRows,
                            key = { row -> "row_${group.category.wireValue}_${row.first().id}" }
                        ) { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                pair.forEach { photo ->
                                    GalleryPhotoTile(
                                        photo = photo,
                                        onClick = { onSelectPhoto(photo) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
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
private fun ProjectPhotoDetailDialog(
    photo: ProjectPhotoEntity,
    positionIndex: Int,
    totalInSet: Int,
    onNavigatePrevious: (() -> Unit)?,
    onNavigateNext: (() -> Unit)?,
    onSave: (category: ProjectPhotoCategory, caption: String) -> Unit,
    onDelete: (() -> Unit)?,
    onOpenZoom: (() -> Unit)? = null,
    moveTargets: List<Pair<Long, String>> = emptyList(),
    onMove: (Long) -> Unit = {},
    onDismiss: () -> Unit
) {
    var showMoveMenu by remember(photo.id) { mutableStateOf(false) }
    var selectedCategory by remember(photo.id, photo.category) { mutableStateOf(photo.photoCategory()) }
    var captionText by remember(photo.id, photo.caption) { mutableStateOf(photo.caption) }
    val timestamp = remember(photo.takenAt) { formatPhotoTimestamp(photo.takenAt) }
    val uploaderLabel = photo.uploadedByName.trim().ifBlank { "Crew" }
    val imageModel = remember(photo.filePath, photo.downloadUrl, photo.thumbnailBase64) {
        JobPhotoCompressor.resolveImageModel(photo)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.gallery_edit_photo_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                if (totalInSet > 1) {
                    Text(
                        text = "${positionIndex + 1} / $totalInSet",
                        style = MonoNumberSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
                // Full preview box with optional prev/next controls & full-screen zoom trigger
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .then(
                            if (onOpenZoom != null) Modifier.clickable(onClick = onOpenZoom) else Modifier
                        )
                ) {
                    AsyncImage(
                        model = imageModel,
                        contentDescription = captionText.ifBlank { "${selectedCategory.label} photo" },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (onOpenZoom != null) {
                        Surface(
                            onClick = onOpenZoom,
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.58f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.ZoomOutMap,
                                    contentDescription = "Open full-screen zoom viewer",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    if (onNavigatePrevious != null) {
                        Surface(
                            onClick = onNavigatePrevious,
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.55f),
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(8.dp)
                                .size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Previous photo",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                    if (onNavigateNext != null) {
                        Surface(
                            onClick = onNavigateNext,
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.55f),
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(8.dp)
                                .size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = "Next photo",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "Uploaded by $uploaderLabel • $timestamp",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Phase Category Chips
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Project Phase Category",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ProjectPhotoCategory.ALL, key = { "edit_${it.wireValue}" }) { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = cat },
                                label = { Text(cat.label) },
                                modifier = Modifier.testTag("gallery_edit_category_${cat.wireValue}")
                            )
                        }
                    }
                }

                // Caption Editor
                OutlinedTextField(
                    value = captionText,
                    onValueChange = { captionText = it },
                    label = { Text("Progress Caption / Note") },
                    placeholder = { Text(stringResource(R.string.gallery_caption_placeholder)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("gallery_caption_input")
                )

                if (moveTargets.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Box {
                        TextButton(
                            onClick = { showMoveMenu = true },
                            modifier = Modifier.testTag("gallery_move_photo_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.DriveFileMove,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Move to another estimate")
                        }
                        DropdownMenu(
                            expanded = showMoveMenu,
                            onDismissRequest = { showMoveMenu = false }
                        ) {
                            moveTargets.forEach { (targetId, label) ->
                                DropdownMenuItem(
                                    text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    onClick = {
                                        showMoveMenu = false
                                        onMove(targetId)
                                    },
                                    modifier = Modifier.testTag("gallery_move_target_$targetId")
                                )
                            }
                        }
                    }
                }

                if (onDelete != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    TextButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier
                            .align(Alignment.Start)
                            .testTag("gallery_delete_photo_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Delete Photo")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(selectedCategory, captionText)
                    onDismiss()
                },
                modifier = Modifier.testTag("gallery_save_photo_button")
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun BeforeAfterComparisonDialog(
    pair: BeforeAfterPhotoPair,
    onDismiss: () -> Unit
) {
    var beforeIndex by remember { mutableIntStateOf(0) }
    var afterIndex by remember { mutableIntStateOf(0) }

    val beforePhoto = pair.beforePhotos[beforeIndex.coerceIn(0, pair.beforePhotos.lastIndex)]
    val afterPhoto = pair.afterPhotos[afterIndex.coerceIn(0, pair.afterPhotos.lastIndex)]

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.gallery_compare_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ComparisonPhotoPane(
                    label = "BEFORE",
                    photo = beforePhoto,
                    index = beforeIndex,
                    total = pair.beforePhotos.size,
                    badgeBg = MaterialTheme.colorScheme.secondaryContainer,
                    badgeFg = MaterialTheme.colorScheme.onSecondaryContainer,
                    onPrevious = if (pair.beforePhotos.size > 1) {
                        { beforeIndex = (beforeIndex - 1 + pair.beforePhotos.size) % pair.beforePhotos.size }
                    } else null,
                    onNext = if (pair.beforePhotos.size > 1) {
                        { beforeIndex = (beforeIndex + 1) % pair.beforePhotos.size }
                    } else null
                )

                ComparisonPhotoPane(
                    label = "AFTER",
                    photo = afterPhoto,
                    index = afterIndex,
                    total = pair.afterPhotos.size,
                    badgeBg = MaterialTheme.colorScheme.tertiaryContainer,
                    badgeFg = MaterialTheme.colorScheme.onTertiaryContainer,
                    onPrevious = if (pair.afterPhotos.size > 1) {
                        { afterIndex = (afterIndex - 1 + pair.afterPhotos.size) % pair.afterPhotos.size }
                    } else null,
                    onNext = if (pair.afterPhotos.size > 1) {
                        { afterIndex = (afterIndex + 1) % pair.afterPhotos.size }
                    } else null
                )
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun ComparisonPhotoPane(
    label: String,
    photo: ProjectPhotoEntity,
    index: Int,
    total: Int,
    badgeBg: Color,
    badgeFg: Color,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(color = badgeBg, shape = RoundedCornerShape(6.dp)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = badgeFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                if (total > 1 && onPrevious != null && onNext != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onPrevious, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Previous $label photo",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = "${index + 1}/$total",
                            style = MonoNumberSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        IconButton(onClick = onNext, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = "Next $label photo",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                } else {
                    Text(
                        text = formatPhotoTimestamp(photo.takenAt),
                        style = MonoNumberSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            val comparisonModel = remember(photo.filePath, photo.downloadUrl, photo.thumbnailBase64) {
                JobPhotoCompressor.resolveImageModel(photo)
            }
            AsyncImage(
                model = comparisonModel,
                contentDescription = photo.caption.ifBlank { "$label comparison photo" },
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(155.dp)
            )

            if (photo.caption.isNotBlank()) {
                Text(
                    text = photo.caption,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun categoryColors(category: ProjectPhotoCategory): Pair<Color, Color> = when (category) {
    ProjectPhotoCategory.BEFORE ->
        MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    ProjectPhotoCategory.DURING ->
        MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    ProjectPhotoCategory.AFTER ->
        MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    ProjectPhotoCategory.ISSUE ->
        MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
}

private fun formatPhotoTimestamp(epochMs: Long): String {
    val formatter = SimpleDateFormat("MMM d, h:mm a", Locale.US)
    return formatter.format(Date(epochMs))
}
