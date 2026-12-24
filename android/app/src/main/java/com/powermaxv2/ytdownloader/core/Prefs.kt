package com.powermaxv2.ytdownloader.core

import android.content.Context
import com.powermaxv2.ytdownloader.core.i18n.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How the screens are laid out; every [Look] is built on one of them. */
enum class Skin { CLASSIC, PAPER, TERMINAL }

/** Selectable look of the whole app (Réglages → Interface): a layout with its own colours, fonts, background and mark. */
enum class Look(val title: String, val subtitle: String, val skin: Skin, /** Has its own icon on the launcher. */ val hasIcon: Boolean = false) {
    CLASSIC("Gulp", tr("Sombre, dégradé rouge orangé"), Skin.CLASSIC),
    PAPER(tr("Papier"), tr("Clair, crème et encre"), Skin.PAPER),
    TERMINAL(tr("Terminal"), tr("Console orange phosphore"), Skin.TERMINAL),
    PIXEL("Pixel", tr("Console de poche, gros carrés"), Skin.TERMINAL, hasIcon = true),
    NOTEBOOK(tr("Carnet"), tr("Stylo bleu sur papier ligné"), Skin.PAPER, hasIcon = true),
    NEON(tr("Néon"), tr("Enseigne de nuit, rose et bleu"), Skin.CLASSIC, hasIcon = true),

    /** Six very big buttons chosen by a relative (`ui/simple`). */
    SIMPLE(tr("Pour mamie"), tr("Six gros boutons, des phrases claires"), Skin.PAPER),
    ;

    companion object {
        /** The plain look of [skin]. */
        fun of(skin: Skin): Look = entries.first { it.skin == skin }
    }
}

data class Settings(
    val container: VideoContainer = VideoContainer.MP4,
    val audioFormat: AudioFormat = AudioFormat.M4A,
    val embedThumbnail: Boolean = true,
    val embedMetadata: Boolean = true,
    val embedChapters: Boolean = true,
    val subtitles: Boolean = false,
    val subtitleLangs: String = "fr,en",
    val notify: Boolean = true,
    val autoUpdateYtDlp: Boolean = true,
    val haptics: Boolean = true,
    val launchIntro: Boolean = true,
    val autoCheckAppUpdates: Boolean = true,
    val look: Look = Look.CLASSIC,
    /** The launcher's icon follows the look. */
    val matchIcon: Boolean = false,
    /** Ids of the big buttons of [Look.SIMPLE], in order; empty: the usual six. */
    val simpleTools: List<String> = emptyList(),
    /** Who the big buttons are for ("Mamie"): greeted by name. */
    val simpleName: String = "",
) {
    val skin: Skin get() = look.skin
}

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    fun update(transform: (Settings) -> Settings) {
        val next = transform(_settings.value)
        _settings.value = next
        sp.edit()
            .putString("container", next.container.name)
            .putString("audioFormat", next.audioFormat.name)
            .putBoolean("embedThumbnail", next.embedThumbnail)
            .putBoolean("embedMetadata", next.embedMetadata)
            .putBoolean("embedChapters", next.embedChapters)
            .putBoolean("subtitles", next.subtitles)
            .putString("subtitleLangs", next.subtitleLangs)
            .putBoolean("notify", next.notify)
            .putBoolean("autoUpdateYtDlp", next.autoUpdateYtDlp)
            .putBoolean("haptics", next.haptics)
            .putBoolean("launchIntro", next.launchIntro)
            .putBoolean("autoCheckAppUpdates", next.autoCheckAppUpdates)
            // Same key as when there were three skins, with the same names.
            .putString("skin", next.look.name)
            .putBoolean("matchIcon", next.matchIcon)
            .putString("simpleTools", next.simpleTools.joinToString(","))
            .putString("simpleName", next.simpleName)
            .apply()
    }

    private fun load(): Settings {
        val d = Settings()
        return Settings(
            container = enumOr(sp.getString("container", null), d.container),
            audioFormat = enumOr(sp.getString("audioFormat", null), d.audioFormat),
            embedThumbnail = sp.getBoolean("embedThumbnail", d.embedThumbnail),
            embedMetadata = sp.getBoolean("embedMetadata", d.embedMetadata),
            embedChapters = sp.getBoolean("embedChapters", d.embedChapters),
            subtitles = sp.getBoolean("subtitles", d.subtitles),
            subtitleLangs = sp.getString("subtitleLangs", null) ?: d.subtitleLangs,
            notify = sp.getBoolean("notify", d.notify),
            autoUpdateYtDlp = sp.getBoolean("autoUpdateYtDlp", d.autoUpdateYtDlp),
            haptics = sp.getBoolean("haptics", d.haptics),
            launchIntro = sp.getBoolean("launchIntro", d.launchIntro),
            autoCheckAppUpdates = sp.getBoolean("autoCheckAppUpdates", d.autoCheckAppUpdates),
            look = enumOr(sp.getString("skin", null), d.look),
            matchIcon = sp.getBoolean("matchIcon", d.matchIcon),
            simpleTools = sp.getString("simpleTools", null).orEmpty().split(',').filter { it.isNotEmpty() },
            simpleName = sp.getString("simpleName", null) ?: d.simpleName,
        )
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        name?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: default

    /** SHA-256 of the yt-dlp file installed by a verified update (integrity check at each launch). */
    var ytdlpHash: String?
        get() = sp.getString("ytdlpHash", null)
        set(value) = sp.edit().putString("ytdlpHash", value).apply()

    var lastYtdlpCheck: Long
        get() = sp.getLong("lastYtdlpCheck", 0)
        set(value) = sp.edit().putLong("lastYtdlpCheck", value).apply()

    var lastAppUpdateCheck: Long
        get() = sp.getLong("lastAppUpdateCheck", 0)
        set(value) = sp.edit().putLong("lastAppUpdateCheck", value).apply()

    /** Last codes read by the QR code tool (QrHistory.encode), on this phone only. */
    var qrHistory: String?
        get() = sp.getString("qrHistory", null)
        set(value) = sp.edit().putString("qrHistory", value).apply()

    /** Id of the last tool opened (shown big on the home screen); null until a tool has been used. */
    var lastToolId: String?
        get() = sp.getString("lastToolId", null)
        set(value) = sp.edit().putString("lastToolId", value).apply()

    /** Ids of the tools starred on the home screen, in the order they were starred (Favorites.encode). */
    var favoriteTools: String?
        get() = sp.getString("favoriteTools", null)
        set(value) = sp.edit().putString("favoriteTools", value).apply()

    /** Last version announced by a notification, so that each version is announced once. */
    var notifiedAppVersion: String?
        get() = sp.getString("notifiedAppVersion", null)
        set(value) = sp.edit().putString("notifiedAppVersion", value).apply()
}
