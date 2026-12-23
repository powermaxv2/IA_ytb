package com.powermaxv2.ytdownloader.ui.tools.dossier

import androidx.compose.runtime.Composable
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold

const val DOSSIER_TITLE = "Mon dossier"
const val DOSSIER_COMMAND = "dossier"
const val DOSSIER_SUBTITLE = "Tous tes papiers dans un seul PDF."

@Composable
fun DossierTool(vm: MainViewModel) {
    ToolScaffold(vm, title = DOSSIER_TITLE, command = DOSSIER_COMMAND, subtitle = DOSSIER_SUBTITLE) { }
}
