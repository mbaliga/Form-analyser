package xyz.mdhv.formanalyser.app

import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows.shadowOf

/**
 * Block the test thread until this [StateFlow] holds a value matching [predicate], or fail after
 * [timeoutMs].
 *
 * The ViewModels under test dispatch their mutating work via `viewModelScope.launch { withContext
 * (Dispatchers.IO) { ... } }` -- real IO, not a virtual-time test dispatcher -- and resume on
 * `Dispatchers.Main`, which under Robolectric is the (paused-by-default) main Looper that the JUnit
 * thread itself is running on. Blocking that thread without draining the Looper would therefore
 * deadlock the resumption the test is waiting for, so this polls instead: drain whatever the IO
 * threads have posted back to Main, check the predicate, and sleep briefly. It needs no test-only
 * coroutine dependency (the module's strict dependency lockfile deliberately carries none).
 */
fun <T> StateFlow<T>.awaitUntil(timeoutMs: Long = 5_000, predicate: (T) -> Boolean): T {
    val deadlineNanos = System.nanoTime() + timeoutMs * 1_000_000L
    while (true) {
        shadowOf(Looper.getMainLooper()).idle()
        val current = value
        if (predicate(current)) return current
        check(System.nanoTime() < deadlineNanos) {
            "Timed out after ${timeoutMs}ms waiting for a matching state; last value was: $current"
        }
        Thread.sleep(10)
    }
}

/**
 * Run [block] to its end without stopping the main Looper. Use it, not `runBlocking`, to write a
 * preference: DataStore runs each edit where it was asked for, one after the other, so an edit a
 * ViewModel started on Main can never finish while `runBlocking` holds that thread, and every later
 * edit waits behind it for good.
 */
fun <T> runWithMainLooper(timeoutMs: Long = 5_000, block: suspend () -> T): T {
    val work = CoroutineScope(Dispatchers.IO).async { block() }
    val deadlineNanos = System.nanoTime() + timeoutMs * 1_000_000L
    while (!work.isCompleted) {
        shadowOf(Looper.getMainLooper()).idle()
        check(System.nanoTime() < deadlineNanos) { "Timed out after ${timeoutMs}ms" }
        Thread.sleep(5)
    }
    return runBlocking { work.await() }
}
