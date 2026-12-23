package com.arflix.tv.data.usenet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsenetLanguageTest {
    private fun langs(title: String) = UsenetReleaseMatch.languages(title)
    private fun accepts(language: String, title: String) =
        UsenetQualityFilter(language = language).accepts(title, 4_000_000_000L)

    @Test
    fun `language tags are read from the release name`() {
        assertEquals(setOf("de"), langs("Der.Film.2024.German.1080p.BluRay.x264-GRP"))
        assertEquals(setOf("fr"), langs("Le.Film.2024.TRUEFRENCH.1080p.WEB.H264-GRP"))
        assertEquals(setOf("multi"), langs("The.Film.2024.MULTi.1080p.WEB.H264-GRP"))
        assertEquals(emptySet<String>(), langs("The.Film.2024.1080p.WEB-DL.DDP5.1.H264-GRP"))
    }

    @Test
    fun `dl means dual language but WEB-DL is just the source`() {
        assertEquals(setOf("de", "en"), langs("Der.Film.2024.DL.1080p.BluRay.x264-GRP"))
        assertEquals(emptySet<String>(), langs("The.Film.2024.1080p.WEB-DL.H264-GRP"))
        assertEquals(emptySet<String>(), langs("The Film 2024 1080p WEB DL H264-GRP"))
    }

    @Test
    fun `a language filter keeps its tag and multi, and hides the rest`() {
        assertTrue(accepts("de", "Der.Film.2024.German.1080p.BluRay.x264-GRP"))
        assertTrue(accepts("de", "Der.Film.2024.DL.1080p.BluRay.x264-GRP"))
        assertTrue(accepts("de", "The.Film.2024.MULTi.1080p.WEB.H264-GRP"))
        assertFalse(accepts("de", "The.Film.2024.1080p.WEB-DL.H264-GRP"))
        assertFalse(accepts("de", "Le.Film.2024.FRENCH.1080p.WEB.H264-GRP"))
    }

    @Test
    fun `english also takes untagged releases but not other languages`() {
        assertTrue(accepts("en", "The.Film.2024.1080p.WEB-DL.H264-GRP"))
        assertTrue(accepts("en", "Der.Film.2024.DL.1080p.BluRay.x264-GRP"))
        assertFalse(accepts("en", "Der.Film.2024.German.1080p.BluRay.x264-GRP"))
    }

    @Test
    fun `no language filter shows everything`() {
        assertTrue(accepts("", "Der.Film.2024.German.1080p.BluRay.x264-GRP"))
        assertTrue(accepts("", "The.Film.2024.1080p.WEB-DL.H264-GRP"))
    }

    private val german = "Der.Film.2024.German.1080p.BluRay.x264-GRP"
    private val english = "The.Film.2024.1080p.WEB-DL.H264-GRP"

    private fun shown(filter: UsenetQualityFilter, auto: String, vararg titles: String) =
        filter.filtered(titles.toList(), { it }, { 4_000_000_000L }, auto)

    @Test
    fun `automatic follows the language it is given`() {
        val auto = UsenetQualityFilter()
        assertEquals(UsenetQualityFilter.LANGUAGE_AUTO, auto.language)
        assertEquals(listOf(german), shown(auto, "de", german, english))
        assertEquals(listOf(english), shown(auto, "en", german, english).filter { it == english })
    }

    @Test
    fun `automatic never empties the list, a chosen language may`() {
        assertEquals(listOf(english), shown(UsenetQualityFilter(), "de", english))
        assertTrue(shown(UsenetQualityFilter(language = "de"), "de", english).isEmpty())
    }

    @Test
    fun `automatic without a language shows everything`() {
        assertEquals(listOf(german, english), shown(UsenetQualityFilter(), "", german, english))
    }
}
