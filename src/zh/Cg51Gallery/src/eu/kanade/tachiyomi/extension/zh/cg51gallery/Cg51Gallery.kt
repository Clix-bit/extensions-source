package eu.kanade.tachiyomi.extension.zh.cg51gallery

import eu.kanade.tachiyomi.source.model.FilterList
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

@Source
abstract class Cg51Gallery : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage =
        fetchList(page)

    override suspend fun getLatestMangaList(page: Int): MangasPage =
        fetchList(page)

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage {
        if (query.isBlank()) return fetchList(page)

        val encoded = URLEncoder.encode(
            query.trim(),
            StandardCharsets.UTF_8.name(),
        )

        val url = if (page <= 1) {
            "$baseUrl/search/$encoded/"
        } else {
            "$baseUrl/search/$encoded/page/$page/"
        }

        return fetchUrlList(url)
    }

    private suspend fun fetchList(page: Int): MangasPage {
        val url = if (page <= 1) {
            "$baseUrl/"
        } else {
            "$baseUrl/page/$page/"
        }

        return fetchUrlList(url)
    }

    private suspend fun fetchUrlList(url: String): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val parsed = Cg51Parser.parseList(document.outerHtml(), url)

        val mangas = parsed.items.map { item ->
            SManga.create().apply {
                this.url = toRelativeUrl(item.url)
                title = item.title
                thumbnailUrl = sanitizeImageUrl(url, item.coverUrl)
            }
        }

        return MangasPage(mangas, parsed.hasNextPage)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val articleUrl = absolute(manga.url)

        val detail = if (fetchDetails || fetchChapters) {
            fetchDetail(articleUrl)
        } else {
            null
        }

        val updated = if (fetchDetails && detail != null) {
            SManga.create().apply {
                url = manga.url
                title = detail.title.ifBlank { manga.title }

                thumbnailUrl = manga.thumbnailUrl?.takeIf { it.isNotBlank() }
                    ?: sanitizeImageUrl(articleUrl, detail.coverUrl)

                val tagLine = detail.tags
                    .takeIf { it.isNotEmpty() }
                    ?.joinToString(", ")
                    ?.let { "标签：$it" }

                val videoLine = detail.videoUrls
                    .takeIf { it.isNotEmpty() }
                    ?.mapIndexed { index, stream ->
                        "HLS ${index + 1}: ${resolveMediaUrl(articleUrl, stream)}"
                    }
                    ?.joinToString("\n")

                description = listOfNotNull(tagLine, videoLine)
                    .joinToString("\n\n")
                    .ifBlank { "51吃瓜图文/视频条目。" }

                initialized = true
            }
        } else {
            manga
        }

        val chapterList = if (fetchChapters && detail != null) {
            buildList {
                add(
                    SChapter.create().apply {
                        url = manga.url
                        name = "图文合集"
                    },
                )

                detail.videoUrls.forEachIndexed { index, _ ->
                    add(
                        SChapter.create().apply {
                            url = "${manga.url}#video=$index"
                            name = "视频流 ${index + 1} (HLS)"
                        },
                    )
                }
            }
        } else {
            chapters
        }

        return SMangaUpdate(updated, chapterList)
    }

    protected override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (!url.encodedPath.contains("/archives/")) return null

        val relative = url.encodedPath +
            (url.encodedQuery?.let { "?$it" } ?: "")

        val articleUrl = url.toString()
        val detail = fetchDetail(articleUrl)

        return SManga.create().apply {
            this.url = relative
            title = detail.title
            thumbnailUrl = sanitizeImageUrl(articleUrl, detail.coverUrl)

            description = detail.tags
                .takeIf { it.isNotEmpty() }
                ?.joinToString(", ")
                ?.let { "标签：$it" }

            initialized = true
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val rawUrl = chapter.url

        val videoIndex = rawUrl
            .substringAfter("#video=", missingDelimiterValue = "")
            .toIntOrNull()

        val cleanUrl = rawUrl.substringBefore("#video=")
        val articleUrl = absolute(cleanUrl)
        val detail = fetchDetail(articleUrl)

        return if (videoIndex != null) {
            val streamUrl = detail.videoUrls.getOrNull(videoIndex)
                ?: return emptyList()

            val resolvedStream = resolveMediaUrl(articleUrl, streamUrl)

            listOf(Page(0, articleUrl, resolvedStream))
        } else {
            detail.imageUrls
                .mapNotNull { sanitizeImageUrl(articleUrl, it) }
                .distinct()
                .mapIndexed { index, imageUrl ->
                    Page(index, articleUrl, imageUrl)
                }
        }
    }
    
    protected override fun getImageRequest(page: Page): Request =
    super.getImageRequest(page).newBuilder()
        .header("Referer", "https://51cg1.com/")
        .header(
            "User-Agent",
            "Mozilla/5.0 (Linux; Android 17) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        )
        .header(
            "Accept",
            "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8",
        )
        .build()


    override fun getMangaUrl(manga: SManga): String =
        absolute(manga.url)

    override fun getChapterUrl(chapter: SChapter): String =
        absolute(chapter.url.substringBefore("#video="))

    private suspend fun fetchDetail(url: String): Cg51Parser.ArticleDetail {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return Cg51Parser.parseDetail(document.outerHtml(), url)
    }

    private fun sanitizeImageUrl(
        articleUrl: String,
        raw: String?,
    ): String? {
        if (raw.isNullOrBlank()) return null

        val resolved = resolveMediaUrl(articleUrl, raw)
        if (resolved.isBlank()) return null

        val lower = resolved.lowercase()

        if (
            lower.contains(".m3u8") ||
            lower.contains(".mp4") ||
            lower.endsWith(".js") ||
            lower.endsWith(".css") ||
            lower.endsWith(".html")
        ) {
            return null
        }

        return resolved
    }

    private fun resolveMediaUrl(baseUrl: String, raw: String): String {
        val decoded = raw.trim()
            .replace("&amp;", "&")
            .replace("&#038;", "&")
            .replace("\\/", "/")

        if (decoded.isEmpty()) return ""

        val normalized = if (decoded.startsWith("//")) {
            "https:$decoded"
        } else {
            decoded
        }

        return runCatching {
            URI(baseUrl).resolve(normalized).toString()
        }.getOrDefault(normalized)
    }

    private fun toRelativeUrl(fullUrl: String): String =
        runCatching {
            val url = fullUrl.toHttpUrl()

            url.encodedPath +
                (url.encodedQuery?.let { "?$it" } ?: "")
        }.getOrElse {
            fullUrl.removePrefix(baseUrl)
        }

    private fun absolute(pathOrUrl: String): String =
        if (
            pathOrUrl.startsWith("http://") ||
            pathOrUrl.startsWith("https://")
        ) {
            pathOrUrl
        } else {
            baseUrl.trimEnd('/') +
                if (pathOrUrl.startsWith("/")) {
                    pathOrUrl
                } else {
                    "/$pathOrUrl"
                }
        }
}
