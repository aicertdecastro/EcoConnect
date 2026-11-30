package ph.edu.batstateu.ecoconnect.ui.viewmodel

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest

/**
 * A busy flag that doesn't blink: once true it stays true for at least [holdMs], and a gap
 * shorter than that between back-to-back jobs (e.g. chained sync work) is ignored.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun Flow<Boolean>.steadyBusy(holdMs: Long = 1_000): Flow<Boolean> =
    distinctUntilChanged()
        .transformLatest { busy ->
            if (busy) {
                emit(true)
            } else {
                delay(holdMs) // cancelled if work starts again within holdMs
                emit(false)
            }
        }
        .distinctUntilChanged()
