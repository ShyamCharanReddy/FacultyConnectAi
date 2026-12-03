package com.facultyconnect.ai.util

import kotlinx.coroutines.CancellationException

/**
 * Equivalent to Kotlin's [runCatching] that always rethrows [CancellationException]
 * so structured coroutine cancellation is never accidentally converted into Result.failure.
 */
inline fun <R> runSuspendCatching(block: () -> R): Result<R> {
    return try {
        Result.success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        Result.failure(t)
    }
}
