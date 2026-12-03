package app.monivie.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DownhillSkiing
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.Pool
import androidx.compose.material.icons.filled.Rowing
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.SportsBasketball
import androidx.compose.material.icons.filled.SportsGymnastics
import androidx.compose.material.icons.filled.SportsMartialArts
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.SportsTennis
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.Sports
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.monivie.data.Category
import app.monivie.data.Fmt
import app.monivie.data.Period
import app.monivie.data.Sources
import app.monivie.data.Sport
import app.monivie.data.Workout
import app.monivie.data.WorkoutEnergy
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

fun Sport.icon(): ImageVector = when (this) {
    Sport.RUNNING, Sport.TREADMILL -> Icons.AutoMirrored.Filled.DirectionsRun
    Sport.WALKING -> Icons.AutoMirrored.Filled.DirectionsWalk
    Sport.HIKING -> Icons.Default.Hiking
    Sport.CYCLING, Sport.INDOOR_CYCLING -> Icons.AutoMirrored.Filled.DirectionsBike
    Sport.SWIMMING -> Icons.Default.Pool
    Sport.STRENGTH -> Icons.Default.FitnessCenter
    Sport.HIIT -> Icons.Default.Whatshot
    Sport.YOGA, Sport.PILATES -> Icons.Default.SelfImprovement
    Sport.ELLIPTICAL -> Icons.Default.SportsGymnastics
    Sport.ROWING -> Icons.Default.Rowing
    Sport.FOOTBALL -> Icons.Default.SportsSoccer
    Sport.BASKETBALL -> Icons.Default.SportsBasketball
    Sport.TENNIS, Sport.BADMINTON -> Icons.Default.SportsTennis
    Sport.CLIMBING -> Icons.Default.Terrain
    Sport.BOXING -> Icons.Default.SportsMartialArts
    Sport.DANCING -> Icons.Default.Celebration
    Sport.SKIING -> Icons.Default.DownhillSkiing
    Sport.OTHER -> Icons.Default.Sports
}

/** Une séance prête à afficher : ses calories (mesurées ou estimées). */
data class WorkoutRow(val w: Workout, val energy: WorkoutEnergy.Result)

private data class SportModel(val rows: List<WorkoutRow>, val previous: List<WorkoutRow>)

private val timeF = DateTimeFormatter.ofPattern("HH:mm")

/** Sports proposés d'emblée dans la saisie (les autres sous « Autres sports… »). */
private val COMMON_SPORTS = listOf(Sport.RUNNING, Sport.WALKING, Sport.CYCLING, Sport.SWIMMING, Sport.STRENGTH, Sport.HIKING, Sport.HIIT, Sport.YOGA)

fun Workout.subtitle(zone: ZoneId = ZoneId.systemDefault()): String = buildList {
    add(start.atZone(zone).toLocalTime().format(timeF))
    add(Fmt.duration(minutes))
    distanceM?.let { add(Fmt.num(it / 1000, if (it < 10_000) 2 else 1) + " km") }
}.joinToString(" · ")

