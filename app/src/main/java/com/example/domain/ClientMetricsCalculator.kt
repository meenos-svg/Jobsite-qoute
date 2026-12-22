package com.example.domain

import com.example.data.ClientEntity
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.GlobalSettings
import java.math.BigDecimal
import java.math.RoundingMode

data class ClientJobHistoryItem(
    val estimate: EstimateEntity,
    val status: EstimateStatus,
    val itemCount: Int,
    val preTaxTotal: BigDecimal,
    val grandTotal: BigDecimal
)

data class ClientProfileSummary(
    val client: ClientEntity,
    val jobs: List<ClientJobHistoryItem>,
    val totalJobsCount: Int,
    val wonJobsCount: Int,
    val pendingJobsCount: Int,
    val lifetimeValue: BigDecimal,
    val totalQuotedValue: BigDecimal,
    val lastActivityAt: Long
) {
    /** A recurring customer has 2 or more associated jobs/estimates. */
    val isRecurring: Boolean
        get() = totalJobsCount >= 2
}

data class ClientsOverviewSummary(
    val profiles: List<ClientProfileSummary> = emptyList(),
    val totalClients: Int = 0,
    val recurringClientsCount: Int = 0,
    val totalLifetimeValue: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val unlinkedEstimateClientNames: List<String> = emptyList()
)

/**
 * Deterministic customer lifetime value (LTV) and job history aggregator.
 *
 * Links estimates to saved clients by explicit `clientId` first, falling back to
 * case-insensitive `clientName` matching for estimates created before a client profile existed.
 *
 * Lifetime Value (LTV) sums `grandTotal` across Accepted + Finished (won) estimates.
 * Total Quoted Value sums `grandTotal` across all associated estimates including Pending quotes.
 */
object ClientMetricsCalculator {

    fun calculate(
        clients: List<ClientEntity>,
        estimates: List<EstimateEntity>,
        allLineItems: List<EstimateLineItemEntity>,
        settings: GlobalSettings
    ): ClientsOverviewSummary {
        val linesByEstimate = allLineItems.groupBy { it.estimateId }
        val calcByEstimateId = estimates.associate { est ->
            val items = linesByEstimate[est.id].orEmpty()
            est.id to Pair(items.size, EstimateCalculator.calculate(items, est.ratesFor(settings)))
        }

        val clientIds = clients.map { it.id }.toSet()
        val clientIdByNormalizedName = clients.associate { it.name.trim().lowercase() to it.id }

        val jobsByClientId = mutableMapOf<Long, MutableList<ClientJobHistoryItem>>()
        val unlinkedNames = linkedMapOf<String, String>()

        estimates.forEach { est ->
            val resolvedClientId = when {
                est.clientId != null && est.clientId in clientIds -> est.clientId
                est.clientName.isNotBlank() -> clientIdByNormalizedName[est.clientName.trim().lowercase()]
                else -> null
            }

            if (resolvedClientId != null) {
                val (itemCount, calc) = calcByEstimateId[est.id]
                    ?: (0 to EstimateCalculator.calculate(emptyList(), settings))
                jobsByClientId.getOrPut(resolvedClientId) { mutableListOf() }.add(
                    ClientJobHistoryItem(
                        estimate = est,
                        status = est.estimateStatus(),
                        itemCount = itemCount,
                        preTaxTotal = calc.subtotalBeforeTax.setScale(2, RoundingMode.HALF_UP),
                        grandTotal = calc.grandTotal.setScale(2, RoundingMode.HALF_UP)
                    )
                )
            } else if (est.clientName.isNotBlank()) {
                val norm = est.clientName.trim().lowercase()
                unlinkedNames.putIfAbsent(norm, est.clientName.trim())
            }
        }

        val profiles = clients.map { client ->
            val jobs = jobsByClientId[client.id]
                .orEmpty()
                .sortedByDescending { it.estimate.updatedAt }

            val wonJobs = jobs.filter { it.status.isApprovedOrWon }
            val pendingJobs = jobs.filter { it.status.isOpenQuote }

            val ltv = wonJobs.fold(BigDecimal.ZERO) { acc, job -> acc.add(job.grandTotal) }
                .setScale(2, RoundingMode.HALF_UP)
            val totalQuoted = jobs.fold(BigDecimal.ZERO) { acc, job -> acc.add(job.grandTotal) }
                .setScale(2, RoundingMode.HALF_UP)

            val lastActivity = maxOf(
                client.updatedAt,
                jobs.maxOfOrNull { it.estimate.updatedAt } ?: 0L
            )

            ClientProfileSummary(
                client = client,
                jobs = jobs,
                totalJobsCount = jobs.size,
                wonJobsCount = wonJobs.size,
                pendingJobsCount = pendingJobs.size,
                lifetimeValue = ltv,
                totalQuotedValue = totalQuoted,
                lastActivityAt = lastActivity
            )
        }.sortedWith(
            compareByDescending<ClientProfileSummary> { it.lifetimeValue }
                .thenByDescending { it.totalJobsCount }
                .thenBy { it.client.name.lowercase() }
        )

        val totalLtv = profiles.fold(BigDecimal.ZERO) { acc, p -> acc.add(p.lifetimeValue) }
            .setScale(2, RoundingMode.HALF_UP)

        return ClientsOverviewSummary(
            profiles = profiles,
            totalClients = profiles.size,
            recurringClientsCount = profiles.count { it.isRecurring },
            totalLifetimeValue = totalLtv,
            unlinkedEstimateClientNames = unlinkedNames.values.toList()
        )
    }
}
