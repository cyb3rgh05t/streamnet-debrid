package com.arflix.tv.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YoutubeGuestSessionTest {
    @Test
    fun readsApiKeyAndVisitorIdFromTheBootstrapResponse() {
        val visitor = "CgtBYmNkZWZnaGlqaw%3D%3D"
        val payload = ")]}'\n" +
            """[[null,null,[[[null,null,null,null,null,null,null,null,null,null,null,null,null,"$visitor"]],"AIzaSyKEY"]]]"""

        assertEquals(YoutubeGuestSession("AIzaSyKEY", visitor), parseYoutubeGuestSession(payload))
    }

    @Test
    fun returnsNullWhenTheResponseHasNoVisitorId() {
        assertNull(parseYoutubeGuestSession("""[[null,null,[[[null]],"AIzaSyKEY"]]]"""))
        assertNull(parseYoutubeGuestSession("not json"))
    }
}
