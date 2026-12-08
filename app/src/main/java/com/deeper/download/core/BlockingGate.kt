package com.deeper.download.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore

/**
 * Runs blocking calls that cannot be interrupted (the embedded Python), at most [permits] at once.
 * A caller that is cancelled or times out is released immediately; the call itself runs on and keeps
 * its place until it really ends, so abandoned calls can never pile up.
 */
class BlockingGate(permits: Int, dispatcher: CoroutineDispatcher) {
    private val gate = Semaphore(permits)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    suspend fun <T> run(block: () -> T): T {
        gate.acquire()
        return scope.async {
            try {
                block()
            } finally {
                gate.release()
            }
        }.await()
    }
}
