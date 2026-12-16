package app.kilya.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.kilya.R
import app.kilya.ui.auth.AuthNavigation
import app.kilya.ui.auth.ForgotPasswordScreen
import app.kilya.ui.auth.LoginScreen
import app.kilya.ui.auth.RegisterScreen
import app.kilya.ui.auth.ResetPasswordScreen
import app.kilya.ui.auth.WelcomeScreen
import app.kilya.ui.device.CalibrationScreen
import app.kilya.ui.device.ThetaMaxScreen
import app.kilya.ui.device.DeviceConnectScreen
import app.kilya.ui.device.PermissionsScreen
import app.kilya.ui.home.HomeActions
import app.kilya.ui.home.HomeScreen
import app.kilya.ui.onboarding.ConsentScreen
import app.kilya.ui.onboarding.GoalsScreen
import app.kilya.ui.onboarding.ProfileInfoScreen
import app.kilya.ui.onboarding.RegistrationCompleteScreen
import app.kilya.ui.profile.ProfileNav
import app.kilya.ui.profile.ProfileScreen
import app.kilya.ui.stats.StatsScreen
import androidx.compose.ui.platform.LocalContext
import app.kilya.ui.device.BackgroundSettings
import app.kilya.ui.device.BackgroundSetupScreen

/**
 * Tüm ekranların bağlandığı yer: ekranlar arası geçişler burada, ekranlar
 * yalnızca geri çağrı (callback) alır.
 */
