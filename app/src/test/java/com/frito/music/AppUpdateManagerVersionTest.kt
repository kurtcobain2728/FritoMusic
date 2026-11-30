package com.frito.music

import com.frito.music.data.updater.AppUpdateManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerVersionTest {

    @Test
    fun isNewerVersion_detectsNewerSemanticVersions() {
        assertTrue(AppUpdateManager.isNewerVersion("1.1.0", "1.0.0"))
        assertTrue(AppUpdateManager.isNewerVersion("v2.0", "1.5"))
        assertTrue(AppUpdateManager.isNewerVersion("1.0.1", "1.0"))
        assertTrue(AppUpdateManager.isNewerVersion("V1.2.10", "1.2.9"))
    }

    @Test
    fun isNewerVersion_rejectsSameOrOlderVersionsAndIgnoresPrereleaseSuffix() {
        assertFalse(AppUpdateManager.isNewerVersion("1.0.0", "1.0.0"))
        assertFalse(AppUpdateManager.isNewerVersion("1.0.0", "1.1.0"))
        assertFalse(AppUpdateManager.isNewerVersion("1.2.0-beta", "1.2.0"))
        assertFalse(AppUpdateManager.isNewerVersion("v1.0", "1.0.0"))
    }

    @Test
    fun isAllowedDownloadUrl_permitsOnlyHttpsGitHubHosts() {
        assertTrue(
            AppUpdateManager.isAllowedDownloadUrl(
                "https://github.com/kurtc/FritoMusic/releases/download/v1.0/app-release.apk"
            )
        )
        assertTrue(
            AppUpdateManager.isAllowedDownloadUrl(
                "https://objects.githubusercontent.com/github-production-release-asset/app.apk"
            )
        )
        assertTrue(
            AppUpdateManager.isAllowedDownloadUrl(
                "https://api.github.com/repos/kurtc/FritoMusic/releases/assets/123"
            )
        )
    }

    @Test
    fun isAllowedDownloadUrl_rejectsHttpAndLookalikeHosts() {
        assertFalse(AppUpdateManager.isAllowedDownloadUrl("http://github.com/releases/app.apk"))
        assertFalse(AppUpdateManager.isAllowedDownloadUrl("https://evilgithub.com/app.apk"))
        assertFalse(AppUpdateManager.isAllowedDownloadUrl("https://github.com.evil.com/app.apk"))
        assertFalse(AppUpdateManager.isAllowedDownloadUrl("not a url"))
        assertFalse(AppUpdateManager.isAllowedDownloadUrl(""))
    }
}
