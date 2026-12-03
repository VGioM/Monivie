package app.monivie.ui

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.monivie.MonivieApp
import app.monivie.data.Category
import app.monivie.data.Fmt
import app.monivie.data.Metric
import app.monivie.data.Period
import app.monivie.data.Scores
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Mesures de chaque carte, dans l'ordre. */
val CARD_METRICS: Map<Category, List<Metric>> = mapOf(
    Category.SLEEP to listOf(Metric.SLEEP_SCORE, Metric.SLEEP_EFFICIENCY, Metric.SLEEP_HR, Metric.SLEEP_RR, Metric.AHI,
        Metric.BREATHING_DISTURBANCES, Metric.SNORING, Metric.WAKEUP_COUNT, Metric.SLEEP_LATENCY, Metric.CORE_TEMP, Metric.SLEEP_IN_BED),
    Category.HEART to listOf(Metric.HR_RESTING, Metric.HRV, Metric.HRV_SDNN, Metric.SYSTOLIC, Metric.SPO2, Metric.HR_AVG, Metric.HR_SPOT,
        Metric.PWV, Metric.VASCULAR_AGE, Metric.VO2MAX),
    Category.BODY to listOf(Metric.WEIGHT, Metric.BMI, Metric.FAT_RATIO, Metric.MUSCLE_MASS, Metric.FAT_MASS, Metric.LEAN_MASS,
        Metric.WATER_MASS, Metric.BONE_MASS, Metric.VISCERAL_FAT, Metric.BMR, Metric.METABOLIC_AGE),
    Category.VITALS to listOf(Metric.RESP_RATE, Metric.BODY_TEMP, Metric.SKIN_TEMP, Metric.SKIN_TEMP_DELTA),
    Category.ACTIVITY to listOf(Metric.STEPS, Metric.ACTIVE_KCAL, Metric.DISTANCE, Metric.ACTIVE_MIN, Metric.EXERCISE_MIN,
        Metric.FLOORS, Metric.TOTAL_KCAL),
    Category.NUTRITION to listOf(Metric.ENERGY_IN, Metric.PROTEIN, Metric.CARBS, Metric.FAT, Metric.FIBER, Metric.SUGAR,
        Metric.GLUCOSE, Metric.HYDRATION),
)

/** Mesures ponctuelles : on montre la dernière connue (jusqu'à 90 jours), avec sa date. */
private fun Metric.showsLatest(): Boolean = category == Category.BODY || this in setOf(
    Metric.SYSTOLIC, Metric.DIASTOLIC, Metric.SPO2, Metric.HR_SPOT, Metric.PWV, Metric.VASCULAR_AGE, Metric.VO2MAX,
    Metric.BODY_TEMP, Metric.SKIN_TEMP, Metric.GLUCOSE,
)

/** Blocs de l'écran Aujourd'hui, dans l'ordre par défaut ; l'utilisateur peut les réordonner et les masquer. */
enum class TodaySection(val key: String, val title: String, val category: Category?) {
    SCORES("scores", "Scores du jour", null),
    ESSENTIALS("essentials", "L'essentiel", null),
    SLEEP("sleep", "Sommeil de la nuit", Category.SLEEP),
    ENERGY("energy", "Énergie", null),
    HEART("heart", "Cœur et circulation", Category.HEART),
    BODY("body", "Composition corporelle", Category.BODY),
    ACTIVITY("activity", "Activité", Category.ACTIVITY),
    SPORT("sport", "Séances de sport", null),
    VITALS("vitals", "Respiration et température", Category.VITALS),
    NUTRITION("nutrition", "Nutrition et glycémie", Category.NUTRITION);

    companion object {
        /** Ordre choisi (les blocs inconnus ou nouveaux sont ajoutés à la fin, à leur place par défaut). */
        fun ordered(keys: List<String>): List<TodaySection> {
            val out = keys.mapNotNull { k -> entries.firstOrNull { it.key == k } }.distinct().toMutableList()
            // Bloc apparu dans une nouvelle version : juste après le bloc qui le précède par défaut
            for (e in entries) if (e !in out) {
                val before = entries.take(e.ordinal).lastOrNull { it in out }
                out.add(if (before == null) 0 else out.indexOf(before) + 1, e)
            }
            return out
        }
    }
}

data class Tile(val metric: Metric, val value: String, val note: String?, val diff: Double?, val reference: Double? = null)

