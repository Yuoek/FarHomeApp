package com.farmhome.app

import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val changelog: String,
    val downloadUrl: String?,
    val publishedAt: String,
)

object HugoApiEndpoints {
    val defaultBaseUrl: String = normalizeBaseUrl(BuildConfig.HUGO_API_BASE_URL)
        ?: "http://127.0.0.1:1313"

    fun normalizeBaseUrl(value: String?): String? {
        val normalized = value.orEmpty().trim().trimEnd('/')
        if (normalized.isBlank()) return null
        val uri = runCatching { URI(normalized) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank()) return null
        if (uri.query != null || uri.fragment != null) return null
        return normalized
    }

    fun endpoint(baseUrl: String?, path: String): String {
        val normalized = normalizeBaseUrl(baseUrl) ?: defaultBaseUrl
        val suffix = path.trim().trimStart('/')
        return "$normalized/$suffix"
    }

    fun version(baseUrl: String? = defaultBaseUrl): String =
        endpoint(baseUrl, "api/farmhome/version/")

    fun news(baseUrl: String? = defaultBaseUrl): String =
        endpoint(baseUrl, "api/farmhome/news/")
}

object AppUpdatePolicy {
    fun isNewer(
        remote: AppUpdateInfo,
        installedVersionCode: Int,
        installedVersionName: String,
    ): Boolean {
        if (remote.versionCode > installedVersionCode) return true
        if (remote.versionCode > 0 && installedVersionCode > 0) return false
        return compareVersionNames(remote.versionName, installedVersionName) > 0
    }

    fun compareVersionNames(remote: String, installed: String): Int {
        val remoteParts = versionParts(remote)
        val installedParts = versionParts(installed)
        if (remoteParts.isEmpty() || installedParts.isEmpty()) return 0
        val size = maxOf(remoteParts.size, installedParts.size)
        repeat(size) { index ->
            val difference =
                remoteParts.getOrElse(index) { 0 } - installedParts.getOrElse(index) { 0 }
            if (difference != 0) return difference
        }
        return 0
    }

    private fun versionParts(value: String): List<Int> {
        val normalized = value.trim().removePrefix("v").removePrefix("V")
        val match = Regex("""^\d+(?:\.\d+)*""").find(normalized) ?: return emptyList()
        return match.value.split('.').mapNotNull(String::toIntOrNull)
    }
}

object AppUpdateParser {
    fun parse(payload: String): AppUpdateInfo? {
        val content = payload.trim()
        if (content.isBlank()) return null
        val json = if (content.startsWith('{')) {
            runCatching { MiniJsonParser(content).parseObject() }.getOrNull()
        } else {
            null
        }
        return if (json != null) parseJson(json) else parsePlainText(content)
    }

    private fun parseJson(json: Map<String, Any?>): AppUpdateInfo? {
        val versionName = json.stringValue(
            "versionName",
            "version_name",
            "version",
            "latestVersion",
            "latest_version",
        )
        if (versionName.isBlank()) return null
        val versionCode = json.intValue(
            "versionCode",
            "version_code",
            "buildNumber",
            "build_number",
            "latestVersionCode",
            "latest_version_code",
        )
        val changelog = json.textValue(
            "changelog",
            "changes",
            "notes",
            "releaseNotes",
            "release_notes",
            "content",
        ).normalizeReleaseNotes()
        val downloadUrl = json.stringValue(
            "downloadUrl",
            "download_url",
            "apkUrl",
            "apk_url",
            "url",
        ).takeIf(::isHttpUrl)
        val publishedAt = json.stringValue(
            "publishedAt",
            "published_at",
            "releaseDate",
            "release_date",
            "date",
        )
        return AppUpdateInfo(
            versionCode = versionCode,
            versionName = versionName.removePrefix("v").removePrefix("V"),
            changelog = changelog,
            downloadUrl = downloadUrl,
            publishedAt = publishedAt,
        )
    }

    private fun parsePlainText(content: String): AppUpdateInfo? {
        val values = linkedMapOf<String, String>()
        var notesStarted = false
        val notes = mutableListOf<String>()
        content.lineSequence().forEach { line ->
            if (notesStarted) {
                notes += line
                return@forEach
            }
            val separator = line.indexOf(':').takeIf { it > 0 } ?: line.indexOf('：')
            if (separator <= 0) {
                if (line.isNotBlank()) notesStarted = true
                return@forEach
            }
            val key = line.substring(0, separator).trim().lowercase()
            val value = line.substring(separator + 1).trim()
            if (key == "changelog" || key == "changes" || key == "notes") {
                if (value.isNotBlank()) notes += value
                notesStarted = true
            } else {
                values[key] = value
            }
        }
        val versionName = values["versionname"]
            ?: values["version_name"]
            ?: values["version"]
            ?: return null
        val versionCode = values["versioncode"]
            ?: values["version_code"]
            ?: values["buildnumber"]
            ?: values["build_number"]
        return AppUpdateInfo(
            versionCode = versionCode?.toIntOrNull() ?: 0,
            versionName = versionName.removePrefix("v").removePrefix("V"),
            changelog = notes.joinToString("\n").trim().normalizeReleaseNotes(),
            downloadUrl = (values["downloadurl"] ?: values["download_url"])
                ?.takeIf(::isHttpUrl),
            publishedAt = values["publishedat"] ?: values["published_at"].orEmpty(),
        )
    }

