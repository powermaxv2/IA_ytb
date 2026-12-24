package com.powermaxv2.ytdownloader.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.course.CourseExport
import com.powermaxv2.ytdownloader.core.course.CourseInfo
import com.powermaxv2.ytdownloader.core.course.CourseMark
import com.powermaxv2.ytdownloader.core.course.CourseMoment
import com.powermaxv2.ytdownloader.core.course.CourseOpen
import com.powermaxv2.ytdownloader.core.course.CourseParagraph
import com.powermaxv2.ytdownloader.core.course.CoursePause
import com.powermaxv2.ytdownloader.core.course.CourseRec
import com.powermaxv2.ytdownloader.core.course.CourseStep
import com.powermaxv2.ytdownloader.core.course.CourseTick
import com.powermaxv2.ytdownloader.core.course.CourseUiState
import com.powermaxv2.ytdownloader.core.course.CourseWork
import com.powermaxv2.ytdownloader.core.recorder.RecPhase
import com.powermaxv2.ytdownloader.ui.skin.SkinBackground
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.course.COURSE_COMMAND
import com.powermaxv2.ytdownloader.ui.tools.course.COURSE_SUBTITLE
import com.powermaxv2.ytdownloader.ui.tools.course.COURSE_TITLE
import com.powermaxv2.ytdownloader.ui.tools.course.CourseActions
import com.powermaxv2.ytdownloader.ui.tools.course.CourseContent
import com.powermaxv2.ytdownloader.ui.tools.course.CoursePlayback
import com.powermaxv2.ytdownloader.ui.tools.course.LessonDrawing
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.sin

