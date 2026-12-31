package com.playnest.player.data

import java.util.Locale

/**
 * File extensions PlayNest recognizes locally. Recognition does not promise playback: Media3 still
 * needs a supported container/demuxer and the device or an installed decoder must support the streams.
 */
object LocalVideoFormats {
    private val videoExtensions = setOf(
        // Media3's standard progressive containers and common phone cameras.
        "mp4", "m4v", "webm", "mkv", "3gp", "3g2", "ts", "m2ts", "mts", "tp", "trp",
        "ps", "m2v", "mpv", "mpe", "flv", "f4v", "m3u8", "mpd", "m4s",
        // Additional camera and screen-recording containers. Legacy devices may need an extra demuxer.
        "avi", "divx", "wmv", "asf", "mpeg", "mpg", "vob", "vro", "ogv", "ogm", "rm", "rmvb",
        "mov", "qt", "wtv", "dvr-ms", "mxf", "tod", "mod", "rec", "hevc", "h264", "h265",
        "264", "265", "avc", "vp9", "av1", "gifv", "swf",
    )
    private val audioExtensions = setOf(
        "mp3", "m4a", "aac", "flac", "ogg", "oga", "opus", "wav", "wave", "amr", "awb",
        "aif", "aiff", "mid", "midi", "mp2", "mpa", "ac3", "eac3", "dts", "mka", "wma",
        "ape", "caf", "ra", "voc", "au", "snd", "gsm", "m4b", "m4p", "3ga", "spx", "tta",
    )
    private val extensions = videoExtensions + audioExtensions

    val displayNames: List<String> = listOf(
        "MP4/M4V", "MKV/WebM", "MOV", "3GP", "TS/M2TS", "HLS/DASH", "FLV", "AVI/WMV",
        "MPEG/VOB", "OGV", "RM/RMVB", "MP3", "AAC/M4A", "FLAC", "OGG/Opus", "WAV",
        "AMR", "AC3/DTS", "WMA", "MKA",
    )

    fun isVideo(nameOrUri: String): Boolean = extension(nameOrUri) in extensions
    fun isAudio(nameOrUri: String): Boolean = extension(nameOrUri) in audioExtensions
    fun isMedia(nameOrUri: String): Boolean = isVideo(nameOrUri)

    fun extension(nameOrUri: String): String {
        val withoutQuery = nameOrUri.substringBefore('?').substringBefore('#')
        val fileName = withoutQuery.substringAfterLast('/')
        val dot = fileName.lastIndexOf('.')
        if (dot < 0 || dot == fileName.lastIndex) return ""
        return fileName.substring(dot + 1).lowercase(Locale.ROOT)
    }
}
