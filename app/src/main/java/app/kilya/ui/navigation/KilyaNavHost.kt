package app.kilya.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import app.kilya.R
import app.kilya.ui.device.PermissionsScreen

/**
 * Tüm ekranların bağlandığı yer. Ekranlar şimdilik [PlaceholderScreen];
 * her aşamada gerçeğiyle değiştirilir, geçişler burada kalır.
 */
@Composable
fun KilyaNavHost(
    navController: NavHostController,
    startDestination: Route,
    modifier: Modifier = Modifier,
) {
    val back: () -> Unit = { navController.popBackStack() }

    NavHost(navController = navController, startDestination = startDestination, modifier = modifier) {
        // --- Kimlik ---
        composable<Route.Welcome> {
            PlaceholderScreen(
                title = R.string.welcome_title,
                actions = listOf(
                    PlaceholderAction(R.string.welcome_sign_up) { navController.navigate(Route.Register) },
                    PlaceholderAction(R.string.welcome_continue_anonymous) { navController.navigate(Route.Goals) },
                    PlaceholderAction(R.string.welcome_log_in) { navController.navigate(Route.Login) },
                ),
            )
        }
        composable<Route.Register> {
            PlaceholderScreen(
                title = R.string.title_register,
                onClose = back,
                actions = listOf(
                    PlaceholderAction(R.string.action_continue) { navController.navigate(Route.Goals) },
                ),
            )
        }
        composable<Route.Login> {
            PlaceholderScreen(
                title = R.string.title_login,
                onClose = back,
                actions = listOf(
                    // Giriş yapan kullanıcının onboarding'i tamamsa doğrudan ana ekrana (İş 4.4)
                    PlaceholderAction(R.string.action_continue) { navController.navigateToMainClearingStack() },
                    PlaceholderAction(R.string.auth_forgot_password) { navController.navigate(Route.Forgot) },
                ),
            )
        }
        composable<Route.Forgot> {
            PlaceholderScreen(
                title = R.string.title_forgot,
                onClose = back,
                actions = listOf(
                    PlaceholderAction(R.string.action_continue) { navController.navigate(Route.Reset) },
                ),
            )
        }
        composable<Route.Reset> {
            PlaceholderScreen(
                title = R.string.title_reset,
                onClose = back,
                actions = listOf(
                    // Başarıdan sonra giriş ekranına dön; sıfırlama adımları yığından çıkar (İş 3.4)
                    PlaceholderAction(R.string.placeholder_reset_code) {
                        navController.navigate(Route.Login) {
                            popUpTo<Route.Login> { inclusive = true }
                        }
                    },
                ),
            )
        }

        // --- Onboarding ---
        composable<Route.Goals> {
            PlaceholderScreen(
                title = R.string.title_goals,
                actions = listOf(
                    PlaceholderAction(R.string.action_continue) { navController.navigate(Route.Consent) },
                ),
            )
        }
        composable<Route.Consent> {
            PlaceholderScreen(
                title = R.string.title_consent,
                actions = listOf(
                    PlaceholderAction(R.string.action_continue) { navController.navigate(Route.DeviceConnect) },
                ),
            )
        }
        composable<Route.DeviceConnect> {
            PlaceholderScreen(
                title = R.string.title_device_connect,
                actions = listOf(
                    PlaceholderAction(R.string.action_continue) { navController.navigate(Route.Permissions) },
                ),
            )
        }
        composable<Route.Permissions> {
            PermissionsScreen(
                // Hazır olunca izin ekranı yığından çıkar: geri tuşu ona dönmesin
                onReady = {
                    navController.navigate(Route.Calibration) {
                        popUpTo<Route.Permissions> { inclusive = true }
                    }
                },
                onClose = back,
            )
        }
        composable<Route.Calibration> {
            PlaceholderScreen(
                title = R.string.title_calibration,
                actions = listOf(
                    PlaceholderAction(R.string.placeholder_finish_setup) { navController.navigateToMainClearingStack() },
                ),
            )
        }

        // --- Ana bölümler (alt menü) ---
        composable<Route.Home> {
            PlaceholderScreen(title = R.string.title_home, actions = emptyList())
        }
        composable<Route.Stats> {
            PlaceholderScreen(title = R.string.title_stats, actions = emptyList())
        }
        composable<Route.Profile> {
            PlaceholderScreen(
                title = R.string.title_profile,
                actions = listOf(
                    PlaceholderAction(R.string.action_sign_out) { navController.navigateToWelcomeClearingStack() },
                ),
            )
        }
    }
}

/**
 * Kurulum ya da giriş bitince ana ekrana geçer ve önceki tüm ekranları
 * yığından atar: ana ekranda geri tuşu uygulamadan çıkar, onboarding'e dönmez.
 */
private fun NavHostController.navigateToMainClearingStack() {
    navigate(Route.Home) {
        popUpTo(graph.id) { inclusive = true }
    }
}

/** Çıkışta yığını temizleyip karşılama ekranına döner. */
private fun NavHostController.navigateToWelcomeClearingStack() {
    navigate(Route.Welcome) {
        popUpTo(graph.id) { inclusive = true }
    }
}
