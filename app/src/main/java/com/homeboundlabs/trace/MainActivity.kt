package com.homeboundlabs.trace

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import androidx.navigation.compose.currentBackStackEntryAsState
import com.homeboundlabs.trace.ui.components.Tab
import com.homeboundlabs.trace.ui.components.TabBar
import com.homeboundlabs.trace.ui.theme.EmphasizedEasing
import com.homeboundlabs.trace.ui.theme.Motion
import com.homeboundlabs.trace.ui.theme.axisIn
import com.homeboundlabs.trace.ui.theme.sheetIn
import com.homeboundlabs.trace.ui.theme.sheetOut
import com.homeboundlabs.trace.ui.theme.axisOut
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.navArgument
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.homeboundlabs.trace.quickadd.QuickAdd
import com.homeboundlabs.trace.ui.add.AddScreen
import com.homeboundlabs.trace.ui.all.AllExpensesScreen
import com.homeboundlabs.trace.ui.categories.CategoriesScreen
import com.homeboundlabs.trace.ui.home.HomeScreen
import com.homeboundlabs.trace.ui.insights.InsightsScreen
import com.homeboundlabs.trace.ui.onboarding.OnboardingScreen
import com.homeboundlabs.trace.ui.people.PeopleScreen
import com.homeboundlabs.trace.ui.goals.GoalsScreen
import com.homeboundlabs.trace.ui.habits.HabitsScreen
import com.homeboundlabs.trace.ui.people.PersonScreen
import com.homeboundlabs.trace.ui.settings.SettingsScreen
import com.homeboundlabs.trace.ui.theme.DarkPalette
import com.homeboundlabs.trace.ui.theme.LightPalette
import com.homeboundlabs.trace.ui.theme.ThemeHost
import com.homeboundlabs.trace.ui.theme.TraceColors
import com.homeboundlabs.trace.ui.theme.isDarkFor
import com.homeboundlabs.trace.ui.theme.TraceTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val addRequests = mutableIntStateOf(0)
    private val personRequest = androidx.compose.runtime.mutableLongStateOf(-1L)
    private val previewOnboarding = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Start in the right colors, so opening the app never flashes the other theme.
        val systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        TraceColors.isDark = isDarkFor(traceApp.prefs.themeMode.value, systemDark)
        applySystemBars(TraceColors.isDark)
        if (savedInstanceState == null) handle(intent)
        if (savedInstanceState == null) CrashLog.showIfAny(this)
        setContent {
            ThemeHost(onDark = ::applySystemBars) {
                TraceTheme { TraceNav(addRequests.intValue, personRequest.longValue, previewOnboarding.intValue) { personRequest.longValue = -1L } }
            }
        }
    }

    /** Status/navigation bar icons and the window behind the app, to match light or dark. */
    private fun applySystemBars(dark: Boolean) {
        val clear = android.graphics.Color.TRANSPARENT
        val style = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
        enableEdgeToEdge(style, style)
        window.setBackgroundDrawable(ColorDrawable((if (dark) DarkPalette else LightPalette).surface.toArgb()))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_ADD, false) == true) addRequests.intValue++
        intent?.getLongExtra(EXTRA_OPEN_PERSON, -1L)?.takeIf { it >= 0 }?.let { personRequest.longValue = it }
        // Test builds only: look at the welcome pages again without resetting the app
        // (adb shell am start -n <pkg>/com.homeboundlabs.trace.MainActivity --ez preview_onboarding true).
        // Nothing is saved unless "Start tracing" is tapped.
        val debuggable = applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (debuggable && intent?.getBooleanExtra(EXTRA_PREVIEW_ONBOARDING, false) == true) previewOnboarding.intValue++
        // Test builds only: fill an empty app with made-up spends for screenshots (does nothing if it has any).
        if (debuggable && intent?.getBooleanExtra(EXTRA_SAMPLE_DATA, false) == true) {
            traceApp.scope.launch {
                val added = com.homeboundlabs.trace.data.SampleData.fill(traceApp.repo)
                runOnUiThread {
                    android.widget.Toast.makeText(this@MainActivity, if (added > 0) "Added $added sample spends" else "Sample data skipped: the app already has spends", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_ADD = "open_add"
        const val EXTRA_OPEN_PERSON = "open_person"
        const val EXTRA_PREVIEW_ONBOARDING = "preview_onboarding"
        const val EXTRA_SAMPLE_DATA = "sample_data"
    }
}

@Composable
private fun TraceNav(addRequest: Int, personRequest: Long, previewOnboarding: Int, onPersonOpened: () -> Unit) {
    val nav = rememberNavController()
    val context = LocalContext.current
    val app = context.traceApp

    val startOnboarding = remember { !app.prefs.onboarded }
    // Becomes true once onboarding finishes, so the start-up check below runs then too.
    var ready by remember { mutableStateOf(!startOnboarding) }
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        // Permissions are asked where they're used: notifications from Start tracing or the quick-add
        // switch in Settings, the microphone on first tap, Nearby when you start a split.
        QuickAdd.refresh(context)
    }
    // A due-date reminder was tapped: open that person.
    LaunchedEffect(personRequest) {
        if (personRequest >= 0 && app.prefs.onboarded) {
            nav.navigate("person/$personRequest") { launchSingleTop = true }
            onPersonOpened()
        }
    }
    LaunchedEffect(previewOnboarding) {
        if (previewOnboarding > 0) nav.navigate("onboarding") { launchSingleTop = true }
    }
    LaunchedEffect(addRequest) {
        if (addRequest > 0 && app.prefs.onboarded) nav.navigate("add") { launchSingleTop = true }
    }

    val route = nav.currentBackStackEntryAsState().value?.destination?.route
    val tab = Tab.of(route)
    // Tabs never stack: each sits right above Home, so Back from Insights or Settings lands on Home.
    fun goTo(t: Tab) {
        if (t == Tab.Home) nav.popBackStack("home", inclusive = false)
        else nav.navigate(t.route) { popUpTo("home"); launchSingleTop = true }
    }
    fun isSheet(route: String?) = route == "add" || route?.startsWith("edit") == true
    // Between tabs the screens move along a shared axis, by their order in the bar, under the fixed bar.
    fun dir(from: String?, to: String?): Int? {
        val a = Tab.of(from) ?: return null
        val b = Tab.of(to) ?: return null
        return if (b.ordinal > a.ordinal) 1 else -1
    }

    Box(Modifier.fillMaxSize()) {
    NavHost(
        nav, startDestination = if (startOnboarding) "onboarding" else "home",
        modifier = Modifier.fillMaxSize().background(TraceColors.Surface),
        // One motion for every sideways move: between tabs by their order in the bar, and into a
        // screen (forward) or back out of it. Add and edit rise over the screen like a sheet, which
        // stays in place underneath.
        enterTransition = {
            axisIn(dir(initialState.destination.route, targetState.destination.route) ?: 1)
        },
        exitTransition = {
            if (isSheet(targetState.destination.route)) ExitTransition.KeepUntilTransitionsFinished
            else axisOut(dir(initialState.destination.route, targetState.destination.route) ?: 1)
        },
        popEnterTransition = {
            if (isSheet(initialState.destination.route)) EnterTransition.None
            else axisIn(dir(initialState.destination.route, targetState.destination.route) ?: -1)
        },
        popExitTransition = {
            axisOut(dir(initialState.destination.route, targetState.destination.route) ?: -1)
        },
    ) {
        composable(
            "onboarding",
            exitTransition = { fadeOut(tween(Motion.STANDARD)) },
        ) {
            OnboardingScreen(onDone = {
                ready = true
                nav.navigate("home") { popUpTo("onboarding") { inclusive = true } }
            })
        }
        composable(
            "home",
            enterTransition = {
                dir(initialState.destination.route, targetState.destination.route)?.let { d -> axisIn(d) }
                    ?: fadeIn(tween(Motion.STANDARD))
            },
        ) {
            HomeScreen(
                onSettings = { goTo(Tab.Settings) },
                // "See all" opens the filterable spending view for this month, all categories.
                onSeeAll = { nav.navigate(com.homeboundlabs.trace.ui.insights.SpendFilter(java.time.YearMonth.now(), emptySet()).route()) { launchSingleTop = true } },
                onEdit = { id -> nav.navigate("edit/$id") { launchSingleTop = true } },
                onHabits = { nav.navigate("habits") { launchSingleTop = true } },
                onPeople = { nav.navigate("people") { launchSingleTop = true } },
                onSplits = { nav.navigate("splits") { launchSingleTop = true } },
            )
        }
        composable(
            "add",
            enterTransition = { sheetIn() },
            popExitTransition = { sheetOut() },
        ) { AddScreen(onClose = { nav.popBackStack() }) }
        composable("settings") {
            SettingsScreen(
                onBack = { nav.popBackStack() },
                onCategories = { nav.navigate("categories") { launchSingleTop = true } },
                onAvatar = { nav.navigate("avatar") { launchSingleTop = true } },
            )
        }
        composable("clink") { com.homeboundlabs.trace.ui.clink.ClinkLabScreen(onBack = { nav.popBackStack() }) }
        composable("habits") { HabitsScreen(onBack = { nav.popBackStack() }) }
        composable("goals") { GoalsScreen(onBack = { nav.popBackStack() }) }
        composable("splits") {
            com.homeboundlabs.trace.ui.split.SplitsScreen(
                onBack = { nav.popBackStack() },
                onNew = { nav.navigate("split/new") { launchSingleTop = true } },
                onJoin = { nav.navigate("split/join") { launchSingleTop = true } },
            )
        }
        composable("split/new") { com.homeboundlabs.trace.ui.split.NewSplitScreen(onClose = { nav.popBackStack() }) }
        composable("split/join") { com.homeboundlabs.trace.ui.split.JoinSplitScreen(onClose = { nav.popBackStack() }) }
        composable("avatar") {
            val app = LocalContext.current.traceApp
            com.homeboundlabs.trace.ui.split.AvatarPickerScreen(onDone = { app.prefs.setAvatar(it); nav.popBackStack() }, onBack = { nav.popBackStack() })
        }
        composable("people") {
            PeopleScreen(onBack = { nav.popBackStack() }, onPerson = { id -> nav.navigate("person/$id") { launchSingleTop = true } })
        }
        composable("person/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) {
            PersonScreen(onBack = { nav.popBackStack() })
        }
        composable("categories") { CategoriesScreen(onBack = { nav.popBackStack() }) }
        composable("insights") { InsightsScreen(onSpend = { f -> nav.navigate(f.route()) { launchSingleTop = true } }) }
        composable(
            "spend/{cats}/{ym}",
            arguments = listOf(navArgument("cats") { type = NavType.StringType }, navArgument("ym") { type = NavType.StringType }),
        ) {
            com.homeboundlabs.trace.ui.insights.SpendDetailScreen(onBack = { nav.popBackStack() }, onEdit = { id -> nav.navigate("edit/$id") { launchSingleTop = true } })
        }
        composable("all") {
            AllExpensesScreen(onBack = { nav.popBackStack() }, onEdit = { id -> nav.navigate("edit/$id") { launchSingleTop = true } })
        }
        composable(
            "edit/{id}",
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
            enterTransition = { sheetIn() },
            popExitTransition = { sheetOut() },
        ) { entry ->
            AddScreen(onClose = { nav.popBackStack() }, editId = entry.arguments?.getLong("id"))
        }
    }
    // Fixed above the screens on the three tabs; it slides away for everything else.
    AnimatedVisibility(
        visible = tab != null,
        modifier = Modifier.align(Alignment.BottomCenter),
        enter = slideInVertically(tween(Motion.STANDARD, easing = EmphasizedEasing)) { it } + fadeIn(tween(Motion.QUICK)),
        exit = slideOutVertically(tween(Motion.STANDARD, easing = EmphasizedEasing)) { it } + fadeOut(tween(Motion.QUICK)),
    ) {
        TabBar(current = tab ?: Tab.Home, onTab = ::goTo, onAdd = { nav.navigate("add") { launchSingleTop = true } })
    }
    }
}

