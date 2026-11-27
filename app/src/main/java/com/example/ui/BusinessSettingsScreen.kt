package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.CloudCompanyMember
import com.example.data.CloudSyncUiState
import com.example.data.GlobalSettings
import java.io.File
import java.util.UUID

/**
 * Full-screen Business Info & Settings view triggered from the top-left header wrench icon.
 * - Company Admins (`syncState.isAdmin`) can upload/remove the Company Logo, edit and save all
 *   business contact/address/license fields, and manage the Company Invite Code & Team Members.
 * - Crew Members (`!syncState.isAdmin`) see a clean read-only Company Contact & Credentials card.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BusinessSettingsScreen(
    settings: GlobalSettings,
    syncState: CloudSyncUiState,
    snackbarHostState: SnackbarHostState,
    onSaveBusinessProfile: (
        businessName: String,
        phone: String,
        email: String,
        address: String,
        city: String,
        state: String,
        zipCode: String,
        licensesRaw: String,
        website: String
    ) -> Unit,
    onUploadLogo: (Uri, File?) -> Unit,
    onRemoveLogo: () -> Unit,
    onCopyInviteCode: (String) -> Unit,
    onRegenerateInviteCode: () -> Unit,
    onUpdateMemberRole: (CloudCompanyMember, String) -> Unit,
    onRemoveMember: (CloudCompanyMember) -> Unit,
    onSaveCustomGeminiKey: (String) -> Unit,
    onTestCustomGeminiKey: (String) -> Unit,
    onClearCustomGeminiKey: () -> Unit,
    onNotify: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val isAdmin = syncState.isAdmin

    val hasValidLogo = remember(settings.contractorLogoPath, settings.contractorLogoDataUrl) {
        (settings.contractorLogoPath.isNotBlank() && File(settings.contractorLogoPath).exists()) ||
            settings.contractorLogoDataUrl.trim().startsWith("data:image/")
    }

    // Form state synced with latest saved settings
    var businessName by remember(settings.contractorCompany) { mutableStateOf(settings.contractorCompany) }
    var phone by remember(settings.contractorPhone) { mutableStateOf(settings.contractorPhone) }
    var email by remember(settings.contractorEmail) { mutableStateOf(settings.contractorEmail) }
    var address by remember(settings.contractorAddress) { mutableStateOf(settings.contractorAddress) }
    var city by remember(settings.contractorCity) { mutableStateOf(settings.contractorCity) }
    var stateCode by remember(settings.contractorState) { mutableStateOf(settings.contractorState) }
    var zipCode by remember(settings.contractorZip) { mutableStateOf(settings.contractorZip) }
    var licensesInput by remember(settings.contractorLicenses) { mutableStateOf(settings.singleLineLicenses) }
    var website by remember(settings.contractorWebsite) { mutableStateOf(settings.contractorWebsite) }

    var showRemoveLogoConfirm by remember { mutableStateOf(false) }

    // Zero-permission Photo Picker for gallery upload
    val pickLogoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onUploadLogo(uri, null)
        }
    }

    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }

    val takeLogoPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val capturedUri = pendingCameraUri
        val capturedFile = pendingCameraFile
        pendingCameraUri = null
        pendingCameraFile = null
        if (success && capturedUri != null) {
            onUploadLogo(capturedUri, capturedFile)
        } else {
            runCatching { capturedFile?.delete() }
        }
    }

    fun launchCameraCapture() {
        runCatching {
            val captureDir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
            val tempFile = File(captureDir, "business_logo_${UUID.randomUUID()}.jpg")
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                tempFile
            )
            pendingCameraFile = tempFile
            pendingCameraUri = contentUri
            takeLogoPhotoLauncher.launch(contentUri)
        }.onFailure {
            onNotify("Camera unavailable on this device. Try uploading from Gallery.")
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            onNotify("Camera permission denied. You can still upload a logo from Gallery.")
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        titleContentColor = MaterialTheme.colorScheme.onSecondary,
                        navigationIconContentColor = MaterialTheme.colorScheme.onSecondary
                    ),
                    navigationIcon = {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("business_settings_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.business_settings_back_cd)
                            )
                        }
                    },
                    title = {
                        Text(
                            text = stringResource(R.string.business_settings_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        },
        modifier = Modifier
            .fillMaxSize()
            .testTag("business_settings_screen")
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (isAdmin) {
                    // 1. Company Logo Uploader Card
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_logo_card")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.business_settings_logo_title),
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    InfoTip(HelpTopics.CompanyLogo)
                                }
                                Text(
                                    text = stringResource(R.string.business_settings_logo_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Preview box with red X remove button when logo is set
                                Box(
                                    modifier = Modifier.size(104.dp)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(if (hasValidLogo) Color.White else MaterialTheme.colorScheme.surfaceContainerLow)
                                            .border(
                                                width = 1.dp,
                                                color = MaterialTheme.colorScheme.outlineVariant,
                                                shape = RoundedCornerShape(14.dp)
                                            )
                                            .padding(8.dp)
                                            .testTag("settings_logo_preview_box")
                                    ) {
                                        if (hasValidLogo) {
                                            CompanyLogoImage(
                                                logoPath = settings.contractorLogoPath,
                                                logoDataUrl = settings.contractorLogoDataUrl,
                                                contentDescription = "Uploaded company logo preview",
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Business,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                                    modifier = Modifier.size(30.dp)
                                                )
                                                Text(
                                                    text = "No Logo",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }

                                    if (hasValidLogo) {
                                        IconButton(
                                            onClick = { showRemoveLogoConfirm = true },
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .offset(x = 14.dp, y = (-14).dp)
                                                .size(48.dp)
                                                .testTag("settings_remove_logo_button")
                                        ) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.error,
                                                contentColor = MaterialTheme.colorScheme.onError,
                                                shape = CircleShape,
                                                shadowElevation = 3.dp,
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        imageVector = Icons.Default.Close,
                                                        contentDescription = stringResource(R.string.business_settings_logo_remove_cd),
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // Gallery & Camera upload buttons
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    FilledTonalButton(
                                        onClick = {
                                            pickLogoLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("settings_upload_logo_gallery_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PhotoLibrary,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(R.string.business_settings_logo_gallery))
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            val hasCamera = ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.CAMERA
                                            ) == PackageManager.PERMISSION_GRANTED
                                            if (hasCamera) {
                                                launchCameraCapture()
                                            } else {
                                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("settings_upload_logo_camera_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PhotoCamera,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(R.string.business_settings_logo_camera))
                                    }
                                }
                            }
                        }
                    }

                    // 2. Business Profile Form Card
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_business_profile_card")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.business_settings_profile_title),
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    InfoTip(HelpTopics.BusinessProfile)
                                }
                                Text(
                                    text = stringResource(R.string.business_settings_profile_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            OutlinedTextField(
                                value = businessName,
                                onValueChange = { businessName = it },
                                label = { Text(stringResource(R.string.business_settings_name_label)) },
                                placeholder = { Text(stringResource(R.string.business_settings_name_placeholder)) },
                                leadingIcon = { Icon(Icons.Default.Business, contentDescription = null) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_business_name_input")
                            )

                            OutlinedTextField(
                                value = phone,
                                onValueChange = { phone = it },
                                label = { Text(stringResource(R.string.business_settings_phone_label)) },
                                placeholder = { Text(stringResource(R.string.business_settings_phone_placeholder)) },
                                leadingIcon = { Icon(Icons.Default.Phone, contentDescription = null) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_business_phone_input")
                            )

                            OutlinedTextField(
                                value = email,
                                onValueChange = { email = it },
                                label = { Text(stringResource(R.string.business_settings_email_label)) },
                                placeholder = { Text(stringResource(R.string.business_settings_email_placeholder)) },
                                leadingIcon = { Icon(Icons.Default.Email, contentDescription = null) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_business_email_input")
                            )

                            OutlinedTextField(
                                value = address,
                                onValueChange = { address = it },
                                label = { Text(stringResource(R.string.business_settings_address_label)) },
                                placeholder = { Text(stringResource(R.string.business_settings_address_placeholder)) },
                                leadingIcon = { Icon(Icons.Default.LocationOn, contentDescription = null) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_business_address_input")
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = city,
                                    onValueChange = { city = it },
                                    label = { Text(stringResource(R.string.business_settings_city_label)) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                                    modifier = Modifier
                                        .weight(1.35f)
                                        .testTag("settings_business_city_input")
                                )
                                OutlinedTextField(
                                    value = stateCode,
                                    onValueChange = { stateCode = it.take(24) },
                                    label = { Text(stringResource(R.string.business_settings_state_label)) },
                                    placeholder = { Text("MD") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                                    modifier = Modifier
                                        .weight(0.65f)
                                        .testTag("settings_business_state_input")
                                )
                            }

                            OutlinedTextField(
                                value = zipCode,
                                onValueChange = { zipCode = it.take(15) },
                                label = { Text(stringResource(R.string.business_settings_zip_label)) },
                                placeholder = { Text("21701") },
                                supportingText = {
                                    Text(stringResource(R.string.business_settings_zip_helper))
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_business_zip_input")
                            )

                            OutlinedTextField(
                                value = licensesInput,
                                onValueChange = { licensesInput = it },
                                label = { Text(stringResource(R.string.business_settings_licenses_label)) },
                                placeholder = { Text(stringResource(R.string.business_settings_licenses_placeholder)) },
                                supportingText = {
                                    Text(stringResource(R.string.business_settings_licenses_helper))
                                },
                                leadingIcon = { Icon(Icons.Default.Badge, contentDescription = null) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_business_licenses_input")
                            )

                            OutlinedTextField(
                                value = website,
                                onValueChange = { website = it },
                                label = { Text(stringResource(R.string.business_settings_website_label)) },
                                placeholder = { Text(stringResource(R.string.business_settings_website_placeholder)) },
                                leadingIcon = { Icon(Icons.Default.Language, contentDescription = null) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_business_website_input")
                            )

                            Spacer(Modifier.height(4.dp))

                            Button(
                                onClick = {
                                    onSaveBusinessProfile(
                                        businessName,
                                        phone,
                                        email,
                                        address,
                                        city,
                                        stateCode,
                                        zipCode,
                                        licensesInput,
                                        website
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                                    .testTag("save_business_info_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.business_settings_save_button),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                        }
                    }

                    // 3. Company Invite Code & Team Members Section (Admin-only)
                    CompanyTeamCard(
                        syncState = syncState,
                        onCopyInviteCode = onCopyInviteCode,
                        onRegenerateInviteCode = onRegenerateInviteCode,
                        onUpdateMemberRole = onUpdateMemberRole,
                        onRemoveMember = onRemoveMember
                    )

                    // 4. Admin-only Custom Gemini AI API Key (BYOK) Card
                    GeminiApiKeyCard(
                        keyState = syncState.customGeminiKey,
                        onSaveKey = onSaveCustomGeminiKey,
                        onTestKey = onTestCustomGeminiKey,
                        onClearKey = onClearCustomGeminiKey
                    )
                } else {
                    // Crew Member Read-Only Company Contact & Credentials Card
                    CrewReadOnlyBusinessProfileCard(
                        settings = settings,
                        syncState = syncState,
                        hasValidLogo = hasValidLogo
                    )
                }

                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showRemoveLogoConfirm) {
        DeleteConfirmationDialog(
            entityLabel = "Company Logo",
            itemName = settings.contractorCompany.ifBlank { "Company Logo" },
            consequenceDetail = "This will remove the logo from all Proposals and exported PDFs across your company workspace.",
            confirmButtonLabel = "Remove Logo",
            testTagPrefix = "remove_logo_confirm",
            onConfirm = {
                showRemoveLogoConfirm = false
                onRemoveLogo()
            },
            onDismiss = { showRemoveLogoConfirm = false }
        )
    }
}

@Composable
private fun CrewReadOnlyBusinessProfileCard(
    settings: GlobalSettings,
    syncState: CloudSyncUiState,
    hasValidLogo: Boolean
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("crew_business_profile_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (hasValidLogo) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(68.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                            .padding(6.dp)
                    ) {
                        CompanyLogoImage(
                            logoPath = settings.contractorLogoPath,
                            logoDataUrl = settings.contractorLogoDataUrl,
                            contentDescription = "Company logo",
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Business,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = settings.contractorCompany.ifBlank {
                            syncState.companyName.ifBlank { "Company Profile" }
                        },
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.VerifiedUser,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "${stringResource(R.string.role_crew_member)} • ${stringResource(R.string.business_settings_crew_readonly_badge)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Text(
                text = stringResource(R.string.business_settings_crew_card_title),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary
            )

            CrewProfileDetailRow(
                icon = Icons.Default.Phone,
                label = stringResource(R.string.business_settings_phone_label),
                value = settings.contractorPhone.ifBlank { "Not set" }
            )
            CrewProfileDetailRow(
                icon = Icons.Default.Email,
                label = stringResource(R.string.business_settings_email_label),
                value = settings.contractorEmail.ifBlank { "Not set" }
            )
            CrewProfileDetailRow(
                icon = Icons.Default.LocationOn,
                label = stringResource(R.string.business_settings_address_label),
                value = settings.formattedAddress.ifBlank { "Not set" }
            )
            CrewProfileDetailRow(
                icon = Icons.Default.Badge,
                label = stringResource(R.string.business_settings_licenses_label),
                value = settings.singleLineLicenses.ifBlank { "Not set" }
            )
            if (settings.contractorWebsite.isNotBlank()) {
                CrewProfileDetailRow(
                    icon = Icons.Default.Language,
                    label = "Website",
                    value = settings.contractorWebsite
                )
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Company contact details, logo, licenses, and team settings are managed by a Company Admin.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }
}

@Composable
private fun CrewProfileDetailRow(
    icon: ImageVector,
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(18.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
