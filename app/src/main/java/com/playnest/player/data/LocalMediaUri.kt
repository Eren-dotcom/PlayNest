package com.playnest.player.data

import android.net.Uri

/** Validation shared by local import, playback, subtitle, and offline-processing entry points. */
object LocalMediaUri {
    /** Accept only hierarchical local document/file URIs, never remote hosts or opaque values. */
    fun isSupported(uri: Uri): Boolean {
        val scheme = uri.scheme ?: return false
        if (scheme !in setOf("content", "file") || uri.isOpaque || uri.toString().isBlank()) {
            return false
        }
        return when (scheme) {
            "content" -> !uri.authority.isNullOrBlank()
            else -> uri.host.isNullOrEmpty() && !uri.path.isNullOrBlank()
        }
    }
}
