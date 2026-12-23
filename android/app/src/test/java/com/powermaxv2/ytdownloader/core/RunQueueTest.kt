package com.powermaxv2.ytdownloader.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

class RunQueueTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After fun stop() = scope.cancel()

    /** "Annuler" then "Réessayer" at once: the first run is still cleaning up its folder when the second is asked for. */
    @Test fun retryWaitsForTheCanceledRunToBeOver() = runBlocking {
        val queue = RunQueue(scope, 2)
        val log = Collections.synchronizedList(mutableListOf<String>())
        val started = CompletableDeferred<RunQueue.Run>()
        val release = CompletableDeferred<Unit>()
        queue.start("a") { run ->
            try {
                started.complete(run)
                delay(60_000)
            } finally {
                withContext(NonCancellable) { release.await() }
                log += "first cleaned"
            }
        }
        val first = started.await()
        queue.cancel("a")
        val done = CompletableDeferred<Boolean>()
        queue.start("a") { run ->
            log += "second"
            done.complete(queue.isCurrent("a", run))
        }
        assertTrue(first.canceled)
        assertFalse(queue.isCurrent("a", first))
        assertFalse(queue.isLatest("a", first))
        delay(100)
        assertTrue(log.isEmpty())
        release.complete(Unit)
        assertTrue(withTimeout(5_000) { done.await() })
        assertEquals(listOf("first cleaned", "second"), log.toList())
    }

    @Test fun canceledBeforeItsTurnNeverRuns() = runBlocking {
        val queue = RunQueue(scope, 1)
        val gate = CompletableDeferred<Unit>()
        val ran = AtomicInteger()
        queue.start("a") { gate.await() }
        delay(50)
        queue.start("b") { ran.incrementAndGet() }
        queue.cancel("b")
        val after = CompletableDeferred<Unit>()
        queue.start("c") { after.complete(Unit) }
        gate.complete(Unit)
        withTimeout(5_000) { after.await() }
        assertEquals(0, ran.get())
    }

    @Test fun neverRunsMoreThanTheLimit() = runBlocking {
        val queue = RunQueue(scope, 2)
        val now = AtomicInteger()
        val most = AtomicInteger()
        val finished = List(6) { CompletableDeferred<Unit>() }
        finished.forEachIndexed { i, end ->
            queue.start("$i") {
                most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
                delay(20)
                now.decrementAndGet()
                end.complete(Unit)
            }
        }
        withTimeout(5_000) { finished.forEach { it.await() } }
        assertEquals(2, most.get())
    }
}
