package dev.caoliu.gallery

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object CaoliuParser {
    data class Topic(
        val title: String,
        val url: String,
        val isPinnedOrNotice: Boolean,
    )

    data class TopicPage(
        val topics: List<Topic>,
        val nextPageUrl: String?,
    )

    data class Post(
        val title: String,
        val postUrl: String,
        val imageUrls: List<String>,
        val pageUrls: List<String>,
    )

    private val lazyAttrs = listOf(
        "ess-data",
        "data-original",
        "data-src",
        "data-lazy-src",
        "data-echo",
        "file",
        "i_f",
        "src",
    )

    private val blockedKeywords = listOf(
        "smile",
        "emoji",
        "icon",
        "avatar",
        "logo",
        "spacer",
        "loading",
        "blank.gif",
    )

    fun parseTopicList(html: String, pageUrl: String): TopicPage {
        val doc = Jsoup.parse(html, pageUrl)
        val topics = doc.select("tr.tr3").flatMap { row ->
            row.select("a[href*='htm_data/']").mapNotNull { anchor ->
                val url = resolveUrl(pageUrl, anchor.attr("href"))
                val title = anchor.text().trim()
                if (url.isBlank() || title.isBlank() || !isHttpUrl(url)) {
                    null
                } else {
                    val rowText = row.text()
                    Topic(
                        title = title,
                        url = url,
                        isPinnedOrNotice = rowText.contains("論壇公告") ||
                            rowText.contains("置頂") ||
                            rowText.contains("公告"),
                    )
                }
            }
        }.distinctBy { it.url }

        val currentPage = queryValue(pageUrl, "page")?.toIntOrNull() ?: 1
        val nextPage = doc.select("a[href*='thread0806.php'][href*='page=']")
            .mapNotNull { resolveUrl(pageUrl, it.attr("href")).takeIf(::isHttpUrl) }
            .firstOrNull { queryValue(it, "page")?.toIntOrNull() == currentPage + 1 }

        return TopicPage(topics, nextPage)
    }

    fun parsePost(html: String, postUrl: String): Post {
        val doc = Jsoup.parse(html, postUrl)
        val title = doc.selectFirst("title")?.text()?.trim().orEmpty()
        val mainBody = doc.selectFirst("#conttpc.tpc_content")
            ?: doc.selectFirst(".tpc_content.do_not_catch")
            ?: doc.selectFirst(".tpc_content")

        val primaryElements = mainBody?.select(".image-big img").orEmpty()
        val candidates = if (primaryElements.isNotEmpty()) {
            primaryElements
        } else {
            mainBody?.select("img, input[type=image]").orEmpty()
        }

        val images = candidates
            .mapNotNull { extractImageUrl(it, postUrl) }
            .filter(::isHttpUrl)
            .filterNot(::isBlockedImage)
            .distinct()

        val pageUrls = doc.select("a[href*='tid='][href*='page=']")
            .mapNotNull { resolveUrl(postUrl, it.attr("href")).takeIf(::isHttpUrl) }
            .distinct()

        return Post(title, postUrl, images, pageUrls)
    }

    private fun extractImageUrl(el: Element, baseUrl: String): String? {
        for (attr in lazyAttrs) {
            val raw = el.attr(attr).trim()
            if (raw.isBlank() || raw.startsWith("data:image", ignoreCase = true)) continue
            val resolved = resolveUrl(baseUrl, raw)
            if (isHttpUrl(resolved)) return resolved
        }

        val srcset = el.attr("srcset").trim()
        if (srcset.isNotBlank()) {
            val first = srcset.split(',').firstOrNull()?.trim()?.substringBefore(' ').orEmpty()
            val resolved = resolveUrl(baseUrl, first)
            if (isHttpUrl(resolved)) return resolved
        }
        return null
    }

    private fun queryValue(url: String, key: String): String? {
        val rawQuery = runCatching { URI(url).rawQuery }.getOrNull()
            ?: url.substringAfter('?', "").substringBefore('#')
        if (rawQuery.isBlank()) return null
        return rawQuery.split('&')
            .firstOrNull { it.substringBefore('=') == key }
            ?.substringAfter('=', missingDelimiterValue = "")
    }

    private fun resolveUrl(base: String, raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val normalized = if (trimmed.startsWith("//")) "https:$trimmed" else trimmed

        runCatching { URI(base).resolve(normalized).toString() }
            .getOrNull()
            ?.let { if (isHttpUrl(it)) return it }

        val encoded = runCatching {
            val uri = URI(normalized)
            if (uri.isAbsolute) {
                uri.toASCIIString()
            } else {
                val safePath = normalized.split('/').joinToString("/") { seg ->
                    if (seg.isEmpty()) "" else URLEncoder.encode(seg, StandardCharsets.UTF_8.name())
                        .replace("+", "%20")
                        .replace("%3F", "?")
                        .replace("%3D", "=")
                        .replace("%26", "&")
                }
                URI(base).resolve(safePath).toString()
            }
        }.getOrNull().orEmpty()

        return encoded
    }

    private fun isHttpUrl(value: String): Boolean =
        value.startsWith("https://") || value.startsWith("http://")

    private fun isBlockedImage(url: String): Boolean {
        val lower = url.lowercase()
        return blockedKeywords.any { lower.contains(it) }
    }
}
