package com.redtrace.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.redtrace.app.core.security.IncomingShareResult
import com.redtrace.app.feature.analytics.AnalyticsScreen
import com.redtrace.app.feature.home.HomeScreen
import com.redtrace.app.feature.profile.ProfileScreen
import com.redtrace.app.feature.settings.SettingsScreen

data class PendingShareIntent(
    val id: Long,
    val result: IncomingShareResult,
)

@Composable
fun RedTraceNavHost(
    pendingShare: PendingShareIntent?,
    onPendingShareConsumed: (Long) -> Unit,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
) {
    LaunchedEffect(pendingShare?.id) {
        if (pendingShare != null) {
            val isOnHome = navController.currentDestination?.hasRoute<HomeRoute>() == true
            if (!isOnHome) {
                navController.popBackStack<HomeRoute>(inclusive = false)
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = HomeRoute,
        modifier = modifier,
    ) {
        composable<HomeRoute> {
            HomeScreen(
                pendingShare = pendingShare,
                onPendingShareConsumed = onPendingShareConsumed,
                onNavigateToProfile = { username ->
                    navController.navigate(ProfileRoute(username = username)) {
                        launchSingleTop = true
                    }
                },
                onNavigateToSettings = {
                    navController.navigate(SettingsRoute) {
                        launchSingleTop = true
                    }
                },
            )
        }

        composable<ProfileRoute> { backStackEntry ->
            val route = backStackEntry.toRoute<ProfileRoute>()
            ProfileScreen(
                username = route.username,
                initialSubredditFilter = route.subredditFilter,
                onNavigateBack = { navController.popBackStack() },
                onOpenAnalytics = { user ->
                    navController.navigate(AnalyticsRoute(username = user)) {
                        launchSingleTop = true
                    }
                },
            )
        }

        composable<AnalyticsRoute> { backStackEntry ->
            val route = backStackEntry.toRoute<AnalyticsRoute>()
            AnalyticsScreen(
                username = route.username,
                onNavigateBack = { navController.popBackStack() },
                onSelectSubreddit = { subreddit ->
                    navController.navigate(
                        ProfileRoute(
                            username = route.username,
                            subredditFilter = subreddit,
                        ),
                    ) {
                        popUpTo<ProfileRoute> { inclusive = true }
                        launchSingleTop = true
                    }
                },
            )
        }

        composable<SettingsRoute> {
            SettingsScreen(
                onNavigateBack = { navController.popBackStack() },
            )
        }
    }
}
