package ph.edu.batstateu.ecoconnect.data.repository

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import ph.edu.batstateu.ecoconnect.bluetooth.ConfirmationStore
import ph.edu.batstateu.ecoconnect.data.local.CollectionReceiptDao
import ph.edu.batstateu.ecoconnect.data.local.CollectionReceiptEntity
import ph.edu.batstateu.ecoconnect.data.local.CollectionRequestDao
import ph.edu.batstateu.ecoconnect.data.local.CollectionRequestEntity
import ph.edu.batstateu.ecoconnect.data.local.SyncStatus
import ph.edu.batstateu.ecoconnect.data.remote.CollectionReceiptDto
import ph.edu.batstateu.ecoconnect.data.remote.toDto
import java.util.UUID

/** Server calls for online confirmation (implemented with RemoteRequestDataSource). */
interface ReceiptRemote {
    /** Idempotent: one receipt per (request, uploader). */
    suspend fun upload(receipt: CollectionReceiptDto): Result<Unit>

    /** Every receipt of the request, from both sides. */
    suspend fun fetchReceipts(requestId: String): Result<List<CollectionReceiptDto>>

    /** Collector only: sets the server request to COLLECTED. */
    suspend fun markCollected(requestId: String, collectorId: String): Result<Unit>
}

/** Where an online confirmation stands. */
enum class ConfirmProgress {
    /** This phone (the collector) confirmed; the resident hasn't yet. */
    WAITING_FOR_RESIDENT,

    /** This phone (the resident) confirmed; the collector hasn't yet. */
    WAITING_FOR_COLLECTOR,

    /** Both confirmed: the pickup is recorded as COLLECTED. */
    RECORDED,
}

/** Why an online confirmation could not be saved or checked. */
class OnlineConfirmException(message: String) : Exception(message)

/**
 * Pickup confirmation. A pickup is recorded (COLLECTED) only when BOTH sides confirmed:
 * - Online ([confirmOnline]): each side uploads its own receipt; the pickup is recorded once a
 *   phone sees the other side's receipt on the server ([checkPartner], [checkAllWaiting]).
 *   Only the collector may set the server request to COLLECTED, so the collector's app does it.
 * - Bluetooth ([saveConfirmed], no internet needed): both phones confirm in one handshake, so
 *   the receipt is complete at once; WorkManager uploads it later.
 */
