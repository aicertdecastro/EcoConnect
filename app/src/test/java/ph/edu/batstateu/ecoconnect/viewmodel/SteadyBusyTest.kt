package ph.edu.batstateu.ecoconnect.viewmodel

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import ph.edu.batstateu.ecoconnect.ui.viewmodel.steadyBusy

@OptIn(ExperimentalCoroutinesApi::class)
class SteadyBusyTest {

    @Test
    fun chainedJobs_withShortGaps_showAsOneBusyPeriod() = runTest {
        // Three sync jobs back to back with 200 ms gaps (the old "Syncing…" blinking).
        val source = flow {
            emit(false)
            repeat(3) {
                emit(true); delay(300)
                emit(false); delay(200)
            }
            delay(2_000)
        }
        assertEquals(listOf(true, false), source.steadyBusy(holdMs = 1_000).toList())
    }

    @Test
    fun separateJobs_farApart_showTwice() = runTest {
        val source = flow {
            emit(true); delay(100)
            emit(false); delay(3_000)
            emit(true); delay(100)
            emit(false); delay(3_000)
        }
        assertEquals(listOf(true, false, true, false), source.steadyBusy(holdMs = 1_000).toList())
    }
}
