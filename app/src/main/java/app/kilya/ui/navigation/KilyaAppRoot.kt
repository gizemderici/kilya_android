package app.kilya.ui.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.kilya.data.session.Session
import app.kilya.ui.components.KilyaLoading

/** Uygulamanın kök arayüzü: başlangıç ekranı belli olunca gezinmeyi kurar. */
@Composable
fun KilyaAppRoot(viewModel: AppStartViewModel = hiltViewModel()) {
    val startRoute by viewModel.startRoute.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination

    // Oturum açıkken düşerse (ör. refresh token sunucuda iptal edildi) karşılamaya dön
    LaunchedEffect(viewModel) {
        var wasSignedIn = false
        viewModel.session.collect { session ->
            if (session is Session.SignedIn) wasSignedIn = true
            if (session == Session.SignedOut && wasSignedIn) {
                wasSignedIn = false
                navController.navigateToWelcomeClearingStack()
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            if (destination.showsBottomBar()) {
                KilyaBottomBar(navController, destination)
            }
        },
    ) { innerPadding ->
        val start = startRoute
        if (start == null) {
            KilyaLoading(Modifier.padding(innerPadding))
        } else {
            KilyaNavHost(
                navController = navController,
                startDestination = start,
                modifier = Modifier.padding(innerPadding),
            )
        }
    }
}
