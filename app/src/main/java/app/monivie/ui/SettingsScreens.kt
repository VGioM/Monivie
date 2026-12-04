package app.monivie.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import app.monivie.data.Prefs
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Scale
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import app.monivie.BuildConfig
import app.monivie.data.Category
import app.monivie.data.Fmt
import app.monivie.data.HealthConnect
import app.monivie.data.Sources
import app.monivie.data.WithingsLoginActivity
import app.monivie.update.Updater
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Demande des autorisations Health Connect (fourni par l'activité). */
val LocalHcRequest = staticCompositionLocalOf<(Set<String>) -> Unit> { {} }

@Composable
fun SettingsScreen(padding: PaddingValues) {
    val c = Palette.colors
    val nav = LocalNav.current
    val app = LocalApp.current
    val hcSummary by load { if (hc.status() == HealthConnect.Status.AVAILABLE) hc.permissionSummary() else null }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item { Text("Réglages", style = MaterialTheme.typography.headlineSmall, color = c.text, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)) }
        item { SectionTitle("Sources") }
        item {
            SettingGroup {
                val granted = hcSummary?.count { it.second } ?: 0
                SettingRow("Health Connect",
                    when { hcSummary == null -> "Non disponible sur ce téléphone"; granted == 0 -> "Pas encore autorisé"; else -> "$granted types de données autorisés" },
                    Icons.Default.Favorite, c.accent) { nav.push(Route.Sub(Page.HEALTH_CONNECT)) }
                HorizontalDivider(color = c.separator, modifier = Modifier.padding(start = 64.dp))
                SettingRow("Withings", if (app.prefs.withingsConnected) "Compte connecté" else "Non connecté",
                    Icons.Default.Scale, c.category(Category.BODY)) { nav.push(Route.Sub(Page.WITHINGS)) }
                HorizontalDivider(color = c.separator, modifier = Modifier.padding(start = 64.dp))
                SettingRow("Sources et données", "Priorités, synchronisation, effacement", Icons.Default.Storage, c.category(Category.NUTRITION)) {
                    nav.push(Route.Sub(Page.DATA))
                }
            }
        }
        item { SectionTitle("Vous") }
        item {
            SettingGroup {
                SettingRow("Profil", "Nom, naissance, taille : pour l'IMC et le rapport", Icons.Default.Person, c.category(Category.SLEEP)) { nav.push(Route.Sub(Page.PROFILE)) }
                HorizontalDivider(color = c.separator, modifier = Modifier.padding(start = 64.dp))
                val bk by app.backup.state.collectAsState()
                SettingRow("Sauvegarde",
                    when {
                        bk.error.isNotEmpty() && app.backup.hasDestination -> "Dernière sauvegarde en échec"
                        bk.last > 0 -> "Dernière : " + backupAgo(bk.last)
                        else -> "Aucune : à faire pour ne rien perdre"
                    },
                    Icons.Default.Backup, c.category(Category.VITALS)) { nav.push(Route.Sub(Page.BACKUP)) }
            }
        }
        item { SectionTitle("Appli") }
        item {
            SettingGroup {
                SettingRow("Apparence", listOf("Comme le système", "Clair", "Sombre")[app.prefs.theme.value], Icons.Default.Palette, c.category(Category.VITALS)) {
                    nav.push(Route.Sub(Page.APPEARANCE))
                }
                HorizontalDivider(color = c.separator, modifier = Modifier.padding(start = 64.dp))
                SettingRow("Écran Aujourd'hui", "Blocs affichés, ordre, mesures", Icons.Default.Dashboard, c.category(Category.HEART)) {
                    nav.push(Route.Sub(Page.TODAY_LAYOUT))
                }
                HorizontalDivider(color = c.separator, modifier = Modifier.padding(start = 64.dp))
                SettingRow("Mises à jour", "Version ${BuildConfig.VERSION_NAME}", Icons.Default.SystemUpdate, c.category(Category.ACTIVITY)) {
                    nav.push(Route.Sub(Page.UPDATES))
                }
                HorizontalDivider(color = c.separator, modifier = Modifier.padding(start = 64.dp))
                SettingRow("À propos et confidentialité", null, Icons.Default.Info, c.textSecondary) { nav.push(Route.Sub(Page.ABOUT)) }
            }
        }
    }
}

@Composable
fun SubScreen(page: Page, padding: PaddingValues) {
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            when (page) {
                Page.PROFILE -> ProfilePage()
                Page.HEALTH_CONNECT -> HealthConnectPage()
                Page.WITHINGS -> WithingsPage()
                Page.DATA -> DataPage()
                Page.BACKUP -> BackupPage()
                Page.APPEARANCE -> AppearancePage()
                Page.TODAY_LAYOUT -> TodayLayoutPage()
                Page.UPDATES -> UpdatesPage()
                Page.ABOUT -> AboutPage()
            }
        }
    }
}

