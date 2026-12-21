package com.example.domain

import com.example.data.ClientEntity
import com.example.data.EstimateEntity

/**
 * The client contact details printed on a proposal. Comes from the saved client linked to the
 * quote (by id first, then by name). Anything missing prints as a blank line to fill in by hand.
 */
data class ProposalContact(
    val name: String = "",
    val phone: String = "",
    val email: String = "",
    val address: String = ""
) {
    companion object {
        const val BLANK = "______________________"

        fun from(estimate: EstimateEntity?, clients: List<ClientEntity>): ProposalContact {
            if (estimate == null) return ProposalContact()
            val client = estimate.clientId?.let { id -> clients.firstOrNull { it.id == id } }
                ?: estimate.clientName.trim().takeIf { it.isNotEmpty() }?.let { name ->
                    clients.firstOrNull { it.name.trim().equals(name, ignoreCase = true) }
                }
            return ProposalContact(
                name = estimate.clientName.trim().ifBlank { client?.name?.trim().orEmpty() },
                phone = client?.phone?.trim().orEmpty(),
                email = client?.email?.trim().orEmpty(),
                address = estimate.jobAddress.trim().ifBlank { client?.address?.trim().orEmpty() }
            )
        }

        fun orBlank(value: String): String = value.trim().ifBlank { BLANK }
    }
}
