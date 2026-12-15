package com.redtrace.app.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data class ProfileRoute(
    val username: String,
    val subredditFilter: String? = null,
)

@Serializable
data class AnalyticsRoute(
    val username: String,
)

@Serializable
data object SettingsRoute
