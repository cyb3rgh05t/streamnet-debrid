package com.arflix.tv.data.repository

/**
 * Checks a release name against the season and episode that was requested.
 *
 * Addons answer with whatever they find; a loose search for a missing episode can return other
 * seasons of the same show. A name with an explicit season/episode marker that does not contain
 * the requested one is a different episode. Names without any marker (season packs, plain titles,
 * absolute numbering) are never rejected.
 */
internal object EpisodeReleaseMatch {
    // S04E05, S04E05E06, S04E05-E06, S04E05-06
    private val seasonEpisode = Regex(
        """(?<![a-z0-9])s(\d{1,2})[ ._-]?e(\d{1,4})((?:[ ._-]?-?[ ._-]?e?\d{1,4})*)""",
        RegexOption.IGNORE_CASE
    )
    private val episodeNumber = Regex("""\d{1,4}""")
    private val crossFormat = Regex("""(?<![a-z0-9])(\d{1,2})x(\d{2,3})(?![a-z0-9])""", RegexOption.IGNORE_CASE)
    private const val MAX_EPISODE_RANGE = 30

    fun matches(season: Int, episode: Int, vararg names: String?): Boolean {
        var sawMarker = false
        for (name in names) {
            if (name.isNullOrBlank()) continue
            for (found in seasonEpisode.findAll(name)) {
                sawMarker = true
                val foundSeason = found.groupValues[1].toInt()
                val first = found.groupValues[2].toInt()
                val tail = found.groupValues[3]
                val episodes = mutableListOf(first)
                if (tail.isNotEmpty()) {
                    val rangeLike = tail.contains('-')
                    val extra = episodeNumber.findAll(tail).map { it.value.toInt() }.toList()
                    if (rangeLike && extra.size == 1 && extra[0] > first && extra[0] - first <= MAX_EPISODE_RANGE) {
                        episodes += (first + 1)..extra[0]
                    } else {
                        episodes += extra
                    }
                }
                if (foundSeason == season && episode in episodes) return true
            }
            for (found in crossFormat.findAll(name)) {
                sawMarker = true
                if (found.groupValues[1].toInt() == season && found.groupValues[2].toInt() == episode) return true
            }
        }
        return !sawMarker
    }
}
