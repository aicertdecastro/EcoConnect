package ph.edu.batstateu.ecoconnect.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ph.edu.batstateu.ecoconnect.bluetooth.COLLECTOR
import ph.edu.batstateu.ecoconnect.bluetooth.REQUEST_ID
import ph.edu.batstateu.ecoconnect.bluetooth.RESIDENT
import ph.edu.batstateu.ecoconnect.bluetooth.testRequest
import ph.edu.batstateu.ecoconnect.data.local.CollectionReceiptDao
import ph.edu.batstateu.ecoconnect.data.local.CollectionReceiptEntity
import ph.edu.batstateu.ecoconnect.data.local.SyncStatus
import ph.edu.batstateu.ecoconnect.data.remote.CollectionReceiptDto
import ph.edu.batstateu.ecoconnect.data.remote.NetworkMonitor
import ph.edu.batstateu.ecoconnect.data.repository.ConfirmProgress
import ph.edu.batstateu.ecoconnect.data.repository.ConfirmationRepository
import ph.edu.batstateu.ecoconnect.data.repository.ReceiptRemote
import ph.edu.batstateu.ecoconnect.ui.confirm.ConfirmRoute
import ph.edu.batstateu.ecoconnect.ui.confirm.OnlineConfirmState
import ph.edu.batstateu.ecoconnect.ui.confirm.OnlineConfirmViewModel

/** Unique requestId + IGNORE, like the Room table. */
private class FakeReceiptDao : CollectionReceiptDao {
    val rows = MutableStateFlow<List<CollectionReceiptEntity>>(emptyList())

    override suspend fun insert(receipt: CollectionReceiptEntity): Long {
        if (rows.value.any { it.requestId == receipt.requestId || it.receiptId == receipt.receiptId }) return -1
        rows.value += receipt
        return rows.value.size.toLong()
    }
    override suspend fun getNotUploaded() = rows.value.filter { !it.uploaded }
    override suspend fun getOldestNotUploaded() = getNotUploaded().minByOrNull { it.confirmedAt }
    override suspend fun markUploaded(receiptId: String) {
        rows.value = rows.value.map { if (it.receiptId == receiptId) it.copy(uploaded = true) else it }
    }
    override suspend fun getForRequest(requestId: String) = rows.value.firstOrNull { it.requestId == requestId }
    override suspend fun getAwaitingPartner() = rows.value.filter { it.partnerConfirmedAt == null }
    override suspend fun markPartnerConfirmed(receiptId: String, at: Long) {
        rows.value = rows.value.map { if (it.receiptId == receiptId) it.copy(partnerConfirmedAt = at) else it }
    }
    override fun observeForRequest(requestId: String): Flow<CollectionReceiptEntity?> =
        rows.map { list -> list.firstOrNull { it.requestId == requestId } }
}

/** The Supabase side: receipts unique on (request, uploader); only collectors set COLLECTED. */
private class FakeServer : ReceiptRemote {
    val receipts = mutableListOf<CollectionReceiptDto>()
    val collected = mutableListOf<Pair<String, String>>()
    var up = true

    override suspend fun upload(receipt: CollectionReceiptDto): Result<Unit> {
        if (!up) return Result.failure(java.io.IOException("offline"))
        if (receipts.none { it.requestId == receipt.requestId && it.uploadedBy == receipt.uploadedBy }) receipts += receipt
        return Result.success(Unit)
    }
    override suspend fun fetchReceipts(requestId: String): Result<List<CollectionReceiptDto>> =
        if (up) Result.success(receipts.filter { it.requestId == requestId }) else Result.failure(java.io.IOException("offline"))
    override suspend fun markCollected(requestId: String, collectorId: String): Result<Unit> {
        if (!up) return Result.failure(java.io.IOException("offline"))
        collected += requestId to collectorId
        return Result.success(Unit)
    }
}

/** One phone: its own Room tables, talking to the shared [server]. */
private class Phone(server: FakeServer, var now: Long = 9_000L) {
    val requests = FakeRequestDao()
    val receipts = FakeReceiptDao()
    var syncs = 0
    val repo = ConfirmationRepository(
        requestDao = requests,
        receiptDao = receipts,
        inTransaction = { block -> block() },
        requestSync = { syncs++ },
        remote = server,
        clock = { now },
    )

