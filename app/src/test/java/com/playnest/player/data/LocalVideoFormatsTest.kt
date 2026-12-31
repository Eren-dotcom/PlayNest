package com.playnest.player.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalVideoFormatsTest {
    @Test
    fun recognizesCommonCameraAndLegacyExtensionsCaseInsensitively() {
        listOf("movie.mp4", "movie.M4V", "movie.mkv", "movie.webm", "movie.3gp",
            "movie.mov", "movie.ts", "movie.m2ts", "movie.flv", "movie.avi",
            "movie.wmv", "movie.asf", "movie.mpeg", "movie.vob", "movie.ogv",
            "movie.rm", "movie.rmvb", "movie.m2v", "movie.tp", "movie.trp",
            "movie.f4v", "movie.ogm", "movie.wtv", "movie.dvr-ms", "movie.mxf").forEach { name ->
            assertTrue(LocalVideoFormats.isVideo(name))
        }
    }

    @Test
    fun handlesUrisQueriesAndRejectsMissingOrWrongExtensions() {
        assertTrue(LocalVideoFormats.isVideo("content://media/external/video/12/movie.MP4?size=large"))
        assertTrue(LocalVideoFormats.isVideo("file:///storage/emulated/0/Movies/movie.webm#frame"))
        assertFalse(LocalVideoFormats.isVideo("movie"))
        assertFalse(LocalVideoFormats.isVideo("movie.mp4.exe"))
        assertFalse(LocalVideoFormats.isVideo("movie."))
        assertFalse(LocalVideoFormats.isVideo("notes.txt"))
    }
}
