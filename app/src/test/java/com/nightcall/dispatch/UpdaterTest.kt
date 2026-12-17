package com.nightcall.dispatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    @Test fun `버전 비교`() {
        assertTrue(Updater.compareVersions("v1.0.1", "1.0.0") > 0)
        assertTrue(Updater.compareVersions("v1.10.0", "1.9.9") > 0)
        assertTrue(Updater.compareVersions("1.0.0", "v1.0.0") == 0)
        assertTrue(Updater.compareVersions("v1.0", "1.0.1") < 0)
        assertTrue(Updater.compareVersions("v2.0.0-beta", "1.9.0") > 0)
    }

    @Test fun `릴리즈 JSON 에서 APK 찾기`() {
        val json = """{"tag_name":"v1.2.0","html_url":"https://github.com/a/b/releases/tag/v1.2.0","body":"notes",
            "assets":[{"name":"checksums.txt","browser_download_url":"https://x/c"},
                      {"name":"nightcall-v1.2.0.apk","browser_download_url":"https://x/app.apk"}]}"""
        val r = Updater.parseRelease(json)!!
        assertEquals("v1.2.0", r.version)
        assertEquals("https://x/app.apk", r.apkUrl)
        assertNull(Updater.parseRelease("""{"tag_name":"v1","assets":[]}"""))
    }
}