    suspend fun status() = requests.getById(REQUEST_ID)?.syncStatus
    suspend fun receipt() = receipts.getForRequest(REQUEST_ID)
}

class ConfirmationRepositoryTest {

    private val server = FakeServer()
    private val resident = Phone(server)
    private val collector = Phone(server)

    private suspend fun bothHaveAcceptedRequest(status: SyncStatus = SyncStatus.ACCEPTED) {
        resident.requests.upsertAll(listOf(testRequest(status = status)))
        collector.requests.upsertAll(listOf(testRequest(status = status)))
    }

    // ---------- Bluetooth ----------

    @Test
    fun bluetoothSaveIsCompleteAtOnceAndSchedulesSync() = runTest {
        bothHaveAcceptedRequest()

        val saved = resident.repo.saveConfirmed(REQUEST_ID, RESIDENT, COLLECTOR, confirmedAt = 5_000L, durationMs = 2_100L)

        assertEquals(5_000L, saved.confirmedAt)
        assertEquals(2_100L, saved.durationMs)
        assertEquals(5_000L, saved.partnerConfirmedAt)
        assertFalse(saved.uploaded)
        assertEquals(SyncStatus.COLLECTED, resident.status())
        assertEquals(1, resident.syncs)
    }

    @Test
    fun bluetoothRetryNeverDuplicatesAndKeepsFirstReceipt() = runTest {
        bothHaveAcceptedRequest()

        val first = resident.repo.saveConfirmed(REQUEST_ID, RESIDENT, COLLECTOR, 5_000L, 2_100L)
        val second = resident.repo.saveConfirmed(REQUEST_ID, RESIDENT, COLLECTOR, 6_000L, 900L)

        assertEquals(1, resident.receipts.rows.value.size)
        assertEquals(first, second)
    }

    @Test
    fun bluetoothCompletesAWaitingOnlineConfirmation() = runTest {
        bothHaveAcceptedRequest()
        collector.repo.confirmOnline(REQUEST_ID, COLLECTOR) // resident has no internet

        val saved = collector.repo.saveConfirmed(REQUEST_ID, RESIDENT, COLLECTOR, 12_000L, 1_500L)

        assertNotNull(saved.partnerConfirmedAt)
        assertEquals(SyncStatus.COLLECTED, collector.status())
    }

    // ---------- Online: both must confirm ----------

    @Test
    fun oneSideAloneIsNotRecorded() = runTest {
        bothHaveAcceptedRequest()

        val progress = collector.repo.confirmOnline(REQUEST_ID, COLLECTOR).getOrThrow()

        assertEquals(ConfirmProgress.WAITING_FOR_RESIDENT, progress)
        assertEquals("stays Accepted until both confirmed", SyncStatus.ACCEPTED, collector.status())
        assertNull(collector.receipt()?.partnerConfirmedAt)
        assertTrue(collector.receipt()!!.uploaded)
        assertEquals(COLLECTOR, server.receipts.single().uploadedBy)
        assertTrue("server not marked yet", server.collected.isEmpty())
    }

    @Test
    fun collectorFirstThenResidentRecordsOnBothPhones() = runTest {
        bothHaveAcceptedRequest()
        collector.repo.confirmOnline(REQUEST_ID, COLLECTOR)

        val residentProgress = resident.repo.confirmOnline(REQUEST_ID, RESIDENT).getOrThrow()

        assertEquals(ConfirmProgress.RECORDED, residentProgress)
        assertEquals(SyncStatus.COLLECTED, resident.status())
        assertTrue("a resident can't set COLLECTED on the server", server.collected.isEmpty())

        // The collector's phone (waiting screen or background sync) sees the resident's receipt.
        assertEquals(1, collector.repo.checkAllWaiting(COLLECTOR))
        assertEquals(SyncStatus.COLLECTED, collector.status())
        assertEquals(listOf(REQUEST_ID to COLLECTOR), server.collected)
    }

