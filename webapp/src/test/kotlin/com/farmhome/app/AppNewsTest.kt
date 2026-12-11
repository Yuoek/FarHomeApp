package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppNewsTest {
    @Test
    fun parsesHugoNewsPayload() {
        val news = AppNewsParser.parse(
            """
            {
              "title": "我是小洛洛，与你相伴每一天 🐕。",
              "subtitle": "看清每一个异常瞬间。",
              "news": "打开画面、切换设备、查看告警。",
              "subnews": "监控画面副标题",
              "publishedAt": "2026-12-09T03:20:00+08:00"
            }
            """.trimIndent(),
        )

        requireNotNull(news)
        assertEquals("我是小洛洛，与你相伴每一天 🐕。", news.title)
        assertEquals("看清每一个异常瞬间。", news.subtitle)
        assertEquals("打开画面、切换设备、查看告警。", news.news)
        assertEquals("监控画面副标题", news.subnews)
        assertEquals("2026-12-09T03:20:00+08:00", news.publishedAt)
    }

    @Test
    fun invalidOrUntitledNewsIsIgnored() {
        assertNull(AppNewsParser.parse(""))
        assertNull(AppNewsParser.parse("""{"content":"no title"}"""))
    }

    @Test
    fun changedNewsProducesNewSeenKey() {
        val first = AppNewsInfo(
            title = "标题一",
            subtitle = "监控标题",
            news = "正文",
            subnews = "监控正文",
            publishedAt = "2026-12-09T03:20:00+08:00",
        )
        val second = first.copy(subnews = "新监控正文")
        val seen = AppNewsPolicy.seenKey(first)

        assertFalse(AppNewsPolicy.isUnseen(first, seen))
        assertTrue(AppNewsPolicy.isUnseen(second, seen))
    }

    @Test
    fun apiContentNoticeTracksChangedNewsAndVersionContent() {
        val news = AppNewsInfo(
            title = "洛洛屋动态",
            subtitle = "今日提示",
            news = "通风正常",
            subnews = "监控页提示",
            publishedAt = "2026-12-11T08:00:00+08:00",
        )
        val update = AppUpdateInfo(
            versionCode = 1,
            versionName = "1.0.0",
            changelog = "接口内容一",
            downloadUrl = null,
            publishedAt = "2026-12-11T08:00:00+08:00",
        )
        val versionKey = ApiContentPolicy.versionKey(update)
        val newsKey = AppNewsPolicy.seenKey(news)

        assertFalse(
            ApiContentPolicy.isUnseen(update, news, versionKey, newsKey),
        )
        assertTrue(
            ApiContentPolicy.isUnseen(
                update.copy(changelog = "接口内容二"),
                news,
                versionKey,
                newsKey,
            ),
        )
        assertTrue(
            ApiContentPolicy.isUnseen(
                update,
                news.copy(news = "通风设备已更新"),
                versionKey,
                newsKey,
            ),
        )
    }

    @Test
    fun usesProductionHugoNewsEndpoint() {
        assertEquals(
            "https://yuoek.icu/api/farmhome/news/",
            AppNewsClient.DEFAULT_ENDPOINT,
        )
    }

    @Test
    fun canUseConfiguredHugoServerWithoutChangingClientCode() {
        val endpoint = HugoApiEndpoints.news("http://192.168.1.100:1313")

        assertEquals("http://192.168.1.100:1313/api/farmhome/news/", endpoint)
    }
}
