package eu.kanade.tachiyomi.extension.fr.celestialscan

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import keiyoushi.annotation.Source
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import java.time.Instant

@Source
abstract class CelestialScan : KeiSource() {

    // Popular = catalogue par défaut ; Latest = catalogue trié par récent.
    override suspend fun getPopularManga(page: Int): MangasPage = catalogue(page, null)

    override suspend fun getLatestUpdates(page: Int): MangasPage = catalogue(page, "recent")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isBlank()) return getPopularManga(page)
        val url = "$baseUrl/catalogue".toHttpUrl().newBuilder()
            .addQueryParameter("search", query)
            .build()
        return MangasPage(client.get(url).asJsoup().parseCards(), hasNextPage = false)
    }

    private suspend fun catalogue(page: Int, sort: String?): MangasPage {
        val url = "$baseUrl/catalogue".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            if (sort != null) addQueryParameter("sort", sort)
        }.build()
        val document = client.get(url).asJsoup()
        return MangasPage(document.parseCards(), document.selectFirst("#cat-loadmore") != null)
    }

    private fun Document.parseCards(): List<SManga> = select("div.card").mapNotNull { element ->
        val link = element.selectFirst("a.card__cover") ?: return@mapNotNull null
        val img = link.selectFirst("img")
        val title = element.selectFirst(".card__reveal-title")?.text()
            ?: img?.attr("alt")?.removePrefix("Couverture de ")
            ?: return@mapNotNull null
        SManga.create().apply {
            setUrlWithoutDomain(link.absUrl("href"))
            this.title = title
            thumbnail_url = img?.absUrl("src")
        }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (!url.encodedPath.startsWith("/projects/")) return null
        return SManga.create().apply { setUrlWithoutDomain(url.toString()) }
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get("$baseUrl${manga.url}").asJsoup()
        return SMangaUpdate(
            manga = if (fetchDetails) parseMangaDetails(document, manga) else manga,
            chapters = if (fetchChapters) document.parseChapters() else chapters,
        )
    }

    private fun parseMangaDetails(document: Document, manga: SManga): SManga {
        val json = document.select("script[type=\"application/ld+json\"]")
            .mapNotNull { it.data().takeIf { d -> d.contains("\"Book\"") } }
            .firstOrNull()
            ?.parseAs<JsonObject>()

        return SManga.create().apply {
            url = manga.url
            title = json?.get("name")?.jsonPrimitive?.contentOrNull
                ?: document.selectFirst("h1")?.text()
                ?: manga.title
            author = json?.get("author")?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
            description = json?.get("description")?.jsonPrimitive?.contentOrNull
            genre = json?.get("genre")?.jsonArray
                ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                ?.joinToString(", ")
            thumbnail_url = json?.get("image")?.jsonPrimitive?.contentOrNull
                ?: document.selectFirst("img[src*='/img/covers/']")?.absUrl("src")
        }
    }

    private fun Document.parseChapters(): List<SChapter> = select("#chap-list li").mapNotNull { element ->
        val link = element.selectFirst("a.ch-row") ?: return@mapNotNull null
        SChapter.create().apply {
            setUrlWithoutDomain(link.absUrl("href"))
            val num = element.selectFirst(".ch-row__num")?.text().orEmpty()
            val title = element.selectFirst(".ch-row__title")?.text().orEmpty()
            name = listOf(num, title).filter { it.isNotBlank() }.joinToString(" - ")
            date_upload = element.selectFirst("time.ch-row__date")?.attr("datetime")
                ?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get("$baseUrl${chapter.url}").asJsoup()
        return document.select("img[src*='/img/chapters/']").mapIndexed { index, img ->
            Page(index, imageUrl = img.absUrl("src"))
        }
    }
}