    @Test
    fun residentFirstThenCollectorRecordsAndMarksServer() = runTest {
        bothHaveAcceptedRequest(SyncStatus.RESCHEDULED)
        assertEquals(ConfirmProgress.WAITING_FOR_COLLECTOR, resident.repo.confirmOnline(REQUEST_ID, RESIDENT).getOrThrow())
        assertEquals(SyncStatus.RESCHEDULED, resident.status())

        assertEquals(ConfirmProgress.RECORDED, collector.repo.confirmOnline(REQUEST_ID, COLLECTOR).getOrThrow())
        assertEquals(SyncStatus.COLLECTED, collector.status())
        assertEquals(listOf(REQUEST_ID to COLLECTOR), server.collected)

        // The resident's "Check again" now finds the collector's receipt.
        assertEquals(ConfirmProgress.RECORDED, resident.repo.checkNow(REQUEST_ID, RESIDENT).getOrThrow())
        assertEquals(SyncStatus.COLLECTED, resident.status())
    }

    @Test
    fun waitingStaysWaitingUntilTheOtherSideConfirms() = runTest {
        bothHaveAcceptedRequest()
        resident.repo.confirmOnline(REQUEST_ID, RESIDENT)

        assertEquals(0, resident.repo.checkAllWaiting(RESIDENT))
        assertEquals(ConfirmProgress.WAITING_FOR_COLLECTOR, resident.repo.checkNow(REQUEST_ID, RESIDENT).getOrThrow())
        assertEquals(SyncStatus.ACCEPTED, resident.status())
    }

    @Test
    fun uploadFailureSavesNothing() = runTest {
        bothHaveAcceptedRequest()
        server.up = false

        val result = collector.repo.confirmOnline(REQUEST_ID, COLLECTOR)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("Bluetooth"))
        assertNull(collector.receipt())
        assertEquals(SyncStatus.ACCEPTED, collector.status())
    }

    @Test
    fun collectorWaitsIfServerCantBeMarkedYet() = runTest {
        bothHaveAcceptedRequest()
        resident.repo.confirmOnline(REQUEST_ID, RESIDENT)
        collector.repo.confirmOnline(REQUEST_ID, COLLECTOR)
        // Simulate: both receipts on the server, but the collector's markCollected failed.
        collector.receipts.rows.value = collector.receipts.rows.value.map { it.copy(partnerConfirmedAt = null) }
        collector.requests.upsertAll(listOf(testRequest()))
        server.up = false

        assertEquals(0, collector.repo.checkAllWaiting(COLLECTOR))
        assertEquals("not recorded locally before the server", SyncStatus.ACCEPTED, collector.status())

        server.up = true
        assertEquals(1, collector.repo.checkAllWaiting(COLLECTOR))
        assertEquals(SyncStatus.COLLECTED, collector.status())
    }

    @Test
    fun refusesUnacceptedStrangersAndMissing() = runTest {
        resident.requests.upsertAll(listOf(testRequest(status = SyncStatus.SENT, collectorId = null)))
        assertTrue(resident.repo.confirmOnline(REQUEST_ID, RESIDENT).isFailure)

        resident.requests.upsertAll(listOf(testRequest()))
        assertTrue("not the resident or the collector", resident.repo.confirmOnline(REQUEST_ID, "someone-else").isFailure)
        assertTrue(resident.repo.confirmOnline("missing-id", RESIDENT).isFailure)
        assertTrue(server.receipts.isEmpty())
    }

    @Test
    fun confirmingTwiceDoesNotUploadTwice() = runTest {
        bothHaveAcceptedRequest()
        resident.repo.confirmOnline(REQUEST_ID, RESIDENT)
        resident.repo.confirmOnline(REQUEST_ID, RESIDENT)

        assertEquals(1, server.receipts.size)
        assertEquals(1, resident.receipts.rows.value.size)
    }

    // ---------- Online or Bluetooth? ----------

    private fun network(online: Boolean) = object : NetworkMonitor {
        override fun isOnline() = online
        override fun observeOnline() = flowOf(online)
    }

    @Test
    fun noInternetGoesToBluetooth() {
        val vm = OnlineConfirmViewModel(collector.repo, network(online = false), { COLLECTOR })
        assertEquals(ConfirmRoute.Bluetooth, vm.onConfirmClicked())
        assertEquals(OnlineConfirmState.Idle, vm.state.value)
    }

    @Test
    fun internetAsksToConfirmOnline() {
        val vm = OnlineConfirmViewModel(collector.repo, network(online = true), { COLLECTOR })
        assertEquals(ConfirmRoute.Online, vm.onConfirmClicked())
        assertEquals(OnlineConfirmState.Asking, vm.state.value)
        vm.dismiss()
        assertEquals(OnlineConfirmState.Idle, vm.state.value)
    }
}
