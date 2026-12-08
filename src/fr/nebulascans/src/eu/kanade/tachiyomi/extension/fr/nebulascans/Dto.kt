package eu.kanade.tachiyomi.extension.fr.nebulascans

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Data Transfer Objects for Nebula Scans.
 *
 * Les données (œuvres, chapitres, pages) vivent dans Supabase et sont lues via
 * l'API REST PostgREST publique : `GET /rest/v1/series`, `/rest/v1/chapters`.
 */

@Serializable
class SeriesDto(
    val id: String,
    val slug: String,
    val titre: String,
    val type: String? = null,
    val statut: String? = null,
    val synopsis: String? = null,
    @SerialName("cover_url") val coverUrl: String? = null,
    val note: Double? = null,
    @SerialName("note_count") val noteCount: Int? = null,
    val vues: Int? = null,
    @SerialName("chap_count") val chapCount: Int? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    val genres: List<GenreWrapDto>? = null,
)

// `genres:series_genres(genres(id,nom))` → [{ "genres": { "id", "nom" } }]
@Serializable
class GenreWrapDto(val genres: GenreDto? = null)

@Serializable
class GenreDto(val id: String = "", val nom: String = "")

@Serializable
class ChapterDto(
    val id: String,
    val numero: Float? = null,
    val titre: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
class ChapterPagesDto(
    val pages: List<String>? = null,
)
