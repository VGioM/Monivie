package app.monivie.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.monivie.MonivieApp
import app.monivie.data.Category
import app.monivie.data.Fmt
import app.monivie.data.Kind
import app.monivie.data.Metric
import app.monivie.data.Period
import app.monivie.data.PeriodStats
import app.monivie.data.Stats
import java.time.LocalDate

data class TrendRow(val metric: Metric, val now: PeriodStats, val before: PeriodStats, val spark: List<Double?>)

fun MonivieApp.trendRows(period: Period, day: LocalDate): Map<Category, List<TrendRow>> {
    val have = repo.metricsWithData()
    val range = period.range(day)
    val prev = period.range(period.shift(day, -1))
    return Category.entries.associateWith { cat ->
        Metric.entries.filter { it.category == cat && it in have }.mapNotNull { m ->
            val series = repo.series(m, range.start, range.endInclusive)
            val now = PeriodStats.of(series.values)
            val before = Stats.stats(repo, m, prev)
            if (now.days == 0 && before.days == 0) return@mapNotNull null
            TrendRow(m, now, before, Stats.buckets(series, period, day).map { it.value })
        }
    }.filterValues { it.isNotEmpty() }
}

@Composable
fun TrendsScreen(padding: PaddingValues) {
    val c = Palette.colors
    val nav = LocalNav.current
    val today = LocalDate.now()
    var period by rememberSaveable { mutableStateOf(Period.WEEK) }
    var day by rememberSaveable { mutableStateOf(today) }
    val rows by load(period, day) { trendRows(period, day) }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Text("Tendances", style = MaterialTheme.typography.headlineSmall, color = c.text, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
            Chips(listOf(Period.WEEK, Period.MONTH, Period.YEAR), period, { it.label }, { period = it; day = today }, Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                IconButton(onClick = { day = period.shift(day, -1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Précédent", tint = c.text) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(period.title(day, today), style = MaterialTheme.typography.titleMedium, color = c.text)
                    Text("comparé à la période précédente", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
                val canNext = period.range(day).endInclusive < today
                IconButton(onClick = { day = period.shift(day, 1) }, enabled = canNext) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Suivant", tint = if (canNext) c.text else c.separator)
                }
            }
        }
        val r = rows
        if (r == null) {
            item { Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.accent) } }
        } else if (r.isEmpty()) {
            item {
                Text("Aucune donnée pour le moment. Connectez une source dans Réglages.", style = MaterialTheme.typography.bodyMedium,
                    color = c.textSecondary, modifier = Modifier.padding(16.dp))
            }
        } else {
            r.forEach { (cat, list) ->
                item(key = "h" + cat.name) { SectionTitle(cat.label) }
                item(key = "c" + cat.name) {
                    SettingGroup {
                        list.forEachIndexed { i, row ->
                            if (i > 0) HorizontalDivider(color = c.separator, modifier = Modifier.padding(start = 16.dp))
                            TrendLine(row, cat) { nav.openMetric(row.metric, period, day) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrendLine(row: TrendRow, cat: Category, onClick: () -> Unit) {
    val c = Palette.colors
    val m = row.metric
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(m.label, style = MaterialTheme.typography.bodyMedium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    Fmt.value(m, row.now.mean) + if (m.kind == Kind.TOTAL && row.now.mean != null) " /jour" else "",
                    style = MaterialTheme.typography.titleMedium, color = c.text,
                )
                Spacer(Modifier.width(8.dp))
                DeltaText(m, row.now.mean, row.before.mean)
            }
        }
        Sparkline(row.spark, c.category(cat), Modifier.width(84.dp).height(32.dp))
        Spacer(Modifier.width(4.dp))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.textSecondary, modifier = Modifier.size(20.dp))
    }
}
