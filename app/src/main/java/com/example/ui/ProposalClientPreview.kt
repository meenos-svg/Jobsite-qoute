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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import coil.compose.AsyncImage
import com.example.R
import com.example.data.EstimateEntity
import com.example.data.GlobalSettings
import com.example.domain.ClientNotes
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
 * Pure, spotless client-facing proposal document card.
 * Strictly excludes internal admin controls, edit buttons, margin badges, profit percentages,
 * and hourly labor rates. Prices show per section only, never next to an item.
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
                    Text(
                        text = if (changeOrdersSummary.hasApprovedChangeOrders) "REVISED CONTRACT TOTAL" else "PROPOSAL TOTAL",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.78f)
                    )
                    Text(
                        text = EstimateCalculator.formatCurrency(activeGrandTotal),
                        style = MonoNumberLarge,
                        maxLines = 1,
                        color = MaterialTheme.colorScheme.primaryContainer
                    )
                    Text(
                        text = "PROPOSAL #JSQ-${(estimate?.id ?: 0L).toString().padStart(4, '0')} • $todayFormatted",
                        style = MonoNumberSmall,
                        color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.78f)
                    )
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

                // Cost by section, up top with the summary (Summary Total mode lists the same totals in its own table below)
                if (!showSummaryTotal && calculation.lines.isNotEmpty()) {
                    ClientSectionCosts(calculation)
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
                        // ITEMIZED SCOPE MODE: per section, each item's number and qty, then one materials lump and one labor lump — never an item's price, cost, hourly rate or markup %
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
                                text = "PRICE",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.End
                            )
                        }

                        calculation.clientSections.forEach { section ->
                            val group = section.group
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = group.category,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = EstimateCalculator.formatCurrency(group.clientGroupTotal),
                                    style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                            section.visibleLines.forEach { line ->
                                val i = line.item
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(text = i.itemName, style = MaterialTheme.typography.bodyMedium)
                                        i.clientItemNumber?.let { number ->
                                            Text(
                                                text = "Item # $number",
                                                style = MonoNumberSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.testTag("proposal_line_item_number_${i.id}")
                                            )
                                        }
                                        Text(
                                            text = "${line.billedQty} ${i.unit}",
                                            style = MonoNumberSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (ClientNotes.shows(i)) {
                                            Text(
                                                text = "Subject to site verification",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                            if (section.hiddenCount > 0) {
                                ClientAmountRow(
                                    title = "${group.category} (Grouped Scope)",
                                    detail = "1 package",
                                    amount = ""
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                            if (group.clientMaterialTotal.signum() > 0) {
                                ClientAmountRow(
                                    title = "Materials for this section",
                                    detail = null,
                                    amount = EstimateCalculator.formatCurrency(group.clientMaterialTotal)
                                )
                            }
                            if (section.hasLabor) {
                                ClientAmountRow(
                                    title = "Labor for this section",
                                    detail = "${EstimateCalculator.formatDecimal(group.totalLaborHours)} hrs",
                                    amount = EstimateCalculator.formatCurrency(group.clientLaborTotal),
                                    modifier = Modifier.testTag("proposal_section_labor_${group.category}")
                                )
                            }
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

/** "COST BY SECTION": what each section of the job costs, with its materials and labor. Adds up to the pre-tax subtotal. */
@Composable
private fun ClientSectionCosts(calculation: EstimateCalculation) {
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.testTag("proposal_section_costs")
    ) {
        Text(
            text = "COST BY SECTION",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        calculation.categoryGroups.forEach { g ->
            ClientAmountRow(
                title = g.category,
                detail = "Materials ${EstimateCalculator.formatCurrency(g.clientMaterialTotal)} • " +
                    "Labor ${EstimateCalculator.formatCurrency(g.clientLaborTotal)}",
                amount = EstimateCalculator.formatCurrency(g.clientGroupTotal)
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        ClientAmountRow(
            title = "Subtotal before tax",
            detail = null,
            amount = EstimateCalculator.formatCurrency(calculation.subtotalBeforeTax)
        )
    }
}

@Composable
private fun ClientAmountRow(title: String, detail: String?, amount: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            if (detail != null) {
                Text(text = detail, style = MonoNumberSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(text = amount, style = MonoNumberMedium.copy(fontWeight = FontWeight.SemiBold))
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
