package ph.edu.batstateu.ecoconnect.ui.home

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ph.edu.batstateu.ecoconnect.data.local.SyncStatus
import ph.edu.batstateu.ecoconnect.data.local.totalKg
import ph.edu.batstateu.ecoconnect.ui.viewmodel.RequestViewModel

/** Connects the stateless [HomeScreen] to Room via [RequestViewModel]. */
@Composable
fun HomeRoute(
    onTileClick: (HomeTile) -> Unit,
    userName: String? = null,
    modifier: Modifier = Modifier,
    viewModel: RequestViewModel = viewModel(factory = RequestViewModel.Factory),
) {
    val requests by viewModel.requests.collectAsStateWithLifecycle()
    val pendingCount by viewModel.pendingCount.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()

    // Home has no Scaffold of its own (the bottom bar's Scaffold is outside), so use a toast.
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        viewModel.messages.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    }

    val stats = remember(requests, pendingCount) {
        val requests = requests.orEmpty() // null = still loading
        HomeStats(
            kgSegregated = requests.filter { it.syncStatus != SyncStatus.DECLINED }.sumOf { it.totalKg },
            totalRequests = requests.size,
            pendingRequests = pendingCount,
        )
    }

    HomeScreen(
        stats = stats,
        onTileClick = onTileClick,
        userName = userName,
        isRefreshing = isRefreshing,
        onRefresh = { viewModel.refresh() },
        modifier = modifier,
    )
}
