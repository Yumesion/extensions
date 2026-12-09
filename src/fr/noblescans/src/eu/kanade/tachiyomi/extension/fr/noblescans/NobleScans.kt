package eu.kanade.tachiyomi.extension.fr.noblescans

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import keiyoushi.annotation.Source
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.utils.asJsoup
import keiyoushi.utils.extractNextJs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document

/**
 * Noble Scans (noble-scans.com) — site de scans VF (manhwa/webtoon).
 *
 * Next.js App Router : le catalogue (`/catalogue?sort=…&page=…&search=…`) et la fiche
 * (`/serie/<slug>`) sont server-rendered (HTML parsable au jsoup) ; le lecteur
 * (`/serie/<slug>/chapitre/<N>`) expose ses pages dans le payload RSC (`"pages":[…]`),
 * extrait via [extractNextJs].
 */
@Source
abstract class NobleScans : KeiSource() {

    private val rscHeaders get() = headersBuilder().add("rsc", "1").build()

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        rateLimit(2)
    }

    // Popular = catalogue trié par popularité ; Latest = trié par nouveauté.
    override suspend fun getPopularManga(page: Int): MangasPage = catalogue(page, "popularity")

    override suspend fun getLatestUpdates(page: Int): MangasPage = catalogue(page, "new")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isBlank()) return getPopularManga(page)
        return catalogue(page, "new", query.trim())
    }

    private suspend fun catalogue(page: Int, sort: String, query: String? = null): MangasPage {
        val url = "$baseUrl/catalogue".toHttpUrl().newBuilder().apply {
            addQueryParameter("sort", sort)
            addQueryParameter("page", page.toString())
            if (!query.isNullOrBlank()) addQueryParameter("search", query)
        }.build()
        val manga = client.get(url).asJsoup()
            .select("a.block[href^='/serie/']:has(img)")
            .mapNotNull { element ->
                val img = element.selectFirst("img") ?: return@mapNotNull null
                SManga.create().apply {
                    setUrlWithoutDomain(element.absUrl("href"))
                    title = img.attr("alt").trim()
                    thumbnail_url = img.absUrl("src")
                }
            }
        return MangasPage(manga, hasNextPage = manga.size == PAGE_SIZE)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments
        if (segments.getOrNull(0) != "serie" || segments.size < 2) return null
        return SManga.create().apply { setUrlWithoutDomain("/serie/${segments[1]}") }
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get("$baseUrl${manga.url}", rscHeaders).asJsoup()
        return SMangaUpdate(
            manga = if (fetchDetails) document.parseDetails(manga) else manga,
            chapters = if (fetchChapters) document.parseChapters() else chapters,
        )
    }

    private fun Document.parseDetails(manga: SManga): SManga {
        val synopsis = select("p").map { it.text().trim() }.firstOrNull { it.length > 80 }
        val cover = selectFirst("meta[property=og:image]")?.attr("content")
        val status = select("span").firstOrNull { it.text().trim() == "Statut" }
            ?.nextElementSibling()?.text()?.trim()
        val genres = select("a[href*='?genres=']").eachText().joinToString(", ")
        return SManga.create().apply {
            url = manga.url
            title = selectFirst("h1")?.text()?.trim() ?: manga.title
            description = synopsis
            thumbnail_url = cover?.takeIf { it.isNotBlank() } ?: manga.thumbnail_url
            this.status = status.toStatus()
            genre = genres.ifBlank { null }
        }
    }

    private fun Document.parseChapters(): List<SChapter> = select("a[href*='/chapitre/']").mapNotNull { element ->
        val href = element.attr("href")
        val number = CHAPTER_NUM_REGEX.find(href)?.groupValues?.get(1)?.toFloatOrNull()
            ?: return@mapNotNull null
        SChapter.create().apply {
            setUrlWithoutDomain(href)
            name = "Chapitre ${number.toInt()}"
            chapter_number = number
            date_upload = parseRelativeDate(element.text())
        }
    }.distinctBy { it.url }.sortedByDescending { it.chapter_number }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val response = client.get("$baseUrl${chapter.url}", rscHeaders)
        val dto = response.extractNextJs<ReaderPagesDto> { element ->
            element is JsonObject &&
                (element["pages"] as? JsonArray)?.any {
                    it.jsonPrimitive.contentOrNull?.contains("/api/uploads/chapters/") == true
                } == true
        } ?: throw Exception("Impossible d'extraire les pages")
        return dto.pages
            .filter { "/api/uploads/chapters/" in it }
            .mapIndexed { index, path -> Page(index, imageUrl = path.toImageUrl()) }
    }

    // ============================== Helpers ================================

    private fun String?.toStatus(): Int = when {
        this == null -> SManga.UNKNOWN
        contains("Termin", true) -> SManga.COMPLETED
        contains("Pause", true) || contains("Hiatus", true) -> SManga.ON_HIATUS
        contains("cours", true) -> SManga.ONGOING
        contains("Abandon", true) -> SManga.CANCELLED
        else -> SManga.UNKNOWN
    }

    private fun String.toImageUrl(): String = if (startsWith("http")) this else "$baseUrl$this"

    // « Il y a 2 jours » / « Il y a 3 heures » / « Hier » / « À l'instant » → epoch ms.
    private fun parseRelativeDate(text: String): Long {
        val now = System.currentTimeMillis()
        val t = text.trim().lowercase()
        return when {
            t.contains("à l'instant") || t.contains("a l'instant") -> now
            t.contains("aujourd") -> now
            t.contains("hier") -> now - 86_400_000L
            else -> {
                val num = t.filter(Char::isDigit).toLongOrNull() ?: return 0L
                when {
                    "second" in t -> now - num * 1_000L
                    "minut" in t -> now - num * 60_000L
                    "heur" in t -> now - num * 3_600_000L
                    "jour" in t -> now - num * 86_400_000L
                    "semaine" in t -> now - num * 604_800_000L
                    "mois" in t -> now - num * 2_592_000_000L
                    "an" in t -> now - num * 31_536_000_000L
                    else -> 0L
                }
            }
        }
    }

    companion object {
        private const val PAGE_SIZE = 36
        private val CHAPTER_NUM_REGEX = Regex("/chapitre/(\\d+(?:\\.\\d+)?)")
    }
}
