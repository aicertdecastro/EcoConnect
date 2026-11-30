package ph.edu.batstateu.ecoconnect.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.navigation.NavBackStackEntry

/**
 * Page animations shared by every NavHost.
 * Opening a page: it slides in from the right and fades in; Back reverses it.
 * Switching between bottom-bar tabs ([tabs]): a quick cross-fade, since tabs are siblings.
 * The phone's "Remove animations" setting turns these off automatically.
 */
class NavTransitions(private val tabs: Set<String> = emptySet()) {

    private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch(): Boolean =
        initialState.destination.route in tabs && targetState.destination.route in tabs

    val enter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
        if (isTabSwitch()) fadeIn(tween(TAB_MS)) else slideInHorizontally(push()) { it / 4 } + fadeIn(tween(PUSH_MS))
    }

    val exit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
        if (isTabSwitch()) fadeOut(tween(TAB_MS)) else slideOutHorizontally(push()) { -it / 4 } + fadeOut(tween(PUSH_MS))
    }

    val popEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
        if (isTabSwitch()) fadeIn(tween(TAB_MS)) else slideInHorizontally(push()) { -it / 4 } + fadeIn(tween(PUSH_MS))
    }

    val popExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
        if (isTabSwitch()) fadeOut(tween(TAB_MS)) else slideOutHorizontally(push()) { it / 4 } + fadeOut(tween(PUSH_MS))
    }

    /**
     * Swiping back from the screen edge. Without these, Navigation shrinks the page to 70%
     * in the middle of the screen; instead the page follows the finger like Back.
     */
    val predictivePopEnter: AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> EnterTransition = { popEnter(this) }
    val predictivePopExit: AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> ExitTransition = { popExit(this) }

    private companion object {
        const val PUSH_MS = 300
        const val TAB_MS = 200
        fun <T> push() = tween<T>(PUSH_MS, easing = FastOutSlowInEasing)
    }
}
