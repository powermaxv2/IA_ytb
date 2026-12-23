package com.powermaxv2.ytdownloader.ui.tools.history

import androidx.compose.runtime.Composable
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold

const val HISTORY_TITLE = "Le ventre de Gulp"
const val HISTORY_COMMAND = "ventre"
const val HISTORY_SUBTITLE = "Tout ce que Gulp a avalé et rendu."

@Composable
fun HistoryTool(vm: MainViewModel) {
    ToolScaffold(vm, title = HISTORY_TITLE, command = HISTORY_COMMAND, subtitle = HISTORY_SUBTITLE) { }
}
