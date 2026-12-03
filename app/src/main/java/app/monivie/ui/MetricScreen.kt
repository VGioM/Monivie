package app.monivie.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.monivie.MonivieApp
import app.monivie.data.Bucket
import app.monivie.data.Fmt
import app.monivie.data.Kind
import app.monivie.data.Metric
import app.monivie.data.Period
import app.monivie.data.PeriodStats
import app.monivie.data.Sample
import app.monivie.data.Sources
import app.monivie.data.Stats
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class DetailModel(
    val stats: PeriodStats,
    val previous: PeriodStats,
    val lastYear: PeriodStats,
    val mean30: Double?,
    val mean365: Double?,
    val buckets: List<Bucket>,
    val second: List<Bucket>?,
    val samples: List<Sample>,
    val pairedSamples: Map<Long, Double>,
    val sources: Set<String>,
    /** Moyenne de l'autre chiffre de la tension sur la même période. */
    val secondMean: Double?,
    val long: LongTerm? = null,
)

/** Tout l'historique d'une mesure : années passées, début, records, courbe mois par mois. */
data class LongTerm(
    val yearsAgo: List<Pair<Int, Double?>>,
    val firstDay: LocalDate,
    val firstMean: Double?,
    val lastMean: Double?,
    val allMean: Double,
    val max: Pair<LocalDate, Double>,
    val min: Pair<LocalDate, Double>,
    val days: Int,
    val months: List<Bucket>,
)

fun longTerm(repo: app.monivie.data.Repo, m: Metric, period: Period, day: LocalDate, current: Double?): LongTerm? {
    val all = repo.series(m, LocalDate.of(1990, 1, 1), day).toSortedMap()
    if (all.size < 2) return null
    val first = all.firstKey()
    // Même période, 1 à 5 ans plus tôt, tant qu'il y a des données
    val years = (1..5).map { k -> k to Stats.stats(repo, m, period.range(day.minusYears(k.toLong()))).mean }.filter { it.second != null }
    fun meanBetween(a: LocalDate, b: LocalDate) = all.subMap(a, b.plusDays(1)).values.takeIf { it.isNotEmpty() }?.average()
    val byMonth = all.entries.groupBy { java.time.YearMonth.from(it.key) }
    var ym = java.time.YearMonth.from(first)
    val months = mutableListOf<Bucket>()
    val end = java.time.YearMonth.from(day)
    while (!ym.isAfter(end)) {
        val v = byMonth[ym]?.map { it.value }?.average()
        val label = if (ym.monthValue == 1 || months.isEmpty()) ym.year.toString() else ""
        months += Bucket(label, ym.atDay(1), v)
        ym = ym.plusMonths(1)
    }
    val mx = all.entries.maxBy { it.value }; val mn = all.entries.minBy { it.value }
    return LongTerm(
        yearsAgo = years,
        firstDay = first,
        firstMean = meanBetween(first, first.plusDays(29)),
        lastMean = current ?: meanBetween(day.minusDays(29), day),
        allMean = all.values.average(),
        max = mx.key to mx.value, min = mn.key to mn.value,
        days = all.size,
        months = months,
    )
}

/** Systolique et diastolique s'affichent ensemble. */
private fun Metric.pair(): Metric? = when (this) {
    Metric.SYSTOLIC -> Metric.DIASTOLIC
    Metric.DIASTOLIC -> Metric.SYSTOLIC
    else -> null
}

