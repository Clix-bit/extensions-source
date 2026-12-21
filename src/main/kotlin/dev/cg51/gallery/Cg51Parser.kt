package dev.cg51.gallery

import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI

object Cg51Parser {
    data class ArticleItem(
        val title: String,
        val url: String,
        val coverUrl: String?,
    )

    data class ArticlePage(
        val items: List<ArticleItem>,
        val hasNextPage: Boolean,
    )

    data class ArticleDetail(
        val title: String,
        val coverUrl: String?,
        val imageUrls: List<String>,
        val videoUrls: List<String>,
        val tags: List<String>,
    )

    private val listCoverAttrs = listOf(
        "x-bg-loader-url",
        "z-bg-loader-url",
        "data-original",
        "data-src",
        "src",
    )

    private val detailImageAttrs = listOf(
        "z-image-loader-url",
        "x-image-loader-url",
        "z-bg-loader-url",
        "x-bg-loader-url",
        "data-src",
        "src",
    )

    fun parseList(html: String, pageUrl: String): ArticlePage {
        val doc = Jsoup.parse(html, pageUrl)
        val items = doc.select("#index article[itemscope]")
            .filterNot { it.hasClass("ad-item") }
            .mapNotNull { article ->
                val linkEl = article.selectFirst("a[href*='/archives/']") ?: return@mapNotNull null
                val url = resolveUrl(pageUrl, linkEl.attr("href")).takeIf(::isHttpUrl) ?: return@mapNotNull null
                val title = article.selectFirst(".post-card-title")?.text()?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: url.trimEnd('/').substringAfterLast('/')

                val cover = article.selectFirst(".post-card .blog-background")
                    ?.let { extractAttr(it, pageUrl, listCoverAttrs) }

                ArticleItem(title = title, url = url, coverUrl = cover)
            }
            .distinctBy { it.url }

        val hasNext = doc.selectFirst(".page-navigator li.next a[href]") != null
        return ArticlePage(items, hasNext)
    }

    fun parseDetail(html: String, pageUrl: String): ArticleDetail {
        val doc = Jsoup.parse(html, pageUrl)

        val title = doc.selectFirst("h1.post-title, [itemprop=headline], h1")
            ?.text()
            ?.trim()
            .orEmpty()

        val metaCover = doc.selectFirst("meta[itemprop=image][content]")
            ?.let { resolveUrl(pageUrl, it.attr("content")) }
            ?.takeIf(::isHttpUrl)

        val content = doc.selectFirst(".post-content[itemprop=articleBody], .post-content")
            ?.clone()
            ?.apply {
                select(
                    ".txt-apps, .post-actions, .tags, .hot-news-section, " +
                        ".content-tabs, .post-near, .content-copyright, .dplayer-video-wrap",
                ).remove()
            }

        val images = (content?.select("img, .blog-background") ?: doc.select(".post-content img"))
            .filterNot { it.hasAttr("no-zoom") || it.attr("no-zoom") == "true" }
            .mapNotNull { extractAttr(it, pageUrl, detailImageAttrs) }
            .filter(::isHttpUrl)
            .filterNot(::isThemeOrAdAsset)
            .distinct()

        val videoUrls = doc.select(".dplayer[data-config]")
            .flatMap { extractDplayerVideos(it.attr("data-config"), pageUrl) }
            .distinct()

        val tags = doc.select(".keywords a, .post-meta a[href*='/category/']")
            .map { it.text().trim() }
            .filter { it.isNotBlank() }
            .distinct()

        return ArticleDetail(
            title = title,
            coverUrl = metaCover ?: images.firstOrNull(),
            imageUrls = images,
            videoUrls = videoUrls,
            tags = tags,
        )
    }

    private fun extractDplayerVideos(rawConfig: String, pageUrl: String): List<String> {
        if (rawConfig.isBlank()) return emptyList()
        return runCatching {
            val root = JSONObject(rawConfig)
            val result = mutableListOf<String>()
            val videoObj = root.optJSONObject("video")
            val mainUrl = videoObj?.optString("url").orEmpty()
            resolveUrl(pageUrl, mainUrl).takeIf(::isHttpUrl)?.let(result::add)

            val h265Arr = root.optJSONArray("video_h265")
            if (h265Arr != null) {
                for (i in 0 until h265Arr.length()) {
                    val item = h265Arr.opt(i)
                    val candidate = when (item) {
                        is String -> item
                        is JSONObject -> item.optString("url")
                        else -> ""
                    }
                    resolveUrl(pageUrl, candidate).takeIf(::isHttpUrl)?.let(result::add)
                }
            }
            result
        }.getOrDefault(emptyList())
    }

    private fun isThemeOrAdAsset(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("/usr/themes/") ||
            lower.contains("/usr/plugins/") ||
            lower.contains("/upload-images/d27/common/") ||
            lower.contains("banner.png") ||
            lower.contains("zw.png") ||
            lower.contains("zw-1.png")
    }

    private fun extractAttr(el: Element, baseUrl: String, attrs: List<String>): String? {
        for (attr in attrs) {
            val raw = el.attr(attr).trim()
            if (raw.isBlank() || raw.startsWith("data:image", ignoreCase = true)) continue
            val resolved = resolveUrl(baseUrl, raw)
            if (isHttpUrl(resolved)) return resolved
        }
        return null
    }

    private fun resolveUrl(base: String, raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val normalized = if (trimmed.startsWith("//")) "https:$trimmed" else trimmed
        return runCatching { URI(base).resolve(normalized).toString() }.getOrDefault("")
    }

    private fun isHttpUrl(value: String): Boolean =
        value.startsWith("https://") || value.startsWith("http://")
}

