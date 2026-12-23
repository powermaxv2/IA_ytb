package com.powermaxv2.ytdownloader.ui.tools.warranty

import androidx.compose.runtime.Composable
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold

const val WARRANTIES_TITLE = "Tickets et garanties"
const val WARRANTIES_COMMAND = "garanties"
const val WARRANTIES_SUBTITLE = "Plus jamais une garantie oubliée."

@Composable
fun WarrantyTool(vm: MainViewModel) {
    ToolScaffold(vm, title = WARRANTIES_TITLE, command = WARRANTIES_COMMAND, subtitle = WARRANTIES_SUBTITLE) { }
}
