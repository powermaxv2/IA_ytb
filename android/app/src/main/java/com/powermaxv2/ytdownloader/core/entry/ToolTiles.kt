package com.powermaxv2.ytdownloader.core.entry

import android.annotation.SuppressLint
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** A Quick Settings tile that opens [tool]: a plain button, never "on". */
abstract class ToolTile(private val tool: QuickTool) : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        // Null on some phones when the panel closes at the same moment.
        qsTile?.run {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        // On the lock screen: the phone asks for its code first, and nothing opens if it is not given.
        if (isLocked) unlockAndRun(::open) else open()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun open() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(ToolEntry.pendingIntent(this, tool))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(ToolEntry.intent(this, ToolRequest(tool)))
        }
    }
}

class ScannerTile : ToolTile(QuickTool.SCANNER)

/** Opens the Enregistreur vocal; recording starts with a touch there. */
class RecorderTile : ToolTile(QuickTool.RECORDER)
