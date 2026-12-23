package com.powermaxv2.ytdownloader.ui.tools.rewind

import androidx.compose.runtime.Composable
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold

const val REWIND_TITLE = "Gulp Rewind"
const val REWIND_COMMAND = "rewind"
const val REWIND_SUBTITLE = "Ton groupe, en story."

@Composable
fun RewindTool(vm: MainViewModel) {
    ToolScaffold(vm, title = REWIND_TITLE, command = REWIND_COMMAND, subtitle = REWIND_SUBTITLE) { }
}
