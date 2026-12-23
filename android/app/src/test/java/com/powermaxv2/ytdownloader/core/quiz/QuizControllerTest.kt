package com.powermaxv2.ytdownloader.core.quiz

import android.net.Uri
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.chat.ChatPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class QuizControllerTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined + Job())
    private var chat: ChatPhase = ChatPhase.Failed("Illisible.")
    private var exports = 0
    private val file = SavedFile(Uri.parse("content://media/1"), "image/png", "a.png", 1, "Pictures/Gulp")
    private val controller = QuizController(scope, load = { chat }, export = { exports++; file }, seed = { 5 }, now = { 1_000 })

    @After fun stop() = scope.cancel()

    private fun await(test: (QuizUiState) -> Boolean): QuizUiState = runBlocking { withTimeout(20_000) { controller.state.first(test) } }

    private fun ready() {
        controller.sample()
        await { it.phase == QuizPhase.Setup }
    }

    @Test fun `the example fills the table with its people`() {
        ready()
        val s = controller.state.value
        assertTrue(s.sample)
        assertEquals(setOf("Inès", "Camille", "Théo", "Hugo"), s.seats.map { it.name }.toSet())
        assertTrue(s.suggestions.isEmpty())
        controller.removeSeat(s.seats[0].id)
        assertEquals(listOf(s.seats[0].name), controller.state.value.suggestions)
    }

    @Test fun `seats stay between one and eight`() {
        ready()
        repeat(12) { controller.addSeat() }
        assertEquals(8, controller.state.value.seats.size)
        controller.state.value.seats.forEach { controller.removeSeat(it.id) }
        assertEquals(1, controller.state.value.seats.size)
    }

    @Test fun `a bad file says why`() {
        controller.pick(Uri.EMPTY)
        assertEquals(QuizPhase.Failed("Illisible."), await { it.phase is QuizPhase.Failed }.phase)
    }

    @Test fun `a game is not lost to a new file, and leaving after the podium forgets everything`() {
        ready()
        controller.setWanted(5)
        assertTrue(controller.start())
        assertFalse(controller.pick(Uri.EMPTY))
        controller.leave()
        assertNotNull(controller.state.value.game)
        while (controller.state.value.busy) {
            controller.show()
            controller.answer(0)
            controller.next()
        }
        controller.leave()
        assertEquals(QuizUiState(wanted = 5), controller.state.value)
    }

    @Test fun `a skipped question stays out of the next game`() {
        ready()
        controller.start()
        controller.show()
        val out = controller.state.value.game!!.current.id
        controller.skip()
        controller.answer(0)
        controller.stop()
        assertTrue(controller.start())
        val s = controller.state.value
        assertEquals(setOf(out), s.skipped)
        assertTrue((s.game!!.queue + s.game!!.current).none { it.id == out })
    }

    @Test fun `stopping before any answer goes back to the settings`() {
        ready()
        controller.start()
        controller.show()
        controller.stop()
        assertEquals(QuizPhase.Setup, controller.state.value.phase)
        assertNull(controller.state.value.game)
    }

    @Test fun `the clock answers when nobody does`() {
        ready()
        controller.setTimer(QuizTimer.SHORT)
        controller.start()
        assertEquals(0L, controller.state.value.deadline)
        controller.show()
        assertEquals(1_000L + 10_000L + QuizController.FLIP_MS, controller.state.value.deadline)
        assertEquals(QuizVerdict(null, false, 0), await { it.game?.stage == QuizStage.REVEAL }.game!!.verdict)
    }

    @Test fun `the ranking is saved once`() {
        ready()
        controller.start()
        controller.show()
        controller.answer(0)
        controller.stop()
        val given = ArrayList<SavedFile?>()
        repeat(2) { controller.share { saved, _ -> given.add(saved) } }
        assertEquals(listOf(file, file), given)
        assertEquals(1, exports)
        controller.start()
        assertNull(controller.state.value.saved)
    }

    @Test fun `short names`() {
        val people = listOf("Léa Martin", "Hugo Petit", "Hugo Grand")
        assertEquals(listOf("Léa", "Hugo Petit", "Hugo Grand"), people.map { QuizController.shortName(it, people) })
    }
}
