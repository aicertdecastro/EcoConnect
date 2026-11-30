package ph.edu.batstateu.ecoconnect.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import ph.edu.batstateu.ecoconnect.bluetooth.BtRole
import ph.edu.batstateu.ecoconnect.data.auth.AuthState
import ph.edu.batstateu.ecoconnect.ui.bluetooth.BtConfirmRoute
import ph.edu.batstateu.ecoconnect.ui.components.EcoBottomBar
import ph.edu.batstateu.ecoconnect.ui.guide.GuideHomeRoute
import ph.edu.batstateu.ecoconnect.ui.guide.GuideQuizRoute
import ph.edu.batstateu.ecoconnect.ui.guide.GuideResultRoute
import ph.edu.batstateu.ecoconnect.ui.home.HomeRoute
import ph.edu.batstateu.ecoconnect.ui.home.HomeTile
import ph.edu.batstateu.ecoconnect.ui.pickup.RequestPickupRoute
import ph.edu.batstateu.ecoconnect.ui.profile.ProfileScreen
import ph.edu.batstateu.ecoconnect.ui.requests.MyRequestsRoute
import ph.edu.batstateu.ecoconnect.ui.requests.RequestDetailsRoute
import ph.edu.batstateu.ecoconnect.ui.scan.ScanRoute

/** Signed-in resident app: bottom bar on top-level routes + the navigation graph. */
@Composable
fun EcoConnectRoot(
    user: AuthState.SignedIn,
    onSignOut: () -> Unit,
    navController: NavHostController = rememberNavController(),
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val density = LocalDensity.current

    // The bar floats over the pages and slides away when a full-screen page opens, so no page
    // is resized mid-animation. Only the tab pages reserve space for it (measured height;
    // the estimate avoids a jump on the very first frame).
    val estimatedBarHeight = 80.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var barHeight by remember { mutableStateOf<Dp?>(null) }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        EcoNavHost(
            navController = navController,
            user = user,
            onSignOut = onSignOut,
            tabBottomPadding = barHeight ?: estimatedBarHeight,
            modifier = Modifier.fillMaxSize(),
        )
        AnimatedVisibility(
            visible = currentRoute in EcoDestinations.topLevel,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(BAR_MS, easing = FastOutSlowInEasing)) { it },
            exit = slideOutVertically(tween(BAR_MS, easing = FastOutSlowInEasing)) { it },
        ) {
            EcoBottomBar(
                currentRoute = currentRoute,
                onNavigate = { navController.navigateTopLevel(it) },
                modifier = Modifier.onSizeChanged { barHeight = with(density) { it.height.toDp() } },
            )
        }
    }
}

private const val BAR_MS = 300

