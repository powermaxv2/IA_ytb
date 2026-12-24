package com.powermaxv2.ytdownloader.ui.skin

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.powermaxv2.ytdownloader.core.AudioFormat
import com.powermaxv2.ytdownloader.core.EngineState
import com.powermaxv2.ytdownloader.core.Look
import com.powermaxv2.ytdownloader.core.MediaMode
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.QualityOption
import com.powermaxv2.ytdownloader.core.Settings
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.VideoContainer
import com.powermaxv2.ytdownloader.core.VideoInfo
import com.powermaxv2.ytdownloader.ui.LinkPane
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.Tab
import com.powermaxv2.ytdownloader.ui.hub.DocLook
import com.powermaxv2.ytdownloader.ui.hub.GulpTool
import com.powermaxv2.ytdownloader.ui.hub.ToolCategory
import com.powermaxv2.ytdownloader.ui.skin.classic.ClassicCategoryChips
import com.powermaxv2.ytdownloader.ui.skin.classic.ClassicSearchBar
import com.powermaxv2.ytdownloader.ui.skin.paper.PaperCategoryChips
import com.powermaxv2.ytdownloader.ui.skin.paper.PaperSearchBar
import com.powermaxv2.ytdownloader.ui.skin.terminal.TerminalCategoryChips
import com.powermaxv2.ytdownloader.ui.skin.terminal.TerminalSearchBar
import com.powermaxv2.ytdownloader.ui.skin.classic.ClassicComingSoon
import com.powermaxv2.ytdownloader.ui.skin.classic.ClassicHomeHeader
import com.powermaxv2.ytdownloader.ui.skin.classic.ClassicToolCard
import com.powermaxv2.ytdownloader.ui.skin.classic.ClassicToolBubble
import com.powermaxv2.ytdownloader.ui.skin.classic.ClassicHomeSection
import com.powermaxv2.ytdownloader.ui.skin.paper.PaperComingSoon
import com.powermaxv2.ytdownloader.ui.skin.paper.PaperHomeHeader
import com.powermaxv2.ytdownloader.ui.skin.paper.PaperToolCard
import com.powermaxv2.ytdownloader.ui.skin.paper.PaperToolBubble
import com.powermaxv2.ytdownloader.ui.skin.paper.PaperHomeSection
import com.powermaxv2.ytdownloader.ui.skin.terminal.TerminalComingSoon
import com.powermaxv2.ytdownloader.ui.skin.terminal.TerminalHomeHeader
import com.powermaxv2.ytdownloader.ui.skin.terminal.TerminalToolCard
import com.powermaxv2.ytdownloader.ui.skin.terminal.TerminalToolBubble
import com.powermaxv2.ytdownloader.ui.skin.terminal.TerminalHomeSection
import com.powermaxv2.ytdownloader.ui.skin.classic.ClassicBackground
import com.powermaxv2.ytdownloader.ui.skin.classic.ClassicBottomBar
import com.powermaxv2.ytdownloader.ui.skin.classic.ClassicGuide
import com.powermaxv2.ytdownloader.ui.skin.classic.ClassicHeader
import com.powermaxv2.ytdownloader.ui.skin.classic.ClassicLinkCard
import com.powermaxv2.ytdownloader.ui.skin.classic.ClassicVideoCard
import com.powermaxv2.ytdownloader.ui.skin.paper.PaperBackground
import com.powermaxv2.ytdownloader.ui.skin.paper.PaperBottomBar
import com.powermaxv2.ytdownloader.ui.skin.paper.PaperGuide
import com.powermaxv2.ytdownloader.ui.skin.paper.PaperHeader
import com.powermaxv2.ytdownloader.ui.skin.paper.PaperLinkCard
import com.powermaxv2.ytdownloader.ui.skin.paper.PaperRecentDownload
import com.powermaxv2.ytdownloader.ui.skin.paper.PaperVideoCard
import com.powermaxv2.ytdownloader.ui.skin.terminal.TerminalBackground
import com.powermaxv2.ytdownloader.ui.skin.terminal.TerminalBottomBar
import com.powermaxv2.ytdownloader.ui.skin.terminal.TerminalGuide
import com.powermaxv2.ytdownloader.ui.skin.terminal.TerminalHeader
import com.powermaxv2.ytdownloader.ui.skin.terminal.TerminalLinkCard
import com.powermaxv2.ytdownloader.ui.skin.terminal.TerminalRecentDownload
import com.powermaxv2.ytdownloader.ui.skin.terminal.TerminalVideoCard

// Skin-specific parts of the shared screens, dispatched on LocalSkin.