@Composable
fun KilyaNavHost(
    navController: NavHostController,
    startDestination: Route,
    modifier: Modifier = Modifier,
) {
    val back: () -> Unit = { navController.popBackStack() }

    NavHost(navController = navController, startDestination = startDestination, modifier = modifier) {
        // --- Kimlik (Aşama 3) ---
        composable<Route.Welcome> {
            WelcomeScreen(
                onNavigate = navController::handleAuthNavigation,
                onSignUp = { navController.navigate(Route.Register()) },
                onLogIn = { navController.navigate(Route.Login()) },
            )
        }
        composable<Route.Register> {
            RegisterScreen(
                onNavigate = navController::handleAuthNavigation,
                onClose = back,
                onLogIn = {
                    navController.navigate(Route.Login()) { popUpTo<Route.Register> { inclusive = true } }
                },
            )
        }
        composable<Route.Login> {
            LoginScreen(
                onNavigate = navController::handleAuthNavigation,
                onClose = back,
                onForgot = { email -> navController.navigate(Route.Forgot(email)) },
                onSignUp = {
                    navController.navigate(Route.Register()) { popUpTo<Route.Login> { inclusive = true } }
                },
            )
        }
        composable<Route.Forgot> {
            ForgotPasswordScreen(onNavigate = navController::handleAuthNavigation, onClose = back)
        }
        composable<Route.Reset> {
            ResetPasswordScreen(onNavigate = navController::handleAuthNavigation, onClose = back, onResend = back)
        }

        // --- Onboarding ---
        composable<Route.RegistrationComplete> { entry ->
            val upgrade = entry.toRoute<Route.RegistrationComplete>().upgrade
            RegistrationCompleteScreen(
                upgrade = upgrade,
                onDone = {
                    // Hesaba geçen kullanıcı zaten kurulumu bitirmiştir: profile döner
                    if (upgrade) {
                        navController.popBackStack<Route.Profile>(inclusive = false)
                    } else {
                        navController.navigate(Route.Goals) { popUpTo(navController.graph.id) { inclusive = true } }
                    }
                },
            )
        }
        composable<Route.Goals> {
            GoalsScreen(onNavigate = navController::handleAuthNavigation)
        }
        composable<Route.GoalsEdit> {
            // Aynı ekran; onboarding'deki "onay ekranına geç" yerine profile geri dönülür
            GoalsScreen(onNavigate = { navController.popBackStack() }, editing = true)
        }
        composable<Route.Consent> {
            ConsentScreen(onNavigate = navController::handleAuthNavigation)
        }
        composable<Route.ProfileInfo> {
            ProfileInfoScreen(onNavigate = navController::handleAuthNavigation)
        }
        composable<Route.DeviceConnect> {
            DeviceConnectScreen(
                onNeedPermissions = { navController.navigate(Route.Permissions) },
                // Kayıttan sonra kalibrasyon; geri tuşu cihaz aramaya dönmesin
                onPaired = {
                    navController.navigate(Route.Calibration(setup = true)) {
                        popUpTo<Route.DeviceConnect> { inclusive = true }
                    }
                },
                // Kurulumda geri dönülecek ekran yok; profilden/ana ekrandan gelindiyse var
                onClose = if (navController.previousBackStackEntry != null) back else null,
            )
        }
        composable<Route.Permissions> {
            // Hazır olunca cihaz aramaya dönülür; arama orada kaldığı yerden başlar
            PermissionsScreen(onReady = back, onClose = back)
        }
        composable<Route.Calibration> {
            CalibrationScreen(
                // Kurulum: hareket aralığına geç; geri tuşu kalibrasyona dönmesin
                onThetaMax = {
                    navController.navigate(Route.ThetaMax(setup = true)) {
                        popUpTo<Route.Calibration> { inclusive = true }
                    }
                },
                onBack = back,
            )
        }
        composable<Route.ThetaMax> { entry ->
            val setup = entry.toRoute<Route.ThetaMax>().setup
            val context = LocalContext.current
            ThetaMaxScreen(
                onDone = {
                    when {
                        !setup -> back()
                        // Kurulum: telefon uygulamayı durdurabiliyorsa önce arka plan ayarları
                        BackgroundSettings.needsSetup(context) -> navController.navigate(Route.BackgroundSetup) {
                            popUpTo<Route.ThetaMax> { inclusive = true }
                        }
                        else -> navController.navigateToMainClearingStack()
                    }
                },
                onBack = back,
            )
        }
        composable<Route.BackgroundSetup> {
            BackgroundSetupScreen(onDone = { navController.navigateToMainClearingStack() })
        }

        // --- Ana bölümler (alt menü) ---
        composable<Route.Home> {
            HomeScreen(
                HomeActions(
                    onConnectDevice = { navController.navigate(Route.DeviceConnect) },
                    onCalibrate = { navController.navigate(Route.Calibration()) },
                    onConsent = { navController.navigate(Route.Consent) },
                    onFixPermissions = { navController.navigate(Route.Permissions) },
                ),
            )
        }
        composable<Route.Stats> {
            StatsScreen()
        }
        composable<Route.Profile> {
            ProfileScreen(
                ProfileNav(
                    onCreateAccount = { navController.navigate(Route.Register(upgrade = true)) },
                    onEditGoals = { navController.navigate(Route.GoalsEdit) },
                    onSignedOut = { navController.navigateToWelcomeClearingStack() },
                    onConnectDevice = { navController.navigate(Route.DeviceConnect) },
                    onCalibrate = { navController.navigate(Route.Calibration()) },
                    onThetaMax = { navController.navigate(Route.ThetaMax()) },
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

/** Çıkışta ya da oturum düşünce yığını temizleyip karşılama ekranına döner. */
fun NavHostController.navigateToWelcomeClearingStack() {
    navigate(Route.Welcome) {
        popUpTo(graph.id) { inclusive = true }
    }
}

/**
 * Kimlik ekranlarının ViewModel'inden gelen gezinme olayını uygular. Uygulamaya
 * girişte (onboarding ya da ana ekran) kimlik ekranları yığından çıkar; parola
 * sıfırlandıktan sonra giriş ekranına dönülürken sıfırlama adımları çıkar.
 */
private fun NavHostController.handleAuthNavigation(navigation: AuthNavigation) {
    val route = navigation.route
    when {
        route == null -> popBackStack()
        navigation.clearBackStack && route is Route.Login -> navigate(route) { popUpTo<Route.Login> { inclusive = true } }
        navigation.clearBackStack -> navigate(route) { popUpTo(graph.id) { inclusive = true } }
        else -> navigate(route)
    }
}