data class TodayModel(
    val scores: Triple<Scores.Score, Scores.Score, Scores.Score>,
    val sleepTotal: Double?,
    val stages: List<Double?>,
    val cards: Map<Category, List<Tile>>,
    val anyData: Boolean,
    val energy: app.monivie.data.Energy.Day,
    /** Blocs à afficher, dans l'ordre choisi. */
    val sections: List<TodaySection>,
    val workouts: List<WorkoutRow> = emptyList(),
    val essentials: List<Essential> = emptyList(),
)

/** Une mesure du bloc « L'essentiel » : dernière valeur (même ancienne) et les 30 derniers jours. */
data class Essential(val metric: Metric, val value: String, val note: String, val last30: List<Double?>)

/** Mesures proposées pour « L'essentiel ». */
val ESSENTIAL_CHOICES = listOf(
    Metric.WEIGHT, Metric.BMI, Metric.FAT_RATIO, Metric.MUSCLE_MASS, Metric.STEPS, Metric.ACTIVE_KCAL, Metric.EXERCISE_MIN,
    Metric.SLEEP_TOTAL, Metric.HR_RESTING, Metric.HRV, Metric.SYSTOLIC, Metric.SPO2, Metric.VO2MAX, Metric.RESP_RATE,
    Metric.ENERGY_IN, Metric.GLUCOSE,
)

private fun MonivieApp.essential(m: Metric, day: LocalDate): Essential? {
    val (d, v) = repo.latest(m, day) ?: return null
    val series = repo.series(m, day.minusDays(29), day)
    val value = if (m == Metric.SYSTOLIC) Fmt.num(v, 0) + (repo.value(Metric.DIASTOLIC, d)?.let { "/" + Fmt.num(it, 0) } ?: "") else Fmt.value(m, v)
    val note = when (d) {
        day -> if (day == LocalDate.now()) "aujourd'hui" else "ce jour-là"
        day.minusDays(1) -> "hier"
        else -> "le " + (if (d.year == day.year) Fmt.dayShort(d) else Fmt.dayYear(d))
    }
    return Essential(m, value, note, (0..29).map { series[day.minusDays(29L - it)] })
}

fun MonivieApp.todayModel(day: LocalDate): TodayModel {
    val src = Scores.Source { m, f, t -> repo.series(m, f, t) }
    val have = repo.metricsWithData()
    val hiddenMetrics = prefs.hiddenMetrics
    val cards = CARD_METRICS.mapValues { (_, metrics) ->
        metrics.filter { it in have && it.key !in hiddenMetrics }.mapNotNull { m -> tile(m, day) }
    }.filterValues { it.isNotEmpty() }
    return TodayModel(
        scores = Triple(Scores.recovery(src, day), Scores.sleep(src, day), Scores.strain(src, day)),
        sleepTotal = repo.value(Metric.SLEEP_TOTAL, day),
        stages = listOf(Metric.SLEEP_DEEP, Metric.SLEEP_REM, Metric.SLEEP_LIGHT, Metric.SLEEP_AWAKE).map { repo.value(it, day) },
        cards = cards,
        anyData = have.isNotEmpty(),
        energy = repo.energy(day),
        sections = TodaySection.ordered(prefs.todayOrder).filter { it.key !in prefs.todayHidden },
        workouts = repo.workouts(day, day).map { WorkoutRow(it, repo.workoutEnergy(it)) },
        essentials = prefs.todayEssentials.mapNotNull { k -> Metric.of(k)?.let { essential(it, day) } },
    )
}