@Composable
fun EcoNavHost(
    navController: NavHostController,
    user: AuthState.SignedIn,
    onSignOut: () -> Unit,
    /** Space kept free under the tab pages for the floating bottom bar. */
    tabBottomPadding: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val openRequestPickup: (String?) -> Unit = { categoryId ->
        navController.navigate(EcoDestinations.requestPickup(categoryId))
    }

    val transitions = remember { NavTransitions(tabs = EcoDestinations.topLevel) }
    NavHost(
        navController = navController,
        startDestination = EcoDestinations.HOME,
        modifier = modifier,
        enterTransition = transitions.enter,
        exitTransition = transitions.exit,
        popEnterTransition = transitions.popEnter,
        popExitTransition = transitions.popExit,
        predictivePopEnterTransition = transitions.predictivePopEnter,
        predictivePopExitTransition = transitions.predictivePopExit,
    ) {
        composable(EcoDestinations.HOME) {
            HomeRoute(
                userName = user.fullName?.trim()?.substringBefore(" ")?.takeIf { it.isNotEmpty() },
                onTileClick = { tile ->
                    when (tile) {
                        HomeTile.RequestPickup -> openRequestPickup(null)
                        // Confirmation starts from an accepted request, so open the list.
                        HomeTile.ConfirmPickup -> navController.navigateTopLevel(EcoDestinations.MY_REQUESTS)
                        HomeTile.WasteGuide -> navController.navigateTopLevel(EcoDestinations.WASTE_GUIDE)
                        HomeTile.MyRequests -> navController.navigateTopLevel(EcoDestinations.MY_REQUESTS)
                        HomeTile.ScanWaste -> navController.navigate(EcoDestinations.SCAN)
                    }
                },
                modifier = Modifier.padding(bottom = tabBottomPadding),
            )
        }
        composable(
            route = EcoDestinations.REQUEST_PICKUP_PATTERN,
            arguments = listOf(
                navArgument(EcoDestinations.ARG_CATEGORY) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { entry ->
            RequestPickupRoute(
                preselectedCategoryId = entry.arguments?.getString(EcoDestinations.ARG_CATEGORY),
                onBack = { navController.popBackStack() },
                // Saved to Room as PENDING_SUBMISSION; return to Home, which updates from the database.
                onSubmitted = { navController.popBackStack(EcoDestinations.HOME, inclusive = false) },
            )
        }

        composable(EcoDestinations.SCAN) {
            ScanRoute(
                onBack = { navController.popBackStack() },
                // Scanner result → pickup form with the scanned category pre-selected.
                onRequestPickup = openRequestPickup,
                onOpenGuide = { navController.navigate(EcoDestinations.guideResult(it)) },
                onStartQuiz = { navController.navigate(EcoDestinations.GUIDE_QUIZ) },
            )
        }

        // ---- Waste guide ----
        composable(EcoDestinations.WASTE_GUIDE) {
            GuideHomeRoute(
                onStartQuestions = { navController.navigate(EcoDestinations.GUIDE_QUIZ) },
                onOpenCategory = { navController.navigate(EcoDestinations.guideResult(it)) },
                modifier = Modifier.padding(bottom = tabBottomPadding),
            )
        }
        composable(EcoDestinations.GUIDE_QUIZ) {
            GuideQuizRoute(
                onExit = { navController.popBackStack() },
                onRequestPickup = openRequestPickup,
            )
        }
        composable(
            route = EcoDestinations.GUIDE_RESULT_PATTERN,
            arguments = listOf(navArgument(EcoDestinations.ARG_CATEGORY_ID) { type = NavType.StringType }),
        ) { entry ->
            GuideResultRoute(
                categoryId = entry.arguments?.getString(EcoDestinations.ARG_CATEGORY_ID).orEmpty(),
                onBack = { navController.popBackStack() },
                onRequestPickup = openRequestPickup,
            )
        }

        composable(EcoDestinations.MY_REQUESTS) {
            MyRequestsRoute(
                onRequestClick = { navController.navigate(EcoDestinations.requestDetails(it)) },
                modifier = Modifier.padding(bottom = tabBottomPadding),
            )
        }
        composable(
            route = EcoDestinations.REQUEST_DETAILS_PATTERN,
            arguments = listOf(navArgument(EcoDestinations.ARG_REQUEST_ID) { type = NavType.StringType }),
        ) { entry ->
            RequestDetailsRoute(
                requestId = entry.arguments?.getString(EcoDestinations.ARG_REQUEST_ID).orEmpty(),
                onBack = { navController.popBackStack() },
                onConfirmPickup = { navController.navigate(EcoDestinations.confirmPickup(it)) { launchSingleTop = true } },
            )
        }
        composable(
            route = EcoDestinations.CONFIRM_PICKUP_PATTERN,
            arguments = listOf(navArgument(EcoDestinations.ARG_REQUEST_ID) { type = NavType.StringType }),
        ) { entry ->
            BtConfirmRoute(
                role = BtRole.USER,
                requestId = entry.arguments?.getString(EcoDestinations.ARG_REQUEST_ID).orEmpty(),
                onClose = { navController.popBackStack() },
            )
        }
        composable(EcoDestinations.PROFILE) { ProfileScreen(user = user, onSignOut = onSignOut, modifier = Modifier.padding(bottom = tabBottomPadding)) }
    }
}

/** Switch bottom-nav tabs without stacking duplicates, keeping each tab's state. */
private fun NavHostController.navigateTopLevel(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
