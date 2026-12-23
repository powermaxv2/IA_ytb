package com.powermaxv2.ytdownloader.ui.tools.quiz

import androidx.compose.runtime.Composable
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold

const val CHAT_QUIZ_TITLE = "Qui a écrit ça ?"
const val CHAT_QUIZ_COMMAND = "quiz"
const val CHAT_QUIZ_SUBTITLE = "Le jeu tiré de vos vrais messages."

@Composable
fun QuizTool(vm: MainViewModel) {
    ToolScaffold(vm, title = CHAT_QUIZ_TITLE, command = CHAT_QUIZ_COMMAND, subtitle = CHAT_QUIZ_SUBTITLE) { }
}