fun MonivieApp.detailModel(m: Metric, period: Period, day: LocalDate): DetailModel {
    val range = period.range(day)
    val series = repo.series(m, range.start, range.endInclusive)
    // Vue jour : on montre aussi la semaine pour situer la valeur
    val chartPeriod = if (period == Period.DAY) Period.WEEK else period
    val chartRange = chartPeriod.range(day)
    val chartSeries = if (chartPeriod == period) series else repo.series(m, chartRange.start, chartRange.endInclusive)
    val other = m.pair()
    val secondSeries = other?.let { repo.series(it, chartRange.start, chartRange.endInclusive) }
    val samples = repo.samples(m, range.start, range.endInclusive).sortedByDescending { it.time }
    val paired = other?.let { o -> repo.samples(o, range.start, range.endInclusive).associate { it.time to it.value } } ?: emptyMap()
    return DetailModel(
        stats = PeriodStats.of(series.values),
        previous = Stats.stats(repo, m, period.range(period.shift(day, -1))),
        lastYear = Stats.stats(repo, m, period.range(day.minusYears(1))),
        mean30 = repo.series(m, day.minusDays(30), day.minusDays(1)).values.takeIf { it.isNotEmpty() }?.average(),
        mean365 = repo.series(m, day.minusDays(365), day.minusDays(1)).values.takeIf { it.isNotEmpty() }?.average(),
        buckets = Stats.buckets(chartSeries, chartPeriod, day),
        second = secondSeries?.let { Stats.buckets(it, chartPeriod, day) },
        samples = samples,
        pairedSamples = paired,
        sources = repo.sources(m, range.start, range.endInclusive),
        secondMean = other?.let { repo.series(it, range.start, range.endInclusive).values.takeIf { v -> v.isNotEmpty() }?.average() },
        long = longTerm(repo, m, period, day, PeriodStats.of(series.values).mean),
    )
}

