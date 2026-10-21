package app.kilya.ui.navigation

import app.kilya.domain.model.StartPoint
import kotlinx.serialization.Serializable

/** Uygulamadaki tüm ekranlar. Tip güvenli Navigation için her biri @Serializable. */
sealed interface Route {
    // Kimlik (Aşama 3)
    @Serializable data object Welcome : Route
    @Serializable data object Register : Route
    @Serializable data object Login : Route
    @Serializable data object Forgot : Route
    @Serializable data object Reset : Route

    // Onboarding (Aşama 4–6)
    @Serializable data object Goals : Route
    @Serializable data object Consent : Route
    @Serializable data object DeviceConnect : Route
    @Serializable data object Permissions : Route
    @Serializable data object Calibration : Route

    // Alt menüdeki ana bölümler (Aşama 9–10)
    @Serializable data object Home : Route
    @Serializable data object Stats : Route
    @Serializable data object Profile : Route
}

fun StartPoint.toRoute(): Route = when (this) {
    StartPoint.Welcome -> Route.Welcome
    StartPoint.Goals -> Route.Goals
    StartPoint.Consent -> Route.Consent
    StartPoint.DeviceConnect -> Route.DeviceConnect
    StartPoint.Home -> Route.Home
}
