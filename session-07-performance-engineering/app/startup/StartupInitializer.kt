package com.practice.app.startup

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Classifies startup tasks explicitly so Application.onCreate() stays minimal
 * and never blocks Time to Initial Display (TTID).
 */
interface StartupTask {
    val name: String
    suspend fun execute()
}

interface StartupTrace {
    fun beginSection(label: String)
    fun endSection()
}

/**
 * Orchestrates post-first-frame initialization off the main thread while guaranteeing
 * each deferred task runs at most once.
 *
 * Critical vs lazy vs deferred:
 * - Hilt root graph: minimal, synchronous in Application.onCreate().
 * - Database & ImageLoader: lazy singletons (created on first access on IO).
 * - Analytics & RemoteConfig: deferred via [scheduleDeferredTasks] after first frame.
 */
class DeferredStartupCoordinator(
    private val deferredTasks: List<StartupTask>,
    private val trace: StartupTrace,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val started = AtomicBoolean(false)

    fun scheduleDeferredTasks() {
        if (!started.compareAndSet(false, true)) return

        scope.launch {
            deferredTasks.forEach { task ->
                trace.beginSection("startup:${task.name}")
                try {
                    task.execute()
                } finally {
                    trace.endSection()
                }
            }
        }
    }
}

/**
 * Thread-safe bounded event buffer so early analytics events emitted before the
 * deferred analytics SDK initializes are neither dropped silently nor leaked unbounded.
 */
class BoundedAnalyticsEventBuffer(
    private val maxCapacity: Int = 50
) {
    private val lock = Any()
    private val queue = ArrayDeque<String>(maxCapacity)

    fun record(eventName: String) {
        synchronized(lock) {
            if (queue.size >= maxCapacity) {
                queue.removeFirst()
            }
            queue.addLast(eventName)
        }
    }

    fun drain(): List<String> = synchronized(lock) {
        val snapshot = queue.toList()
        queue.clear()
        snapshot
    }
}
