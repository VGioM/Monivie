package app.monivie.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.monivie.data.Category
import app.monivie.data.Fmt
import app.monivie.report.ReportOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private enum class Span(val label: String, val days: Long?) {
    M1("30 jours", 30), M3("3 mois", 91), M6("6 mois", 182), Y1("1 an", 365), ALL("Tout", null), CUSTOM("Dates…", null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportScreen(padding: PaddingValues) {
    val c = Palette.colors
    val app = LocalApp.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    var span by rememberSaveable { mutableStateOf(Span.M3) }
    var custom by rememberSaveable { mutableStateOf(today.minusDays(29) to today) }
    var pickDates by remember { mutableStateOf(false) }
    var cats by rememberSaveable { mutableStateOf(Category.entries.toSet()) }
    var charts by rememberSaveable { mutableStateOf(true) }
    var bpTable by rememberSaveable { mutableStateOf(true) }
    var notes by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var made by remember { mutableStateOf<File?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val first by load { db.firstDay() }

    val (from, to) = when (span) {
        Span.CUSTOM -> custom
        Span.ALL -> (first ?: today.minusDays(29)) to today
        else -> today.minusDays(span.days!! - 1) to today
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Text("Rapport", style = MaterialTheme.typography.headlineSmall, color = c.text, modifier = Modifier.padding(start = 4.dp))
            Text("Un PDF clair à montrer ou envoyer à un médecin : synthèse, tension, sommeil et courbes.",
                style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
        }
        item {
            MvCard {
                Text("Période", style = MaterialTheme.typography.titleMedium, color = c.text)
                Spacer(Modifier.height(10.dp))
                Chips(Span.entries, span, { it.label }, { span = it; made = null; if (it == Span.CUSTOM) pickDates = true }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text("Du ${Fmt.dayYear(from)} au ${Fmt.dayYear(to)}", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            }
        }
        item {
            MvCard {
                Text("Contenu", style = MaterialTheme.typography.titleMedium, color = c.text)
                Category.entries.forEach { cat ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(cat in cats, { on -> cats = if (on) cats + cat else cats - cat; made = null },
                            colors = CheckboxDefaults.colors(checkedColor = c.accent, checkmarkColor = c.onAccent))
                        Text(cat.label, style = MaterialTheme.typography.bodyLarge, color = c.text)
                    }
                }
                ToggleRow("Courbes d'évolution", charts) { charts = it; made = null }
                ToggleRow("Tableau des mesures de tension", bpTable) { bpTable = it; made = null }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(notes, { notes = it; made = null }, label = { Text("Notes pour le médecin (facultatif)") },
                    modifier = Modifier.fillMaxWidth(), minLines = 2)
            }
        }
        item {
            MvCard {
                val p = app.prefs
                val who = listOfNotNull(p.name.takeIf { it.isNotBlank() }, p.birthDate?.let { "né(e) le ${Fmt.date(it)}" }).joinToString(", ")
                Text("En-tête du rapport", style = MaterialTheme.typography.titleMedium, color = c.text)
                Text(if (who.isNotBlank()) who else "Nom et date de naissance non renseignés", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                TextButton(onClick = { nav.push(Route.Sub(Page.PROFILE)) }) { Text("Modifier le profil", color = c.accent) }
            }
        }
        item {
            Button(
                onClick = {
                    busy = true; error = null
                    scope.launch {
                        try {
                            made = withContext(Dispatchers.IO) {
                                app.report.pdf(ReportOptions(from, to, cats, charts, bpTable, notes))
                            }
                            made?.let { open(context, it, "application/pdf") }
                        } catch (t: Throwable) {
                            error = "Impossible de créer le PDF : ${t.message}"
                        } finally { busy = false }
                    }
                },
                enabled = !busy && cats.isNotEmpty() && !from.isAfter(to),
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
            ) {
                if (busy) CircularProgressIndicator(Modifier.height(20.dp).width(20.dp), color = c.onAccent, strokeWidth = 2.dp)
                else { Icon(Icons.Default.PictureAsPdf, null); Spacer(Modifier.width(8.dp)); Text("Créer le PDF") }
            }
            error?.let { Text(it, color = c.bad, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
        }
        made?.let { f ->
            item {
                MvCard {
                    Text(f.name, style = MaterialTheme.typography.titleMedium, color = c.text)
                    Text("${f.length() / 1024} Ko", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { open(context, f, "application/pdf") }, modifier = Modifier.weight(1f)) { Text("Ouvrir", color = c.text) }
                        OutlinedButton(onClick = { share(context, f, "application/pdf") }, modifier = Modifier.weight(1f)) { Text("Partager", color = c.text) }
                    }
                }
            }
        }
        item {
            SectionTitle("Toutes les données")
            MvCard {
                Text("Export CSV", style = MaterialTheme.typography.titleMedium, color = c.text)
                Text("Toutes les valeurs journalières et toutes les mesures, toutes sources confondues, pour un tableur.",
                    style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = {
                    scope.launch {
                        val f = withContext(Dispatchers.IO) { runCatching { app.report.csv() }.getOrNull() }
                        if (f != null) share(context, f, "text/csv") else error = "Export CSV impossible."
                    }
                }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.TableChart, null, tint = c.text); Spacer(Modifier.width(8.dp)); Text("Exporter en CSV", color = c.text)
                }
            }
        }
    }

    if (pickDates) {
        val state = rememberDateRangePickerState(
            initialSelectedStartDateMillis = custom.first.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            initialSelectedEndDateMillis = custom.second.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickDates = false },
            confirmButton = {
                TextButton(onClick = {
                    val s = state.selectedStartDateMillis
                    val e = state.selectedEndDateMillis ?: s
                    if (s != null && e != null) {
                        custom = Instant.ofEpochMilli(s).atZone(ZoneOffset.UTC).toLocalDate() to Instant.ofEpochMilli(e).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                    pickDates = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDates = false }) { Text("Annuler") } },
        ) {
            DateRangePicker(state, Modifier.weight(1f), title = { Text("Période du rapport", Modifier.padding(start = 24.dp, top = 16.dp)) })
        }
    }
}

@Composable
fun ToggleRow(title: String, checked: Boolean, subtitle: String? = null, onChange: (Boolean) -> Unit) {
    val c = Palette.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = c.text)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        Switch(checked, onChange, colors = SwitchDefaults.colors(checkedTrackColor = c.accent, checkedThumbColor = c.onAccent))
    }
}

fun uriFor(context: Context, f: File) = FileProvider.getUriForFile(context, context.packageName + ".files", f)

fun open(context: Context, f: File, mime: String) {
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(uriFor(context, f), mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    try { context.startActivity(i) } catch (_: ActivityNotFoundException) { share(context, f, mime) }
}

fun share(context: Context, f: File, mime: String) {
    val i = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uriFor(context, f))
        .putExtra(Intent.EXTRA_SUBJECT, f.nameWithoutExtension)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(i, "Partager").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