class ConfirmationRepository(
    private val requestDao: CollectionRequestDao,
    private val receiptDao: CollectionReceiptDao,
    /** Runs the block in one Room transaction (tests pass `{ it() }`). */
    private val inTransaction: suspend (suspend () -> Unit) -> Unit,
    private val requestSync: () -> Unit,
    private val remote: ReceiptRemote,
    private val clock: () -> Long = System::currentTimeMillis,
) : ConfirmationStore {

    override suspend fun request(id: String): CollectionRequestEntity? = requestDao.getById(id)

    override suspend fun receipt(requestId: String): CollectionReceiptEntity? = receiptDao.getForRequest(requestId)

    fun observeRequest(id: String): Flow<CollectionRequestEntity?> = requestDao.observeById(id)

    fun observeReceipt(requestId: String): Flow<CollectionReceiptEntity?> = receiptDao.observeForRequest(requestId)

    // ---------- Bluetooth ----------

    override suspend fun saveConfirmed(
        requestId: String,
        userId: String,
        collectorId: String,
        confirmedAt: Long,
        durationMs: Long,
    ): CollectionReceiptEntity {
        inTransaction {
            // IGNORE on the unique requestId: a retry keeps the first receipt.
            receiptDao.insert(
                CollectionReceiptEntity(
                    receiptId = UUID.randomUUID().toString(),
                    requestId = requestId,
                    userId = userId,
                    collectorId = collectorId,
                    confirmedAt = confirmedAt,
                    durationMs = durationMs,
                    partnerConfirmedAt = confirmedAt, // both phones confirmed together
                ),
            )
            // An online confirmation that was still waiting is completed by the handshake.
            receiptDao.getForRequest(requestId)?.takeIf { it.partnerConfirmedAt == null }?.let {
                receiptDao.markPartnerConfirmed(it.receiptId, confirmedAt)
            }
            requestDao.markCollected(requestId, clock())
        }
        requestSync()
        return checkNotNull(receiptDao.getForRequest(requestId)) { "Receipt was not saved" }
    }

    // ---------- Online ----------

    /**
     * Confirms an accepted pickup over the internet, from the resident's or the collector's
     * phone ([myUserId] must be one of them). Uploads this phone's receipt (saved locally only
     * after the server accepted it), then checks whether the other side confirmed too.
     * Never throws (except cancellation); a failure means "try again or use Bluetooth".
     */
    suspend fun confirmOnline(requestId: String, myUserId: String): Result<ConfirmProgress> = guarded {
        receiptDao.getForRequest(requestId)?.let { existing ->
            // Already confirmed on this phone: just see whether the other side caught up.
            return@guarded if (existing.partnerConfirmedAt != null) {
                Result.success(ConfirmProgress.RECORDED)
            } else {
                Result.success(checkPartner(existing, myUserId).getOrElse { waitingFor(existing, myUserId) })
            }
        }

        val request = requestDao.getById(requestId)
            ?: return@guarded failure("This request isn't on your phone anymore.")
        val collectorId = request.collectorId
        if (collectorId == null || request.syncStatus !in CONFIRMABLE) {
            return@guarded failure("Only accepted pickups can be confirmed.")
        }
        if (myUserId != collectorId && myUserId != request.userId) return@guarded failure("This pickup isn't yours.")

        val receipt = CollectionReceiptEntity(
            receiptId = UUID.randomUUID().toString(),
            requestId = requestId,
            userId = request.userId,
            collectorId = collectorId,
            confirmedAt = clock(),
            uploaded = true,
            durationMs = null, // null = confirmed online
            partnerConfirmedAt = null, // waiting for the other side
        )
        remote.upload(receipt.toDto(uploadedBy = myUserId))
            .onFailure { return@guarded failure("Couldn't reach the server. Try again, or use Bluetooth.") }
        receiptDao.insert(receipt) // the request stays ACCEPTED until both confirmed
        val saved = receiptDao.getForRequest(requestId) ?: receipt
        // A failed check is not a failed confirmation: this phone's part is done and saved.
        Result.success(checkPartner(saved, myUserId).getOrElse { waitingFor(saved, myUserId) })
    }

    /** Re-checks one waiting confirmation (the "Check again" button and the waiting screen). */
    suspend fun checkNow(requestId: String, myUserId: String): Result<ConfirmProgress> = guarded {
        val receipt = receiptDao.getForRequest(requestId)
            ?: return@guarded failure("You haven't confirmed this pickup yet.")
        checkPartner(receipt, myUserId)
    }

    /**
     * Called by the background sync: finishes every confirmation whose other side has
     * confirmed since. Failures are logged and retried on the next sync. Returns how many finished.
     */
    suspend fun checkAllWaiting(myUserId: String): Int {
        var recorded = 0
        for (receipt in receiptDao.getAwaitingPartner()) {
            val progress = try {
                checkPartner(receipt, myUserId).getOrNull()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "check ${receipt.requestId} failed: ${e.javaClass.simpleName}")
                null
            }
            if (progress == ConfirmProgress.RECORDED) recorded++
        }
        return recorded
    }

    /**
     * Looks for the other side's receipt on the server. When it is there: the collector's app
     * sets the server request to COLLECTED first, then this phone records the pickup locally.
     */
    private suspend fun checkPartner(receipt: CollectionReceiptEntity, myUserId: String): Result<ConfirmProgress> {
        if (receipt.partnerConfirmedAt != null) return Result.success(ConfirmProgress.RECORDED)
        val iAmCollector = myUserId == receipt.collectorId
        val otherSide = if (iAmCollector) receipt.userId else receipt.collectorId

        val serverReceipts = remote.fetchReceipts(receipt.requestId)
            .getOrElse { return failure("Couldn't check the other side. Try again.") }
        if (serverReceipts.none { it.uploadedBy == otherSide }) return Result.success(waitingFor(receipt, myUserId))

        if (iAmCollector) {
            remote.markCollected(receipt.requestId, receipt.collectorId)
                .onFailure { return failure("Couldn't record the pickup on the server. Try again.") }
        }
        val now = clock()
        inTransaction {
            receiptDao.markPartnerConfirmed(receipt.receiptId, now)
            requestDao.markCollected(receipt.requestId, now)
        }
        return Result.success(ConfirmProgress.RECORDED)
    }

    private fun waitingFor(receipt: CollectionReceiptEntity, myUserId: String) =
        if (myUserId == receipt.collectorId) ConfirmProgress.WAITING_FOR_RESIDENT else ConfirmProgress.WAITING_FOR_COLLECTOR

    private suspend fun <T> guarded(block: suspend () -> Result<T>): Result<T> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "online confirmation failed: ${e.javaClass.simpleName}")
        failure("Couldn't save the confirmation. Try again.")
    }

    private fun <T> failure(message: String): Result<T> = Result.failure(OnlineConfirmException(message))

    private companion object {
        const val TAG = "EcoConfirm"
        val CONFIRMABLE = setOf(SyncStatus.ACCEPTED, SyncStatus.RESCHEDULED)
    }
}
