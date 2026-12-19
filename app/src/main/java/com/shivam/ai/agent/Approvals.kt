package com.shivam.ai.agent

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

class ApprovalRequest(val title: String, val detail: String, val result: CompletableDeferred<Boolean> = CompletableDeferred())

/** One user-visible confirmation at a time. No answer within 5 minutes counts as DENY. */
class Approvals {
    val pending = MutableStateFlow<ApprovalRequest?>(null)
    private val mutex = Mutex()

    suspend fun ask(title: String, detail: String): Boolean = mutex.withLock {
        val r = ApprovalRequest(title, detail)
        pending.value = r
        val ok = withTimeoutOrNull(5 * 60_000L) { r.result.await() } ?: false
        pending.value = null
        ok
    }

    fun answer(approved: Boolean) { pending.value?.result?.complete(approved) }
}
