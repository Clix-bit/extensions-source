package eu.kanade.tachiyomi.extension.zh.cg51gallery

import eu.kanade.tachiyomi.source.model.FilterList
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
        val encoded = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name())
        val url = if (page <= 1) {
            "$baseUrl/search/$encoded/"
        } else {
            "$baseUrl/search/$encoded/page/$page/"
        }
        return fetchUrlList(url)
    }

    private suspend fun fetchList(page: Int): MangasPage {
        val url = if (page <= 1) "$baseUrl/" else "$baseUrl/page/$page/"
        return fetchUrlList(url)
    }

    private suspend fun fetchUrlList(url: String): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val parsed = Cg51Parser.parseList(document.outerHtml(), url)

        val mangas = parsed.items.map { item ->
            SManga.create().apply {
                this.url = item.url.removePrefix(baseUrl)
                title = item.title
                thumbnailUrl = item.coverUrl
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
        val detail = if (fetchDetails || fetchChapters) {
            fetchDetail(absolute(manga.url))
        } else {
            null
        }

        val updated = if (fetchDetails && detail != null) {
            SManga.create().apply {
                url = manga.url
                title = detail.title.ifBlank { manga.title }
                thumbnailUrl = manga.thumbnailUrl?.takeIf { it.isNotBlank() } ?: detail.coverUrl
                description = detail.tags.takeIf { it.isNotEmpty() }
                    ?.joinToString(", ")
                    ?.let { "标签：$it" }
                    ?: "51吃瓜图文/视频条目。"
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
                detail.videoUrls.forEachIndexed { idx, _ ->
                    add(
                        SChapter.create().apply {
                            url = "${manga.url}#video=$idx"
                            name = "视频流 ${idx + 1} (HLS)"
                        },
                    )
                }
            }
        } else {
            chapters
        }

        return SMangaUpdate(updated, chapterList)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (!url.encodedPath.contains("/archives/")) return null

        val relative = url.encodedPath + (url.encodedQuery?.let { "?$it" } ?: "")
        val detail = fetchDetail(url.toString())

        return SManga.create().apply {
            this.url = relative
            title = detail.title
            thumbnailUrl = detail.coverUrl
            description = detail.tags.takeIf { it.isNotEmpty() }
                ?.joinToString(", ")
                ?.let { "标签：$it" }
            initialized = true
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val rawUrl = chapter.url
        val videoIndex = rawUrl.substringAfter("#video=", missingDelimiterValue = "")
            .toIntOrNull()
        val cleanUrl = rawUrl.substringBefore("#video=")
        val detail = fetchDetail(absolute(cleanUrl))

        return if (videoIndex != null) {
            val streamUrl = detail.videoUrls.getOrNull(videoIndex) ?: return emptyList()
            listOf(Page(0, imageUrl = streamUrl))
        } else {
            detail.imageUrls.mapIndexed { index, imageUrl ->
                Page(index, imageUrl = imageUrl)
            }
        }
    }

    override fun getMangaUrl(manga: SManga): String =
        absolute(manga.url)

    override fun getChapterUrl(chapter: SChapter): String =
        absolute(chapter.url)

    private suspend fun fetchDetail(url: String): Cg51Parser.ArticleDetail {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return Cg51Parser.parseDetail(document.outerHtml(), url)
    }

    private fun absolute(pathOrUrl: String): String =
        if (pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://")) {
            pathOrUrl
        } else {
            baseUrl + pathOrUrl
        }
}
