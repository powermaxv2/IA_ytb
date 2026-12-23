package com.powermaxv2.ytdownloader.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

/**
 * Runs of the downloads, at most [maxConcurrent] at once. A retry gets a new [Run], which waits for the previous run of
 * the same download to be really over (its process killed, its folder deleted) before it starts, and the old one can no
 * longer pass for the current one.
 */
class RunQueue(private val scope: CoroutineScope, maxConcurrent: Int) {
    /** One attempt at a download. */
    class Run {
        /** Set by [RunQueue.cancel]; blocking code that ignores coroutine cancellation polls it. */
        @Volatile
        var canceled = false
            internal set
        internal lateinit var job: Job
    }

    private val slots = Semaphore(maxConcurrent)
    private val runs = ConcurrentHashMap<String, Run>()

    fun start(id: String, body: suspend (Run) -> Unit) {
        val run = Run()
        // The body needs the previous run, so the job is created before the map is changed, and started after.
        var previous: Run? = null
        run.job = scope.launch(start = CoroutineStart.LAZY) {
            previous?.job?.join()
            slots.withPermit { if (!run.canceled) body(run) }
        }
        previous = runs.put(id, run)
        run.job.invokeOnCompletion { runs.remove(id, run) }
        run.job.start()
    }

    fun cancel(id: String) {
        val run = runs[id] ?: return
        run.canceled = true
        run.job.cancel()
    }

    /** False once [run] was replaced by a retry. */
    fun isLatest(id: String, run: Run): Boolean = runs[id] === run

    /** False once [run] was canceled or replaced by a retry: the progress it still reports must be ignored. */
    fun isCurrent(id: String, run: Run): Boolean = !run.canceled && isLatest(id, run)
}
