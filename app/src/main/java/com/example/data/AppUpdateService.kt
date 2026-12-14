package com.example.data

import com.example.domain.AppRelease
import com.example.domain.AppUpdate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Asks GitHub for the newest released build. Returns null when offline or on any error. */
object AppUpdateService {
    suspend fun fetchLatestRelease(): AppRelease? = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(AppUpdate.RELEASES_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", "JobSiteQuoteAndroid/1.0")
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            if (connection.responseCode !in 200..299) return@withContext null
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            AppUpdate.parseLatestRelease(body)
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }
}
