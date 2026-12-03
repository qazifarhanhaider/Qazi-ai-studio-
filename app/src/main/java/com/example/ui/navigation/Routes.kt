package com.example.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data object PermissionSetupRoute

@Serializable
data object DemoChartLabRoute

@Serializable
data object HistoryRoute

@Serializable
data class SignalDetailRoute(val signalId: Long)

@Serializable
data object SettingsRoute
