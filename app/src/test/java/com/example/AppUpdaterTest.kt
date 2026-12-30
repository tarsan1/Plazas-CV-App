package com.example

import com.example.data.update.AppUpdater
import com.example.data.update.CheckEndpoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppUpdaterTest {

    @Test
    fun parseGitHubRepoSlugSupportsShortAndFullUrls() {
        assertEquals("marta/plazas-cv", AppUpdater.parseGitHubRepoSlug("marta/plazas-cv"))
        assertEquals("marta/plazas-cv", AppUpdater.parseGitHubRepoSlug("https://github.com/marta/plazas-cv"))
        assertEquals("marta/plazas-cv", AppUpdater.parseGitHubRepoSlug("https://github.com/marta/plazas-cv.git"))
        assertEquals("marta/plazas-cv", AppUpdater.parseGitHubRepoSlug("github.com/marta/plazas-cv/releases"))
        assertNull(AppUpdater.parseGitHubRepoSlug("http://github.com/marta/plazas-cv"))
        assertNull(AppUpdater.parseGitHubRepoSlug("no-valido"))
    }

    @Test
    fun resolveCheckEndpointEnforcesHttpsForDirectJson() {
        val defaultEp = AppUpdater.resolveCheckEndpoint(AppUpdater.DEFAULT_UPDATE_SOURCE)
        assertTrue(defaultEp is CheckEndpoint.GitHubRelease)
        assertEquals(
            "https://api.github.com/repos/tarsan1/Plazas-CV-App/releases/latest",
            (defaultEp as CheckEndpoint.GitHubRelease).apiUrl
        )

        val gh = AppUpdater.resolveCheckEndpoint("usuario/mi-app")
        assertTrue(gh is CheckEndpoint.GitHubRelease)
        assertEquals("https://api.github.com/repos/usuario/mi-app/releases/latest", (gh as CheckEndpoint.GitHubRelease).apiUrl)

        val json = AppUpdater.resolveCheckEndpoint("https://example.org/app/version.json")
        assertTrue(json is CheckEndpoint.DirectJson)

        assertNull(AppUpdater.resolveCheckEndpoint("http://example.org/version.json"))
        assertNull(AppUpdater.resolveCheckEndpoint(""))
    }

    @Test
    fun isNewerVersionComparesCodesAndSemverSegments() {
        assertFalse(AppUpdater.isNewerVersion(remoteCode = 2, remoteName = "1.0", localCode = 1, localName = "1.0"))
        assertFalse(AppUpdater.isNewerVersion(remoteCode = 1, remoteName = "1.0", localCode = 1, localName = "1.0"))
        assertTrue(AppUpdater.isNewerVersion(remoteCode = null, remoteName = "v1.1", localCode = 1, localName = "1.0"))
        assertTrue(AppUpdater.isNewerVersion(remoteCode = null, remoteName = "1.2.10", localCode = 1, localName = "1.2.2"))
        assertFalse(AppUpdater.isNewerVersion(remoteCode = null, remoteName = "v1.0.0", localCode = 1, localName = "1.0"))
        assertTrue(AppUpdater.isNewerVersion(remoteCode = 5, remoteName = "", localCode = 3, localName = "1.2"))
        assertFalse(AppUpdater.isNewerVersion(remoteCode = 3, remoteName = "", localCode = 3, localName = "1.2"))
    }

    @Test
    fun parseGitHubReleaseJsonFindsApkAssetAndSha256Digest() {
        val sha = "a".repeat(64)
        val json = """
            {
              "tag_name": "v1.2",
              "draft": false,
              "html_url": "https://github.com/marta/plazas/releases/tag/v1.2",
              "body": "Mejoras en mapa.\nversionCode: 3",
              "assets": [
                {
                  "name": "notes.txt",
                  "browser_download_url": "https://github.com/marta/plazas/releases/download/v1.2/notes.txt"
                },
                {
                  "name": "PlazasDocentesCV-v1.2.apk",
                  "browser_download_url": "https://github.com/marta/plazas/releases/download/v1.2/app.apk",
                  "digest": "sha256:$sha"
                }
              ]
            }
        """.trimIndent()
        val info = AppUpdater.parseGitHubReleaseJson(json, "marta/plazas")
        assertNotNull(info)
        assertEquals(3, info?.versionCode)
        assertEquals("1.2", info?.displayVersion)
        assertEquals("https://github.com/marta/plazas/releases/download/v1.2/app.apk", info?.apkUrl)
        assertEquals(sha, info?.sha256)
    }

    @Test
    fun parseVersionManifestJsonRejectsInsecureHttpApkUrl() {
        val bad = """{"versionCode": 2, "versionName": "1.1", "apkUrl": "http://example.com/app.apk"}"""
        assertNull(AppUpdater.parseVersionManifestJson(bad))

        val good = """{"versionCode": 2, "versionName": "1.1", "apkUrl": "https://example.com/app.apk", "notes": "Nueva función"}"""
        val info = AppUpdater.parseVersionManifestJson(good)
        assertNotNull(info)
        assertEquals(2, info?.versionCode)
        assertEquals("Nueva función", info?.notes)
    }

    @Test
    fun extractLatestTagAndExpandedAssetsWorkWithoutApiRateLimit() {
        val jsonTag = AppUpdater.extractLatestTagFromWebResponse(
            body = """{"id": 123, "tag_name": "v1.2", "update_url": "/tarsan1/Plazas-CV-App/releases/tag/v1.2"}""",
            finalUrl = "https://github.com/tarsan1/Plazas-CV-App/releases/tag/v1.2"
        )
        assertEquals("v1.2", jsonTag)

        val urlTag = AppUpdater.extractLatestTagFromWebResponse(
            body = "<html><body>Redirected</body></html>",
            finalUrl = "https://github.com/tarsan1/Plazas-CV-App/releases/tag/v1.3"
        )
        assertEquals("v1.3", urlTag)

        val html = """
            <ul>
              <li><a href="/tarsan1/Plazas-CV-App/releases/download/v1.2/PlazasDocentesCV-v1.2.apk">APK</a></li>
            </ul>
        """.trimIndent()
        assertEquals(
            "https://github.com/tarsan1/Plazas-CV-App/releases/download/v1.2/PlazasDocentesCV-v1.2.apk",
            AppUpdater.extractApkUrlFromExpandedAssetsHtml(html)
        )
    }

    @Test
    fun sequentialAutoIncrementedReleasesAreDetectedAsNewer() {
        assertTrue(AppUpdater.isNewerVersion(remoteCode = 1003, remoteName = "1.2", localCode = 2, localName = "1.1"))
        assertTrue(AppUpdater.isNewerVersion(remoteCode = 1004, remoteName = "1.3", localCode = 1003, localName = "1.2"))
        assertTrue(AppUpdater.isNewerVersion(remoteCode = 1004, remoteName = "v1.3", localCode = 3, localName = "1.2"))
        assertFalse(AppUpdater.isNewerVersion(remoteCode = 1003, remoteName = "1.2", localCode = 1003, localName = "1.2"))
        assertFalse(AppUpdater.isNewerVersion(remoteCode = 1003, remoteName = "v1.2", localCode = 3, localName = "1.2"))
        assertFalse(AppUpdater.isNewerVersion(remoteCode = 2000, remoteName = "v1.1", localCode = 3, localName = "1.2"))
    }
}
