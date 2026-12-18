package com.example

import com.example.domain.AppRelease
import com.example.domain.AppUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppUpdateTest {
    private fun release(tag: String, published: String, asset: String?, draft: Boolean = false): String {
        val assets = if (asset == null) "" else
            """{"name":"$asset","browser_download_url":"https://github.com/meenos-svg/Jobsite-qoute/releases/download/$tag/$asset"}"""
        return """{"tag_name":"$tag","draft":$draft,"prerelease":true,"published_at":"$published","assets":[$assets]}"""
    }

    @Test fun picksTheNewestReleaseThatHasAnApk() {
        val json = "[" + listOf(
            release("v36.0-build17", "2026-12-14T10:00:00Z", "JobSiteQuote-36.0-build17.apk", draft = true),
            release("v35.0-build16", "2026-12-13T10:00:00Z", null),
            release("v35.0-build15", "2026-12-11T03:14:39Z", "JobSiteQuote-35.0-build15.apk"),
            release("v34.0-build14", "2026-12-01T20:14:33Z", "JobSiteQuote-34.0-build14.apk")
        ).joinToString(",") + "]"
        val latest = AppUpdate.parseLatestRelease(json)!!
        assertEquals("v35.0-build15", latest.tag)
        assertEquals(15, latest.build)
        assertEquals(1796958879000L, latest.publishedAtMs)
        assertTrue(latest.apkUrl.endsWith("/v35.0-build15/JobSiteQuote-35.0-build15.apk"))
    }

    @Test fun badAnswersGiveNoRelease() {
        assertNull(AppUpdate.parseLatestRelease(""))
        assertNull(AppUpdate.parseLatestRelease("""{"message":"API rate limit exceeded"}"""))
        assertNull(AppUpdate.parseLatestRelease("[]"))
    }

    @Test fun aReleasedBuildComparesBuildNumbers() {
        val r = AppRelease("v35.0-build16", 16, 2_000_000_000_000L, "https://example.com/a.apk")
        assertTrue(AppUpdate.isNewer(r, installedReleaseBuild = 15, installedBuildTimeMs = 3_000_000_000_000L))
        assertFalse(AppUpdate.isNewer(r, installedReleaseBuild = 16, installedBuildTimeMs = 0L))
        assertFalse(AppUpdate.isNewer(r, installedReleaseBuild = 17, installedBuildTimeMs = 0L))
    }

    @Test fun anActionsBuildComparesTimesWithSlack() {
        val hour = 60 * 60 * 1000L
        val r = AppRelease("v35.0-build16", 16, 100 * hour, "https://example.com/a.apk")
        assertTrue(AppUpdate.isNewer(r, 0, 98 * hour))
        // the release's own APK is built minutes before it is posted
        assertFalse(AppUpdate.isNewer(r, 0, 100 * hour - 5 * 60 * 1000L))
        assertFalse(AppUpdate.isNewer(r, 0, 101 * hour))
    }

    @Test fun downloadProgressIsAPercentOrUnknown() {
        assertEquals(0, AppUpdate.percent(0, 55_672_607))
        assertEquals(50, AppUpdate.percent(27_836_304, 55_672_607))
        assertEquals(100, AppUpdate.percent(55_672_607, 55_672_607))
        assertEquals(100, AppUpdate.percent(60_000_000, 55_672_607))
        assertEquals(-1, AppUpdate.percent(1000, -1))
    }

    @Test fun buildsMadeOutsideGitHubNeverCheck() {
        val r = AppRelease("v35.0-build16", 16, 2_000_000_000_000L, "https://example.com/a.apk")
        assertFalse(AppUpdate.canCheck(0, 0L))
        assertFalse(AppUpdate.isNewer(r, 0, 0L))
        assertTrue(AppUpdate.canCheck(15, 0L))
        assertTrue(AppUpdate.canCheck(0, 5L))
    }

    @Test fun notifiesOncePerNewerRelease() {
        val r = AppRelease("v35.0-build17", 17, 2_000_000_000_000L, "https://example.com/a.apk")
        assertTrue(AppUpdate.shouldNotify(r, 16, 0L, lastNotifiedTag = ""))
        assertTrue(AppUpdate.shouldNotify(r, 16, 0L, lastNotifiedTag = "v35.0-build16"))
        assertFalse(AppUpdate.shouldNotify(r, 16, 0L, lastNotifiedTag = "v35.0-build17"))
        assertFalse(AppUpdate.shouldNotify(r, 17, 0L, lastNotifiedTag = ""))
        assertFalse(AppUpdate.shouldNotify(r, 0, 0L, lastNotifiedTag = ""))
    }
}
