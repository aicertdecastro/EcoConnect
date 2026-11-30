package ph.edu.batstateu.ecoconnect.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** This phone's confirmation that a request was collected. At most one receipt per request. */
@Entity(
    tableName = "collection_receipts",
    foreignKeys = [
        ForeignKey(
            entity = CollectionRequestEntity::class,
            parentColumns = ["id"],
            childColumns = ["requestId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["requestId"], unique = true)],
)
data class CollectionReceiptEntity(
    @PrimaryKey val receiptId: String,
    val requestId: String,
    val userId: String,
    val collectorId: String,
    val confirmedAt: Long,
    /** False until the receipt has been sent to the server. */
    val uploaded: Boolean = false,
    /**
     * Bluetooth confirmation time on THIS phone: socket connected → receipt saved (R3 metric).
     * Null for receipts created another way.
     */
    val durationMs: Long? = null,
    /**
     * When the other side (resident or collector) was seen to have confirmed too. Null = this
     * phone confirmed online and is still waiting for the other side; the pickup is recorded
     * (COLLECTED) only once both confirmed. Bluetooth receipts are complete at once.
     */
    val partnerConfirmedAt: Long? = null,
)
