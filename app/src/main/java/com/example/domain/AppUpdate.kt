package com.example.domain

import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** A test build posted on the GitHub Releases page by the "Publish Test Release" workflow. */
data class AppRelease(
    /** For example "v35.0-build15". */
    val tag: String,
    /** The number after "-build" in the tag; 0 when the tag has none. */
    val build: Int,
    val publishedAtMs: Long,
    /** Direct download link for the APK. */
    val apkUrl: String
)

/**
 * Works out whether a newer build than the one installed has been released, so the app can
 * show an "Update available" banner. Pure logic; the download lives in AppUpdateService.
 */
object AppUpdate {
    const val RELEASES_URL = "https://api.github.com/repos/meenos-svg/Jobsite-qoute/releases?per_page=5"

    /** A release is posted a few minutes after its own APK is built, so allow for that gap. */
    private const val BUILD_TO_PUBLISH_SLACK_MS = 30 * 60 * 1000L

    private val BUILD_IN_TAG = Regex("-build(\\d+)$")

    /** Builds made outside GitHub (Android Studio, AI Studio) carry no build info and never check. */
    fun canCheck(installedReleaseBuild: Int, installedBuildTimeMs: Long): Boolean =
        installedReleaseBuild > 0 || installedBuildTimeMs > 0L

    /** Newest release that has an APK attached, from GitHub's "list releases" answer (newest first). */
    fun parseLatestRelease(json: String): AppRelease? {
        val releases = try {
            JSONArray(json)
        } catch (_: Exception) {
            return null
        }
        var newest: AppRelease? = null
        for (i in 0 until releases.length()) {
            val release = releases.optJSONObject(i) ?: continue
            if (release.optBoolean("draft", false)) continue
            val assets = release.optJSONArray("assets") ?: continue
            var apkUrl = ""
            for (a in 0 until assets.length()) {
                val asset = assets.optJSONObject(a) ?: continue
                val url = asset.optString("browser_download_url")
                if (asset.optString("name").endsWith(".apk", ignoreCase = true) && url.startsWith("https://")) {
                    apkUrl = url
                    break
                }
            }
            if (apkUrl.isEmpty()) continue
            val tag = release.optString("tag_name")
            val candidate = AppRelease(
                tag = tag,
                build = BUILD_IN_TAG.find(tag)?.groupValues?.get(1)?.toIntOrNull() ?: 0,
                publishedAtMs = parseTimestamp(release.optString("published_at")),
                apkUrl = apkUrl
            )
            if (newest == null || candidate.publishedAtMs > newest.publishedAtMs) newest = candidate
        }
        return newest
    }

    /**
     * An installed release knows its own build number, so compare those. A build installed
     * straight from a GitHub Actions run has no release number, so compare by time instead.
     */
    fun isNewer(release: AppRelease, installedReleaseBuild: Int, installedBuildTimeMs: Long): Boolean = when {
        installedReleaseBuild > 0 -> release.build > installedReleaseBuild
        installedBuildTimeMs > 0L -> release.publishedAtMs > installedBuildTimeMs + BUILD_TO_PUBLISH_SLACK_MS
        else -> false
    }

    /** Post a phone notification only for a newer build, and only once per release. */
    fun shouldNotify(
        release: AppRelease,
        installedReleaseBuild: Int,
        installedBuildTimeMs: Long,
        lastNotifiedTag: String
    ): Boolean = release.tag != lastNotifiedTag && isNewer(release, installedReleaseBuild, installedBuildTimeMs)

    /** Download progress as 0..100, or -1 when the server didn't say how big the file is. */
    fun percent(doneBytes: Long, totalBytes: Long): Int =
        if (totalBytes <= 0L) -1 else (doneBytes * 100 / totalBytes).toInt().coerceIn(0, 100)

    private fun parseTimestamp(iso: String): Long = try {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .parse(iso)?.time ?: 0L
    } catch (_: Exception) {
        0L
    }
}