// ====================================================================== Health Connect

@Composable
private fun HealthConnectPage() {
    val c = Palette.colors
    val app = LocalApp.current
    val context = LocalContext.current
    val request = LocalHcRequest.current
    val scope = rememberCoroutineScope()
    // Relu à chaque retour dans l'appli (les autorisations se changent dans Health Connect)
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResume { refresh++ }
    val status = remember(refresh) { app.hc.status() }
    val summary by load(refresh) { hc.permissionSummary() }
    val history by load(refresh) { hc.historyGranted() }
    val background by load(refresh) { hc.backgroundGranted() }
    var backgroundSync by remember { mutableStateOf(app.prefs.backgroundSync) }
    val apps by load(refresh) { hc.connectedApps() }
    var showTypes by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(app.prefs.hcEnabled) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MvCard {
            Text("Health Connect", style = MaterialTheme.typography.titleLarge, color = c.text)
            Text(
                "Le carnet de santé d'Android, intégré au système (sans Google). Les applis y écrivent leurs mesures ; Moni-vie les lit avec votre accord, sans jamais rien modifier.",
                style = MaterialTheme.typography.bodyMedium, color = c.textSecondary,
            )
            Spacer(Modifier.height(10.dp))
            when (status) {
                HealthConnect.Status.AVAILABLE -> StatusLine(true, "Disponible sur ce téléphone")
                HealthConnect.Status.UPDATE_REQUIRED -> StatusLine(false, "Health Connect doit être mis à jour")
                HealthConnect.Status.UNAVAILABLE -> StatusLine(false, "Non disponible (Android 14 ou plus requis)")
            }
        }
        if (status != HealthConnect.Status.AVAILABLE) return@Column

        MvCard {
            val s = summary ?: emptyList()
            val granted = s.count { it.second }
            Text("Accès de Moni-vie", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text("$granted sur ${s.size} types de données autorisés", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            if (s.isNotEmpty()) LinearProgressIndicator({ granted / s.size.toFloat() }, Modifier.fillMaxWidth().padding(vertical = 10.dp), color = c.accent, trackColor = c.field)
            StatusLine(history == true, if (history == true) "Historique complet autorisé" else "Historique : 30 derniers jours seulement")
            if (app.hc.backgroundAvailable()) StatusLine(background == true, if (background == true) "Lecture appli fermée autorisée" else "Lecture appli fermée : à autoriser")
            Spacer(Modifier.height(10.dp))
            if (s.isEmpty() || granted < s.size || history != true || (app.hc.backgroundAvailable() && background != true)) Button(
                onClick = { scope.launch { request(app.hc.wantedPermissions()) } },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
            ) { Text(if (granted == 0) "Autoriser l'accès" else "Tout autoriser") }
            OutlinedButton(onClick = { if (!app.hc.open(HealthConnect.Screen.MY_PERMISSIONS)) toast(context, "Écran indisponible") }, modifier = Modifier.fillMaxWidth()) {
                Text("Gérer les accès de Moni-vie", color = c.text)
            }
            TextButton(onClick = { showTypes = !showTypes }) { Text(if (showTypes) "Masquer le détail" else "Voir le détail par type", color = c.accent) }
            if (showTypes) s.forEach { (label, ok) -> StatusLine(ok, label) }
            HorizontalDivider(color = c.separator, modifier = Modifier.padding(vertical = 8.dp))
            ToggleRow("Lire Health Connect", enabled, "Désactivé : Moni-vie garde les données déjà lues mais n'en lit plus") {
                enabled = it; app.prefs.hcEnabled = it
            }
            ToggleRow("Synchroniser toutes les 6 h, appli fermée", backgroundSync,
                "Les mesures de la montre et de Withings arrivent sans ouvrir Moni-vie (Health Connect : il faut la « lecture appli fermée » ci-dessus)") {
                backgroundSync = it; app.prefs.backgroundSync = it
            }
        }

        MvCard {
            Text("Applis connectées", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text("Applis installées qui utilisent Health Connect. Touchez-en une pour gérer ce qu'elle peut lire et écrire.",
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            Spacer(Modifier.height(6.dp))
            val list = apps
            if (list == null) CircularProgressIndicator(color = c.accent, modifier = Modifier.padding(8.dp))
            else if (list.isEmpty()) Text("Aucune appli ne demande l'accès pour l'instant.", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            list?.forEach { a ->
                Row(
                    Modifier.fillMaxWidth().clickableRow {
                        if (!app.hc.open(HealthConnect.Screen.APP_PERMISSIONS, a.packageName)) app.hc.open(HealthConnect.Screen.APP_INFO, a.packageName)
                    }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val bmp = remember(a.packageName) { a.icon?.let { runCatching { it.toBitmap(96, 96).asImageBitmap() }.getOrNull() } }
                    if (bmp != null) Image(bmp, null, Modifier.size(36.dp)) else Spacer(Modifier.size(36.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.label, style = MaterialTheme.typography.bodyLarge, color = c.text)
                        Text("${a.granted} sur ${a.requested} autorisations accordées", style = MaterialTheme.typography.bodySmall,
                            color = if (a.granted == 0) c.bad else c.textSecondary)
                    }
                }
            }
            if (!app.hc.isInstalled(HealthConnect.WITHINGS_PACKAGE)) {
                Text("L'appli Withings n'est pas installée. Avec elle, activez « Health Connect » dans ses applis connectées pour que vos pesées y arrivent.",
                    style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 6.dp))
            }
        }

        MvCard {
            Text("Raccourcis", style = MaterialTheme.typography.titleMedium, color = c.text)
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { if (!app.hc.open(HealthConnect.Screen.HOME)) toast(context, "Écran indisponible") }, modifier = Modifier.fillMaxWidth()) {
                Text("Ouvrir Health Connect", color = c.text)
            }
            OutlinedButton(onClick = { if (!app.hc.open(HealthConnect.Screen.DATA)) toast(context, "Écran indisponible") }, modifier = Modifier.fillMaxWidth()) {
                Text("Données et priorité des applis", color = c.text)
            }
            Text("Dans « Données », Health Connect laisse choisir quelle appli compte en premier quand plusieurs enregistrent la même chose (pas, sommeil…).",
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun StatusLine(ok: Boolean, text: String) {
    val c = Palette.colors
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        Icon(if (ok) Icons.Default.CheckCircle else Icons.Default.Cancel, null, tint = if (ok) c.good else c.textSecondary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.text)
    }
}

// ====================================================================== Withings

@Composable
private fun WithingsPage() {
    val c = Palette.colors
    val app = LocalApp.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = app.prefs
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResume { refresh++ }
    val connected = remember(refresh) { p.withingsConnected }
    var clientId by remember { mutableStateOf(p.withingsClientId) }
    var secret by remember { mutableStateOf(p.withingsSecret) }
    var redirect by remember { mutableStateOf(p.withingsRedirect) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    val sync by app.repo.sync.collectAsState()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MvCard {
            Text("Withings", style = MaterialTheme.typography.titleLarge, color = c.text)
            Text(
                if (connected) "Moni-vie lit directement votre compte Withings : toutes les mesures de vos appareils, sommeil compris."
                else "Balance, montre, tensiomètre, Sleep Analyzer… Deux façons de les relier à Moni-vie :",
                style = MaterialTheme.typography.bodyMedium, color = c.textSecondary,
            )
            Spacer(Modifier.height(8.dp))
            StatusLine(connected, if (connected) "Compte connecté" else "Non connecté")
        }
        if (connected) {
            MvCard {
                Text(if (sync.running) "Synchronisation en cours… La première fois, Moni-vie relit jusqu'à 5 ans d'historique : cela peut prendre une minute."
                    else syncText(false, sync.last), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                if (sync.running) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp), color = c.accent)
                // Ce qui est arrivé de Withings, et les erreurs éventuelles
                val report = remember(sync.last, sync.running) { p.withingsLastReport }
                if (!sync.running && report != null) report.lines().forEachIndexed { i, line ->
                    Text(line, style = MaterialTheme.typography.bodySmall, color = if (i == 0) c.text else c.bad, modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.height(8.dp))
                Button(onClick = { scope.launch { app.repo.syncNow() } }, enabled = !sync.running, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent)) { Text("Synchroniser maintenant") }
                OutlinedButton(onClick = {
                    p.withingsMeasSince = 0; p.withingsSyncedUntil = null
                    scope.launch { app.repo.syncNow() }
                }, enabled = !sync.running, modifier = Modifier.fillMaxWidth()) { Text("Tout relire depuis Withings", color = c.text) }
                OutlinedButton(onClick = { confirmDisconnect = true }, modifier = Modifier.fillMaxWidth()) { Text("Se déconnecter", color = c.bad) }
            }
        } else {
            WithingsSetup(clientId, { clientId = it }, secret, { secret = it }, redirect, { redirect = it }) {
                p.withingsClientId = clientId; p.withingsSecret = secret; p.withingsRedirect = redirect
                context.startActivity(Intent(context, WithingsLoginActivity::class.java))
            }
        }
    }

    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text("Se déconnecter de Withings ?") },
            text = { Text("Moni-vie ne lira plus votre compte. Les données déjà importées peuvent être gardées ou effacées.") },
            confirmButton = {
                TextButton(onClick = { app.withings.disconnect(keepData = true); app.repo.changed(); confirmDisconnect = false; refresh++ }) { Text("Garder les données") }
            },
            dismissButton = {
                TextButton(onClick = { app.withings.disconnect(keepData = false); app.repo.computeDerived(); app.repo.changed(); confirmDisconnect = false; refresh++ }) {
                    Text("Tout effacer", color = c.bad)
                }
            },
        )
    }
}

@Composable
private fun Step(n: Int, text: String) {
    val c = Palette.colors
    Row(Modifier.padding(vertical = 6.dp)) {
        Text("$n.", style = MaterialTheme.typography.titleMedium, color = c.accent, modifier = Modifier.width(24.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.text)
    }
}

// ====================================================================== Données

@Composable
private fun DataPage() {
    val c = Palette.colors
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val sync by app.repo.sync.collectAsState()
    var order by remember { mutableStateOf(app.prefs.sourceOrder) }
    val counts by load { db.countsBySource() }
    var confirm by remember { mutableStateOf<Boolean?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MvCard {
            Text("Synchronisation", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text(syncText(sync.running, sync.last), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            sync.errors.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = c.bad) }
            Text("Moni-vie se synchronise à chaque ouverture et quand vous tirez l'écran « Aujourd'hui » vers le bas. Rien ne tourne en arrière-plan.",
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(8.dp))
            Button(onClick = { scope.launch { app.repo.syncNow() } }, enabled = !sync.running, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent)) { Text("Synchroniser maintenant") }
        }
        MvCard {
            Text("Priorité des sources", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text("Quand plusieurs sources donnent la même mesure le même jour, celle du haut l'emporte.",
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            order.forEachIndexed { i, s ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("${i + 1}. ${Sources.label(s)}", style = MaterialTheme.typography.bodyLarge, color = c.text, modifier = Modifier.weight(1f))
                    val span = counts?.get(s)
                    Text(when {
                        span == null || span.days == 0 -> "aucune donnée"
                        else -> "${span.days} jour${if (span.days > 1) "s" else ""}" + (span.first?.let { "\ndepuis " + Fmt.month(it) } ?: "")
                    }, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, textAlign = androidx.compose.ui.text.style.TextAlign.End)
                    IconButton(onClick = { order = order.swap(i, i - 1); app.prefs.sourceOrder = order; app.repo.computeDerived(); app.repo.changed() }, enabled = i > 0) {
                        Icon(Icons.Default.ArrowUpward, "Monter", tint = if (i > 0) c.text else c.separator)
                    }
                    IconButton(onClick = { order = order.swap(i, i + 1); app.prefs.sourceOrder = order; app.repo.computeDerived(); app.repo.changed() }, enabled = i < order.lastIndex) {
                        Icon(Icons.Default.ArrowDownward, "Descendre", tint = if (i < order.lastIndex) c.text else c.separator)
                    }
                }
            }
        }
        AppleImportCard()
        MvCard {
            Text("Effacer", style = MaterialTheme.typography.titleMedium, color = c.text)
            OutlinedButton(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) { Text("Effacer et tout relire", color = c.text) }
            Text("Les saisies manuelles sont gardées ; tout le reste est relu depuis Health Connect et Withings.",
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { confirm = false }, modifier = Modifier.fillMaxWidth()) { Text("Effacer toutes les données de Moni-vie", color = c.bad) }
            Text("Ne touche ni à Health Connect ni à votre compte Withings.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
    }

    confirm?.let { keepManual ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (keepManual) "Tout relire ?" else "Tout effacer ?") },
            text = { Text(if (keepManual) "Les données importées seront effacées puis relues. Cela peut prendre une minute." else "Toutes les données de Moni-vie, saisies manuelles comprises, seront supprimées de ce téléphone.") },
            confirmButton = {
                TextButton(onClick = {
                    app.repo.resetAll(keepManual)
                    confirm = null
                    if (keepManual) scope.launch { app.repo.syncNow() }
                }) { Text(if (keepManual) "Tout relire" else "Tout effacer", color = c.bad) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun AppleImportCard() {
    val c = Palette.colors
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val state by app.appleImport.state.collectAsState()
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            app.appleImport.import(uri)
            app.repo.computeDerived()
            app.repo.changed()
        }
    }
    MvCard {
        Text("Importer depuis Apple Santé", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text(
            "Apple ne permet pas de lire Santé à distance. Sur l'iPhone : app Santé › photo de profil › « Exporter toutes les données de santé », puis envoyez le fichier export.zip sur ce téléphone et choisissez-le ici. Pas, sommeil, cœur, VFC, SpO₂, poids, entraînements, nutrition… tout l'historique de l'iPhone et de l'Apple Watch est repris.",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary,
        )
        Spacer(Modifier.height(8.dp))
        when (val s = state) {
            is app.monivie.data.AppleHealthImport.State.Running -> {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent, trackColor = c.field)
                Text("Lecture… ${Fmt.num(s.records.toDouble(), 0)} enregistrements", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
            is app.monivie.data.AppleHealthImport.State.Done -> Text(
                "Importé : ${Fmt.num(s.records.toDouble(), 0)} enregistrements, ${s.days} jours" +
                    (if (s.from != null && s.to != null) " (du ${Fmt.date(s.from)} au ${Fmt.date(s.to)})" else "") + ".",
                style = MaterialTheme.typography.bodySmall, color = c.good,
            )
            is app.monivie.data.AppleHealthImport.State.Error -> Text("Échec : ${s.message}", style = MaterialTheme.typography.bodySmall, color = c.bad)
            else -> Unit
        }
        OutlinedButton(
            onClick = { picker.launch(arrayOf("application/zip", "application/x-zip-compressed", "text/xml", "application/xml", "application/octet-stream")) },
            enabled = state !is app.monivie.data.AppleHealthImport.State.Running,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Choisir le fichier export.zip", color = c.text) }
        Text("Un nouvel import remplace le précédent. Les données Apple passent après Withings et Health Connect (modifiable ci-dessus).",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
    }
}

private fun <T> List<T>.swap(a: Int, b: Int): List<T> {
    if (a !in indices || b !in indices) return this
    val m = toMutableList(); val t = m[a]; m[a] = m[b]; m[b] = t; return m
}

// ====================================================================== Profil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfilePage() {
    val c = Palette.colors
    val app = LocalApp.current
    val p = app.prefs
    var name by remember { mutableStateOf(p.name) }
    var birth by remember { mutableStateOf(p.birthDate) }
    var height by remember { mutableStateOf(if (p.heightCm > 0) Fmt.num(p.heightCm, 0) else "") }
    var sex by remember { mutableStateOf(p.sex) }
    var doctor by remember { mutableStateOf(p.doctor) }
    var pick by remember { mutableStateOf(false) }

    fun saveHeight(text: String) {
        height = text
        val v = parseNumber(text)
        if (v != null && v in 100.0..250.0) { p.heightCm = v; p.heightManual = true; app.repo.recomputeInBackground() }
        else if (text.isBlank()) { p.heightManual = false }
    }

    MvCard {
        Text("Sert à l'IMC, au calcul du métabolisme de base et des calories dépensées, et à l'en-tête du rapport médecin. Reste sur ce téléphone.", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(name, { name = it; p.name = it }, label = { Text("Nom et prénom") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { pick = true }, modifier = Modifier.fillMaxWidth()) {
            Text(birth?.let { "Né(e) le ${Fmt.dayYear(it)}" } ?: "Date de naissance", color = c.text)
        }
        Spacer(Modifier.height(8.dp))
        Text("Sexe", style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
        Chips(listOf("", "F", "H"), sex, { when (it) { "F" -> "Femme"; "H" -> "Homme"; else -> "Non précisé" } }, { sex = it; p.sex = it; app.repo.recomputeInBackground() })
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(height, { saveHeight(it) }, label = { Text("Taille (cm)") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
            supportingText = { Text(if (p.heightManual) "Saisie à la main" else "Vide : reprise de Withings ou Health Connect") })
        OutlinedTextField(doctor, { doctor = it; p.doctor = it }, label = { Text("Médecin traitant (facultatif)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    }

    if (pick) {
        val state = rememberDatePickerState(initialSelectedDateMillis = (birth ?: LocalDate.of(1990, 1, 1)).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pick = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { birth = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate(); p.birthDate = birth; app.repo.recomputeInBackground() }
                    pick = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pick = false }) { Text("Annuler") } },
        ) { DatePicker(state) }
    }
}

// ====================================================================== Apparence, mises à jour, à propos

@Composable
private fun AppearancePage() {
    val c = Palette.colors
    val app = LocalApp.current
    val theme by app.prefs.theme.collectAsState()
    MvCard {
        Text("Thème", style = MaterialTheme.typography.titleMedium, color = c.text)
        Spacer(Modifier.height(8.dp))
        Chips(listOf(0, 1, 2), theme, { listOf("Système", "Clair", "Sombre")[it] }, { app.prefs.setTheme(it) })
    }
}

@Composable
private fun UpdatesPage() {
    val c = Palette.colors
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val state by app.updater.state.collectAsState()
    var auto by remember { mutableStateOf(app.prefs.autoCheckUpdates) }
    MvCard {
        Text("Moni-vie ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium, color = c.text)
        if (!app.updater.enabled) {
            Text("Les mises à jour automatiques ne sont pas activées dans cette version.", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            return@MvCard
        }
        Spacer(Modifier.height(8.dp))
        when (val s = state) {
            Updater.State.Idle -> Text("Pas encore vérifié", color = c.textSecondary)
            Updater.State.Checking -> Text("Vérification…", color = c.textSecondary)
            Updater.State.UpToDate -> Text("Moni-vie est à jour", color = c.good)
            is Updater.State.Available -> {
                Text("Version ${s.release.version} disponible", color = c.text, style = MaterialTheme.typography.titleMedium)
                if (s.release.notes.isNotBlank()) Text(s.release.notes, color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
                s.note?.let { Text(it, color = c.bad, style = MaterialTheme.typography.bodySmall) }
                Button(onClick = { scope.launch { app.updater.downloadAndInstall(s.release) } }, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent)) { Text("Installer") }
            }
            is Updater.State.Downloading -> LinearProgressIndicator({ s.progress }, Modifier.fillMaxWidth(), color = c.accent)
            Updater.State.Installing -> Text("Installation…", color = c.textSecondary)
            is Updater.State.Error -> Text("Erreur : ${s.message}", color = c.bad)
        }
        TextButton(onClick = { scope.launch { app.updater.check() } }) { Text("Vérifier maintenant", color = c.accent) }
        ToggleRow("Vérifier au démarrage", auto) { auto = it; app.prefs.autoCheckUpdates = it }
    }
}

@Composable
fun AboutPage() {
    val c = Palette.colors
    MvCard {
        Text("Moni-vie ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleLarge, color = c.text)
        Spacer(Modifier.height(8.dp))
        Text("Confidentialité", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text(
            "• Vos données de santé restent sur ce téléphone, dans le stockage privé de Moni-vie (exclu des sauvegardes d'Android). Réglages › Sauvegarde permet d'en garder une copie chiffrée par votre mot de passe, là où vous le choisissez.\n" +
                "• Health Connect : lecture seule, uniquement les types que vous autorisez.\n" +
                "• Withings : échanges directs entre ce téléphone et Withings, avec votre propre accès développeur.\n" +
                "• Aucun compte Moni-vie, aucune publicité, aucune statistique d'usage.\n" +
                "• Les rapports et exports ne quittent le téléphone que si vous les partagez ; les copies temporaires sont effacées au bout d'une heure.",
            style = MaterialTheme.typography.bodyMedium, color = c.textSecondary,
        )
        Spacer(Modifier.height(12.dp))
        Text("Avertissement", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text("Moni-vie n'est pas un dispositif médical. Les scores sont des estimations ; parlez à un médecin de toute valeur qui vous inquiète.",
            style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
    }
}

// ====================================================================== Outils

@Composable
fun LifecycleResume(block: () -> Unit) {
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) block() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
}

private fun Modifier.clickableRow(onClick: () -> Unit) = this.clickable(onClick = onClick)

fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

fun openUrl(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

fun copy(context: Context, text: String) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Moni-vie", text))
    toast(context, "Copié")
}

/** Nettoie un code collé : espaces, retours à la ligne, guillemets. */
private fun cleanCode(t: String) = t.filterNot { it.isWhitespace() || it == '"' || it == '\'' }

/** Les identifiants Withings font 64 caractères hexadécimaux. */
private fun looksLikeWithingsCode(t: String) = t.length == 64 && t.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

/**
 * Mise en place de Withings pour quelqu'un qui n'y connaît rien : d'abord le chemin sans réglage
 * (Health Connect), puis la connexion complète, champ par champ, avec boutons « Coller ».
 */
@Composable
private fun WithingsSetup(
    clientId: String, onClientId: (String) -> Unit,
    secret: String, onSecret: (String) -> Unit,
    redirect: String, onRedirect: (String) -> Unit,
    onConnect: () -> Unit,
) {
    val app = LocalApp.current
    val c = Palette.colors
    val context = LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var expanded by remember { mutableStateOf(clientId.isNotBlank()) }
    var advanced by remember { mutableStateOf(redirect != Prefs.DEFAULT_REDIRECT) }
    fun paste(): String = cleanCode(clipboard.getText()?.text.orEmpty())

    // 1. Le plus simple
    MvCard {
        Text("Le plus simple : via Health Connect", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text("Aucun réglage dans Moni-vie. Dans l'appli Withings, activez le partage avec Health Connect et autorisez le poids, " +
            "la composition corporelle, la tension et les pas. Moni-vie les récupère ensuite tout seul.",
            style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, modifier = Modifier.padding(top = 4.dp))
        Text("Limite : le score de sommeil, la VFC de la nuit et l'index d'apnées (Sleep Analyzer) ne passent pas par Health Connect.",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 6.dp))
        if (app.hc.isInstalled(HealthConnect.WITHINGS_PACKAGE)) {
            OutlinedButton(onClick = {
                context.packageManager.getLaunchIntentForPackage(HealthConnect.WITHINGS_PACKAGE)?.let { context.startActivity(it) }
            }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Ouvrir l'appli Withings", color = c.text) }
        }
    }

    // 2. La connexion complète
    MvCard(onClick = if (expanded) null else ({ expanded = true })) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Tout récupérer : connexion directe", style = MaterialTheme.typography.titleMedium, color = c.text)
                Text("Tout l'historique et toutes les mesures, sommeil compris. Environ 5 minutes, une seule fois, gratuit.",
                    style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, modifier = Modifier.padding(top = 4.dp))
            }
            if (!expanded) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.textSecondary)
        }
        if (!expanded) return@MvCard
        Text("Withings demande de créer un petit « accès développeur » à votre nom : c'est lui qui autorise Moni-vie à lire votre compte, sans passer par un serveur tiers.",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 8.dp))

        Spacer(Modifier.height(8.dp))
        Step(1, "Ouvrez le site Withings et connectez-vous avec votre compte habituel (Apple ou Google fonctionnent aussi).")
        OutlinedButton(onClick = { openUrl(context, "https://developer.withings.com/dashboard/") }, modifier = Modifier.fillMaxWidth()) {
            Text("Ouvrir le site Withings", color = c.text)
        }

        Step(2, "Créez une application (« Create an application ») et remplissez :")
        FieldHint("Type", "cochez seulement « Public API integration »")
        FieldHint("Nom", "ce que vous voulez, par exemple Moni-vie")
        FieldHint("Callback / Redirect URL", "collez l'adresse ci-dessous")
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 28.dp)) {
            Text(redirect, style = MaterialTheme.typography.bodyMedium, color = c.accent, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { copy(context, redirect) }) { Text("Copier", color = c.text) }
        }
        FieldHint("Tout le reste", "n'importe quoi : https://example.com pour les adresses")

        Step(3, "Withings affiche alors un Client ID et un Client Secret. Copiez chacun, revenez ici et appuyez sur « Coller » :")
        CodeField("Client ID", clientId, onClientId) { paste() }
        Spacer(Modifier.height(6.dp))
        CodeField("Client Secret", secret, onSecret, hidden = true) { paste() }
        if (clientId.isNotBlank() && clientId == secret) {
            Text("Le Client ID et le Client Secret sont identiques : l'un des deux a été mal collé.", style = MaterialTheme.typography.bodySmall, color = c.bad)
        }

        Step(4, "Connectez-vous à Withings et acceptez le partage. C'est fini : vos mesures arrivent toutes seules.")
        Button(
            onClick = onConnect,
            enabled = clientId.isNotBlank() && secret.isNotBlank() && clientId != secret && redirect.startsWith("https://"),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
        ) { Text("Se connecter à Withings") }
        Text("L'identifiant, le secret et la connexion restent sur ce téléphone.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary,
            modifier = Modifier.padding(top = 6.dp))

        TextButton(onClick = { advanced = !advanced }) {
            Text(if (advanced) "Masquer les options avancées" else "Options avancées", color = c.textSecondary)
        }
        if (advanced) {
            OutlinedTextField(redirect, { onRedirect(it.trim()) }, label = { Text("Adresse de retour (Callback URL)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("Doit être exactement celle déclarée chez Withings.") })
            if (redirect != Prefs.DEFAULT_REDIRECT) TextButton(onClick = { onRedirect(Prefs.DEFAULT_REDIRECT) }) { Text("Remettre l'adresse par défaut", color = c.accent) }
        }
    }
}

@Composable
private fun FieldHint(field: String, what: String) {
    val c = Palette.colors
    Text(buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = c.text)) { append("• $field : ") }
        withStyle(SpanStyle(color = c.textSecondary)) { append(what) }
    }, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 28.dp, top = 2.dp))
}

/** Champ pour un code Withings, avec « Coller » et un contrôle de forme. */
@Composable
private fun CodeField(label: String, value: String, onValue: (String) -> Unit, hidden: Boolean = false, paste: () -> String) {
    val c = Palette.colors
    OutlinedTextField(
        value, { onValue(cleanCode(it)) }, label = { Text(label) }, singleLine = true,
        visualTransformation = if (hidden) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        trailingIcon = { TextButton(onClick = { paste().takeIf { it.isNotEmpty() }?.let(onValue) }) { Text("Coller", color = c.accent) } },
        isError = value.isNotEmpty() && !looksLikeWithingsCode(value),
        supportingText = {
            when {
                value.isEmpty() -> {}
                looksLikeWithingsCode(value) -> Text("Bon format", color = c.good)
                else -> Text("Un code Withings fait 64 caractères (ici ${value.length}) : vérifiez qu'il est complet.")
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Choix des blocs de l'écran Aujourd'hui : afficher ou masquer, ordre, mesures de chaque bloc. */
@Composable
private fun TodayLayoutPage() {
    val app = LocalApp.current
    val c = Palette.colors
    val p = app.prefs
    var order by remember { mutableStateOf(TodaySection.ordered(p.todayOrder)) }
    var hidden by remember { mutableStateOf(p.todayHidden) }
    var hiddenMetrics by remember { mutableStateOf(p.hiddenMetrics) }
    var open by remember { mutableStateOf<TodaySection?>(null) }
    // Glisser-déposer : bloc saisi, décalage du doigt, hauteur de chaque bloc
    var dragging by remember { mutableStateOf<TodaySection?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val heights = remember { mutableStateMapOf<TodaySection, Int>() }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    var essentials by remember { mutableStateOf(p.todayEssentials) }
    fun save() { p.todayOrder = order.map { it.key }; p.todayHidden = hidden; p.hiddenMetrics = hiddenMetrics; p.todayEssentials = essentials; app.repo.changed() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Choisissez les blocs de l'écran Aujourd'hui. Pour changer l'ordre, maintenez la poignée ≡ et faites glisser le bloc. " +
            "Touchez un bloc pour choisir ses mesures. " +
            "Un bloc sans donnée ne s'affiche pas, même coché.",
            style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, modifier = Modifier.padding(horizontal = 4.dp))
        MvCard {
            order.forEachIndexed { i, sec -> androidx.compose.runtime.key(sec) {
                val visible = sec.key !in hidden
                val metrics = if (sec == TodaySection.ESSENTIALS) ESSENTIAL_CHOICES else sec.category?.let { CARD_METRICS[it] }.orEmpty()
                val lifted = dragging == sec
                Column(Modifier
                    .onGloballyPositioned { heights[sec] = it.size.height }
                    .zIndex(if (lifted) 1f else 0f)
                    .graphicsLayer { translationY = if (lifted) dragOffset else 0f; shadowElevation = if (lifted) 12f else 0f; shape = RoundedCornerShape(12.dp); clip = lifted }
                    .background(if (lifted) c.card else androidx.compose.ui.graphics.Color.Transparent)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Switch(visible, { on -> hidden = if (on) hidden - sec.key else hidden + sec.key; save() },
                        colors = SwitchDefaults.colors(checkedTrackColor = c.accent))
                    Column(Modifier.weight(1f).padding(start = 12.dp)
                        .clickable(enabled = metrics.isNotEmpty()) { open = if (open == sec) null else sec }) {
                        Text(sec.title, style = MaterialTheme.typography.bodyLarge, color = if (visible) c.text else c.textSecondary)
                        if (metrics.isNotEmpty()) {
                            val shown = if (sec == TodaySection.ESSENTIALS) essentials.size else metrics.count { it.key !in hiddenMetrics }
                            Text(if (open == sec) "Masquer le détail" else "$shown mesure${if (shown > 1) "s" else ""} sur ${metrics.size} · modifier",
                                style = MaterialTheme.typography.bodySmall, color = c.accent)
                        }
                    }
                    // Poignée : on la tient et on glisse ; le bloc change de place dès qu'il dépasse la moitié du voisin
                    Icon(Icons.Default.DragHandle, "Déplacer « ${sec.title} »", tint = c.textSecondary,
                        modifier = Modifier.size(48.dp).padding(12.dp).pointerInput(sec) {
                            detectDragGestures(
                                onDragStart = { dragging = sec; dragOffset = 0f; open = null; haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) },
                                onDragEnd = { dragging = null; dragOffset = 0f; save() },
                                onDragCancel = { dragging = null; dragOffset = 0f; save() },
                            ) { change, amount ->
                                change.consume()
                                dragOffset += amount.y
                                val idx = order.indexOf(sec)
                                if (dragOffset > 0 && idx < order.lastIndex) {
                                    val h = heights[order[idx + 1]] ?: 0
                                    if (dragOffset > h / 2f) { order = order.swap(idx, idx + 1); dragOffset -= h; haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) }
                                } else if (dragOffset < 0 && idx > 0) {
                                    val h = heights[order[idx - 1]] ?: 0
                                    if (-dragOffset > h / 2f) { order = order.swap(idx, idx - 1); dragOffset += h; haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) }
                                }
                            }
                        })
                }
                if (open == sec) Column(Modifier.padding(start = 56.dp, bottom = 8.dp)) {
                    metrics.forEach { m ->
                        val ess = sec == TodaySection.ESSENTIALS
                        val on = if (ess) m.key in essentials else m.key !in hiddenMetrics
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()
                            .clickable {
                                if (ess) essentials = if (on) essentials - m.key else essentials + m.key
                                else hiddenMetrics = if (on) hiddenMetrics + m.key else hiddenMetrics - m.key
                                save()
                            }) {
                            Checkbox(on, null, colors = CheckboxDefaults.colors(checkedColor = c.accent))
                            Text(m.label, style = MaterialTheme.typography.bodyMedium, color = c.text)
                        }
                    }
                }
                if (i < order.lastIndex) HorizontalDivider(color = c.separator)
                }
            } }
        }
        OutlinedButton(onClick = {
            p.resetTodayLayout(); order = TodaySection.ordered(emptyList()); hidden = emptySet(); hiddenMetrics = emptySet(); essentials = p.todayEssentials; open = null; app.repo.changed()
        }, modifier = Modifier.fillMaxWidth()) { Text("Revenir à l'affichage par défaut", color = c.text) }
    }
}