private fun MonivieApp.tile(m: Metric, day: LocalDate): Tile? {
    val exact = repo.value(m, day)
    val base = repo.series(m, day.minusDays(30), day.minusDays(1)).values
    val mean30 = base.takeIf { it.size >= 3 }?.average()
    if (m == Metric.SYSTOLIC) {
        // Tension : dernière mesure, « 128/82 »
        val (d, sys) = repo.latest(Metric.SYSTOLIC, day)?.takeIf { ChronoUnit.DAYS.between(it.first, day) <= 90 } ?: return null
        val dia = repo.value(Metric.DIASTOLIC, d)
        val text = Fmt.num(sys, 0) + (dia?.let { "/" + Fmt.num(it, 0) } ?: "")
        return Tile(m, text, if (d == day) "mmHg · aujourd'hui" else "mmHg · ${Fmt.dayShort(d)}", null)
    }
    if (exact != null) {
        return Tile(m, Fmt.value(m, exact), mean30?.let { "moy. 30 j : " + Fmt.value(m, it) }, mean30?.let { exact - it }, mean30)
    }
    if (!m.showsLatest()) return null
    val (d, v) = repo.latest(m, day)?.takeIf { ChronoUnit.DAYS.between(it.first, day) <= 90 } ?: return null
    return Tile(m, Fmt.value(m, v), "le ${Fmt.dayShort(d)}", null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val sync by app.repo.sync.collectAsState()
    val today = LocalDate.now()
    val day = nav.day
    val model by load(day) { todayModel(day) }
    val scope = rememberCoroutineScope()
    var explain by remember { mutableStateOf<Pair<String, Scores.Score>?>(null) }
    var energyInfo by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        PullToRefreshBox(isRefreshing = sync.running, onRefresh = { scope.launch { app.repo.syncNow() } }, modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = padding.calculateBottomPadding() + 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        IconButton(onClick = { nav.day = day.minusDays(1) }) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Jour précédent", tint = c.text)
                        }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(Period.DAY.title(day, today), style = MaterialTheme.typography.headlineSmall, color = c.text)
                            Text(syncText(sync.running, sync.last), style = MaterialTheme.typography.bodySmall,
                                color = if (sync.errors.isNotEmpty()) c.bad else c.textSecondary)
                        }
                        IconButton(onClick = { nav.day = day.plusDays(1) }, enabled = day < today) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Jour suivant", tint = if (day < today) c.text else c.separator)
                        }
                    }
                }
                if (sync.errors.isNotEmpty()) item {
                    MvCard(onClick = { nav.push(Route.Sub(Page.DATA)) }) {
                        Text("Synchronisation incomplète", style = MaterialTheme.typography.titleMedium, color = c.bad)
                        sync.errors.take(3).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = c.textSecondary) }
                    }
                }
                val m = model
                if (m == null) {
                    item { Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.accent) } }
                } else if (!m.anyData) {
                    item { Onboarding() }
                } else {
                    for (sec in m.sections) when (sec) {
                    TodaySection.SCORES -> item(key = "scores") {
                        MvCard {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                ScoreRing(m.scores.first.value, "Récupération", c.good, Modifier.weight(1f), hint = "Montre ou Sleep Analyzer") { explain = "Récupération" to m.scores.first }
                                ScoreRing(m.scores.second.value, "Sommeil", c.category(Category.SLEEP), Modifier.weight(1f), hint = "Montre ou Sleep Analyzer") { explain = "Sommeil" to m.scores.second }
                                ScoreRing(m.scores.third.value, "Effort", c.category(Category.VITALS), Modifier.weight(1f), hint = "Aucun pas ce jour") { explain = "Effort" to m.scores.third }
                            }
                        }
                    }
                    TodaySection.SLEEP -> if (m.sleepTotal != null || m.cards[Category.SLEEP] != null) item(key = "sleep") {
                        MvCard(onClick = { nav.openMetric(Metric.SLEEP_TOTAL, Period.WEEK, day) }) {
                            CardHeader(Category.SLEEP, "Sommeil de la nuit")
                            if (m.sleepTotal != null) {
                                Text(Fmt.duration(m.sleepTotal), style = MaterialTheme.typography.displaySmall, color = c.text)
                                Spacer(Modifier.height(10.dp))
                                SleepStagesBar(m.stages[0], m.stages[1], m.stages[2], m.stages[3])
                                Spacer(Modifier.height(12.dp))
                            } else {
                                Text("Pas de nuit enregistrée", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                                Spacer(Modifier.height(8.dp))
                            }
                            m.cards[Category.SLEEP]?.let { tiles -> Tiles(tiles, day) }
                        }
                    }
                    TodaySection.ENERGY -> if (m.energy.let { e -> e.eaten != null || e.burned != null || e.need != null || e.profileMissing }) item(key = "energy") {
                        EnergyCard(m.energy, today = day == today, onInfo = { energyInfo = true }, onProfile = { nav.push(Route.Sub(Page.PROFILE)) })
                    }
                    TodaySection.ESSENTIALS -> if (m.essentials.isNotEmpty()) item(key = "essentials") { EssentialsCard(m.essentials, day) }
                    TodaySection.SPORT -> if (m.workouts.isNotEmpty()) item(key = "sport") {
                        MvCard(onClick = { nav.tab = Tab.SPORT }) {
                            CardHeader(Category.ACTIVITY, "Séances de sport", trailing = "${Fmt.num(m.workouts.sumOf { it.energy.activeKcal }, 0)} kcal")
                            m.workouts.forEach { r -> WorkoutLine(r) { nav.tab = Tab.SPORT } }
                        }
                    }
                    else -> {
                        val cat = sec.category ?: continue
                        val tiles = m.cards[cat] ?: continue
                        item(key = sec.key) {
                            MvCard {
                                CardHeader(cat)
                                Tiles(tiles, day)
                            }
                        }
                    }
                    }
                    if (m.sections.isEmpty()) item {
                        Text("Tous les blocs sont masqués : Réglages › Écran Aujourd'hui.", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = { nav.openManual() },
            containerColor = c.accent, contentColor = c.onAccent,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = padding.calculateBottomPadding() + 20.dp),
        ) { Icon(Icons.Default.Add, "Ajouter une mesure") }
    }

    if (energyInfo) model?.energy?.let { e ->
        ModalBottomSheet(onDismissRequest = { energyInfo = false }, containerColor = c.card) {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
                Text("Énergie", style = MaterialTheme.typography.headlineSmall, color = c.text)
                Spacer(Modifier.height(8.dp))
                e.notes.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium, color = c.text, modifier = Modifier.padding(top = 4.dp)) }
                Spacer(Modifier.height(12.dp))
                Text("Sans montre, la dépense est une estimation (à ±10-15 % près). Une montre ou un tracker Withings la mesure ; elle passe alors avant le calcul. " +
                    "Le métabolisme de base se met à jour à chaque pesée.",
                    style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
        }
    }

    explain?.let { (title, score) ->
        ModalBottomSheet(onDismissRequest = { explain = null }, containerColor = c.card) {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, color = c.text)
                Text((score.value?.let { "$it/100 · " } ?: "") + score.label, style = MaterialTheme.typography.titleMedium, color = c.accent)
                Spacer(Modifier.height(8.dp))
                Text(score.detail, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                score.parts.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium, color = c.text, modifier = Modifier.padding(top = 4.dp)) }
                Spacer(Modifier.height(12.dp))
                if (score.value != null) Text(
                    when (title) {
                        "Récupération" -> "La récupération compare votre variabilité cardiaque (VFC) et votre fréquence cardiaque au repos à vos 30 derniers jours, et tient compte de la nuit. Une VFC plus haute et un pouls plus bas que d'habitude donnent un meilleur score."
                        "Sommeil" -> "Le score de sommeil vient de Withings quand l'appareil le donne. Sinon, il combine la durée (objectif 8 h), la part de sommeil profond et paradoxal, et l'efficacité."
                        else -> "L'effort compare l'activité du jour (calories actives, sinon pas) à votre moyenne des 30 derniers jours. 50 correspond à peu près à une journée habituelle."
                    },
                    style = MaterialTheme.typography.bodySmall, color = c.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun Tiles(tiles: List<Tile>, day: LocalDate) {
    val nav = LocalNav.current
    TileGrid(tiles.map { t ->
        { mod: Modifier ->
            MetricTile(
                label = if (t.metric == Metric.SYSTOLIC) "Tension" else t.metric.short,
                value = t.value,
                note = t.note,
                noteColor = if (t.diff != null) deltaColor(t.metric, t.diff, t.reference).takeIf { it != Palette.colors.textSecondary } else null,
                modifier = mod,
                onClick = { nav.openMetric(t.metric, if (t.metric.showsLatest()) Period.MONTH else Period.WEEK, day) },
            )
        }
    })
}

@Composable
private fun Onboarding() {
    val c = Palette.colors
    val nav = LocalNav.current
    MvCard {
        Text("Bienvenue dans Moni-vie", style = MaterialTheme.typography.headlineSmall, color = c.text)
        Spacer(Modifier.height(8.dp))
        Text(
            "Moni-vie rassemble vos données de santé : Withings (balance, montre, Sleep Analyzer, tensiomètre…) et toutes les applis qui écrivent dans Health Connect. Tout reste sur votre téléphone.",
            style = MaterialTheme.typography.bodyMedium, color = c.textSecondary,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = { nav.push(Route.Sub(Page.HEALTH_CONNECT)) }, modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent)) { Text("Connecter Health Connect") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { nav.push(Route.Sub(Page.WITHINGS)) }, modifier = Modifier.fillMaxWidth()) { Text("Connecter un compte Withings", color = c.text) }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { nav.openManual() }, modifier = Modifier.fillMaxWidth()) { Text("Saisir une mesure à la main", color = c.text) }
    }
}

