package cz.splnsito.shopais.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import cz.splnsito.shopais.ui.auth.LockScreen
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import cz.splnsito.shopais.AppContainer
import cz.splnsito.shopais.data.repo.AuthState
import cz.splnsito.shopais.ui.auth.AuthScreen
import cz.splnsito.shopais.ui.list.ListScreen
import cz.splnsito.shopais.ui.profile.ProfileScreen
import cz.splnsito.shopais.ui.team.MembersScreen
import cz.splnsito.shopais.ui.team.TeamScreen
import cz.splnsito.shopais.ui.teams.TeamsScreen
import kotlinx.serialization.Serializable

@Serializable object TeamsRoute
@Serializable data class TeamRoute(val teamId: String)
@Serializable data class MembersRoute(val teamId: String)
@Serializable data class ListRoute(val listId: String)
@Serializable object ProfileRoute

@Composable
fun AppRoot(c: AppContainer, pendingJoinCode: String?, onJoinCodeConsumed: () -> Unit) {
    val authState by c.auth.authState.collectAsStateWithLifecycle(AuthState.LOADING)
    val locked by c.appLock.locked.collectAsStateWithLifecycle()
    val activity = LocalContext.current as FragmentActivity
    val scope = rememberCoroutineScope()
    when {
        authState == AuthState.LOADING -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        authState == AuthState.SIGNED_OUT -> AuthScreen(c.auth)
        locked -> LockScreen {
            scope.launch { if (c.appLock.authenticate(activity, "Odemknout ShopAIs")) c.appLock.unlockedNow() }
        }
        else -> AppNavHost(c, pendingJoinCode, onJoinCodeConsumed)
    }
}

@Composable
private fun AppNavHost(c: AppContainer, pendingJoinCode: String?, onJoinCodeConsumed: () -> Unit) {
    val nav = rememberNavController()
    NavHost(nav, startDestination = TeamsRoute) {
        composable<TeamsRoute> {
            TeamsScreen(
                c, pendingJoinCode, onJoinCodeConsumed,
                openTeam = { nav.navigate(TeamRoute(it)) { launchSingleTop = true } },
                openProfile = { nav.navigate(ProfileRoute) },
            )
        }
        composable<TeamRoute> { entry ->
            val r = entry.toRoute<TeamRoute>()
            TeamScreen(c, r.teamId, back = { nav.popBackStack() },
                openList = { nav.navigate(ListRoute(it)) { launchSingleTop = true } },
                openMembers = { nav.navigate(MembersRoute(r.teamId)) })
        }
        composable<MembersRoute> { entry ->
            val r = entry.toRoute<MembersRoute>()
            MembersScreen(c, r.teamId, back = { nav.popBackStack() },
                onLeft = { nav.popBackStack(TeamsRoute, inclusive = false) })
        }
        composable<ListRoute> { entry ->
            ListScreen(c, entry.toRoute<ListRoute>().listId, back = { nav.popBackStack() })
        }
        composable<ProfileRoute> { ProfileScreen(c, back = { nav.popBackStack() }) }
    }
}