/** Allure (course, marche) ou vitesse (vélo…). */
fun Workout.paceText(): String? {
    val kmh = speedKmh ?: return null
    return if (sport in setOf(Sport.RUNNING, Sport.TREADMILL, Sport.WALKING, Sport.HIKING)) {
        val minPerKm = 60 / kmh
        "%d'%02d\" /km".format(minPerKm.toInt(), ((minPerKm % 1) * 60).toInt())
    } else Fmt.num(kmh, 1) + " km/h"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SportScreen(padding: PaddingValues) {
    val c = Palette.colors
    val today = LocalDate.now()
    var period by rememberSaveable { mutableStateOf(Period.WEEK) }
    var day by remember { mutableStateOf(today) }
    var adding by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<WorkoutRow?>(null) }
    val range = period.range(day)
    val model by load(period, day) {
        val prev = period.range(period.shift(day, -1))
        SportModel(
            repo.workouts(range.start, range.endInclusive).map { WorkoutRow(it, repo.workoutEnergy(it)) },
            repo.workouts(prev.start, prev.endInclusive).map { WorkoutRow(it, repo.workoutEnergy(it)) },
        )
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = padding.calculateBottomPadding() + 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                Text("Sport", style = MaterialTheme.typography.headlineMedium, color = c.text, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
                Chips(listOf(Period.WEEK, Period.MONTH, Period.YEAR), period, { it.label }, { period = it; day = today }, Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    IconButton(onClick = { day = period.shift(day, -1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Période précédente", tint = c.text) }
                    Text(period.title(day, today), style = MaterialTheme.typography.titleMedium, color = c.text,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.weight(1f))
                    val canNext = range.endInclusive < today
                    IconButton(onClick = { day = period.shift(day, 1) }, enabled = canNext) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Période suivante", tint = if (canNext) c.text else c.separator)
                    }
                }
            }
            val m = model ?: return@LazyColumn
            item { SportSummary(m.rows, m.previous) }
            if (m.rows.isEmpty()) {
                item { SportEmpty() }
            } else {
                // Répartition par sport
                if (m.rows.map { it.w.sport }.distinct().size > 1) item { SportBreakdown(m.rows) }
                val byDay = m.rows.groupBy { it.w.start.atZone(ZoneId.systemDefault()).toLocalDate() }
                byDay.forEach { (d, list) ->
                    item(key = "d$d") { SectionTitle(Period.DAY.title(d, today)) }
                    item(key = "l$d") {
                        MvCard {
                            list.forEachIndexed { i, r ->
                                WorkoutLine(r) { open = r }
                                if (i < list.lastIndex) androidx.compose.material3.HorizontalDivider(color = c.separator, modifier = Modifier.padding(vertical = 6.dp))
                            }
                        }
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = { adding = true },
            containerColor = c.accent, contentColor = c.onAccent,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = padding.calculateBottomPadding() + 20.dp),
        ) { Icon(Icons.Default.Add, "Ajouter une séance") }
    }

    if (adding) AddWorkoutSheet { adding = false }
    open?.let { r -> WorkoutSheet(r) { open = null } }
}

@Composable
private fun SportSummary(rows: List<WorkoutRow>, previous: List<WorkoutRow>) {
    val c = Palette.colors
    fun minutes(l: List<WorkoutRow>) = l.sumOf { it.w.minutes }
    fun km(l: List<WorkoutRow>) = l.sumOf { it.w.distanceM ?: 0.0 } / 1000
    fun kcal(l: List<WorkoutRow>) = l.sumOf { it.energy.activeKcal }
    fun vs(now: Double, before: Double, fmt: (Double) -> String): String? =
        if (previous.isEmpty() || before <= 0) null else {
            val d = now - before
            if (kotlin.math.abs(d) < 0.5) "comme avant" else (if (d > 0) "+" else "−") + fmt(kotlin.math.abs(d)) + " vs avant"
        }
    MvCard {
        CardHeader(Category.ACTIVITY, "Bilan")
        TileGrid(listOf(
            { mod -> MetricTile("Séances", rows.size.toString(), mod, note = vs(rows.size.toDouble(), previous.size.toDouble()) { Fmt.num(it, 0) }) },
            { mod -> MetricTile("Durée", Fmt.duration(minutes(rows)), mod, note = vs(minutes(rows), minutes(previous)) { Fmt.duration(it) }) },
            { mod -> MetricTile("Distance", if (km(rows) > 0) Fmt.num(km(rows), 1) + " km" else "—", mod, note = vs(km(rows), km(previous)) { Fmt.num(it, 1) + " km" }) },
            { mod -> MetricTile("Calories actives", Fmt.num(kcal(rows), 0) + " kcal", mod, note = vs(kcal(rows), kcal(previous)) { Fmt.num(it, 0) + " kcal" }) },
        ))
    }
}

@Composable
private fun SportBreakdown(rows: List<WorkoutRow>) {
    val c = Palette.colors
    val by = rows.groupBy { it.w.sport }.mapValues { (_, l) -> l.sumOf { it.w.minutes } }.entries.sortedByDescending { it.value }
    val max = by.maxOf { it.value }.coerceAtLeast(1.0)
    MvCard {
        Text("Par sport", style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.padding(bottom = 8.dp))
        by.forEach { (sport, min) ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Icon(sport.icon(), null, tint = c.category(Category.ACTIVITY), modifier = Modifier.size(20.dp))
                Text(sport.label, style = MaterialTheme.typography.bodyMedium, color = c.text, modifier = Modifier.width(130.dp).padding(start = 8.dp), maxLines = 1)
                Box(Modifier.weight(1f).height(8.dp).clip(CircleShape).background(c.field)) {
                    Box(Modifier.fillMaxWidth((min / max).toFloat()).height(8.dp).clip(CircleShape).background(c.category(Category.ACTIVITY)))
                }
                Text(Fmt.duration(min), style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.width(64.dp).padding(start = 8.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
        }
    }
}

@Composable
fun WorkoutLine(r: WorkoutRow, onClick: () -> Unit) {
    val c = Palette.colors
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
        .clickable(onClick = onClick).padding(vertical = 4.dp)) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(c.category(Category.ACTIVITY).copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Icon(r.w.sport.icon(), null, tint = c.category(Category.ACTIVITY), modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(r.w.title ?: r.w.sport.label, style = MaterialTheme.typography.bodyLarge, color = c.text, maxLines = 1)
            Text(r.w.subtitle(), style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 1)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(Fmt.num(r.energy.activeKcal, 0) + " kcal", style = MaterialTheme.typography.titleSmall, color = c.text)
            Text(if (r.energy.method == WorkoutEnergy.Method.MEASURED) "mesurées" else "estimées", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
        }
    }
}


@Composable
private fun SportEmpty() {
    val c = Palette.colors
    MvCard {
        Text("Aucune séance sur cette période", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text(
            "Vos séances arrivent toutes seules depuis :\n" +
                "• une montre Withings (ou une séance ajoutée dans l'appli Withings) ;\n" +
                "• toute appli de sport qui écrit dans Health Connect ;\n" +
                "• l'import Apple Santé (Apple Watch).\n\n" +
                "Vous pouvez aussi en ajouter une avec le bouton +. Moni-vie calcule alors les calories brûlées.",
            style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** Détail d'une séance. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkoutSheet(r: WorkoutRow, onDismiss: () -> Unit) {
    val c = Palette.colors
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val w = r.w
    val zone = ZoneId.systemDefault()
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.card) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(w.sport.icon(), null, tint = c.category(Category.ACTIVITY), modifier = Modifier.size(28.dp))
                Text(w.title ?: w.sport.label, style = MaterialTheme.typography.headlineSmall, color = c.text, modifier = Modifier.padding(start = 10.dp))
            }
            Text(Fmt.dayLong(w.start.atZone(zone).toLocalDate()) + ", " + w.start.atZone(zone).toLocalTime().format(timeF) + " – " +
                w.end.atZone(zone).toLocalTime().format(timeF), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            Spacer(Modifier.height(12.dp))
            val tiles = mutableListOf<@Composable (Modifier) -> Unit>()
            tiles += { mod -> MetricTile("Durée", Fmt.duration(w.minutes), mod) }
            w.distanceM?.let { d -> tiles += { mod -> MetricTile("Distance", Fmt.num(d / 1000, 2) + " km", mod) } }
            w.paceText()?.let { p -> tiles += { mod -> MetricTile(if (p.endsWith("/km")) "Allure" else "Vitesse", p, mod) } }
            w.avgHr?.let { h -> tiles += { mod -> MetricTile("FC moyenne", Fmt.num(h, 0) + " bpm", mod, note = w.maxHr?.let { "max. " + Fmt.num(it, 0) }) } }
            tiles += { mod -> MetricTile("Calories actives", Fmt.num(r.energy.activeKcal, 0) + " kcal", mod) }
            tiles += { mod -> MetricTile("Calories totales", Fmt.num(r.energy.totalKcal, 0) + " kcal", mod, note = "avec le repos") }
            TileGrid(tiles)
            Spacer(Modifier.height(10.dp))
            Text(r.energy.method.text, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            Text("Source : " + sourceLabel(app, w.source), style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 4.dp))
            if (w.source == Sources.MANUAL) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { scope.launch { app.repo.deleteWorkout(w); onDismiss() } }, modifier = Modifier.fillMaxWidth()) {
                    Text("Supprimer cette séance", color = c.bad)
                }
            }
        }
    }
}

/** Ajout d'une séance : sport, date, durée, distance et pouls facultatifs ; calories calculées en direct. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AddWorkoutSheet(onDismiss: () -> Unit) {
    val c = Palette.colors
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val request = LocalHcRequest.current
    var sport by remember { mutableStateOf(Sport.RUNNING) }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var time by remember { mutableStateOf(LocalTime.now().minusHours(1).withMinute(0).withSecond(0).withNano(0)) }
    var duration by remember { mutableStateOf("") }
    var distance by remember { mutableStateOf("") }
    var hr by remember { mutableStateOf("") }
    // Écriture dans Health Connect : active si l'autorisation est déjà donnée ; l'interrupteur la demande sinon
    var hcGranted by remember { mutableStateOf<Boolean?>(null) }
    var toHc by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    suspend fun refreshHc() { hcGranted = (app.hc.workoutWritePermissions - app.hc.grantedPermissions()).isEmpty() }
    androidx.compose.runtime.LaunchedEffect(Unit) { refreshHc(); toHc = hcGranted == true }
    LifecycleResume { scope.launch { refreshHc(); if (hcGranted == true && toHc.not()) toHc = true } }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun build(): Workout? {
        val min = parseNumber(duration)?.takeIf { it in 1.0..1440.0 } ?: return null
        val start = LocalDateTime.of(date, time).atZone(ZoneId.systemDefault()).toInstant()
        return Workout(
            id = "manuel:" + UUID.randomUUID(), source = Sources.MANUAL, sport = sport,
            start = start, end = start.plusSeconds((min * 60).toLong()),
            distanceM = parseNumber(distance)?.takeIf { sport.distance && it > 0 }?.times(1000),
            avgHr = parseNumber(hr)?.takeIf { it in 40.0..230.0 },
        )
    }
    val preview by load(sport, duration, distance, hr, date) { build()?.let { repo.workoutEnergy(it) } }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = c.card) {
        Column(Modifier.padding(horizontal = 20.dp).verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(bottom = 16.dp)) {
            Text("Ajouter une séance", style = MaterialTheme.typography.headlineSmall, color = c.text)
            Spacer(Modifier.height(12.dp))
            var allSports by remember { mutableStateOf(false) }
            val shown = if (allSports) Sport.entries else (COMMON_SPORTS + sport).distinct()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                shown.forEach { s ->
                    FilterChip(selected = s == sport, onClick = { sport = s }, label = { Text(s.label) },
                        leadingIcon = { Icon(s.icon(), null, modifier = Modifier.size(18.dp)) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = c.accent.copy(alpha = 0.18f)))
                }
                if (!allSports) TextButton(onClick = { allSports = true }) { Text("Autres sports…", color = c.accent) }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.weight(1f)) { Text(Fmt.dayYear(date), color = c.text) }
                OutlinedButton(onClick = { pickTime = true }, modifier = Modifier.weight(1f)) { Text("Début " + time.format(timeF), color = c.text) }
            }
            OutlinedTextField(duration, { duration = it; error = null }, label = { Text("Durée (minutes)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            if (sport.distance) OutlinedTextField(distance, { distance = it }, label = { Text("Distance (km, facultatif)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            OutlinedTextField(hr, { hr = it }, label = { Text("Fréquence cardiaque moyenne (facultatif)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                supportingText = { Text("Avec le pouls ou la distance, le calcul des calories est plus précis.") })
            preview?.let { e ->
                MvCard(Modifier.padding(top = 4.dp)) {
                    Text("≈ ${Fmt.num(e.activeKcal, 0)} kcal actives", style = MaterialTheme.typography.titleLarge, color = c.text)
                    Text("${Fmt.num(e.totalKcal, 0)} kcal au total avec le repos. " + e.method.text, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    if (parseNumber(hr) != null && e.method != WorkoutEnergy.Method.HEART_RATE && app.prefs.birthDate == null)
                        Text("Pour tenir compte du pouls, indiquez votre date de naissance dans Réglages › Profil.",
                            style = MaterialTheme.typography.bodySmall, color = c.accent, modifier = Modifier.padding(top = 4.dp))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Enregistrer aussi dans Health Connect", style = MaterialTheme.typography.bodyLarge, color = c.text)
                    Text("Les autres applis de santé la verront.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
                Switch(toHc && hcGranted == true, { on ->
                    toHc = on
                    if (on && hcGranted != true) request(app.hc.workoutWritePermissions)
                }, colors = SwitchDefaults.colors(checkedTrackColor = c.accent))
            }
            error?.let { Text(it, color = c.bad, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    val w = build() ?: run { error = "Indiquez une durée en minutes (entre 1 et 1440)."; return@Button }
                    if (w.start.isAfter(Instant.now())) { error = "La séance commence dans le futur."; return@Button }
                    scope.launch {
                        val err = app.repo.addWorkout(w, toHc && hcGranted == true)
                        if (err != null) toast(context, err)
                        onDismiss()
                    }
                },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
            ) { Text("Enregistrer") }
        }
    }

    if (pickDate) DatePickDialog(date, { date = it }) { pickDate = false }
    if (pickTime) TimePickDialog(time, { time = it }) { pickTime = false }
}