/** Full-screen background, drawn behind every tab. */
@Composable
fun SkinBackground(modifier: Modifier = Modifier) {
    when (LocalLook.current) {
        Look.CLASSIC -> ClassicBackground(modifier)
        Look.PAPER -> PaperBackground(modifier)
        Look.TERMINAL -> TerminalBackground(modifier)
        Look.PIXEL -> PixelBackground(modifier)
        Look.NOTEBOOK -> NotebookBackground(modifier)
        Look.NEON -> NeonBackground(modifier)
        Look.SIMPLE -> PlainBackground(modifier)
    }
}

/**
 * Bottom navigation; [activeCount] = running downloads (badge), [pulse] grows each time a download is queued.
 * [bottomInset] is the navigation bar height: Classique and Papier float 12dp above it, Terminal sits flush and fills it.
 */
@Composable
fun SkinBottomBar(tab: Tab, activeCount: Int, pulse: Int, onSelect: (Tab) -> Unit, bottomInset: Dp, modifier: Modifier = Modifier) {
    when (LocalSkin.current) {
        Skin.CLASSIC -> ClassicBottomBar(tab, activeCount, pulse, onSelect, modifier.padding(bottom = bottomInset + 12.dp))
        Skin.PAPER -> PaperBottomBar(tab, activeCount, pulse, onSelect, modifier.padding(bottom = bottomInset + 12.dp))
        Skin.TERMINAL -> TerminalBottomBar(tab, activeCount, pulse, onSelect, bottomInset, modifier)
    }
}

/** Title block of a link tab with the settings button; [onHome]: the logo also leads back to the home screen. */
@Composable
fun SkinHeader(platform: Platform, engineState: EngineState, onSettings: () -> Unit, onHome: (() -> Unit)? = null) {
    when (LocalSkin.current) {
        Skin.CLASSIC -> ClassicHeader(platform, onSettings, onHome)
        Skin.PAPER -> PaperHeader(platform, engineState, onSettings, onHome)
        Skin.TERMINAL -> TerminalHeader(platform, engineState, onSettings, onHome)
    }
}

/** Link field with its paste / analyse actions. */
@Composable
fun SkinLinkCard(vm: MainViewModel, pane: LinkPane, enabled: Boolean) {
    SkinLinkCard(
        pane = pane,
        enabled = enabled,
        onPaste = { text -> vm.paste(pane, text) },
        onAnalyze = { vm.analyze(pane) },
        onReset = { vm.reset(pane) },
    )
}

/** Stateless form of [SkinLinkCard] (also used by the screenshot tests). */
@Composable
fun SkinLinkCard(
    pane: LinkPane,
    enabled: Boolean,
    onPaste: (String?) -> Unit,
    onAnalyze: () -> Unit,
    onReset: () -> Unit,
) {
    when (LocalSkin.current) {
        Skin.CLASSIC -> ClassicLinkCard(pane, enabled, onPaste, onAnalyze, onReset)
        Skin.PAPER -> PaperLinkCard(pane, enabled, onPaste, onAnalyze, onReset)
        Skin.TERMINAL -> TerminalLinkCard(pane, enabled, onPaste, onAnalyze, onReset)
    }
}

/** Idle state of a link tab: how-to and features. */
@Composable
fun SkinGuide(platform: Platform) {
    when (LocalSkin.current) {
        Skin.CLASSIC -> ClassicGuide(platform)
        Skin.PAPER -> PaperGuide(platform)
        Skin.TERMINAL -> TerminalGuide(platform)
    }
}

/** Single video result: thumbnail, mode, quality / format choice and the download button. */
@Composable
fun SkinVideoCard(info: VideoInfo, sourceUrl: String, vm: MainViewModel) {
    val settings by vm.prefs.settings.collectAsStateWithLifecycle()
    SkinVideoCard(info, sourceUrl, settings) { mode, quality, container, audioFormat ->
        vm.downloadVideo(info, sourceUrl, mode, quality, container, audioFormat)
    }
}

/** Stateless form of [SkinVideoCard]: [settings] gives the default format choices (also used by the screenshot tests). */
@Composable
fun SkinVideoCard(
    info: VideoInfo,
    sourceUrl: String,
    settings: Settings,
    onDownload: (MediaMode, QualityOption?, VideoContainer, AudioFormat) -> Unit,
) {
    when (LocalSkin.current) {
        Skin.CLASSIC -> ClassicVideoCard(info, sourceUrl, settings, onDownload)
        Skin.PAPER -> PaperVideoCard(info, sourceUrl, settings, onDownload)
        Skin.TERMINAL -> TerminalVideoCard(info, sourceUrl, settings, onDownload)
    }
}

