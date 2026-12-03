package app.monivie

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.health.connect.client.PermissionController
import app.monivie.ui.LocalApp
import app.monivie.ui.LocalHcRequest
import app.monivie.ui.LocalNav
import app.monivie.ui.ManualEntrySheet
import app.monivie.ui.MetricScreen
import app.monivie.ui.MonivieTheme
import app.monivie.ui.Nav
import app.monivie.ui.Page
import app.monivie.ui.Palette
import app.monivie.ui.ReportScreen
import app.monivie.ui.Route
import app.monivie.ui.SettingsScreen
import app.monivie.ui.SubScreen
import app.monivie.ui.Tab
import app.monivie.ui.TodayScreen
import app.monivie.ui.TrendsScreen

class MainActivity : ComponentActivity() {

    private val nav = Nav()
    private lateinit var hcLauncher: ActivityResultLauncher<Set<String>>

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as MonivieApp
        hcLauncher = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
            if (granted.any { it.contains(".READ_") }) {
                // Nouvelles autorisations de lecture : on relit tout l'historique
                app.prefs.hcSyncedUntil = null
                app.repo.syncInBackground()
            }
            app.repo.changed()
        }
        handleIntent(intent)

        setContent {
            val theme by app.prefs.theme.collectAsState()
            MonivieTheme(theme) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalNav provides nav,
                    LocalHcRequest provides { perms -> if (perms.isNotEmpty()) hcLauncher.launch(perms) },
                ) { Root() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Health Connect ouvre Moni-vie pour montrer pourquoi elle demande l'accès. */
    private fun handleIntent(intent: Intent?) {
        when (intent?.action) {
            "androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE", "android.intent.action.VIEW_PERMISSION_USAGE" -> {
                nav.tab = Tab.SETTINGS
                nav.stack.clear()
                nav.push(Route.Sub(Page.ABOUT))
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val app = application as MonivieApp
        app.updater.onAppVisible()
        // Synchronisation à l'ouverture (pas plus d'une fois toutes les 2 minutes)
        if (System.currentTimeMillis() - app.prefs.lastSync > 120_000) app.repo.syncInBackground()
    }

    override fun onStop() {
        (application as MonivieApp).updater.onAppHidden()
        super.onStop()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@androidx.compose.runtime.Composable
private fun Root() {
    val nav = LocalNav.current
    val c = Palette.colors
    val top = nav.stack.lastOrNull()
    BackHandler(enabled = top != null) { nav.pop() }
    BackHandler(enabled = top == null && nav.tab != Tab.TODAY) { nav.tab = Tab.TODAY }

    Scaffold(
        containerColor = c.background,
        topBar = {
            if (top != null) {
                TopAppBar(
                    title = {
                        Text(
                            when (top) { is Route.Detail -> top.metric.label; is Route.Sub -> top.page.title },
                            maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge,
                        )
                    },
                    navigationIcon = { IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = c.background, titleContentColor = c.text, navigationIconContentColor = c.text),
                )
            }
        },
        bottomBar = {
            if (top == null) {
                NavigationBar(containerColor = c.card) {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = nav.tab == t,
                            onClick = { nav.tab = t },
                            icon = {
                                Icon(when (t) {
                                    Tab.TODAY -> Icons.Default.Favorite
                                    Tab.TRENDS -> Icons.AutoMirrored.Filled.ShowChart
                                    Tab.SPORT -> Icons.AutoMirrored.Filled.DirectionsRun
                                    Tab.REPORT -> Icons.Default.Description
                                    Tab.SETTINGS -> Icons.Default.Settings
                                }, null)
                            },
                            label = { Text(t.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = c.accent, selectedTextColor = c.accent, indicatorColor = c.accent.copy(alpha = 0.14f),
                                unselectedIconColor = c.textSecondary, unselectedTextColor = c.textSecondary,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().background(c.background)) {
            AnimatedContent(top ?: nav.tab, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { screen ->
                when (screen) {
                    is Route.Detail -> Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) { MetricScreen(screen, padding) }
                    is Route.Sub -> Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) { SubScreen(screen.page, padding) }
                    // Onglets : le contenu défile sous la barre d'état sans la chevaucher
                    Tab.TODAY -> Box(Modifier.fillMaxSize().statusBarsPadding()) { TodayScreen(padding) }
                    Tab.TRENDS -> Box(Modifier.fillMaxSize().statusBarsPadding()) { TrendsScreen(padding) }
                    Tab.SPORT -> Box(Modifier.fillMaxSize().statusBarsPadding()) { app.monivie.ui.SportScreen(padding) }
                    Tab.REPORT -> Box(Modifier.fillMaxSize().statusBarsPadding()) { ReportScreen(padding) }
                    Tab.SETTINGS -> Box(Modifier.fillMaxSize().statusBarsPadding()) { SettingsScreen(padding) }
                    else -> Unit
                }
            }
        }
    }
    if (nav.manualOpen) ManualEntrySheet(nav.manualEntry) { nav.manualOpen = false }
}