fun syncText(running: Boolean, last: Long): String {
    if (running) return "Synchronisation…"
    if (last <= 0) return "Jamais synchronisé"
    val min = (System.currentTimeMillis() - last) / 60_000
    return when {
        min < 1 -> "Synchronisé à l'instant"
        min < 60 -> "Synchronisé il y a $min min"
        min < 24 * 60 -> "Synchronisé il y a ${min / 60} h"
        else -> "Synchronisé il y a ${min / 1440} j"
    }
}

/** Consommé (repas), dépensé (repos + activité), besoin pour garder son poids. */
@Composable
private fun EnergyCard(e: app.monivie.data.Energy.Day, today: Boolean, onInfo: () -> Unit, onProfile: () -> Unit) {
    val c = Palette.colors
    MvCard(onClick = onInfo) {
        CardHeader(Category.NUTRITION, "Énergie", trailing = "kcal")
        Row(Modifier.fillMaxWidth()) {
            @Composable fun Col(label: String, v: Double?, note: String?, mod: Modifier) = Column(mod) {
                Text(label, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 1)
                Text(v?.let { Fmt.num(app.monivie.data.Energy.round(it), 0) } ?: "—", style = MaterialTheme.typography.headlineSmall, color = c.text)
                if (note != null) Text(note, style = MaterialTheme.typography.labelSmall, color = c.textSecondary, maxLines = 1)
            }
            val now = if (today) "à " + java.time.LocalTime.now().let { "%d h %02d".format(it.hour, it.minute) } else null
            Col("Consommées", e.eaten, null, Modifier.weight(1f))
            Col("Dépensées", e.burned, now, Modifier.weight(1f))
            Col("Besoin", e.need, "pour la journée", Modifier.weight(1f))
        }
        val need = e.need
        if (need != null && need > 0) {
            Spacer(Modifier.height(12.dp))
            val eaten = e.eaten ?: 0.0
            if (e.eaten != null) androidx.compose.material3.LinearProgressIndicator(
                progress = { (eaten / need).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = if (eaten > need * 1.05) c.bad else c.category(Category.NUTRITION), trackColor = c.field,
            )
            if (e.eaten != null) Spacer(Modifier.height(8.dp))
            val rest = need - eaten
            Text(
                when {
                    e.eaten == null -> "Aucun repas enregistré : reliez MyFitnessPal à Health Connect pour voir ce qu'il reste à manger."
                    rest >= 0 -> "Encore ${Fmt.num(app.monivie.data.Energy.round(rest), 0)} kcal pour couvrir votre besoin."
                    else -> "${Fmt.num(app.monivie.data.Energy.round(-rest), 0)} kcal au-dessus de votre besoin."
                },
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary,
            )
        }
        if (e.profileMissing) {
            Spacer(Modifier.height(8.dp))
            Text("Indiquez votre date de naissance, votre sexe et votre taille dans le profil pour estimer votre dépense et votre besoin.",
                style = MaterialTheme.typography.bodySmall, color = c.accent,
                modifier = Modifier.clickable(onClick = onProfile))
        }
    }
}

@Composable
private fun EssentialsCard(items: List<Essential>, day: LocalDate) {
    val c = Palette.colors
    val nav = LocalNav.current
    MvCard {
        Text("L'essentiel", style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.padding(bottom = 4.dp))
        items.forEachIndexed { i, e ->
            val color = c.category(e.metric.category)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { nav.openMetric(e.metric, Period.MONTH, day) }
                .padding(vertical = 8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(if (e.metric == Metric.SYSTOLIC) "Tension" else e.metric.label, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, maxLines = 1)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(e.value, style = MaterialTheme.typography.titleLarge, color = c.text)
                        val unit = if (e.metric == Metric.SYSTOLIC) "mmHg" else e.metric.unit
                        if (unit.isNotEmpty() && unit != "h" && !e.value.endsWith(unit)) Text(" $unit", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, modifier = Modifier.padding(bottom = 3.dp))
                    }
                    Text(e.note, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
                Sparkline(e.last30, color, Modifier.width(120.dp).height(40.dp))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Voir la courbe", tint = c.textSecondary, modifier = Modifier.padding(start = 4.dp))
            }
            if (i < items.lastIndex) HorizontalDivider(color = c.separator)
        }
    }
}
