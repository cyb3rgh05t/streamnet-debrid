package com.arflix.tv.network

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamNetUserAgentTest {
    private val backend = "https://auth.mystreamnet.club/"

    @Test
    fun `calls to the backend say which app version they come from`() {
        assertEquals(
            "StreamNet/2.6.052 (Android)",
            streamNetBackendUserAgent("https://auth.mystreamnet.club/auth-refresh".toHttpUrl(), backend, "2.6.052"),
        )
        assertEquals(
            "StreamNet/2.6.052-debug (Android)",
            streamNetBackendUserAgent("https://AUTH.mystreamnet.club/account-sync-push".toHttpUrl(), backend, "2.6.052-debug"),
        )
    }

    @Test
    fun `other hosts and builds without a backend keep their user agent`() {
        assertNull(streamNetBackendUserAgent("https://api.themoviedb.org/3/search/movie".toHttpUrl(), backend, "2.6.052"))
        assertNull(streamNetBackendUserAgent("https://auth.mystreamnet.club.evil.example/x".toHttpUrl(), backend, "2.6.052"))
        assertNull(streamNetBackendUserAgent("https://auth.mystreamnet.club/x".toHttpUrl(), "", "2.6.052"))
        assertNull(streamNetBackendUserAgent("https://auth.mystreamnet.club/x".toHttpUrl(), "not a url", "2.6.052"))
    }
}
