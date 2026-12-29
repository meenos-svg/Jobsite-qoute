package com.example.data

import com.example.domain.LowesFind
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** Finds out which page a Google search link forwards to. It asks Google only, never opens the store's page, and uses no AI. */
object GoogleLinks {
    private const val MAX_LINKS = 8
    private const val TIMEOUT_MS = 4_000

    /** Each link that gave an answer, with the address it forwards to. One that didn't is left out, so it proves nothing. */
    suspend fun follow(links: List<String>, ask: (String) -> String? = ::forwardsTo): Map<String, String> = withContext(Dispatchers.IO) {
        coroutineScope {
            links.filter(LowesFind::isGoogleLink).distinct().take(MAX_LINKS)
                .map { link -> async { runCatching { ask(link) }.getOrNull()?.takeIf { it.startsWith("https://") }?.let { link to it } } }
                .awaitAll().filterNotNull().toMap()
        }
    }

    private fun forwardsTo(link: String): String? {
        val connection = URL(link).openConnection() as HttpURLConnection
        return try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            if (connection.responseCode in 300..399) connection.getHeaderField("Location") else null
        } finally {
            connection.disconnect()
        }
    }
}
