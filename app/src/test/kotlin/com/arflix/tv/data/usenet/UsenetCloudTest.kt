package com.arflix.tv.data.usenet

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsenetCloudTest {
    private val server = UsenetServerConfig(host = "news.example.com", port = 563, username = "u", password = "p", connections = 12)
    private val indexer = NewznabIndexer(id = "i1", name = "Idx", url = "https://api.example", apiKey = "k")
    private val configured = UsenetSettings(
        enabled = false,
        servers = listOf(server),
        indexers = listOf(indexer),
        quality = UsenetQualityFilter(minResolution = "720p", maxResolution = "1080p", preferredSource = "BluRay", hideCam = false, minSizeMb = 300, maxSizeMb = 20480, sort = UsenetQualityFilter.SORT_SIZE_DESC, language = "de")
    )

    private fun snapshot(settings: UsenetSettings) = JSONObject().also { settings.putCloudFields(it) }
    private val all = USENET_CLOUD_KEYS.toSet()

    @Test
    fun `settings survive the trip through the snapshot`() {
        val restored = UsenetSettings().withCloudFields(snapshot(configured), stamped = all)
        assertEquals(configured.enabled, restored.enabled)
        assertEquals(configured.providers, restored.providers)
        assertEquals(configured.indexers, restored.indexers)
        assertEquals(configured.quality, restored.quality)
    }

    @Test
    fun `an unstamped empty snapshot never wipes a configured provider`() {
        val remote = snapshot(UsenetSettings())
        val merged = configured.withCloudFields(remote, stamped = emptySet())
        assertEquals(configured.providers, merged.providers)
        assertEquals(configured.indexers, merged.indexers)
        assertEquals(configured.quality, merged.quality)
        assertEquals(configured.enabled, merged.enabled)
    }

    @Test
    fun `an unstamped snapshot fills a device that has nothing yet`() {
        val merged = UsenetSettings().withCloudFields(snapshot(configured), stamped = emptySet())
        assertEquals(configured.providers, merged.providers)
        assertEquals(configured.indexers, merged.indexers)
        assertEquals(configured.quality, merged.quality)
    }

    @Test
    fun `a stamped change replaces what the device has, including removing a provider`() {
        val remote = snapshot(configured.withProviders(emptyList()))
        val merged = configured.withCloudFields(remote, stamped = setOf("usenetServers"))
        assertTrue(merged.providers.isEmpty())
        assertEquals(configured.indexers, merged.indexers)
    }

    @Test
    fun `values the app does not offer are ignored`() {
        val remote = JSONObject()
            .put("usenetMinResolution", "8K")
            .put("usenetSort", "random")
            .put("usenetMinSizeMb", "abc")
            .put("usenetPreferredSource", "VHS")
        val merged = configured.withCloudFields(remote, stamped = all)
        assertEquals(configured.quality, merged.quality)
    }

    @Test
    fun `sizes may arrive as numbers or text`() {
        val text = UsenetSettings().withCloudFields(JSONObject().put("usenetMaxSizeMb", "5120"), stamped = all)
        val number = UsenetSettings().withCloudFields(JSONObject().put("usenetMaxSizeMb", 5120), stamped = all)
        assertEquals(5120, text.quality.maxSizeMb)
        assertEquals(5120, number.quality.maxSizeMb)
    }
}
