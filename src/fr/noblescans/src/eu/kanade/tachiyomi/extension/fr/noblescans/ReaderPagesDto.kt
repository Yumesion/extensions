package eu.kanade.tachiyomi.extension.fr.noblescans

import kotlinx.serialization.Serializable

@Serializable
class ReaderPagesDto(
    val pages: List<String> = emptyList(),
)
