package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material.icons.filled.WarningAmber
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import coil.compose.AsyncImage
import com.example.R
import com.example.data.EstimateEntity
import com.example.data.GlobalSettings
import com.example.domain.ClientNotes
import com.example.domain.ClientProposalRow
import com.example.domain.EstimateCalculation
import com.example.domain.EstimateCalculator
import com.example.domain.JobChangeOrdersSummary
import com.example.domain.ProposalContact
import com.example.domain.ProposalExporter
import com.example.ui.theme.MonoNumberLarge
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall
import java.io.File

/**
 * Top-of-proposal 2-option toggle ("Summary Total" vs. "Itemized Scope") and clean
 * Print / Share PDF / Client View / CSV action controls.
 */
@Composable
fun ProposalPreviewToolbarCard(
    summaryTotalMode: Boolean,
    hasEstimate: Boolean,
    onSelectSummaryTotal: () -> Unit,
    onSelectItemizedScope: () -> Unit,
    onPrintPdf: () -> Unit,
    onSharePdf: () -> Unit,
    onOpenClientPreview: () -> Unit,
    onExportCsv: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("proposal_view_mode_toolbar")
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Client Proposal Format",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = if (summaryTotalMode) {
                            "Shows scope narrative, grouped category subtotals, payment schedule & grand total — hides unit prices & quantities."
                        } else {
                            "Shows item names, quantities, units & approved Change Orders — hides labor hours, hourly rates & markups."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("proposal_mode_segmented_row")
            ) {
                SegmentedButton(
                    selected = summaryTotalMode,
                    onClick = onSelectSummaryTotal,
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    icon = {
                        SegmentedButtonDefaults.Icon(active = summaryTotalMode) {
                            Icon(
                                imageVector = Icons.Default.Summarize,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    },
                    modifier = Modifier.testTag("proposal_grouped_toggle")
                ) {
                    Text(
                        text = stringResource(R.string.proposal_view_summary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                SegmentedButton(
                    selected = !summaryTotalMode,
                    onClick = onSelectItemizedScope,
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    icon = {
                        SegmentedButtonDefaults.Icon(active = !summaryTotalMode) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.FormatListBulleted,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    },
                    modifier = Modifier.testTag("proposal_itemized_toggle")
                ) {
                    Text(
                        text = stringResource(R.string.proposal_view_itemized),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onPrintPdf,
                    enabled = hasEstimate,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("print_pdf_button")
                ) {
                    Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.proposal_print_pdf),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FilledTonalButton(
                    onClick = onSharePdf,
                    enabled = hasEstimate,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("share_pdf_button")
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.proposal_share_pdf),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenClientPreview,
                    enabled = hasEstimate,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("client_clean_preview_button")
                ) {
                    Icon(Icons.Default.Fullscreen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.proposal_client_preview),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onExportCsv,
                    enabled = hasEstimate,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("download_csv_button")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.proposal_download_csv),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Pure, spotless client-facing proposal document card.
 * Strictly excludes internal admin controls, edit buttons, margin badges, profit percentages,
 * labor hours, hourly labor rates, and material/labor cost splits.
 */
@Composable
fun ClientProposalDocumentCard(
    estimate: EstimateEntity?,
    calculation: EstimateCalculation,
    settings: GlobalSettings,
    changeOrdersSummary: JobChangeOrdersSummary,
    summaryTotalMode: Boolean,
    todayFormatted: String,
    hasValidLogo: Boolean,
    modifier: Modifier = Modifier,
    contact: ProposalContact = ProposalContact()
) {
    val activeGrandTotal = if (changeOrdersSummary.hasApprovedChangeOrders) {
        changeOrdersSummary.revisedContractTotal
    } else {
        calculation.grandTotal
    }
    val paymentSchedule = remember(activeGrandTotal) {
        ProposalExporter.buildPaymentSchedule(activeGrandTotal)
    }
    val showSummaryTotal = summaryTotalMode ||
        (calculation.lines.isNotEmpty() && calculation.visibleLineCount == 0)

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("client_proposal_document_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Contractor Slate Header Banner
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.secondary)
                    .padding(18.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (hasValidLogo) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White)
                                    .padding(4.dp)
                                    .testTag("proposal_header_logo")
                            ) {
                                CompanyLogoImage(
                                    logoPath = settings.contractorLogoPath,
                                    logoDataUrl = settings.contractorLogoDataUrl,
                                    contentDescription = "Contractor company logo",
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = settings.contractorCompany.ifBlank { "JobSite Quote Proposal" },
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSecondary
                            )
                            val contact = listOf(
                                settings.contractorPhone,
                                settings.contractorEmail,
                                settings.contractorWebsite
                            ).filter { it.isNotBlank() }.joinToString(" • ")
                            if (contact.isNotBlank()) {
                                Text(
                                    text = contact,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.88f)
                                )
                            }
                            if (settings.formattedAddress.isNotBlank()) {
                                Text(
                                    text = settings.formattedAddress,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.82f)
                                )
                            }
                            if (settings.formattedLicenses.isNotBlank()) {
                                Text(
                                    text = settings.formattedLicenses,
                                    style = MonoNumberSmall,
                                    color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.8f)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Text(
                            text = "PROPOSAL #JSQ-${(estimate?.id ?: 0L).toString().padStart(4, '0')} • $todayFormatted",
                            style = MonoNumberSmall,
                            color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.78f)
                        )
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = if (changeOrdersSummary.hasApprovedChangeOrders) {
                                    "REVISED CONTRACT TOTAL"
                                } else {
                                    "PROPOSAL TOTAL"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.78f)
                            )
                            Text(
                                text = EstimateCalculator.formatCurrency(activeGrandTotal),
                                style = MonoNumberLarge,
                                color = MaterialTheme.colorScheme.primaryContainer
                            )
                        }
                    }
                }
            }

            // Safety Amber Accent Rule
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(MaterialTheme.colorScheme.primary)
            )

            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Project Summary
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "PROJECT SUMMARY",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = estimate?.projectTitle?.ifBlank { "Remodeling Proposal" } ?: "Remodeling Proposal",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Client: ${ProposalContact.orBlank(contact.name.ifBlank { estimate?.clientName.orEmpty() })}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "Job Address: ${ProposalContact.orBlank(contact.address.ifBlank { estimate?.jobAddress.orEmpty() })}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "Phone: ${ProposalContact.orBlank(contact.phone)}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "Email: ${ProposalContact.orBlank(contact.email)}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        val clientNotes = com.example.domain.WalkNotes.forClient(estimate?.scopeNotes.orEmpty())
                        if (clientNotes.isNotBlank() && estimate?.proposalScopeNarrative.isNullOrBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = clientNotes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Project Description / Detailed Scope of Work Narrative (pure read-only — NO inline edit button)
                val detailedScope = com.example.domain.ScopeFreshness.forDisplay(
                    estimate?.proposalScopeNarrative.orEmpty(),
                    calculation.totalLaborHours
                )
                if (detailedScope.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "SCOPE OF WORK",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            ClientFormattedScopeNarrative(narrative = detailedScope)
                        }
                    }
                }

                // Scope Breakdown — Switches cleanly between "Summary Total" and "Itemized Scope"
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (showSummaryTotal) "PROJECT INVESTMENT SUMMARY" else "ITEMIZED SCOPE OF WORK",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (calculation.lines.isEmpty()) {
                        Text(
                            text = "No scope items added yet. Build your takeoff in the Estimate tab.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (showSummaryTotal) {
                        // SUMMARY TOTAL MODE: Grouped category subtotals (or single lump-sum), hiding unit prices & quantities
                        if (calculation.categoryGroups.size <= 1) {
                            val lumpLabel = calculation.categoryGroups.firstOrNull()?.category?.let {
                                "$it — Complete Project Scope"
                            } ?: "Complete Project Scope (Lump Sum)"
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = lumpLabel,
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = EstimateCalculator.formatCurrency(calculation.subtotalBeforeTax),
                                    style = MonoNumberMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        } else {
                            calculation.categoryGroups.forEach { group ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = group.category,
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = EstimateCalculator.formatCurrency(group.clientGroupTotal),
                                        style = MonoNumberMedium.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    } else {
                        // ITEMIZED SCOPE MODE: name, qty, labor hours & labor $ (marked up), line total — never cost, hourly rate or markup %
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "SCOPE ITEM",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "LINE TOTAL",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.End
                            )
                        }

                        calculation.clientProposalRows.forEach { row ->
                            when (row) {
                                is ClientProposalRow.ItemizedRow -> {
                                    val line = row.line
                                    val i = line.item
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = i.itemName,
                                                style = MaterialTheme.typography.titleSmall
                                            )
                                            Text(
                                                text = buildString {
                                                    append(i.category)
                                                    if (i.needsVerification) append(" • Subject to site verification")
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = "${line.billedQty} ${i.unit} • Materials " +
                                                    EstimateCalculator.formatCurrency(line.clientMaterialTotal),
                                                style = MonoNumberSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = "Labor ${EstimateCalculator.formatDecimal(i.laborHours)} hrs • " +
                                                    EstimateCalculator.formatCurrency(line.clientLaborTotal),
                                                style = MonoNumberSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.testTag("proposal_line_labor_${i.id}")
                                            )
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = EstimateCalculator.formatCurrency(line.clientLineTotal),
                                            style = MonoNumberMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            textAlign = TextAlign.End
                                        )
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }
                                is ClientProposalRow.GroupedRollupRow -> {
                                    val group = row.group
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${group.category} (Grouped Scope)",
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                                )
                                                Text(
                                                    text = "Complete category scope package",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Text(
                                                    text = "Labor ${EstimateCalculator.formatDecimal(group.totalLaborHours)} hrs • " +
                                                        EstimateCalculator.formatCurrency(group.clientLaborTotal),
                                                    style = MonoNumberSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = EstimateCalculator.formatCurrency(group.clientGroupTotal),
                                                style = MonoNumberMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp)
                                .testTag("proposal_labor_total_row"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Labor total",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "${EstimateCalculator.formatDecimal(calculation.totalLaborHours)} hrs • included above",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = EstimateCalculator.formatCurrency(calculation.clientLaborTotal),
                                style = MonoNumberMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }
                }

                // Approved Change Orders Section (strictly excludes Pending Approval extras & internal labor hours)
                if (changeOrdersSummary.hasApprovedChangeOrders) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.testTag("proposal_approved_change_orders_section")
                    ) {
                        Text(
                            text = "APPROVED CHANGE ORDERS (${changeOrdersSummary.approvedCount})",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        changeOrdersSummary.approvedChangeOrders.forEach { coCalc ->
                            val co = coCalc.changeOrder
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${co.coNumber}: ${co.title}",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                        if (co.reasonNote.isNotBlank()) {
                                            Text(
                                                text = co.reasonNote,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "+${EstimateCalculator.formatCurrency(coCalc.grandTotal)}",
                                        style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                // In Itemized Scope mode, display each approved CO's item name, qty, and unit (zero labor hours)
                                if (!showSummaryTotal && coCalc.calculation.lines.isNotEmpty()) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 10.dp, top = 2.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        coCalc.calculation.lines.forEach { coLine ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "• ${coLine.item.itemName}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = "${coLine.billedQty} ${coLine.item.unit}",
                                                    style = MonoNumberSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }

                // Clean Client-Facing Totals (NEVER exposes material/labor splits, labor hours, hourly rates, or markup %)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ClientTotalLineRow(
                        label = "Project Subtotal",
                        amount = EstimateCalculator.formatCurrency(calculation.subtotalBeforeTax)
                    )
                    ClientTotalLineRow(
                        label = if (settings.taxMaterialsOnly) {
                            "Sales Tax (Materials • ${EstimateCalculator.formatDecimal(settings.taxRatePct)}%)"
                        } else {
                            "Estimated Tax (${EstimateCalculator.formatDecimal(settings.taxRatePct)}%)"
                        },
                        amount = EstimateCalculator.formatCurrency(calculation.taxAmount)
                    )
                    if (changeOrdersSummary.hasApprovedChangeOrders) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                        ClientTotalLineRow(
                            label = stringResource(R.string.change_orders_original_bid),
                            amount = EstimateCalculator.formatCurrency(calculation.grandTotal)
                        )
                        ClientTotalLineRow(
                            label = "${stringResource(R.string.change_orders_approved_label)} (${changeOrdersSummary.approvedCount})",
                            amount = "+${EstimateCalculator.formatCurrency(changeOrdersSummary.approvedGrandTotalDelta)}"
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (changeOrdersSummary.hasApprovedChangeOrders) "REVISED CONTRACT TOTAL" else "GRAND TOTAL",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = EstimateCalculator.formatCurrency(activeGrandTotal),
                            style = MonoNumberLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }

                // Payment Schedule & Terms
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("proposal_payment_schedule_section")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Payments,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.proposal_payment_schedule_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                        paymentSchedule.forEach { milestone ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${milestone.title} (${milestone.percentLabel})",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    Text(
                                        text = milestone.detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = EstimateCalculator.formatCurrency(milestone.amount),
                                    style = MonoNumberMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(
                            text = ProposalExporter.STANDARD_PAYMENT_TERMS,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Site Verification & Exclusions Section
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.proposal_exclusions_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                        if (calculation.verificationItems.isEmpty()) {
                            Text(
                                text = "No items currently flagged for on-site verification. Standard hidden-condition and permit exclusions apply.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            calculation.verificationItems.forEach { item ->
                                val label = if (showSummaryTotal || item.hiddenInClientProposal) {
                                    "${item.category} (Grouped Scope)"
                                } else {
                                    "${item.itemName} (${item.category})"
                                }
                                Text(
                                    text = "• $label: ${ClientNotes.forClient(item.verificationNote, "Requires on-site field confirmation prior to ordering.")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                // Client Acceptance & Signature Block
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        text = stringResource(R.string.proposal_signature_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "This proposal is valid for 14 days. Signing below authorizes work under the scope, payment schedule, and verification notes listed above.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Column(modifier = Modifier.weight(1.4f)) {
                            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.onSurface)
                            Spacer(Modifier.height(4.dp))
                            Text("Client Signature", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(modifier = Modifier.weight(0.8f)) {
                            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.onSurface)
                            Spacer(Modifier.height(4.dp))
                            Text("Date", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Column(modifier = Modifier.fillMaxWidth(0.62f)) {
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.height(4.dp))
                        Text("Printed Name", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(contact.phone, style = MaterialTheme.typography.bodySmall)
                            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.onSurface)
                            Spacer(Modifier.height(4.dp))
                            Text("Client Phone", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(contact.email, style = MaterialTheme.typography.bodySmall)
                            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.onSurface)
                            Spacer(Modifier.height(4.dp))
                            Text("Client Email", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Column(modifier = Modifier.weight(1.4f)) {
                            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.onSurface)
                            Spacer(Modifier.height(4.dp))
                            Text("Contractor Signature", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(modifier = Modifier.weight(0.8f)) {
                            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.onSurface)
                            Spacer(Modifier.height(4.dp))
                            Text("Date", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Column(modifier = Modifier.fillMaxWidth(0.62f)) {
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.height(4.dp))
                        Text("Contractor Printed Name & Title", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                // Contractor Credentials Footer
                val footerDetails = listOf(
                    settings.contractorCompany.trim(),
                    settings.formattedAddress,
                    settings.contractorPhone.trim(),
                    settings.contractorEmail.trim(),
                    settings.contractorWebsite.trim(),
                    settings.formattedLicenses
                ).filter { it.isNotBlank() }
                if (footerDetails.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        text = footerDetails.joinToString("  •  "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("proposal_contractor_footer")
                    )
                }
            }
        }
    }
}

/**
 * Renders the contractor's saved company logo from either a local cached file or
 * a synced Firestore base64 data URL so logos always appear reliably across devices.
 */
@Composable
fun CompanyLogoImage(
    logoPath: String,
    logoDataUrl: String,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    val localFile = remember(logoPath) {
        logoPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() && it.isFile }
    }
    if (localFile != null) {
        AsyncImage(
            model = localFile,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = modifier
        )
    } else {
        val decodedBitmap = remember(logoDataUrl) {
            val trimmed = logoDataUrl.trim()
            val comma = trimmed.indexOf(',')
            if (trimmed.startsWith("data:image/") && comma > 0) {
                runCatching {
                    val bytes = Base64.decode(trimmed.substring(comma + 1), Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }.getOrNull()
            } else {
                null
            }
        }
        if (decodedBitmap != null) {
            Image(
                bitmap = decodedBitmap,
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                modifier = modifier
            )
        }
    }
}

/**
 * Full-screen distraction-free Client Presentation & Print Preview dialog.
 * Safe to hand directly to a homeowner on site: contains zero admin controls, edit buttons, or margin data.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClientPresentationPreviewDialog(
    estimate: EstimateEntity?,
    calculation: EstimateCalculation,
    settings: GlobalSettings,
    changeOrdersSummary: JobChangeOrdersSummary,
    summaryTotalMode: Boolean,
    todayFormatted: String,
    hasValidLogo: Boolean,
    onSelectSummaryTotal: () -> Unit,
    onSelectItemizedScope: () -> Unit,
    onPrintPdf: () -> Unit,
    onSharePdf: () -> Unit,
    onDismiss: () -> Unit,
    contact: ProposalContact = ProposalContact(),
    scopeWriterState: AiTaskState = AiTaskState.Idle
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "Client Proposal Preview",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("close_client_preview_button")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Close client preview")
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = onSharePdf,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("client_preview_share_pdf_button")
                        ) {
                            Icon(Icons.Default.Share, contentDescription = "Share client proposal PDF")
                        }
                        IconButton(
                            onClick = onPrintPdf,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("client_preview_print_pdf_button")
                        ) {
                            Icon(Icons.Default.Print, contentDescription = "Print or save client proposal PDF")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                (scopeWriterState as? AiTaskState.Loading)?.let { writing ->
                    AiProgressPanel(
                        label = "Writing client scope",
                        state = writing,
                        expectedSeconds = com.example.domain.AiProgress.SCOPE_WRITER_SECONDS
                    )
                }
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = summaryTotalMode,
                        onClick = onSelectSummaryTotal,
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        modifier = Modifier.testTag("client_preview_summary_toggle")
                    ) {
                        Text(stringResource(R.string.proposal_view_summary), maxLines = 1)
                    }
                    SegmentedButton(
                        selected = !summaryTotalMode,
                        onClick = onSelectItemizedScope,
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        modifier = Modifier.testTag("client_preview_itemized_toggle")
                    ) {
                        Text(stringResource(R.string.proposal_view_itemized), maxLines = 1)
                    }
                }

                ClientProposalDocumentCard(
                    estimate = estimate,
                    calculation = calculation,
                    settings = settings,
                    changeOrdersSummary = changeOrdersSummary,
                    summaryTotalMode = summaryTotalMode,
                    todayFormatted = todayFormatted,
                    hasValidLogo = hasValidLogo,
                    contact = contact
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ClientFormattedScopeNarrative(narrative: String) {
    val sectionHeaders = setOf(
        "PROJECT OVERVIEW",
        "PHASED SCOPE OF WORK",
        "SITE PROTECTION & CLEANUP",
        "ESTIMATED TIMELINE",
        "STANDARD ASSUMPTIONS & EXCLUSIONS"
    )
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        narrative.lines().forEach { rawLine ->
            val line = rawLine.trim()
            when {
                line.isEmpty() -> Spacer(Modifier.height(4.dp))
                line in sectionHeaders -> {
                    Text(
                        text = line,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                line.startsWith("Phase ", ignoreCase = true) -> {
                    Text(
                        text = line,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                line.startsWith("•") || line.startsWith("-") -> {
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }
                else -> {
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ClientTotalLineRow(label: String, amount: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = amount,
            style = MonoNumberMedium,
            textAlign = TextAlign.End
        )
    }
}
