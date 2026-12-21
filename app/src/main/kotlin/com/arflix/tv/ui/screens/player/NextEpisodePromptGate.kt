package com.arflix.tv.ui.screens.player

internal data class PlaybackEpisodeKey(
    val mediaId: Int,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val tmdbSeasonNumber: Int = seasonNumber,
    val tmdbEpisodeNumber: Int = episodeNumber,
    val kitsuId: Int? = null,
    val kitsuEpisodeNumber: Int? = null,
)

/**
 * Whether the player must close itself once a TV episode has ended and no "Up Next" countdown
 * will start: no next episode, a next episode that has not aired or has no usable metadata, or
 * auto-play switched off. Without this the player stays on the ended (black) frame.
 * Returns false while the next episode is still being resolved.
 */
internal fun shouldLeavePlayerAfterEpisodeEnd(
    airDateResolution: NextEpisodeAirDateResolution,
    autoPlayNext: Boolean,
): Boolean = when (airDateResolution) {
    NextEpisodeAirDateResolution.Pending -> false
    NextEpisodeAirDateResolution.Allowed -> !autoPlayNext
    is NextEpisodeAirDateResolution.Blocked -> true
}

/**
 * Claims an end-of-episode prompt once per episode.
 *
 * The player polls ExoPlayer state continuously. STATE_ENDED remains active after the prompt is
 * dismissed, so visibility alone cannot guard against opening the same countdown again.
 */
internal class NextEpisodePromptGate {
    private var handledEpisode: PlaybackEpisodeKey? = null

    fun tryOpen(
        episode: PlaybackEpisodeKey?,
        eligible: Boolean,
        airDateResolution: NextEpisodeAirDateResolution,
    ): Boolean {
        if (
            !eligible ||
            episode == null ||
            handledEpisode == episode ||
            airDateResolution != NextEpisodeAirDateResolution.Allowed
        ) return false
        handledEpisode = episode
        return true
    }
}
