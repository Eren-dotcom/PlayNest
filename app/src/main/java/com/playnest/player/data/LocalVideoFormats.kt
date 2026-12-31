package com.playnest.player.data

import java.util.Locale

/**
 * File extensions PlayNest recognizes locally. Recognition does not promise playback: Media3 still
 * needs a supported container/demuxer and the device or an installed decoder must support the streams.
 */
object LocalVideoFormats {
    private val extensions = setOf(
        // Media3's standard progressive containers and common phone cameras.
        "mp4", "m4v", "webm", "mkv", "3gp", "3g2", "ts", "m2ts", "mts", "tp", "trp",
        "ps", "m2v", "mpv", "mpe", "flv", "f4v",
        // Additional camera and screen-recording containers. Legacy devices may need an extra demuxer.
        "avi", "wmv", "asf", "mpeg", "mpg", "vob", "ogv", "ogm", "rm", "rmvb", "mov", "qt",
        "wtv", "dvr-ms", "mxf",
    )

    val displayNames: List<String> = listOf(
        "MP4/M4V", "WebM", "Matroska", "3GP/3G2", "MOV", "TS/M2TS/TP/TRP", "FLV/F4V",
        "MPEG/M2V/VOB", "AVI/WMV/ASF", "OGV/OGM", "RM/RMVB", "WTV/DVR-MS/MXF",
    )

    fun isVideo(nameOrUri: String): Boolean = extension(nameOrUri) in extensions

    fun extension(nameOrUri: String): String {
        val withoutQuery = nameOrUri.substringBefore('?').substringBefore('#')
        val fileName = withoutQuery.substringAfterLast('/')
        val dot = fileName.lastIndexOf('.')
        if (dot < 0 || dot == fileName.lastIndex) return ""
        return fileName.substring(dot + 1).lowercase(Locale.ROOT)
    }
}
