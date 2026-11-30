package ph.edu.batstateu.ecoconnect.viewmodel

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ph.edu.batstateu.ecoconnect.ui.viewmodel.PullRefresher

@OptIn(ExperimentalCoroutinesApi::class)
class PullRefresherTest {

    private class Setup(scope: TestScope, var online: Boolean = true, val result: () -> Result<*> = { Result.success(1) }) {
        var calls = 0
        val gate = CompletableDeferred<Unit>()
        var waitForGate = false
        val refresher = PullRefresher(scope, isOnline = { online }) {
            calls++
            if (waitForGate) gate.await()
            result()
        }
    }

    @Test
    fun offline_showsMessage_andDoesNotCallServer() = runTest {
        val s = Setup(this, online = false)
        s.refresher.refresh()
        advanceUntilIdle()
        assertEquals(0, s.calls)
        assertFalse(s.refresher.isRefreshing.value)
        assertEquals(PullRefresher.OFFLINE_MESSAGE, s.refresher.messages.first())
    }

    @Test
    fun online_spinnerShowsWhileWorking_thenHides() = runTest {
        val s = Setup(this).apply { waitForGate = true }
        s.refresher.refresh()
        assertTrue(s.refresher.isRefreshing.value)
        advanceUntilIdle()
        assertTrue(s.refresher.isRefreshing.value)
        s.gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(s.refresher.isRefreshing.value)
        assertEquals(1, s.calls)
    }

    @Test
    fun doublePull_runsOnce() = runTest {
        val s = Setup(this).apply { waitForGate = true }
        s.refresher.refresh()
        s.refresher.refresh()
        advanceUntilIdle()
        s.gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, s.calls)
    }

    @Test
    fun failure_becomesMessage_notCrash() = runTest {
        val s = Setup(this, result = { Result.failure<Unit>(IllegalStateException("server down")) })
        s.refresher.refresh()
        advanceUntilIdle()
        assertFalse(s.refresher.isRefreshing.value)
        assertEquals("Couldn't refresh: server down", s.refresher.messages.first())
    }

    @Test
    fun thrownError_becomesMessage_andSpinnerStops() = runTest {
        val s = Setup(this, result = { throw RuntimeException("boom") })
        s.refresher.refresh()
        advanceUntilIdle()
        assertFalse(s.refresher.isRefreshing.value)
        assertEquals("Couldn't refresh: boom", s.refresher.messages.first())
    }

    @Test
    fun quietRefresh_runsWithoutSpinner() = runTest {
        val s = Setup(this).apply { waitForGate = true }
        s.refresher.refresh(showErrors = false)
        advanceUntilIdle()
        assertEquals(1, s.calls)
        assertFalse(s.refresher.isRefreshing.value)
        s.gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(s.refresher.isRefreshing.value)
    }

    @Test
    fun pullDuringQuietRefresh_showsSpinner_withoutSecondCall() = runTest {
        val s = Setup(this).apply { waitForGate = true }
        s.refresher.refresh(showErrors = false)
        advanceUntilIdle()
        s.refresher.refresh()
        assertTrue(s.refresher.isRefreshing.value)
        s.gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(s.refresher.isRefreshing.value)
        assertEquals(1, s.calls)
    }

    @Test
    fun quietRefresh_offline_showsNothing_andCanPullAgain() = runTest {
        val s = Setup(this, online = false)
        s.refresher.refresh(showErrors = false)
        s.online = true
        s.refresher.refresh()
        advanceUntilIdle()
        assertEquals(1, s.calls)
    }
}
