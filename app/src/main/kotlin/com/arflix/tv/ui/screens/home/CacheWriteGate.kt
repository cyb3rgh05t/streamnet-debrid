package com.arflix.tv.ui.screens.home

/**
 * Tells whether a cache file needs to be written again. Home publishes the same rows several
 * times while it starts; serialising and replacing an identical file each time is wasted IO.
 * Compares a hash and the length of the last written content per file, and always writes when the
 * file is gone (for example after the system cleared the cache directory).
 */
internal class CacheWriteGate {
    private val written = HashMap<String, Pair<Int, Int>>()

    @Synchronized
    fun shouldWrite(path: String, content: String, fileExists: Boolean): Boolean {
        val signature = content.hashCode() to content.length
        if (fileExists && written[path] == signature) return false
        return true
    }

    @Synchronized
    fun recordWritten(path: String, content: String) {
        written[path] = content.hashCode() to content.length
    }

    @Synchronized
    fun forget(path: String) {
        written.remove(path)
    }
}
