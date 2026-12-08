package edu.virginia.cs4720.eta

import android.net.Uri
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.key
import edu.virginia.cs4720.eta.ui.SetupScreen
import edu.virginia.cs4720.eta.data.SettingsRepository
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.google.android.libraries.places.api.Places
import com.google.firebase.auth.FirebaseAuth
import edu.virginia.cs4720.eta.data.CalendarEvent
import edu.virginia.cs4720.eta.data.PendingImport
import edu.virginia.cs4720.eta.ui.CalendarScreen
import edu.virginia.cs4720.eta.ui.EditPlanScreen
import edu.virginia.cs4720.eta.ui.EtaBottomBar
import edu.virginia.cs4720.eta.ui.EtaTheme
import edu.virginia.cs4720.eta.ui.FriendsScreen
import edu.virginia.cs4720.eta.ui.ImportCalendarScreen
import edu.virginia.cs4720.eta.ui.LoginScreen
import edu.virginia.cs4720.eta.ui.RecordRouteScreen
import edu.virginia.cs4720.eta.ui.RouteScreen
import edu.virginia.cs4720.eta.ui.RoutesScreen
import edu.virginia.cs4720.eta.ui.SettingsScreen
import edu.virginia.cs4720.eta.ui.TodayScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Places SDK (destination search) uses the same key as Maps and Routes.
        if (!Places.isInitialized() && BuildConfig.MAPS_API_KEY.isNotBlank()) {
            Places.initializeWithNewPlacesApiEnabled(applicationContext, BuildConfig.MAPS_API_KEY)
        }
        setContent {
            EtaTheme { EtaNavHost() }
        }
    }
}

/** Screens reachable from the bottom bar. Everything else (edit, follow, record) hides the bar. */
val TAB_ROUTES = listOf("calendar", "routes", "today", "friends", "settings")

/** Switches tabs without piling up copies of screens on the back stack. */
fun NavHostController.goToTab(route: String) {
    navigate(route) {
        popUpTo("today") { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * Each sign-in gets a brand-new set of screens. Signing out bumps [session], which throws away the
 * whole navigation state, including tabs saved by goToTab and their ViewModels. Otherwise the next
 * account would get the old screens back, still holding the signed-out user's (now denied) listeners.
 */
@Composable
fun EtaNavHost() {
    var session by rememberSaveable { mutableIntStateOf(0) }
    key(session) {
        EtaSession(onSignedOut = { session++ })
    }
}

@Composable
private fun EtaSession(onSignedOut: () -> Unit) {
    val nav = rememberNavController()
    // Decided once, so a recomposition never rebuilds the nav graph.
    val start = remember { if (FirebaseAuth.getInstance().currentUser != null) "today" else "login" }
    val backStack by nav.currentBackStackEntryAsState()
    val current = backStack?.destination?.route

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (current in TAB_ROUTES) {
                EtaBottomBar(current = current.orEmpty(), onSelect = { nav.goToTab(it) })
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = start,
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
        ) {
            composable("login") {
                val scope = rememberCoroutineScope()
                val context = LocalContext.current
                LoginScreen(onSignedIn = {
                    // First sign-in for this account on this phone → "Before you start"; after that, straight to Today.
                    scope.launch {
                        val uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
                        val done = uid.isNotEmpty() && SettingsRepository(context).isSetupDone(uid)
                        nav.navigate(if (done) "today" else "setup") { popUpTo("login") { inclusive = true } }
                    }
                })
            }
            composable("setup") {
                SetupScreen(onDone = { nav.navigate("today") { popUpTo("setup") { inclusive = true } } })
            }
            composable("today") {
                TodayScreen(
                    onAddPlan = { date -> nav.navigate("edit/new?date=$date") },
                    onOpenPlan = { id -> nav.navigate("edit/$id") },
                    onOpenRoute = { id -> nav.navigate("route/$id") },
                    onLeave = { id, routeChoice -> nav.navigate("route/$id?routeId=$routeChoice&nav=true") },
                )
            }
            composable("calendar") {
                CalendarScreen(
                    onAddPlan = { date -> nav.navigate("edit/new?date=$date") },
                    onOpenPlan = { id -> nav.navigate("edit/$id") },
                    onImport = { nav.navigate("import") },
                    onImportEvent = { e -> openFromCalendar(nav, e) },
                )
            }
            composable("import") {
                ImportCalendarScreen(
                    onDone = { nav.popBackStack() },
                    onPick = { e -> openFromCalendar(nav, e) },
                )
            }
            composable("routes") {
                RoutesScreen(onRecord = { nav.navigate("record") })
            }
            composable("friends") {
                FriendsScreen()
            }
            composable("settings") {
                SettingsScreen(
                    onSignedOut = onSignedOut,   // fresh screens, starting at Login
                )
            }
            composable(
                route = "edit/{planId}?date={date}&importKey={importKey}",
                arguments = listOf(
                    navArgument("planId") { type = NavType.StringType },
                    navArgument("date") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("importKey") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) {
                EditPlanScreen(onDone = { nav.popBackStack() }, onRecordRoute = { nav.navigate("record") })
            }
            composable(
                route = "route/{planId}?routeId={routeId}&nav={nav}",
                arguments = listOf(
                    navArgument("planId") { type = NavType.StringType },
                    navArgument("routeId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("nav") { type = NavType.BoolType; defaultValue = false },
                ),
            ) {
                RouteScreen(onBack = { nav.popBackStack() }, onRecord = { nav.navigate("record") })
            }
            composable("record") {
                RecordRouteScreen(onDone = { nav.popBackStack() })
            }
        }
    }
}

/** A calendar event becomes a new plan: open New plan filled in from it, to finish the details. */
private fun openFromCalendar(nav: NavHostController, e: CalendarEvent) {
    PendingImport.event = e
    nav.navigate("edit/new?date=${e.begin.toLocalDate()}&importKey=${Uri.encode(e.importKey)}")
}
