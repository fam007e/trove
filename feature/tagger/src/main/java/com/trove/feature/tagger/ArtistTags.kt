package com.trove.feature.tagger

/** Multi-artist tag handling. */
internal object ArtistTags {
    /**
     * Only ";" separates artists. A comma is part of many real names ("Earth, Wind & Fire",
     * "Tyler, The Creator"); splitting on it would rewrite the tag the next time the user saves.
     */
    fun split(raw: String?): List<String> =
        raw?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
}
