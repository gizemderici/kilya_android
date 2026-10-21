package app.kilya.ui.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavHostController
import app.kilya.R
import app.kilya.ui.theme.InkSubtle
import app.kilya.ui.theme.SurfaceTint
import kotlin.reflect.KClass

private enum class TopLevel(
    val route: Route,
    val routeClass: KClass<out Route>,
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
) {
    Home(Route.Home, Route.Home::class, R.string.nav_home, R.drawable.ic_nav_home),
    Stats(Route.Stats, Route.Stats::class, R.string.nav_stats, R.drawable.ic_nav_stats),
    Profile(Route.Profile, Route.Profile::class, R.string.nav_profile, R.drawable.ic_nav_profile),
}

/** Alt menü yalnızca ana bölümlerde görünür; onboarding ve kimlik ekranlarında gizli. */
fun NavDestination?.showsBottomBar(): Boolean =
    this != null && TopLevel.entries.any { hasRoute(it.routeClass) }

@Composable
fun KilyaBottomBar(
    navController: NavHostController,
    currentDestination: NavDestination?,
    modifier: Modifier = Modifier,
) {
    NavigationBar(modifier = modifier, containerColor = MaterialTheme.colorScheme.surface) {
        TopLevel.entries.forEach { item ->
            val selected = currentDestination?.hierarchy?.any { it.hasRoute(item.routeClass) } == true
            NavigationBarItem(
                selected = selected,
                onClick = {
                    navController.navigate(item.route) {
                        // Ana sayfa bu bölümün kökü: grafiğin başlangıcı Karşılama olabilir ama
                        // kurulumdan sonra yığından çıkarılır. Sekmeler arasında yığın büyümez,
                        // geri tuşu önce ana sayfaya, sonra uygulama dışına götürür.
                        popUpTo<Route.Home> { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                icon = { Icon(painterResource(item.icon), contentDescription = null) },
                label = { Text(stringResource(item.label), style = MaterialTheme.typography.labelMedium) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = SurfaceTint,
                    unselectedIconColor = InkSubtle,
                    unselectedTextColor = InkSubtle,
                ),
            )
        }
    }
}
