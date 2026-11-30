package ph.edu.batstateu.ecoconnect.ui.confirm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import ph.edu.batstateu.ecoconnect.EcoConnectApp
import ph.edu.batstateu.ecoconnect.data.remote.NetworkMonitor
import ph.edu.batstateu.ecoconnect.data.repository.ConfirmProgress
import ph.edu.batstateu.ecoconnect.data.repository.ConfirmationRepository

sealed interface OnlineConfirmState {
    data object Idle : OnlineConfirmState
    data object Asking : OnlineConfirmState
    data object Saving : OnlineConfirmState

    /** This phone confirmed; the other side hasn't yet. */
    data class Waiting(val progress: ConfirmProgress) : OnlineConfirmState

    /** Both confirmed: the pickup is recorded. */
    data object Recorded : OnlineConfirmState
    data class Failed(val message: String) : OnlineConfirmState
}

/** What "Confirm pickup" should do right now. */
enum class ConfirmRoute { Online, Bluetooth }

/**
 * "Confirm pickup": online when there is internet (recorded once both sides confirmed),
 * otherwise the Bluetooth screen. While waiting for the other side it re-checks every
 * [pollMs] as long as the screen is open.
 */
class OnlineConfirmViewModel(
    private val repository: ConfirmationRepository,
    private val network: NetworkMonitor,
    private val currentUserId: () -> String?,
    private val pollMs: Long = POLL_MS,
) : ViewModel() {

    private val _state = MutableStateFlow<OnlineConfirmState>(OnlineConfirmState.Idle)
    val state: StateFlow<OnlineConfirmState> = _state.asStateFlow()

    /** True while the result dialog (after Confirm) should be shown. */
    private val _showResult = MutableStateFlow(false)
    val showResult: StateFlow<Boolean> = _showResult.asStateFlow()

    private var pollJob: Job? = null

    /** Bluetooth only when there's no internet; otherwise ask before confirming online. */
    fun onConfirmClicked(): ConfirmRoute {
        if (!network.isOnline()) return ConfirmRoute.Bluetooth
        _state.value = OnlineConfirmState.Asking
        return ConfirmRoute.Online
    }

    fun confirm(requestId: String) {
        if (_state.value == OnlineConfirmState.Saving) return
        val userId = currentUserId() ?: return fail("You're signed out. Sign in again and retry.")
        _state.value = OnlineConfirmState.Saving
        viewModelScope.launch {
            repository.confirmOnline(requestId, userId).fold(
                onSuccess = { show(it, requestId) },
                onFailure = { fail(it.message ?: "Couldn't confirm the pickup.") },
            )
            _showResult.value = true
        }
    }

    /** "Check again": did the other side confirm? Also starts watching when the screen opens. */
    fun checkNow(requestId: String, quiet: Boolean = false) {
        val userId = currentUserId() ?: return
        viewModelScope.launch {
            repository.checkNow(requestId, userId).fold(
                onSuccess = { show(it, requestId) },
                onFailure = { if (!quiet) fail(it.message ?: "Couldn't check. Try again.") },
            )
        }
    }

    fun dismiss() {
        _showResult.value = false
        if (_state.value is OnlineConfirmState.Asking || _state.value is OnlineConfirmState.Failed) {
            _state.value = OnlineConfirmState.Idle
        }
    }

    private fun show(progress: ConfirmProgress, requestId: String) {
        if (progress == ConfirmProgress.RECORDED) {
            pollJob?.cancel()
            _state.value = OnlineConfirmState.Recorded
        } else {
            _state.value = OnlineConfirmState.Waiting(progress)
            watch(requestId)
        }
    }

    private fun watch(requestId: String) {
        if (pollJob?.isActive == true) return
        val userId = currentUserId() ?: return
        pollJob = viewModelScope.launch {
            while (isActive && _state.value is OnlineConfirmState.Waiting) {
                delay(pollMs)
                repository.checkNow(requestId, userId).onSuccess {
                    if (it == ConfirmProgress.RECORDED) {
                        _state.value = OnlineConfirmState.Recorded
                        _showResult.value = true
                    }
                }
            }
        }
    }

    private fun fail(message: String) {
        _state.value = OnlineConfirmState.Failed(message)
        _showResult.value = true
    }

    companion object {
        const val POLL_MS = 10_000L

        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as EcoConnectApp
                OnlineConfirmViewModel(app.confirmationRepository, app.networkMonitor, app.authRepository::currentUserId)
            }
        }
    }
}
