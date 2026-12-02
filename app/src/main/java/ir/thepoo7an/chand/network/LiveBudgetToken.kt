package ir.thepoo7an.chand.network

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Coroutine-context marker carried by one live-refresh source (see [LiveFetchBudget]). When the refresh's
 * time budget gives up on that source it calls [markExceeded] *before* cancelling it, so a provider request
 * that sees the cancellation can tell "the budget ran out" (the provider did not answer in time: recorded as
 * [ProviderFailureKind.TIMEOUT]) apart from any other cancellation - the screen going away, the caller's own
 * timeout - which records nothing.
 *
 * A context element rather than a special exception type: kotlinx.coroutines may copy cancellation
 * exceptions (stack-trace recovery) and shared in-flight requests see their own waiter's cancellation, while
 * the context of the coroutine that issued the request is stable.
 */
class LiveBudgetToken : AbstractCoroutineContextElement(LiveBudgetToken) {
    companion object Key : CoroutineContext.Key<LiveBudgetToken>

    private val exceeded = AtomicBoolean(false)

    val isExceeded: Boolean get() = exceeded.get()

    fun markExceeded() {
        exceeded.set(true)
    }
}

/** One source of a live refresh, started with its own [LiveBudgetToken]. */
class BudgetedCall<T>(val deferred: Deferred<T>, val token: LiveBudgetToken) {
    /** Gives up on this source because the budget is spent: marks the token, then cancels cooperatively. */
    fun cancelForBudget() {
        token.markExceeded()
        deferred.cancel()
    }
}

/** Starts [block] as one budgeted live-refresh source. */
fun <T> CoroutineScope.asyncWithinBudget(block: suspend CoroutineScope.() -> T): BudgetedCall<T> {
    val token = LiveBudgetToken()
    return BudgetedCall(async(token, block = block), token)
}
