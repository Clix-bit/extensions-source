package dev.caoliu.gallery

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URI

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

    fun parseTopicList(html: String, pageUrl: String): TopicPage {
        val doc = Jsoup.parse(html, pageUrl)
        val topics = doc.select("tr.tr3").flatMap { row ->
            row.select("a[href*='htm_data/']").mapNotNull { anchor ->
                val url = anchor.absUrl("href")
                val title = anchor.text().trim()
                if (url.isBlank() || title.isBlank()) null else {
                    val rowText = row.text()
                    Topic(
                        title,
                        url,
                        rowText.contains("論壇公告") ||
                            rowText.contains("置頂") ||
                            rowText.contains("公告"),
                    )
                }
            }
        }.distinctBy { it.url }

        val currentPage = queryValue(pageUrl, "page")?.toIntOrNull() ?: 1
        val nextPage = doc.select("a[href*='thread0806.php'][href*='page=']")
            .mapNotNull { it.absUrl("href").takeIf(::isHttpUrl) }
            .firstOrNull { queryValue(it, "page")?.toIntOrNull() == currentPage + 1 }

        return TopicPage(topics, nextPage)
    }

    fun parsePost(html: String, postUrl: String): Post {
        val doc = Jsoup.parse(html, postUrl)
        val title = doc.selectFirst("title")?.text()?.trim().orEmpty()
        val mainBody = doc.selectFirst("#conttpc.tpc_content")
            ?: doc.selectFirst(".tpc_content.do_not_catch")

        val images = mainBody?.select(".image-big img")
            ?.mapNotNull { image ->
                val raw = sequenceOf(
                    image.attr("src"),
                    image.attr("data-original"),
                    image.attr("data-src"),
                ).firstOrNull { it.isNotBlank() } ?: return@mapNotNull null
                resolveUrl(postUrl, raw)
            }
            ?.filter(::isHttpUrl)
            ?.distinct()
            .orEmpty()

        val pageUrls = doc.select("a[href*='tid='][href*='page=']")
            .mapNotNull { it.absUrl("href").takeIf(::isHttpUrl) }
            .distinct()

        return Post(title, postUrl, images, pageUrls)
    }

    private fun queryValue(url: String, key: String): String? =
        URI(url).rawQuery.orEmpty().split('&')
            .firstOrNull { it.substringBefore('=') == key }
            ?.substringAfter('=', missingDelimiterValue = "")

    private fun resolveUrl(base: String, raw: String): String =
        runCatching { URI(base).resolve(raw).toString() }.getOrDefault("")

    private fun isHttpUrl(value: String): Boolean =
        value.startsWith("https://") || value.startsWith("http://")
}
