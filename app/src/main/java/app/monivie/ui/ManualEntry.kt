package app.monivie.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.monivie.data.Fmt
import app.monivie.data.Metric
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Un formulaire de saisie : un ou plusieurs champs. */
private data class Form(val title: String, val fields: List<Field>)
private data class Field(val metric: Metric, val label: String, val min: Double, val max: Double, val optional: Boolean = false)

private val FORMS = listOf(
    Form("Tension artérielle", listOf(
        Field(Metric.SYSTOLIC, "Systolique (mmHg)", 60.0, 260.0),
        Field(Metric.DIASTOLIC, "Diastolique (mmHg)", 30.0, 160.0),
        Field(Metric.HR_SPOT, "Pouls (bpm, facultatif)", 25.0, 230.0, optional = true),
    )),
    Form("Poids", listOf(Field(Metric.WEIGHT, "Poids (kg)", 20.0, 350.0))),
    Form("Masse grasse", listOf(Field(Metric.FAT_RATIO, "Masse grasse (%)", 2.0, 75.0))),
    Form("Fréquence cardiaque au repos", listOf(Field(Metric.HR_RESTING, "FC au repos (bpm)", 25.0, 200.0))),
    Form("Pouls", listOf(Field(Metric.HR_SPOT, "Pouls (bpm)", 25.0, 230.0))),
    Form("Saturation en oxygène", listOf(Field(Metric.SPO2, "SpO₂ (%)", 50.0, 100.0))),
    Form("Température", listOf(Field(Metric.BODY_TEMP, "Température (°C)", 30.0, 44.0))),
    Form("Glycémie", listOf(Field(Metric.GLUCOSE, "Glycémie (mmol/L)", 1.0, 40.0))),
)

private fun formFor(m: Metric?): Form = FORMS.firstOrNull { f -> f.fields.first().metric == m || (m == Metric.DIASTOLIC && f.title.startsWith("Tension")) } ?: FORMS[0]

/** Lecture d'un nombre saisi (virgule ou point). */
fun parseNumber(s: String): Double? = s.trim().replace(',', '.').replace(" ", "").toDoubleOrNull()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualEntrySheet(initial: Metric?, onDismiss: () -> Unit) {
    val c = Palette.colors
    val app = LocalApp.current
    var form by remember { mutableStateOf(formFor(initial)) }
    val values = remember(form) { form.fields.map { mutableStateOf("") } }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var time by remember { mutableStateOf(LocalTime.now().withSecond(0).withNano(0)) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = c.card) {
        Column(Modifier.padding(horizontal = 20.dp).verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(bottom = 16.dp)) {
            Text("Ajouter une mesure", style = MaterialTheme.typography.headlineSmall, color = c.text)
            Spacer(Modifier.height(12.dp))
            Chips(FORMS, form, { it.title }, { form = it; error = null }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            form.fields.forEachIndexed { i, f ->
                OutlinedTextField(
                    values[i].value, { values[i].value = it; error = null },
                    label = { Text(f.label) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.weight(1f)) { Text(Fmt.dayYear(date), color = c.text) }
                OutlinedButton(onClick = { pickTime = true }, modifier = Modifier.weight(1f)) { Text(time.format(DateTimeFormatter.ofPattern("HH:mm")), color = c.text) }
            }
            error?.let { Text(it, color = c.bad, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    val out = mutableListOf<Pair<Metric, Double>>()
                    for ((i, f) in form.fields.withIndex()) {
                        val text = values[i].value
                        if (text.isBlank() && f.optional) continue
                        val v = parseNumber(text)
                        if (v == null || v < f.min || v > f.max) {
                            error = "${f.label} : valeur attendue entre ${Fmt.num(f.min, 0)} et ${Fmt.num(f.max, 0)}."
                            return@Button
                        }
                        out += f.metric to f.metric.store(v)
                    }
                    if (form.title.startsWith("Tension") && out.size >= 2 && out[0].second <= out[1].second) {
                        error = "La systolique doit être plus haute que la diastolique."
                        return@Button
                    }
                    val instant = LocalDateTime.of(date, time).atZone(ZoneId.systemDefault()).toInstant()
                    if (instant.isAfter(Instant.now().plusSeconds(60))) { error = "La date est dans le futur."; return@Button }
                    app.repo.addManual(out, instant)
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
            ) { Text("Enregistrer") }
            Text("Les saisies manuelles restent sur ce téléphone et passent avant les autres sources le même jour (modifiable dans Réglages › Sources).",
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 8.dp))
        }
    }

    if (pickDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { date = minOf(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate(), LocalDate.now()) }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Annuler") } },
        ) { DatePicker(state) }
    }
    if (pickTime) {
        val state = rememberTimePickerState(time.hour, time.minute, is24Hour = true)
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = { TextButton(onClick = { time = LocalTime.of(state.hour, state.minute); pickTime = false }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Annuler") } },
            text = { TimePicker(state) },
        )
    }
}

/** Choix d'une date (jamais dans le futur). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickDialog(date: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(minOf(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate(), LocalDate.now())) }
                onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    ) { DatePicker(state) }
}

/** Choix d'une heure (24 h). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimePickDialog(time: LocalTime, onPick: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(time.hour, time.minute, is24Hour = true)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)); onDismiss() }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
        text = { TimePicker(state) },
    )
}
