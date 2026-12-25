package com.powermaxv2.ytdownloader.core.entry

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.powermaxv2.ytdownloader.R
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry

/** A tool that can be opened from outside Gulp (shortcut, widget, tile, selected text): the white list. */
enum class QuickTool(val id: String, @StringRes val label: Int, @DrawableRes val icon: Int) {
    SCANNER(ToolRegistry.SCANNER, R.string.quick_scanner, R.drawable.ic_tool_scanner),
    RECORDER(ToolRegistry.VOICE_RECORDER, R.string.quick_recorder, R.drawable.ic_tool_recorder),
    TIMER(ToolRegistry.TIMER, R.string.quick_timer, R.drawable.ic_tool_timer),
    QR(ToolRegistry.QR_CODE, R.string.quick_qr, R.drawable.ic_tool_qr),
    DOWNLOAD(ToolRegistry.DOWNLOADER, R.string.quick_download, R.drawable.ic_tool_download),
    COMPRESS(ToolRegistry.COMPRESSOR, R.string.quick_compress, R.drawable.ic_tool_compress),
    PDF(ToolRegistry.PDF_JOIN, R.string.quick_pdf, R.drawable.ic_tool_pdf),
    TRANSCRIBE(ToolRegistry.VOICE_TEXT, R.string.quick_transcribe, R.drawable.ic_tool_transcribe),
    READ(ToolRegistry.READ_ALOUD, R.string.quick_read, R.drawable.ic_tool_read),
    COUNT(ToolRegistry.TEXT_COUNTER, R.string.quick_count, R.drawable.ic_tool_count),
    BILL(ToolRegistry.BILL_SPLIT, R.string.quick_bill, R.drawable.ic_tool_bill),
    LEVEL(ToolRegistry.LEVEL, R.string.quick_level, R.drawable.ic_tool_level),
    ;

    companion object {
        /** Those of this edition of Gulp ([ToolRegistry] has them all but the downloader on Google Play). */
        val offered: List<QuickTool> get() = entries.filter { ToolRegistry.find(it.id) != null }

        /** The tool [id] names, or null: unknown, not on the white list, or gone from [ToolRegistry]. */
        fun find(id: String?): QuickTool? = entries.firstOrNull { it.id == id }?.takeIf { ToolRegistry.find(it.id) != null }
    }
}

/** What an entry from outside asks for: a tool to open, perhaps with a [text] already in it. Never an action. */
data class ToolRequest(val tool: QuickTool, val text: String? = null)

/**
 * The ways into a tool from outside Gulp. The intents come from other apps: nothing in them is trusted. They lead to
 * [ENTRY], an alias of GulpActivity that is not exported, so only Gulp's own shortcuts, widget and tiles (and the text
 * relayed by EntryActivity) can use it. Opening is all it does: recording, photographing or reading aloud stays a touch
 * in the app.
 */
object ToolEntry {
    const val ACTION_OPEN_TOOL = "com.powermaxv2.ytdownloader.OPEN_TOOL"
    const val EXTRA_TOOL = "tool"
    private const val EXTRA_TEXT = "text"

    /** Non-exported activity-alias of GulpActivity. */
    const val ENTRY = "com.powermaxv2.ytdownloader.ToolEntry"

    /** Exported activity-aliases of EntryActivity: "Lire / Compter / QR code avec Gulp" on a selected text. */
    val selectionEntries = mapOf(
        "com.powermaxv2.ytdownloader.ReadTextEntry" to QuickTool.READ,
        "com.powermaxv2.ytdownloader.CountTextEntry" to QuickTool.COUNT,
        "com.powermaxv2.ytdownloader.QrTextEntry" to QuickTool.QR,
    )

    /** Opens [request] in Gulp's one GulpActivity, whatever task the caller is in. */
    fun intent(context: Context, request: ToolRequest): Intent = Intent(ACTION_OPEN_TOOL)
        .setComponent(ComponentName(context.packageName, ENTRY))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .putExtra(EXTRA_TOOL, request.tool.id)
        .apply { request.text?.let { putExtra(EXTRA_TEXT, it) } }

    /** Immutable. One request code per tool: Android does not tell two PendingIntents apart by their extras. */
    fun pendingIntent(context: Context, tool: QuickTool): PendingIntent = PendingIntent.getActivity(
        context,
        tool.id.hashCode(),
        intent(context, ToolRequest(tool)),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /**
     * What EntryActivity was started for. An exported entry (a selected text) only ever gives its own tool and the
     * text; the "tool" extra counts for Gulp's own shortcuts alone.
     */
    fun relayed(intent: Intent?): ToolRequest? {
        val selection = selectionEntries[intent?.component?.className]
        return when {
            intent == null -> null
            selection != null -> if (intent.action == Intent.ACTION_PROCESS_TEXT) ToolRequest(selection, selectedText(intent)) else null
            else -> opened(intent)?.copy(text = null)
        }
    }

    /** What GulpActivity was asked for through [ENTRY]; null for an unknown tool. */
    fun opened(intent: Intent): ToolRequest? {
        if (intent.action != ACTION_OPEN_TOOL) return null
        // Reopened from the recent apps with its old intent: that was already done.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        // Reading the extras of a foreign intent can throw (a class Gulp does not have).
        val tool = QuickTool.find(runCatching { intent.getStringExtra(EXTRA_TOOL) }.getOrNull()) ?: return null
        val text = runCatching { intent.getStringExtra(EXTRA_TEXT) }.getOrNull()
        // The activity keeps its intent: not the text.
        runCatching { intent.removeExtra(EXTRA_TEXT) }
        return ToolRequest(tool, SelectedText.of(text).takeIf { tool in selectionEntries.values })
    }

    private fun selectedText(intent: Intent): String? =
        SelectedText.of(runCatching { intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT) }.getOrNull())
}
