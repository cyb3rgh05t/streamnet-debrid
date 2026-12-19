package com.arflix.tv.data.api

/**
 * [adaptive] marks separate video/audio streams without an HLS manifest or a combined file. YouTube only serves the
 * first chunk of those to clients without a PO token, so they stall mid-playback for most trailers.
 */
data class TrailerPlaybackSource(
    val videoUrl: String,
    val audioUrl: String? = null,
    val adaptive: Boolean = false
)