    private fun Map<String, Any?>.stringValue(vararg keys: String): String {
        keys.forEach { key ->
            val value = this[key] ?: return@forEach
            val text = when (value) {
                is String -> value
                is Number, is Boolean -> value.toString()
                else -> ""
            }.trim()
            if (text.isNotEmpty()) return text
        }
        return ""
    }

    private fun Map<String, Any?>.intValue(vararg keys: String): Int {
        keys.forEach { key ->
            val value = this[key] ?: return@forEach
            val number = when (value) {
                is Number -> value.toInt()
                is String -> value.trim().toIntOrNull()
                else -> null
            }
            if (number != null) return number
        }
        return 0
    }

    private fun Map<String, Any?>.textValue(vararg keys: String): String {
        keys.forEach { key ->
            val value = this[key] ?: return@forEach
            val text = when (value) {
                is List<*> -> value.joinToString("\n") {
                    it?.toString().orEmpty()
                }
                else -> value.toString()
            }.trim()
            if (text.isNotEmpty()) return text
        }
        return ""
    }

    private fun isHttpUrl(value: String): Boolean =
        value.startsWith("https://", ignoreCase = true) ||
            value.startsWith("http://", ignoreCase = true)

    private fun String?.normalizeReleaseNotes(): String =
        orEmpty()
            .replace(Regex("""<\s*br\s*/?\s*>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""<\s*/\s*(p|li|h[1-6])\s*>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""<[^>]+>"""), "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("""\n[ \t]+"""), "\n")
            .replace(Regex("""\n{2,}"""), "\n")
            .trim()
}


data class AppNewsInfo(
    val title: String,
    val subtitle: String,
    val news: String,
    val subnews: String,
    val publishedAt: String,
)

object AppNewsPolicy {
    fun seenKey(news: AppNewsInfo): String =
        listOf(news.title, news.subtitle, news.news, news.subnews, news.publishedAt).joinToString("|")

    fun isUnseen(news: AppNewsInfo, seenKey: String): Boolean =
        seenKey != this.seenKey(news)
}

object ApiContentPolicy {
    fun versionKey(update: AppUpdateInfo): String =
        listOf(
            update.versionCode,
            update.versionName,
            update.changelog,
            update.downloadUrl.orEmpty(),
            update.publishedAt,
        ).joinToString("|")

    fun isUnseen(
        update: AppUpdateInfo?,
        news: AppNewsInfo?,
        versionSeenKey: String,
        newsSeenKey: String,
    ): Boolean =
        (update != null && versionKey(update) != versionSeenKey) ||
            (news != null && AppNewsPolicy.isUnseen(news, newsSeenKey))
}

object AppNewsParser {
    fun parse(payload: String): AppNewsInfo? {
        val content = payload.trim()
        if (content.isBlank() || !content.startsWith('{')) return null
        val json = runCatching { MiniJsonParser(content).parseObject() }.getOrNull() ?: return null
        val title = (json["title"] as? String).orEmpty().trim()
        if (title.isBlank()) return null
        val subtitle = (json["subtitle"] as? String).orEmpty().trim().ifBlank { title }
        val newsBody = (json["news"] as? String ?: json["content"] as? String
            ?: json["message"] as? String).orEmpty()
            .replace(Regex("""<\s*br\s*/?\s*>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""<[^>]+>"""), "")
            .replace(Regex("""\n{2,}"""), "\n")
            .trim()
        val subnews = (json["subnews"] as? String).orEmpty()
            .replace(Regex("""<[^>]+>"""), "")
            .trim()
        val publishedAt = (json["publishedAt"] as? String ?: json["published_at"] as? String)
            .orEmpty()
            .trim()
        return AppNewsInfo(
            title = title,
            subtitle = subtitle,
            news = newsBody,
            subnews = subnews,
            publishedAt = publishedAt,
        )
    }
}

class AppNewsClient(
    private val endpoint: String = DEFAULT_ENDPOINT,
) {
    fun fetch(): AppNewsInfo? {
        val separator = if ('?' in endpoint) '&' else '?'
        val requestUrl = endpoint + separator + "_=" + System.currentTimeMillis()
        val connection = URL(requestUrl).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 6_000
            connection.readTimeout = 6_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Cache-Control", "no-cache, no-store")
            connection.setRequestProperty("User-Agent", "FarmHome-Android/" + BuildConfig.VERSION_NAME)
            if (connection.responseCode !in 200..299) return null
            val payload = connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use(
                BufferedReader::readText,
            )
            if (payload.length > MAX_PAYLOAD_CHARS) return null
            return AppNewsParser.parse(payload)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        val DEFAULT_ENDPOINT = BuildConfig.NEWS_ENDPOINT
        private const val MAX_PAYLOAD_CHARS = 64 * 1024
    }
}

private class MiniJsonParser(private val source: String) {
    private var position = 0

    fun parseObject(): Map<String, Any?>? {
        skipWhitespace()
        if (peek() != '{') return null
        val result = linkedMapOf<String, Any?>()
        position++
        skipWhitespace()
        if (peek() == '}') {
            position++
            return result
        }
        while (position < source.length) {
            val key = parseString() ?: return null
            skipWhitespace()
            if (peek() != ':') return null
            position++
            result[key] = parseValue() ?: return null
            skipWhitespace()
            when (peek()) {
                ',' -> position++
                '}' -> {
                    position++
                    return result
                }
                else -> return null
            }
            skipWhitespace()
        }
        return null
    }

    private fun parseValue(): Any? {
        skipWhitespace()
        return when (peek()) {
            '"' -> parseString()
            '{' -> parseObject()
            '[' -> parseArray()
            't' -> parseLiteral("true", true)
            'f' -> parseLiteral("false", false)
            'n' -> parseLiteral("null", null)
            else -> parseNumber()
        }
    }

    private fun parseArray(): List<Any?>? {
        if (peek() != '[') return null
        position++
        val result = mutableListOf<Any?>()
        skipWhitespace()
        if (peek() == ']') {
            position++
            return result
        }
        while (position < source.length) {
            result += parseValue()
            skipWhitespace()
            when (peek()) {
                ',' -> position++
                ']' -> {
                    position++
                    return result
                }
                else -> return null
            }
            skipWhitespace()
        }
        return null
    }

    private fun parseString(): String? {
        skipWhitespace()
        if (peek() != '"') return null
        position++
        val result = StringBuilder()
        while (position < source.length) {
            val character = source[position++]
            when (character) {
                '"' -> return result.toString()
                '\\' -> {
                    if (position >= source.length) return null
                    when (val escaped = source[position++]) {
                        '"', '\\', '/' -> result.append(escaped)
                        'b' -> result.append('\b')
                        'f' -> result.append('\u000C')
                        'n' -> result.append('\n')
                        'r' -> result.append('\r')
                        't' -> result.append('\t')
                        'u' -> {
                            if (position + 4 > source.length) return null
                            val code = source.substring(position, position + 4).toIntOrNull(16)
                                ?: return null
                            result.append(code.toChar())
                            position += 4
                        }
                        else -> return null
                    }
                }
                else -> result.append(character)
            }
        }
        return null
    }

    private fun parseNumber(): Number? {
        val start = position
        while (position < source.length && source[position] in "-+0123456789.eE") {
            position++
        }
        if (start == position) return null
        val token = source.substring(start, position)
        return token.toLongOrNull() ?: token.toDoubleOrNull()
    }

    private fun <T> parseLiteral(token: String, value: T): T? {
        if (!source.startsWith(token, position)) return null
        position += token.length
        return value
    }

    private fun skipWhitespace() {
        while (position < source.length && source[position].isWhitespace()) position++
    }

    private fun peek(): Char? = source.getOrNull(position)
}

class AppUpdateClient(
    private val endpoint: String = DEFAULT_ENDPOINT,
) {
    fun fetch(): AppUpdateInfo? {
        val separator = if ('?' in endpoint) '&' else '?'
        val requestUrl = "$endpoint${separator}_=${System.currentTimeMillis()}"
        val connection = URL(requestUrl).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 6_000
            connection.readTimeout = 6_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("Accept", "application/json, text/plain;q=0.9")
            connection.setRequestProperty("Cache-Control", "no-cache, no-store")
            connection.setRequestProperty("User-Agent", "FarmHome-Android/${BuildConfig.VERSION_NAME}")
            if (connection.responseCode !in 200..299) return null
            val payload = connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use(
                BufferedReader::readText,
            )
            if (payload.length > MAX_PAYLOAD_CHARS) return null
            return AppUpdateParser.parse(payload)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        val DEFAULT_ENDPOINT = BuildConfig.UPDATE_ENDPOINT
        private const val MAX_PAYLOAD_CHARS = 64 * 1024
    }
}
