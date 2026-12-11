package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateTest {
    @Test
    fun parsesHugoVersionPayload() {
        val update = AppUpdateParser.parse(
            """
            {
              "versionCode": 28,
              "versionName": "1.17.0",
              "publishedAt": "2026-12-08T13:00:00Z",
              "downloadUrl": "https://example.com/farmhome.apk",
              "changelog": "新增版本更新通知\n修复若干问题"
            }
            """.trimIndent(),
        )

        requireNotNull(update)
        assertEquals(28, update.versionCode)
        assertEquals("1.17.0", update.versionName)
        assertEquals("新增版本更新通知\n修复若干问题", update.changelog)
        assertEquals("https://example.com/farmhome.apk", update.downloadUrl)
    }

    @Test
    fun parsesSnakeCaseArrayChangesAndStripsMarkup() {
        val update = AppUpdateParser.parse(
            """
            {
              "version_code": "29",
              "version_name": "v1.18.0",
              "download_url": "",
              "changes": [
                "<p>更快的推理启动</p>",
                "<p>修复横屏布局</p>"
              ]
            }
            """.trimIndent(),
        )

        requireNotNull(update)
        assertEquals(29, update.versionCode)
        assertEquals("1.18.0", update.versionName)
        assertEquals("更快的推理启动\n修复横屏布局", update.changelog)
        assertNull(update.downloadUrl)
    }

    @Test
    fun comparesVersionCodeBeforeVersionName() {
        val oldUpdate = AppUpdateInfo(27, "9.9.9", "", null, "")
        val newUpdate = AppUpdateInfo(28, "1.17.0", "", null, "")

        assertFalse(
            AppUpdatePolicy.isNewer(oldUpdate, installedVersionCode = 28, installedVersionName = "1.17.0"),
        )
        assertTrue(
            AppUpdatePolicy.isNewer(newUpdate, installedVersionCode = 27, installedVersionName = "1.16.0"),
        )
    }

    @Test
    fun fallsBackToSemanticVersionNameWhenCodesAreUnavailable() {
        assertTrue(AppUpdatePolicy.compareVersionNames("1.17.1", "1.17.0") > 0)
        assertEquals(0, AppUpdatePolicy.compareVersionNames("v1.17", "1.17.0"))
        assertTrue(AppUpdatePolicy.compareVersionNames("1.16.9", "1.17.0") < 0)
    }

    @Test
    fun usesLocalHugoVersionEndpointUntilDomainDeployment() {
        assertEquals(
            "http://127.0.0.1:1313/api/farmhome/version/",
            AppUpdateClient.DEFAULT_ENDPOINT,
        )
    }

    @Test
    fun buildsVersionAndNewsEndpointsFromOneBaseUrl() {
        assertEquals(
            "https://yuoek.icu/api/farmhome/version/",
            HugoApiEndpoints.version(" https://yuoek.icu/ "),
        )
        assertEquals(
            "https://yuoek.icu/api/farmhome/news/",
            HugoApiEndpoints.news("https://yuoek.icu"),
        )
    }

    @Test
    fun rejectsInvalidHugoApiBaseUrls() {
        assertNull(HugoApiEndpoints.normalizeBaseUrl(""))
        assertNull(HugoApiEndpoints.normalizeBaseUrl("yuoek.icu"))
        assertNull(HugoApiEndpoints.normalizeBaseUrl("ftp://yuoek.icu"))
        assertEquals(
            "http://127.0.0.1:1313",
            HugoApiEndpoints.normalizeBaseUrl("http://127.0.0.1:1313///"),
        )
    }

    @Test
    fun invalidOrEmptyPayloadIsIgnored() {
        assertNull(AppUpdateParser.parse(""))
        assertNull(AppUpdateParser.parse("""{"changelog":"no version"}"""))
    }
}
