package eu.kanade.tachiyomi.extension.fr.nebulascans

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
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.time.OffsetDateTime

/**
 * Nebula Scans (www.nebula-scans.kdns.fr) — team de scantrad française
 * (manhwa, manga, manhua, webtoon et novels en VF).
 *
 * Le site est une SPA (Vite) dont toutes les données vivent dans Supabase et sont
 * lues via l'API REST PostgREST publique (clé anon embarquée dans le client) :
 *
 *   GET {supabase}/rest/v1/series?select=…&published=eq.true&order=…&limit=24&offset=0
 *   GET {supabase}/rest/v1/chapters?select=…&series_id=eq.<id>&published=eq.true&order=numero.desc
 *   GET {supabase}/rest/v1/chapters?select=pages&id=eq.<chapter_id>
 *
 * Auth = clé anon publique + en-têtes `apikey` / `Authorization: Bearer`.
 * URLs publiques du site : /serie.html?slug=<slug> et /lecture.html?c=<chapter_id>.
 */
@Source
abstract class NebulaScans : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        rateLimit(2)
    }

    private val apiHeaders = headersBuilder()
        .add("apikey", ANON_KEY)
        .add("Authorization", "Bearer $ANON_KEY")
        .build()

    // ============================== Popular / Latest =======================

    override suspend fun getPopularManga(page: Int): MangasPage = browse(page, "vues.desc")

    override suspend fun getLatestUpdates(page: Int): MangasPage = browse(page, "updated_at.desc")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isBlank()) return getPopularManga(page)
        return browse(page, "updated_at.desc", query.trim())
    }

    private suspend fun browse(page: Int, sort: String, query: String? = null): MangasPage {
        val url = seriesUrl(CARD_SELECT)
            .addQueryParameter("order", sort)
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .addQueryParameter("offset", ((page - 1) * PAGE_SIZE).toString())
            .apply { query?.let { addQueryParameter("titre", "ilike.%${it.escapeLike()}%") } }
            .build()
        val series = client.get(url, apiHeaders).parseAs<List<SeriesDto>>()
        return MangasPage(series.map { it.toSManga() }, hasNextPage = series.size == PAGE_SIZE)
    }

    // ============================== URL manga ==============================

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val slug = url.queryParameter("slug") ?: return null
        return client.get(
            seriesUrl(DETAILS_SELECT).addQueryParameter("slug", "eq.$slug").build(),
            apiHeaders,
        ).parseAs<List<SeriesDto>>().firstOrNull()?.toSManga()
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/serie.html?slug=${manga.url}"

    // ============================== Details + chapters =====================

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val series = client.get(
            seriesUrl(DETAILS_SELECT).addQueryParameter("slug", "eq.${manga.url}").build(),
            apiHeaders,
        ).parseAs<List<SeriesDto>>().firstOrNull() ?: throw Exception("Œuvre introuvable")

        val chapterList = if (fetchChapters) {
            client.get(
                chaptersUrl().addQueryParameter("series_id", "eq.${series.id}").build(),
                apiHeaders,
            ).parseAs<List<ChapterDto>>().map { it.toSChapter() }
        } else {
            chapters
        }

        return SMangaUpdate(
            manga = if (fetchDetails) series.toSManga() else manga,
            chapters = chapterList,
        )
    }

    // ============================== Pages ==================================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = "$SUPABASE_URL/rest/v1/chapters".toHttpUrl().newBuilder()
            .addQueryParameter("select", CHAPTER_PAGES_SELECT)
            .addQueryParameter("published", "eq.true")
            .addQueryParameter("id", "eq.${chapter.url}")
            .build()
        val dto = client.get(url, apiHeaders).parseAs<List<ChapterPagesDto>>().firstOrNull()
            ?: throw Exception("Chapitre introuvable")

        return dto.pages.orEmpty().mapIndexed { index, raw -> Page(index, imageUrl = raw.toImageUrl()) }
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/lecture.html?c=${chapter.url}"

    // ============================== Helpers ================================

    private fun seriesUrl(select: String): HttpUrl.Builder = "$SUPABASE_URL/rest/v1/series".toHttpUrl().newBuilder()
        .addQueryParameter("select", select)
        .addQueryParameter("published", "eq.true")

    private fun chaptersUrl(): HttpUrl.Builder = "$SUPABASE_URL/rest/v1/chapters".toHttpUrl().newBuilder()
        .addQueryParameter("select", CHAPTER_LIST_SELECT)
        .addQueryParameter("published", "eq.true")
        .addQueryParameter("order", "numero.desc")

    private fun SeriesDto.toSManga(): SManga = SManga.create().apply {
        url = slug
        title = titre
        thumbnail_url = coverUrl
        description = synopsis
        status = statut.toStatus()
        genre = genres?.mapNotNull { it.genres?.nom }?.joinToString(", ")?.takeIf { it.isNotBlank() }
    }

    private fun ChapterDto.toSChapter(): SChapter = SChapter.create().apply {
        url = id
        name = titre?.takeIf { it.isNotBlank() } ?: "Chapitre ${numero?.toInt() ?: 0}"
        chapter_number = numero ?: -1f
        date_upload = createdAt?.let(::parseDate) ?: 0L
    }

    private fun String?.toStatus(): Int = when (this?.trim()?.lowercase()) {
        "en_cours" -> SManga.ONGOING
        "termine" -> SManga.COMPLETED
        "pause" -> SManga.ON_HIATUS
        "abandonne" -> SManga.CANCELLED
        else -> SManga.UNKNOWN
    }

    private fun String.escapeLike(): String = replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    private fun String.toImageUrl(): String = if (startsWith("http://") || startsWith("https://")) this else "$CATBOX_BASE$this"

    private fun parseDate(text: String): Long = try {
        OffsetDateTime.parse(text).toInstant().toEpochMilli()
    } catch (_: Exception) {
        0L
    }

    companion object {
        private const val SUPABASE_URL = "https://bucliizcupsvyelxrdqr.supabase.co"
        private const val ANON_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImJ1Y2xpaXpjdXBzdnllbHhyZHFyIiwicm9sZSI6ImFub24iLCJpYXQiOjE3ODI1NjY5NzYsImV4cCI6MjA5ODE0Mjk3Nn0.tGgsyGGMuNy31uKSbCkyzpTq-RUajNFB1UhbzGVWGOU"
        private const val CATBOX_BASE = "https://files.catbox.moe/"
        private const val PAGE_SIZE = 24
        private const val CARD_SELECT =
            "id,slug,titre,type,cover_url,note,note_count,vues,chap_count,updated_at"
        private const val DETAILS_SELECT =
            "id,slug,titre,type,statut,synopsis,cover_url,note,note_count,vues,chap_count,updated_at,genres:series_genres(genres(id,nom))"
        private const val CHAPTER_LIST_SELECT = "id,numero,titre,created_at"
        private const val CHAPTER_PAGES_SELECT = "pages"
    }
}
