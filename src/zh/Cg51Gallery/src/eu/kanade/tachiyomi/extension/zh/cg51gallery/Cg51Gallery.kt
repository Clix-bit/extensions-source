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
import okhttp3.Headers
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
                val tagLine = detail.tags.takeIf { it.isNotEmpty() }
                    ?.joinToString(", ")
                    ?.let { "标签：$it" }
                val videoLine = detail.videoUrls.takeIf { it.isNotEmpty() }
                    ?.mapIndexed { i, stream ->
                        "HLS ${i + 1}:${resolveMediaUrl(articleUrl, stream)}"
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
        val articleUrl = url.toString()
        val detail = fetchDetail(articleUrl)

        return SManga.create().apply {
            this.url = relative
            title = detail.title
            thumbnailUrl = sanitizeImageUrl(articleUrl, detail.coverUrl)
            description = detail.tags.takeIf { it.isNotEmpty() }
                ?.joinToString(", ")
                ?.let { "标签：$it" }
            initialized = true
        }
    }

    override suspend fun getPageList(chapter: SChapter
