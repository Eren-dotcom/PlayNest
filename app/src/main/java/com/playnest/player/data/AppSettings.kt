package com.playnest.player.data

import android.content.Context

enum class AppearanceMode { DARK, LIGHT, SYSTEM }
enum class LibrarySort { NAME, RECENT, DURATION, SIZE }
enum class DecoderMode { HW, HW_PLUS, SW }

data class AppSettings(
    val appearance: AppearanceMode = AppearanceMode.DARK,
    val defaultSpeed: Float = 1f,
    val resumePlayback: Boolean = true,
    val subtitleLanguage: String = "",
    val captionSizeSp: Int = 18,
    val wifiOnlyDownloads: Boolean = true,
    val notifications: Boolean = true,
    val sort: LibrarySort = LibrarySort.NAME,
    val hiddenPlayerChips: String = "",
    val seekSensitivity: Float = 1f,
    val liveSwipeSeek: Boolean = false,
    val decoderMode: DecoderMode = DecoderMode.HW_PLUS,
    val audioDelayMs: Long = 0L,
    val useVlcEngine: Boolean = false,
)

/** Small SharedPreferences-backed settings store. No account, no network. */
class AppSettingsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("playnest_settings", Context.MODE_PRIVATE)

    fun load(): AppSettings = AppSettings(
        appearance = runCatching {
            AppearanceMode.valueOf(prefs.getString("appearance", "DARK") ?: "DARK")
        }.getOrDefault(AppearanceMode.DARK),
        defaultSpeed = prefs.getFloat("default_speed", 1f).coerceIn(0.25f, 4f),
        resumePlayback = prefs.getBoolean("resume", true),
        subtitleLanguage = prefs.getString("subtitle_language", "") ?: "",
        captionSizeSp = prefs.getInt("caption_size", 18).coerceIn(12, 32),
        wifiOnlyDownloads = prefs.getBoolean("wifi_only", true),
        notifications = prefs.getBoolean("notifications", true),
        hiddenPlayerChips = prefs.getString("hidden_player_chips", "") ?: "",
        seekSensitivity = prefs.getFloat("seek_sensitivity", 1f).coerceIn(0.25f, 3f),
        liveSwipeSeek = prefs.getBoolean("live_swipe_seek", false),
        decoderMode = runCatching {
            DecoderMode.valueOf(prefs.getString("decoder_mode", "HW_PLUS") ?: "HW_PLUS")
        }.getOrDefault(DecoderMode.HW_PLUS),
        audioDelayMs = prefs.getLong("audio_delay_ms", 0L).coerceIn(-2_000L, 2_000L),
        useVlcEngine = prefs.getBoolean("use_vlc_engine", false),
        sort = runCatching {
            LibrarySort.valueOf(prefs.getString("sort", "NAME") ?: "NAME")
        }.getOrDefault(LibrarySort.NAME),
    )

    fun save(settings: AppSettings) {
        prefs.edit()
            .putString("appearance", settings.appearance.name)
            .putFloat("default_speed", settings.defaultSpeed)
            .putBoolean("resume", settings.resumePlayback)
            .putString("subtitle_language", settings.subtitleLanguage)
            .putInt("caption_size", settings.captionSizeSp)
            .putBoolean("wifi_only", settings.wifiOnlyDownloads)
            .putBoolean("notifications", settings.notifications)
            .putString("sort", settings.sort.name)
            .putString("hidden_player_chips", settings.hiddenPlayerChips)
            .putFloat("seek_sensitivity", settings.seekSensitivity)
            .putBoolean("live_swipe_seek", settings.liveSwipeSeek)
            .putString("decoder_mode", settings.decoderMode.name)
            .putLong("audio_delay_ms", settings.audioDelayMs)
            .putBoolean("use_vlc_engine", settings.useVlcEngine)
            .apply()
    }
}
