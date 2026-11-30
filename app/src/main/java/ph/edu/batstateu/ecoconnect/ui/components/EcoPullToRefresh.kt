package ph.edu.batstateu.ecoconnect.ui.components

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * Swipe down to reload. The content must scroll vertically (a LazyColumn or verticalScroll)
 * so the pull is detected even when it all fits on screen.
 * [belowStatusBar]: for screens drawn under the status bar, keeps the spinner visible.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EcoPullToRefresh(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    belowStatusBar: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier,
        state = state,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = state,
                isRefreshing = isRefreshing,
                // Solid tinted circle so it reads as a spinner over cards, in light and dark mode.
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .then(if (belowStatusBar) Modifier.windowInsetsPadding(WindowInsets.statusBars) else Modifier),
            )
        },
        content = content,
    )
}
