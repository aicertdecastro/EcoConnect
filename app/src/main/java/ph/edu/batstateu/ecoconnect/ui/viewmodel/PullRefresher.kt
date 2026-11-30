package ph.edu.batstateu.ecoconnect.ui.viewmodel

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/**
 * Swipe-down refresh: runs [work] once at a time and shows the spinner while it runs.
 * Offline it does nothing (saved data stays on screen) and says so. Errors become messages,
 * never crashes.
 */
class PullRefresher(
    private val scope: CoroutineScope,
    private val isOnline: () -> Boolean,
    private val describeError: (Throwable) -> String = { it.message ?: "Unknown error" },
    private val work: suspend () -> Result<*>,
) {
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)

    /** One-shot snackbar messages. */
    val messages: Flow<String> = _messages.receiveAsFlow()

    private var running = false

    /**
     * [showErrors] = true: the user pulled down, so show the spinner and any error.
     * false: the quiet refresh when a screen opens; no spinner over the content, no messages.
     */
    fun refresh(showErrors: Boolean = true) {
        if (running) {
            // A pull during a quiet refresh: show the spinner for the rest of it.
            if (showErrors) _isRefreshing.value = true
            return
        }
        if (!isOnline()) {
            if (showErrors) _messages.trySend(OFFLINE_MESSAGE)
            return
        }
        running = true
        if (showErrors) _isRefreshing.value = true
        scope.launch {
            val result = try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure<Unit>(e)
            } finally {
                running = false
                _isRefreshing.value = false
            }
            result.exceptionOrNull()?.let { if (showErrors) _messages.trySend("Couldn't refresh: ${describeError(it)}") }
        }
    }

    companion object {
        const val OFFLINE_MESSAGE = "Offline — showing saved data"
    }
}
