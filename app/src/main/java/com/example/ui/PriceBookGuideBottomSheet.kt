package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TableView
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.JobsiteDarkInk
import com.example.ui.theme.JobsiteDarkInkMuted
import com.example.ui.theme.JobsiteDarkOutline
import com.example.ui.theme.JobsiteDarkSurface
import com.example.ui.theme.JobsiteDarkSurfaceHigh
import com.example.ui.theme.JobsiteDarkSurfaceLow
import com.example.ui.theme.ProfitGreenBright
import com.example.ui.theme.ProfitGreenDarkContainer
import com.example.ui.theme.ProfitGreenOnDarkContainer
import com.example.ui.theme.SafetyAmberBright
import com.example.ui.theme.SafetyAmberDarkContainer
import com.example.ui.theme.SafetyAmberOnDarkContainer
import com.example.ui.theme.StructuralSlate
import com.example.ui.theme.VerifiedTealDarkContainer
import com.example.ui.theme.VerifiedTealLight

/**
 * Pure-static dark-mode contractor guide explaining how the Company Price Book works:
 * shared offline caching, stale price batch refreshes, adding/updating tools, and backups.
 * Zero external API calls. Dismissible via backdrop tap, swipe, top X, or bottom Close button.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PriceBookGuideBottomSheet(
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = JobsiteDarkSurface,
        contentColor = JobsiteDarkInk,
        scrimColor = Color.Black.copy(alpha = 0.68f),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(JobsiteDarkOutline)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .testTag("pricebook_guide_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.pricebook_info_eyebrow),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = SafetyAmberBright
                    )
                    Text(
                        text = stringResource(R.string.pricebook_info_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = JobsiteDarkInk
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("pricebook_info_top_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = JobsiteDarkInkMuted
                    )
                }
            }

            // 1. Shared Offline Catalog & Live Sync
            PriceBookGuideSectionCard(
                icon = Icons.Default.CloudDone,
                iconBg = ProfitGreenDarkContainer,
                iconTint = ProfitGreenBright,
                title = stringResource(R.string.pricebook_info_offline_title),
                body = stringResource(R.string.pricebook_info_offline_body)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PriceBookGuideBadge(
                        text = "Works With Zero Signal",
                        bg = ProfitGreenDarkContainer.copy(alpha = 0.7f),
                        fg = ProfitGreenOnDarkContainer
                    )
                    PriceBookGuideBadge(
                        text = "0 AI Tokens on Saved Picks",
                        bg = ProfitGreenDarkContainer.copy(alpha = 0.7f),
                        fg = ProfitGreenOnDarkContainer
                    )
                }
            }

            // 2. Stale Prices & Batch Refresh (15/day limit)
            PriceBookGuideSectionCard(
                icon = Icons.Default.Refresh,
                iconBg = SafetyAmberDarkContainer,
                iconTint = SafetyAmberBright,
                title = stringResource(R.string.pricebook_info_refresh_title),
                body = stringResource(R.string.pricebook_info_refresh_body)
            ) {
                Surface(
                    color = SafetyAmberDarkContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, SafetyAmberBright.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.pricebook_info_refresh_tip),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = SafetyAmberOnDarkContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }

            // 3. Adding & Updating Items
            PriceBookGuideSectionCard(
                icon = Icons.Default.QrCodeScanner,
                iconBg = VerifiedTealDarkContainer,
                iconTint = VerifiedTealLight,
                title = stringResource(R.string.pricebook_info_adding_title),
                body = stringResource(R.string.pricebook_info_adding_body)
            ) {
                Surface(
                    color = JobsiteDarkSurfaceLow,
                    border = BorderStroke(1.dp, JobsiteDarkOutline.copy(alpha = 0.7f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PriceBookToolRow(
                            icon = Icons.Default.QrCodeScanner,
                            tint = VerifiedTealLight,
                            name = "Scan a barcode",
                            description = "Snap in-store shelf tags & Lowe's labels to add or update fast."
                        )
                        PriceBookToolRow(
                            icon = Icons.AutoMirrored.Filled.ReceiptLong,
                            tint = SafetyAmberBright,
                            name = "Scan a receipt",
                            description = "Capture supply receipts to update saved costs from real purchases."
                        )
                        PriceBookToolRow(
                            icon = Icons.Default.TableView,
                            tint = ProfitGreenBright,
                            name = "Bring in a spreadsheet",
                            description = "Upload or paste bulk Lowe's item spreadsheets in one step."
                        )
                        PriceBookToolRow(
                            icon = Icons.Default.Add,
                            tint = JobsiteDarkInk,
                            name = "Add",
                            description = "Manually enter custom, local-yard, or non-Lowe's materials."
                        )
                    }
                }
            }

            // 4. Backups (CSV Export & JSON Import/Export)
            PriceBookGuideSectionCard(
                icon = Icons.Default.UploadFile,
                iconBg = SafetyAmberDarkContainer,
                iconTint = SafetyAmberBright,
                title = stringResource(R.string.pricebook_info_backups_title),
                body = stringResource(R.string.pricebook_info_backups_body)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PriceBookGuideBadge(
                        text = "CSV Spreadsheet Export",
                        bg = JobsiteDarkSurfaceLow,
                        fg = JobsiteDarkInk
                    )
                    PriceBookGuideBadge(
                        text = "Full JSON Backup & Restore",
                        bg = JobsiteDarkSurfaceLow,
                        fg = JobsiteDarkInk
                    )
                }
            }

            HorizontalDivider(color = JobsiteDarkOutline.copy(alpha = 0.6f))

            // Footer Close Button
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(
                    containerColor = SafetyAmberBright,
                    contentColor = StructuralSlate
                ),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("pricebook_info_close_button")
            ) {
                Text(
                    text = stringResource(R.string.action_close),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

@Composable
private fun PriceBookGuideSectionCard(
    icon: ImageVector,
    iconBg: Color,
    iconTint: Color,
    title: String,
    body: String,
    extraContent: @Composable () -> Unit
) {
    Surface(
        color = JobsiteDarkSurfaceHigh,
        border = BorderStroke(1.dp, JobsiteDarkOutline.copy(alpha = 0.8f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(iconBg)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = JobsiteDarkInk
                )
            }
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = JobsiteDarkInkMuted
            )
            extraContent()
        }
    }
}

@Composable
private fun PriceBookToolRow(
    icon: ImageVector,
    tint: Color,
    name: String,
    description: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(15.dp)
        )
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = name,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = JobsiteDarkInk
            )
            Text(
                text = description,
                style = MaterialTheme.typography.labelSmall,
                color = JobsiteDarkInkMuted
            )
        }
    }
}

@Composable
private fun PriceBookGuideBadge(
    text: String,
    bg: Color,
    fg: Color
) {
    Surface(
        color = bg,
        border = BorderStroke(1.dp, JobsiteDarkOutline.copy(alpha = 0.7f)),
        shape = RoundedCornerShape(999.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = fg,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}