@Composable
fun MetricScreen(route: Route.Detail, padding: PaddingValues) {
    val c = Palette.colors
    val nav = LocalNav.current
    val app = LocalApp.current
    val m = route.metric
    val today = LocalDate.now()
    var period by remember(route) { mutableStateOf(route.period) }
    var day by remember(route) { mutableStateOf(route.day) }
    var selected by remember(period, day) { mutableStateOf<Int?>(null) }
    var toDelete by remember { mutableStateOf<Sample?>(null) }
    val model by load(m, period, day) { detailModel(m, period, day) }
    val color = c.category(m.category)

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Chips(Period.entries, period, { it.label }, { period = it }, Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                IconButton(onClick = { day = period.shift(day, -1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Précédent", tint = c.text) }
                Text(period.title(day, today), style = MaterialTheme.typography.titleMedium, color = c.text,
                    modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                val canNext = period.range(day).endInclusive < today
                IconButton(onClick = { day = minOf(period.shift(day, 1), today) }, enabled = canNext) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Suivant", tint = if (canNext) c.text else c.separator)
                }
            }
        }
        val d = model
        if (d == null) {
            item { Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = color) } }
            return@LazyColumn
        }
        item {
            MvCard {
                val label = when {
                    period == Period.DAY -> "Valeur du jour"
                    m.kind == Kind.TOTAL -> "Moyenne par jour"
                    else -> "Moyenne"
                }
                Text(label, style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                Row(verticalAlignment = Alignment.Bottom) {
                    val mainText = if (m.pair() != null && d.stats.mean != null) {
                        // Tension : toujours « systolique/diastolique »
                        val other = d.secondMean
                        if (m == Metric.SYSTOLIC) Fmt.num(d.stats.mean, 0) + (other?.let { "/" + Fmt.num(it, 0) } ?: "")
                        else (other?.let { Fmt.num(it, 0) + "/" } ?: "") + Fmt.num(d.stats.mean, 0)
                    } else Fmt.value(m, d.stats.mean, withUnit = false)
                    Text(mainText, style = MaterialTheme.typography.displaySmall, color = c.text)
                    if (m.unit.isNotEmpty() && m.unit != "h" && d.stats.mean != null) {
                        Spacer(Modifier.width(6.dp))
                        Text(m.unit, style = MaterialTheme.typography.titleMedium, color = c.textSecondary, modifier = Modifier.padding(bottom = 6.dp))
                    }
                }
                if (m.kind == Kind.TOTAL && period != Period.DAY && d.stats.total != null) {
                    Text("Total : " + Fmt.value(m, d.stats.total), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                }
                Spacer(Modifier.height(12.dp))
                PeriodChart(m, d.buckets, color, Modifier.fillMaxWidth().height(200.dp), d.second, selected = selected, onSelect = { selected = it })
                if (m.pair() != null) {
                    Text(if (m == Metric.SYSTOLIC) "Trait plein : systolique · trait clair : diastolique" else "Trait plein : diastolique · trait clair : systolique",
                        style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        item {
            MvCard {
                Text("Statistiques", style = MaterialTheme.typography.titleMedium, color = c.text)
                Spacer(Modifier.height(10.dp))
                TileGrid(listOf(
                    { mod -> MetricTile("Minimum", Fmt.value(m, d.stats.min), mod) },
                    { mod -> MetricTile("Maximum", Fmt.value(m, d.stats.max), mod) },
                    { mod -> MetricTile("Jours mesurés", d.stats.days.toString(), mod) },
                    { mod -> MetricTile("Mesures", if (d.samples.isNotEmpty()) d.samples.size.toString() else "—", mod) },
                ))
            }
        }
        item {
            MvCard {
                Text("Comparaisons", style = MaterialTheme.typography.titleMedium, color = c.text)
                Spacer(Modifier.height(6.dp))
                val prevName = when (period) { Period.DAY -> "Veille"; Period.WEEK -> "Semaine précédente"; Period.MONTH -> "Mois précédent"; Period.YEAR -> "Année précédente" }
                CompareRow(m, prevName, d.stats.mean, d.previous.mean)
                if (period != Period.YEAR && d.lastYear.mean != null) CompareRow(m, "Même période l'an dernier", d.stats.mean, d.lastYear.mean)
                if (d.mean30 != null) CompareRow(m, "Moyenne des 30 jours précédents", d.stats.mean, d.mean30)
                if (d.mean365 != null) CompareRow(m, "Moyenne des 12 derniers mois", d.stats.mean, d.mean365)
            }
        }
        d.long?.let { lt -> item { LongTermCard(m, lt, period, color) } }
        if (m.info.isNotBlank()) item {
            MvCard {
                Text("À savoir", style = MaterialTheme.typography.titleMedium, color = c.text)
                Spacer(Modifier.height(6.dp))
                Text(m.info, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            }
        }
        if (d.samples.isNotEmpty()) item {
            MvCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Mesures de la période", style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.weight(1f))
                    if (m.manual) IconButton(onClick = { nav.openManual(m) }) { Icon(Icons.Default.Add, "Ajouter", tint = c.accent) }
                }
                val fmt = DateTimeFormatter.ofPattern("EEE d MMM · HH:mm", Fmt.locale)
                d.samples.take(100).forEachIndexed { i, s ->
                    if (i > 0) HorizontalDivider(color = c.separator)
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(Instant.ofEpochMilli(s.time).atZone(ZoneId.systemDefault()).format(fmt), style = MaterialTheme.typography.bodyMedium, color = c.text)
                            Text(Sources.label(s.source), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                        }
                        val other = d.pairedSamples[s.time]
                        val text = when {
                            m == Metric.SYSTOLIC && other != null -> "${Fmt.num(s.value, 0)}/${Fmt.num(other, 0)} mmHg"
                            m == Metric.DIASTOLIC && other != null -> "${Fmt.num(other, 0)}/${Fmt.num(s.value, 0)} mmHg"
                            else -> Fmt.value(m, s.value)
                        }
                        Text(text, style = MaterialTheme.typography.titleMedium, color = c.text)
                        if (s.source == Sources.MANUAL) {
                            IconButton(onClick = { toDelete = s }) { Icon(Icons.Default.DeleteOutline, "Supprimer", tint = c.textSecondary) }
                        }
                    }
                }
                if (d.samples.size > 100) Text("… ${d.samples.size - 100} mesures de plus (voir l'export CSV).", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
        } else if (m.manual) item {
            TextButton(onClick = { nav.openManual(m) }) { Text("Ajouter une mesure à la main", color = c.accent) }
        }
        if (d.sources.isNotEmpty()) item {
            Text("Sources : " + d.sources.map { sourceLabel(app, it) }.distinct().joinToString(", "),
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(horizontal = 4.dp))
        }
    }

    toDelete?.let { s ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Supprimer cette mesure ?") },
            text = { Text("Mesure saisie à la main le ${Instant.ofEpochMilli(s.time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMMM à HH:mm", Fmt.locale))}.") },
            confirmButton = {
                TextButton(onClick = {
                    app.repo.deleteSample(s)
                    s.metric.pair()?.let { o -> app.db.samples(o, s.time, s.time + 1).filter { it.source == Sources.MANUAL }.forEach { app.repo.deleteSample(it) } }
                    toDelete = null
                }) { Text("Supprimer", color = c.bad) }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Annuler") } },
        )
    }
}

/** Nom lisible d'une source ; pour Health Connect, le nom de l'appli d'origine. */
fun sourceLabel(app: MonivieApp, source: String): String {
    if (!source.startsWith(Sources.HEALTH_CONNECT + ":")) return Sources.label(source)
    val pkg = source.substringAfter(':')
    // Pas comptés par le téléphone lui-même (Android 14+) : enregistrés au nom du système
    if (pkg == "android" || pkg.startsWith("com.android.healthconnect") || pkg.startsWith("com.google.android.healthconnect")) return "Ce téléphone (Health Connect)"
    val name = runCatching {
        val pm = app.packageManager
        @Suppress("DEPRECATION")
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)
    return "$name (Health Connect)"
}

@Composable
private fun CompareRow(m: Metric, name: String, now: Double?, before: Double?) {
    val c = Palette.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium, color = c.text)
            Text(Fmt.value(m, before), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        if (now != null && before != null) {
            Column(horizontalAlignment = Alignment.End) {
                DeltaText(m, now, before)
                Stats.deltaPct(now, before)?.let { Text(Fmt.signedPct(it), style = MaterialTheme.typography.bodySmall, color = c.textSecondary) }
            }
        } else Text("—", color = c.textSecondary)
    }
}

@Composable
private fun LongTermCard(m: Metric, lt: LongTerm, period: Period, color: androidx.compose.ui.graphics.Color) {
    val c = Palette.colors
    var sel by remember(lt) { mutableStateOf<Int?>(null) }
    val nav = LocalNav.current
    MvCard {
        Text("Sur le long terme", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text("${lt.days} jours mesurés depuis ${Fmt.month(lt.firstDay)}" + if (m.kind == Kind.TOTAL) " · moyenne par jour, mois par mois" else " · moyenne mois par mois",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(10.dp))
        PeriodChart(m, lt.months, color, Modifier.fillMaxWidth().height(170.dp), selected = sel, onSelect = { sel = it })
        sel?.let { i -> lt.months.getOrNull(i)?.let { b ->
            Text(Fmt.month(b.start).replaceFirstChar { it.uppercase() } + " : " + Fmt.value(m, b.value),
                style = MaterialTheme.typography.bodyMedium, color = c.text, modifier = Modifier.padding(top = 4.dp))
        } }
        Spacer(Modifier.height(8.dp))
        val same = when (period) { Period.DAY -> "même jour"; Period.WEEK -> "même semaine"; Period.MONTH -> "même mois"; Period.YEAR -> "année" }
        lt.yearsAgo.filter { (k, _) -> !(k == 1 && period != Period.YEAR) }.forEach { (k, v) ->
            CompareRow(m, if (k == 1) "Il y a 1 an ($same)" else "Il y a $k ans ($same)", lt.lastMean, v)
        }
        CompareRow(m, "Au début (${Fmt.month(lt.firstDay)}, 30 premiers jours)", lt.lastMean, lt.firstMean)
        CompareRow(m, "Moyenne depuis le début", lt.lastMean, lt.allMean)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricTile("Plus haut", Fmt.value(m, lt.max.second), Modifier.weight(1f), note = Fmt.dayYear(lt.max.first),
                onClick = { nav.openMetric(m, Period.MONTH, lt.max.first) })
            MetricTile("Plus bas", Fmt.value(m, lt.min.second), Modifier.weight(1f), note = Fmt.dayYear(lt.min.first),
                onClick = { nav.openMetric(m, Period.MONTH, lt.min.first) })
        }
    }
}