/** Mes cours en texte in the three skins (no App, microphone or recogniser). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class CourseScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val wave = List(180) { (0.25f + 0.6f * abs(sin(it * 0.7f) * sin(it * 0.13f))).coerceIn(0f, 1f) }
    private val bio = CourseInfo("aaaaaaaa", "Biologie : la cellule", 1_766_480_000_000, 47 * 60_000L, wave = wave, written = true, heardMs = 47 * 60_000L, words = 6_214, moments = 3, hasAudio = true)
    private val law = CourseInfo("bbbbbbbb", "Cours du 22 décembre à 14h00", 1_766_400_000_000, 92 * 60_000L, wave = wave, hasAudio = true, marks = listOf(CourseMark(600_000), CourseMark(2_400_000)))
    private val moments = listOf(
        CourseMoment(
            "Cellule, noyau, membrane", 0,
            listOf(
                CourseParagraph(3_000, 40_000, "Bonjour à tous on reprend là où on s'était arrêtés la semaine dernière avec la cellule et surtout le noyau"),
                CourseParagraph(42_000, 90_000, "La membrane sépare l'intérieur de l'extérieur mais elle laisse passer certaines molécules c'est ce qu'on appelle la perméabilité"),
            ),
            suggested = true,
        ),
        CourseMoment("À revoir pour l'examen", 412_000, listOf(CourseParagraph(412_000, 440_000, "Retenez bien les trois étapes de la mitose")), false),
        CourseMoment("Division, chromosomes", 1_260_000, listOf(CourseParagraph(1_260_000, 1_300_000, "Les chromosomes se séparent")), true),
    )
    private val library = CourseUiState(loaded = true, courses = listOf(bio, law.copy(heardMs = 30 * 60_000L)), modelReady = true)
    private val recording = CourseUiState(loaded = true, rec = CourseRec("cccccccc", RecPhase.RECORDING, listOf(CourseMark(312_000, "Définition"), CourseMark(1_045_000))))
    private val away = recording.copy(rec = recording.rec!!.copy(phase = RecPhase.PAUSED, pause = CoursePause.AWAY))
    private val toWrite = CourseUiState(loaded = true, courses = listOf(law), open = CourseOpen(law.id), modelReady = true)
    private val writing = toWrite.copy(work = CourseWork(law.id, CourseStep.LISTEN, 0.42f, heardMs = 2_318_000, totalMs = 5_520_000, remainingMs = 660_000, words = 4_870, tail = "et c'est justement pour ça que le contrat doit être signé par les deux parties"))
    private val lesson = CourseUiState(loaded = true, courses = listOf(bio), open = CourseOpen(bio.id, moments), modelReady = true)
    private val exported = lesson.copy(
        open = CourseOpen(bio.id, moments.map { it.copy(paragraphs = emptyList()) }),
        export = CourseExport.Done(SavedFile(Uri.parse("content://x/1"), "application/pdf", "Biologie la cellule.pdf", 90_000, "Download/Gulp"), 14),
    )

    @Test fun classicEmpty() = shot(Skin.CLASSIC, "classic_course_empty", CourseUiState(loaded = true))
    @Test fun paperEmpty() = shot(Skin.PAPER, "paper_course_empty", CourseUiState(loaded = true))
    @Test fun terminalEmpty() = shot(Skin.TERMINAL, "terminal_course_empty", CourseUiState(loaded = true))
    @Test fun classicLibrary() = shot(Skin.CLASSIC, "classic_course_library", library)
    @Test fun terminalLibrary() = shot(Skin.TERMINAL, "terminal_course_library", library)
    @Test fun classicRecording() = shot(Skin.CLASSIC, "classic_course_recording", recording)
    @Test fun paperRecording() = shot(Skin.PAPER, "paper_course_recording", away)
    @Test fun terminalRecording() = shot(Skin.TERMINAL, "terminal_course_recording", recording)
    @Test fun classicToWrite() = shot(Skin.CLASSIC, "classic_course_towrite", toWrite)
    @Test fun paperWriting() = shot(Skin.PAPER, "paper_course_writing", writing)
    @Test fun terminalWriting() = shot(Skin.TERMINAL, "terminal_course_writing", writing)
    @Test fun classicLesson() = shot(Skin.CLASSIC, "classic_course_lesson", lesson, 50_000)
    @Test fun paperLesson() = shot(Skin.PAPER, "paper_course_lesson", lesson)
    @Test fun terminalLesson() = shot(Skin.TERMINAL, "terminal_course_lesson", lesson)
    @Test fun paperExported() = shot(Skin.PAPER, "paper_course_exported", exported)

    @Test fun lessonLoop() {
        composeRule.setContent {
            AppTheme(Platform.YOUTUBE, Skin.CLASSIC) {
                Column(Modifier.background(Palette.Surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    listOf(0.15f, 0.4f, 0.75f, 0.97f).forEach { at -> LessonDrawing({ at }, Modifier.fillMaxWidth().height(150.dp)) }
                }
            }
        }
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/classic_course_loop.png")
    }

    private fun shot(skin: Skin, name: String, state: CourseUiState, at: Long = 0) {
        val tick = mutableStateOf(CourseTick(1_122_000, List(64) { wave[it] }))
        val position = mutableLongStateOf(at)
        composeRule.setContent {
            AppTheme(Platform.YOUTUBE, skin) {
                Box(Modifier.fillMaxSize()) {
                    SkinBackground()
                    ToolScaffold(COURSE_TITLE, COURSE_COMMAND, COURSE_SUBTITLE.takeIf { state.open == null }, onHome = {}, contentPadding = PaddingValues(16.dp)) {
                        CourseContent(state, tick, CoursePlayback(at > 0, position), false, CourseActions())
                    }
                }
            }
        }
        composeRule.mainClock.autoAdvance = false
        composeRule.mainClock.advanceTimeBy(3_300)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    companion object {
        /** A lesson to write, as an example of a tool screen for the other looks. */
        @Composable
        fun Sample() {
            val wave = List(180) { (0.25f + 0.6f * abs(sin(it * 0.7f) * sin(it * 0.13f))).coerceIn(0f, 1f) }
            val info = CourseInfo("bbbbbbbb", "Histoire : la Renaissance", 1_766_400_000_000, 92 * 60_000L, wave = wave, hasAudio = true, heardMs = 40 * 60_000L)
            ToolScaffold(COURSE_TITLE, COURSE_COMMAND, COURSE_SUBTITLE, onHome = {}, contentPadding = PaddingValues(16.dp)) {
                CourseContent(CourseUiState(loaded = true, courses = listOf(info), open = CourseOpen(info.id)), remember { mutableStateOf(CourseTick()) }, remember { CoursePlayback(false, mutableLongStateOf(0)) }, false, CourseActions())
            }
        }
    }
}
