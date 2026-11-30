package ph.edu.batstateu.ecoconnect.ui.requests

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ph.edu.batstateu.ecoconnect.bluetooth.referenceCode
import ph.edu.batstateu.ecoconnect.data.local.CollectionReceiptEntity
import ph.edu.batstateu.ecoconnect.data.local.CollectionRequestEntity
import ph.edu.batstateu.ecoconnect.data.local.SyncStatus
import ph.edu.batstateu.ecoconnect.ui.theme.EcoConnectTheme
import ph.edu.batstateu.ecoconnect.ui.theme.StatusCollected
import ph.edu.batstateu.ecoconnect.ui.theme.StatusCollectedContainer
import ph.edu.batstateu.ecoconnect.ui.theme.StatusPending
import ph.edu.batstateu.ecoconnect.ui.theme.StatusPendingContainer
import java.text.SimpleDateFormat
import java.util.Locale


/** Confirmed over the internet (Bluetooth receipts always record how long they took). */
val CollectionReceiptEntity.confirmedOnline: Boolean get() = durationMs == null

/** This phone confirmed online; the other side hasn't yet, so the pickup isn't recorded. */
val CollectionReceiptEntity.awaitingPartner: Boolean get() = partnerConfirmedAt == null

/** Confirmation may start (or be repeated to fill a missing receipt on the other phone). */
fun canConfirmPickup(request: CollectionRequestEntity, receipt: CollectionReceiptEntity?): Boolean =
    request.syncStatus == SyncStatus.ACCEPTED || request.syncStatus == SyncStatus.RESCHEDULED ||
        (request.syncStatus == SyncStatus.COLLECTED && receipt != null)

private val ReceiptDate = SimpleDateFormat("MMM d, yyyy 'at' h:mm a", Locale.US)

/**
 * This phone's confirmation. Waiting (amber): "You confirmed … waiting for [otherSide]" with
 * Check again / Use Bluetooth. Recorded (green): "Collected on …", how, and upload state.
 */
@Composable
fun ReceiptSection(
    receipt: CollectionReceiptEntity,
    modifier: Modifier = Modifier,
    otherSide: String = "the other side",
    onCheckAgain: () -> Unit = {},
    onUseBluetooth: () -> Unit = {},
) {
    val waiting = receipt.awaitingPartner
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = if (waiting) StatusPendingContainer else StatusCollectedContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (waiting) Icons.Outlined.HourglassTop else Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = if (waiting) StatusPending else StatusCollected,
                )
                Text(
                    if (waiting) "You confirmed on ${ReceiptDate.format(receipt.confirmedAt)}" else "Collected on ${ReceiptDate.format(receipt.partnerConfirmedAt ?: receipt.confirmedAt)}",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (waiting) StatusPending else StatusCollected,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            if (waiting) {
                Text(
                    "Waiting for $otherSide to confirm on their phone. The pickup is recorded once both of you confirmed.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("Reference ${referenceCode(receipt.requestId)}", style = MaterialTheme.typography.bodySmall)
                Row {
                    OutlinedButton(onClick = onCheckAgain) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("Check again", modifier = Modifier.padding(start = 6.dp))
                    }
                    TextButton(onClick = onUseBluetooth, modifier = Modifier.padding(start = 8.dp)) {
                        Text("No internet? Use Bluetooth")
                    }
                }
            } else {
                Text(
                    "Reference ${referenceCode(receipt.requestId)}" +
                        (receipt.durationMs?.let { " · Bluetooth, ${String.format(Locale.US, "%.1f", it / 1000.0)} s" } ?: " · confirmed online by both"),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (receipt.uploaded) Icons.Outlined.CloudDone else Icons.Outlined.CloudUpload,
                        contentDescription = null,
                        tint = if (receipt.uploaded) StatusCollected else StatusPending,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        if (receipt.uploaded) "Receipt uploaded" else "Receipt waiting for internet",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (receipt.uploaded) StatusCollected else StatusPending,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }
    }
}

private const val PREVIEW_AT = 1_795_300_000_000L

@Preview(name = "Receipt – Bluetooth, not uploaded")
@Composable
private fun ReceiptBluetoothPreview() = EcoConnectTheme {
    ReceiptSection(CollectionReceiptEntity("r1", "3f9a1c00-0000", "u", "c", PREVIEW_AT, uploaded = false, durationMs = 2_340, partnerConfirmedAt = PREVIEW_AT))
}

@Preview(name = "Receipt – online, waiting for collector")
@Composable
private fun ReceiptWaitingPreview() = EcoConnectTheme {
    ReceiptSection(CollectionReceiptEntity("r1", "3f9a1c00-0000", "u", "c", PREVIEW_AT, uploaded = true), otherSide = "the collector")
}

@Preview(name = "Receipt – online, recorded")
@Composable
private fun ReceiptRecordedPreview() = EcoConnectTheme {
    ReceiptSection(CollectionReceiptEntity("r1", "3f9a1c00-0000", "u", "c", PREVIEW_AT, uploaded = true, partnerConfirmedAt = PREVIEW_AT + 60_000))
}
