package com.powermaxv2.ytdownloader.ui.tools

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.powermaxv2.ytdownloader.core.entry.SelectedText
import com.powermaxv2.ytdownloader.ui.tools.compress.Hint

/** Says that a text selected in another app was longer than the tool holds: only its first [kept] characters are there. */
@Composable
fun SelectionCut(kept: Int, why: String) {
    Hint(SelectedText.cutNote(kept, why), warning = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp))
}
