package app.monivie.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import app.monivie.MonivieApp
import app.monivie.data.Metric
import app.monivie.data.Period
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

enum class Tab(val label: String) { TODAY("Aujourd'hui"), TRENDS("Tendances"), SPORT("Sport"), REPORT("Rapport"), SETTINGS("Réglages") }

enum class Page(val title: String) {
    PROFILE("Profil"),
    HEALTH_CONNECT("Health Connect"),
    WITHINGS("Withings"),
    DATA("Sources et données"),
    BACKUP("Sauvegarde"),
    APPEARANCE("Apparence"),
    TODAY_LAYOUT("Écran Aujourd'hui"),
    UPDATES("Mises à jour"),
    ABOUT("À propos et confidentialité"),
}

sealed interface Route {
    data class Detail(val metric: Metric, val period: Period, val day: LocalDate) : Route
    data class Sub(val page: Page) : Route
}

/** Navigation : un onglet, plus une pile d'écrans par-dessus. */
class Nav {
    var tab by androidx.compose.runtime.mutableStateOf(Tab.TODAY)
    val stack = mutableStateListOf<Route>()
    /** Jour affiché sur « Aujourd'hui » (garde le jour choisi en revenant d'un détail). */
    var day by androidx.compose.runtime.mutableStateOf(LocalDate.now())
    /** Formulaire de saisie manuelle ouvert (mesure proposée par défaut). */
    var manualEntry by androidx.compose.runtime.mutableStateOf<Metric?>(null)
    var manualOpen by androidx.compose.runtime.mutableStateOf(false)

    fun push(r: Route) { stack += r }
    fun pop(): Boolean = if (stack.isNotEmpty()) { stack.removeAt(stack.lastIndex); true } else false
    fun openMetric(m: Metric, period: Period = Period.MONTH, day: LocalDate = LocalDate.now()) = push(Route.Detail(m, period, day))
    fun openManual(m: Metric? = null) { manualEntry = m; manualOpen = true }
}

val LocalNav = staticCompositionLocalOf<Nav> { error("Nav") }
val LocalApp = staticCompositionLocalOf<MonivieApp> { error("App") }

/** Charge des données hors du fil principal ; recharge quand la base change ou quand une clé change. */
@Composable
fun <T> load(vararg keys: Any?, block: suspend MonivieApp.() -> T): State<T?> {
    val app = LocalApp.current
    val version by app.repo.version.collectAsState()
    return produceState<T?>(null, version, *keys) {
        value = withContext(Dispatchers.IO) { app.block() }
    }
}
