package ph.edu.batstateu.ecoconnect.ui.confirm

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ph.edu.batstateu.ecoconnect.data.repository.ConfirmProgress
import ph.edu.batstateu.ecoconnect.ui.theme.EcoConnectTheme
import ph.edu.batstateu.ecoconnect.ui.theme.StatusCollected
import ph.edu.batstateu.ecoconnect.ui.theme.StatusPending

/** Click handlers for the details screens. */
class ConfirmPickupActions(
    /** "Confirm pickup": online dialog with internet, Bluetooth screen without. */
    val confirm: () -> Unit,
    /** "Check again" while waiting for the other side. */
    val checkAgain: () -> Unit,
)

/**
 * Pickup confirmation for [requestId]: shows the online dialogs and returns the click handlers.
 * [waiting] = this phone already confirmed online and waits for the other side; while the
 * screen is open it keeps checking. With no internet, confirming opens Bluetooth straight away.
 */
@Composable
fun rememberConfirmPickup(
    requestId: String,
    waiting: Boolean,
    onOpenBluetooth: () -> Unit,
    viewModel: OnlineConfirmViewModel = viewModel(factory = OnlineConfirmViewModel.Factory),
): ConfirmPickupActions {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val showResult by viewModel.showResult.collectAsStateWithLifecycle()
    LaunchedEffect(requestId, waiting) {
        if (waiting) viewModel.checkNow(requestId, quiet = true)
    }
    ConfirmPickupDialog(
        state = state,
        showResult = showResult,
        onConfirm = { viewModel.confirm(requestId) },
        onDismiss = viewModel::dismiss,
        onUseBluetooth = {
            viewModel.dismiss()
            onOpenBluetooth()
        },
    )
    return ConfirmPickupActions(
        confirm = { if (viewModel.onConfirmClicked() == ConfirmRoute.Bluetooth) onOpenBluetooth() },
        checkAgain = { viewModel.checkNow(requestId) },
    )
}

/** "the collector" / "the resident": whoever this phone is waiting for. */
fun ConfirmProgress.otherSide(): String =
    if (this == ConfirmProgress.WAITING_FOR_RESIDENT) "the resident" else "the collector"

@Composable
fun ConfirmPickupDialog(
    state: OnlineConfirmState,
    showResult: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onUseBluetooth: () -> Unit,
) {
    when {
        state == OnlineConfirmState.Asking -> AlertDialog(
            onDismissRequest = onDismiss,
            icon = { Icon(Icons.Outlined.TaskAlt, contentDescription = null) },
            title = { Text("Confirm this pickup?") },
            text = {
                Text(
                    "Confirm that the waste was handed over. Both you and the other side must confirm " +
                        "online before the pickup is recorded.",
                )
            },
            confirmButton = { Button(onClick = onConfirm) { Text("Confirm") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        )
        state == OnlineConfirmState.Saving -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Confirming…") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                    Text("Saving online", modifier = Modifier.padding(start = 16.dp))
                }
            },
            confirmButton = {},
        )
        !showResult -> Unit
        state is OnlineConfirmState.Waiting -> AlertDialog(
            onDismissRequest = onDismiss,
            icon = { Icon(Icons.Outlined.HourglassTop, contentDescription = null, tint = StatusPending) },
            title = { Text("You confirmed ✓") },
            text = {
                Text(
                    "Waiting for ${state.progress.otherSide()} to confirm on their phone. " +
                        "The pickup is recorded once they confirm too.",
                )
            },
            confirmButton = { Button(onClick = onDismiss) { Text("OK") } },
        )
        state == OnlineConfirmState.Recorded -> AlertDialog(
            onDismissRequest = onDismiss,
            icon = { Icon(Icons.Outlined.CloudDone, contentDescription = null, tint = StatusCollected) },
            title = { Text("Pickup recorded ✓") },
            text = { Text("Both the resident and the collector confirmed. The pickup is now Collected.") },
            confirmButton = { Button(onClick = onDismiss) { Text("OK") } },
        )
        state is OnlineConfirmState.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            icon = { Icon(Icons.Outlined.CloudOff, contentDescription = null) },
            title = { Text("Not confirmed") },
            text = { Text(state.message) },
            confirmButton = { Button(onClick = onUseBluetooth) { Text("Use Bluetooth") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        )
    }
}

@Preview(name = "Confirm online – ask")
@Composable
private fun AskPreview() = EcoConnectTheme { ConfirmPickupDialog(OnlineConfirmState.Asking, false, {}, {}, {}) }

@Preview(name = "Confirm online – saving")
@Composable
private fun SavingPreview() = EcoConnectTheme { ConfirmPickupDialog(OnlineConfirmState.Saving, false, {}, {}, {}) }

@Preview(name = "Confirm online – waiting")
@Composable
private fun WaitingPreview() = EcoConnectTheme {
    ConfirmPickupDialog(OnlineConfirmState.Waiting(ConfirmProgress.WAITING_FOR_COLLECTOR), true, {}, {}, {})
}

@Preview(name = "Confirm online – recorded")
@Composable
private fun RecordedPreview() = EcoConnectTheme { ConfirmPickupDialog(OnlineConfirmState.Recorded, true, {}, {}, {}) }

@Preview(name = "Confirm online – failed")
@Composable
private fun FailedPreview() = EcoConnectTheme {
    ConfirmPickupDialog(OnlineConfirmState.Failed("Couldn't reach the server. Try again, or use Bluetooth."), true, {}, {}, {})
}
