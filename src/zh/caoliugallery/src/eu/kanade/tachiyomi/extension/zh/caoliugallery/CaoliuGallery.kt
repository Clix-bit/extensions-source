
package eu.kanade.tachiyomi.extension.zh.caoliugallery

import dev.caoliu.gallery.CaoliuParser
import eu.kanade.tachiyomi.source.model.FilterList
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
abstract class CaoliuGallery : KeiSource() {

    private val boardUrl: String
        get() = "$baseUrl/thread0806.php?fid=7"

    override suspend fun getPopularMangaList(page: Int): MangasPage =
        fetchBoard(page)

    override suspend fun getLatestMangaList(page: Int): MangasPage =
        fetchBoard(page)

    private suspend fun fetchBoard(page: Int): MangasPage {
        val url = if (page <= 1) {
            boardUrl
        } else {
            "$boardUrl&page=$page"
        }

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val parsed = CaoliuParser.parseTopicList(document.outerHtml(), url)

        val mangas = parsed.topics.map { topic ->
            SManga.create().apply {
                this.url = topic.url.removePrefix(baseUrl)
                title = topic.title
            }
        }

        return MangasPage(mangas, parsed.nextPageUrl != null)
    }

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage = MangasPage(emptyList(), false)

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val updated = if (fetchDetails) {
            val post = fetchPost(absolute(manga.url))
            SManga.create().apply {
                url = manga.url
                title = post.title.ifBlank { manga.title }
                val coverUrl = post.imageUrls.firstOrNull()
                thumbnailUrl = manga.thumbnailUrl?.takeIf { it.isNotBlank() } ?: coverUrl
                description = "草榴社区帖子图集。图片按帖子分页顺序排列。"
                initialized = true
            }
        } else {
            manga
        }

        val chapterList = if (fetchChapters) {
            listOf(
                SChapter.create().apply {
                    url = manga.url
                    name = "图片合集"
                },
            )
        } else {
            chapters
        }

        return SMangaUpdate(updated, chapterList)
    }

        override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (!url.encodedPath.contains("/htm_data/") &&
            !url.encodedPath.endsWith("/read.php")
        ) return null

        val relative = url.encodedPath +
            (url.encodedQuery?.let { "?$it" } ?: "")
        val post = fetchPost(url.toString())

        return SManga.create().apply {
            this.url = relative
            title = post.title
            thumbnailUrl = post.imageUrls.firstOrNull()
            initialized = true
        }
    }


    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val firstUrl = absolute(chapter.url)
        val firstPost = fetchPost(firstUrl)

        val pageUrls = (listOf(firstUrl) + firstPost.pageUrls)
            .distinct()
            .sortedBy { pageNumber(it) }

        val images = pageUrls.flatMap { pageUrl ->
            if (pageUrl == firstUrl) {
                firstPost.imageUrls
            } else {
                fetchPost(pageUrl).imageUrls
            }
        }.distinct()

        return images.mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl)
        }
    }

    override fun getMangaUrl(manga: SManga): String =
        absolute(manga.url)

    override fun getChapterUrl(chapter: SChapter): String =
        absolute(chapter.url)

    private suspend fun fetchPost(url: String): CaoliuParser.Post {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return CaoliuParser.parsePost(document.outerHtml(), url)
    }

    private fun absolute(pathOrUrl: String): String =
        if (pathOrUrl.startsWith("http://") ||
            pathOrUrl.startsWith("https://")
        ) {
            pathOrUrl
        } else {
            baseUrl + pathOrUrl
        }

    private fun pageNumber(url: String): Int {
        val query = url.substringAfter('?', "")
        return query.split('&')
            .firstOrNull { it.startsWith("page=") }
            ?.substringAfter('=')
            ?.toIntOrNull() ?: 1
    }
}
