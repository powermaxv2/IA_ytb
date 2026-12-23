package com.powermaxv2.ytdownloader

import android.app.Activity
import android.os.Bundle
import com.powermaxv2.ytdownloader.core.entry.ToolEntry

/**
 * Invisible step between the outside and MainActivity, gone at once. It opens the tool of a shortcut (Android clears
 * the task of a static shortcut's activity first: MainActivity would restart and lose what is on screen) and of a
 * selected text (the other app starts it inside its own task). See [ToolEntry] for what is accepted.
 */
class EntryActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ToolEntry.relayed(intent)?.let { startActivity(ToolEntry.intent(this, it)) }
        finish()
    }
}