/** Compact strip of the latest download under the result (Papier, Terminal); Classique shows nothing. */
@Composable
fun SkinRecentDownload(vm: MainViewModel) {
    when (LocalSkin.current) {
        Skin.CLASSIC -> Unit
        Skin.PAPER -> PaperRecentDownload(vm)
        Skin.TERMINAL -> TerminalRecentDownload(vm)
    }
}

// MARK: - Home screen of the hub

/** Top of the home screen: logo, title and how many tools are out / coming; with a file ([doc]), "Outils vidéo" and its [ready] tools. */
@Composable
fun SkinHomeHeader(ready: Int, upcoming: Int, onSettings: () -> Unit, doc: DocLook? = null) {
    when (LocalSkin.current) {
        Skin.CLASSIC -> ClassicHomeHeader(ready, upcoming, onSettings, doc)
        Skin.PAPER -> PaperHomeHeader(ready, upcoming, onSettings, doc)
        Skin.TERMINAL -> TerminalHomeHeader(ready, upcoming, onSettings, doc)
    }
}

/** Search bar of the home screen; the hint cycles through [suggestions] (tool names). */
@Composable
fun SkinSearchBar(query: String, onQueryChange: (String) -> Unit, suggestions: List<String>, onSubmit: () -> Unit = {}) {
    when (LocalSkin.current) {
        Skin.CLASSIC -> ClassicSearchBar(query, onQueryChange, suggestions, onSubmit)
        Skin.PAPER -> PaperSearchBar(query, onQueryChange, suggestions, onSubmit)
        Skin.TERMINAL -> TerminalSearchBar(query, onQueryChange, suggestions, onSubmit)
    }
}

/** "Tout" then one chip per category with its count of tools; [selected] null = "Tout". */
@Composable
fun SkinCategoryChips(
    categories: List<ToolCategory>,
    counts: Map<ToolCategory, Int>,
    total: Int,
    selected: ToolCategory?,
    onSelect: (ToolCategory?) -> Unit,
) {
    when (LocalSkin.current) {
        Skin.CLASSIC -> ClassicCategoryChips(categories, counts, total, selected, onSelect)
        Skin.PAPER -> PaperCategoryChips(categories, counts, total, selected, onSelect)
        Skin.TERMINAL -> TerminalCategoryChips(categories, counts, total, selected, onSelect)
    }
}

/** Card of a tool that is out ([index] = its place among them); a tap opens it, its star ([onStar]) pins it. */
@Composable
fun SkinToolCard(tool: GulpTool, index: Int, starred: Boolean = false, onStar: (() -> Unit)? = null, onOpen: () -> Unit) {
    when (LocalSkin.current) {
        Skin.CLASSIC -> ClassicToolCard(tool, index, starred, onStar, onOpen)
        Skin.PAPER -> PaperToolCard(tool, index, starred, onStar, onOpen)
        Skin.TERMINAL -> TerminalToolCard(tool, index, starred, onStar, onOpen)
    }
}

/** Small card of a tool that is out (half the width of [SkinToolCard]); [order] staggers its entrance. */
@Composable
fun SkinToolBubble(
    tool: GulpTool,
    index: Int,
    order: Int,
    modifier: Modifier = Modifier,
    starred: Boolean = false,
    onStar: (() -> Unit)? = null,
    onOpen: () -> Unit,
) {
    when (LocalSkin.current) {
        Skin.CLASSIC -> ClassicToolBubble(tool, order, modifier, starred, onStar, onOpen)
        Skin.PAPER -> PaperToolBubble(tool, index, order, modifier, starred, onStar, onOpen)
        Skin.TERMINAL -> TerminalToolBubble(tool, index, order, modifier, starred, onStar, onOpen)
    }
}

/** Title of a group of the home screen ("Dernier utilisé", "Médias", "3 outils trouvés"). */
@Composable
fun SkinHomeSection(title: String, order: Int) {
    when (LocalSkin.current) {
        Skin.CLASSIC -> ClassicHomeSection(title, order)
        Skin.PAPER -> PaperHomeSection(title, order)
        Skin.TERMINAL -> TerminalHomeSection(title, order)
    }
}

/** The "À venir" tools, numbered from [firstNumber]. */
@Composable
fun SkinComingSoon(tools: List<GulpTool>, firstNumber: Int) {
    when (LocalSkin.current) {
        Skin.CLASSIC -> ClassicComingSoon(tools, firstNumber)
        Skin.PAPER -> PaperComingSoon(tools, firstNumber)
        Skin.TERMINAL -> TerminalComingSoon(tools, firstNumber)
    }
}
