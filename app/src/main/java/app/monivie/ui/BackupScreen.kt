package app.monivie.ui

import app.monivie.data.Freshness
import app.monivie.data.EveningReceiver
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.monivie.data.BackupCrypto
import app.monivie.data.BackupException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Appli Android de Proton Drive. */
private const val PROTON_DRIVE = "me.proton.android.drive"

/** « il y a 3 h », « hier à 14:05 », « le 2 décembre ». */
fun backupAgo(ms: Long, now: Long = System.currentTimeMillis()): String {
    val min = (now - ms) / 60_000
    val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    return when {
        min < 1 -> "à l'instant"
        min < 60 -> "il y a $min min"
        min < 24 * 60 -> "il y a ${min / 60} h"
        min < 48 * 60 -> "hier à " + t.format(DateTimeFormatter.ofPattern("HH:mm"))
        else -> "le " + t.format(DateTimeFormatter.ofPattern("d MMMM", Locale.FRENCH))
    }
}

@Composable
fun BackupPage() {
    val c = Palette.colors
    val app = LocalApp.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val b = app.backup
    val state by b.state.collectAsState()
    var hasPw by remember { mutableStateOf(b.hasPassword) }
    var editPw by remember { mutableStateOf(!b.hasPassword) }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var folderName by remember { mutableStateOf(app.prefs.backupFolderName) }
    var auto by remember { mutableStateOf(app.prefs.backupAuto) }
    var busy by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = runCatching {
            val doc = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
            context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: "Dossier choisi"
        runCatching { b.setFolder(uri, name); folderName = name }.onFailure { note = "Ce dossier ne peut pas être gardé : choisissez-en un autre." }
        if (b.hasPassword) scope.launch { busy = "Sauvegarde…"; b.runNow(); busy = null }
    }

    // ---------------------------------------------------------------- Pourquoi
    MvCard {
        Text("Vos données ne sont que sur ce téléphone", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text("Health Connect et Moni-vie gardent tout sur le téléphone, sans cloud. S'il est perdu, cassé ou réinitialisé, l'historique disparaît. " +
            "Une sauvegarde est un seul fichier, chiffré par votre mot de passe : personne d'autre ne peut le lire, même là où il est rangé.",
            style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
        Spacer(Modifier.height(6.dp))
        Text(when {
            state.running -> "Sauvegarde en cours…"
            state.last > 0 -> "Dernière sauvegarde : ${backupAgo(state.last)}" + (state.where.takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: "")
            else -> "Aucune sauvegarde pour l'instant."
        }, style = MaterialTheme.typography.bodyMedium, color = if (state.last > 0) c.good else c.bad)
        if (state.error.isNotEmpty()) Text(state.error, style = MaterialTheme.typography.bodySmall, color = c.bad)
    }

    // ---------------------------------------------------------------- 1. Mot de passe
    MvCard {
        Text("1. Mot de passe", style = MaterialTheme.typography.titleMedium, color = c.text)
        if (!editPw) {
            Text("Défini. Il sera demandé pour restaurer une sauvegarde.", style = MaterialTheme.typography.bodyMedium, color = c.good)
            TextButton(onClick = { editPw = true; pw = ""; pw2 = "" }) { Text("Changer le mot de passe", color = c.accent) }
        } else {
            Text("Notez-le dans votre gestionnaire de mots de passe (Proton Pass…) : sans lui, une sauvegarde ne peut pas être ouverte, et personne ne peut le retrouver.",
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(pw, { pw = it }, label = { Text("Mot de passe (8 caractères ou plus)") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(pw2, { pw2 = it }, label = { Text("Le même, une seconde fois") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                isError = pw2.isNotEmpty() && pw2 != pw, modifier = Modifier.fillMaxWidth(),
                supportingText = { if (pw2.isNotEmpty() && pw2 != pw) Text("Les deux ne sont pas identiques") })
            Button(onClick = { b.setPassword(pw); hasPw = true; editPw = false; pw = ""; pw2 = "" },
                enabled = pw.length >= BackupCrypto.MIN_PASSWORD && pw == pw2, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent)) { Text("Enregistrer le mot de passe") }
            if (hasPw) TextButton(onClick = { editPw = false }) { Text("Annuler", color = c.textSecondary) }
        }
    }

    // ---------------------------------------------------------------- 2. Proton Drive
    val protonInstalled = remember { runCatching { context.packageManager.getPackageInfo(PROTON_DRIVE, 0) }.isSuccess }
    fun send(toProton: Boolean) {
        scope.launch {
            busy = "Préparation de la sauvegarde…"
            try {
                val f = b.buildForSharing()
                if (toProton) {
                    val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("application/octet-stream")
                        .putExtra(android.content.Intent.EXTRA_STREAM, uriFor(context, f))
                        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION).setPackage(PROTON_DRIVE)
                    context.startActivity(i)
                } else share(context, f, "application/octet-stream")
            } catch (t: android.content.ActivityNotFoundException) {
                note = "Proton Drive n'accepte pas l'envoi : utilisez « Autre appli… » et choisissez-le dans la liste."
            } catch (t: Throwable) { note = (t as? BackupException)?.message ?: "Sauvegarde impossible : ${t.message}" }
            busy = null
        }
    }
    MvCard {
        Text("2. Envoyer vers Proton Drive", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text(if (protonInstalled) "Crée une sauvegarde et l'ouvre directement dans Proton Drive : choisissez le dossier, puis « Envoyer »."
            else "L'appli Proton Drive n'est pas installée sur ce téléphone. Installez-la (et connectez-vous) pour y envoyer vos sauvegardes en un geste ; en attendant, « Autre appli… » permet l'e-mail, une clé USB, un autre cloud…",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(8.dp))
        val ready = hasPw && !editPw && busy == null
        if (protonInstalled) Button(onClick = { send(true) }, enabled = ready, modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent)) { Text("Sauvegarder dans Proton Drive") }
        OutlinedButton(onClick = { send(false) }, enabled = ready, modifier = Modifier.fillMaxWidth()) { Text("Autre appli…", color = c.text) }
        if (!hasPw || editPw) Text("Définissez d'abord le mot de passe.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
    }

    // ---------------------------------------------------------------- 3. Automatique
    MvCard {
        Text("3. Sauvegarde automatique", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text("Comment ça marche :\n" +
            "• Un fichier par jour, chiffré avec votre mot de passe, rangé dans le dossier choisi par année, mois et semaine (2026 › 12 - Décembre › Semaine 49…), et envoyé au NAS s'il est réglé.\n" +
            "• Toutes les 6 heures, même Moni-vie fermée, l'appli récupère les nouvelles mesures (montre, balance Withings) puis regarde si quelque chose a changé. Si oui, le fichier du jour est remplacé par une version à jour ; sinon, rien n'est écrit (pas de batterie gaspillée).\n" +
            "• Le fichier du jour est toujours créé, même sans nouvelle mesure.\n" +
            "• Chaque fichier contient tout l'historique, et chaque mesure garde sa date : une nuit enregistrée par la montre compte pour la bonne nuit, et un jour sans sauvegarde (téléphone éteint) ne fait rien perdre.\n" +
            "• Les 7 derniers fichiers sont gardés, les plus anciens effacés.",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(10.dp))
        Text("Dossier", style = MaterialTheme.typography.labelLarge, color = c.text)
        Text(if (folderName.isEmpty()) "Aucun. Choisissez par exemple « Documents », ou une carte SD. Si Proton Drive figure dans la liste des emplacements, choisissez-le : les sauvegardes y iront toutes seules."
            else "Dans « $folderName »", style = MaterialTheme.typography.bodySmall, color = if (folderName.isEmpty()) c.textSecondary else c.text)
        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
            OutlinedButton(onClick = { pickFolder.launch(DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents")) }, enabled = hasPw && !editPw, modifier = Modifier.fillMaxWidth()) {
                Text(if (folderName.isEmpty()) "Choisir un dossier" else "Changer de dossier", color = c.text)
            }
            if (folderName.isNotEmpty()) TextButton(onClick = { b.setFolder(null, ""); folderName = "" }) { Text("Ne plus sauvegarder dans ce dossier", color = c.textSecondary) }
        }
        Spacer(Modifier.height(10.dp))
        WebDavSection(enabled = hasPw && !editPw, onNote = { note = it })
        Spacer(Modifier.height(6.dp))
        ToggleRow("Sauvegarder automatiquement", auto, "Chaque jour, vers le dossier et le NAS réglés") { auto = it; app.prefs.backupAuto = it }
        var evening by remember { mutableStateOf(Freshness.eveningEnabled(app)) }
        ToggleRow("Vérifier aussi vers 23 h 50", evening, "Pour que les mesures du soir soient dans la sauvegarde du jour") {
            evening = it; Freshness.setEvening(app, it, EveningReceiver::class.java)
        }
        Button(onClick = { scope.launch { busy = "Sauvegarde…"; b.runNow(); busy = null } },
            enabled = hasPw && !editPw && b.hasDestination && busy == null && !state.running, modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent)) { Text("Sauvegarder maintenant") }
    }

    // ---------------------------------------------------------------- 4. Restaurer
    RestoreCard(onNote = { note = it }, onRestored = { hasPw = b.hasPassword; editPw = !hasPw })

    busy?.let {
        MvCard {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = c.text)
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent)
        }
    }
    note?.let { n ->
        AlertDialog(onDismissRequest = { note = null }, text = { Text(n) },
            confirmButton = { TextButton(onClick = { note = null }) { Text("OK") } })
    }
}

@Composable
private fun WebDavSection(enabled: Boolean, onNote: (String) -> Unit) {
    val c = Palette.colors
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(app.prefs.webdavUrl.isNotEmpty()) }
    var url by remember { mutableStateOf(app.prefs.webdavUrl) }
    var user by remember { mutableStateOf(app.prefs.webdavUser) }
    var pass by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    val saved = app.prefs.webdavUrl.isNotEmpty()

    Text("NAS (WebDAV)", style = MaterialTheme.typography.labelLarge, color = c.text)
    if (!open) {
        Text("Pour un NAS à la maison (UGREEN, Synology…) ou Nextcloud. Facultatif.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        OutlinedButton(onClick = { open = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text("Configurer un NAS", color = c.text) }
        return
    }
    Text("Sur le NAS : activez WebDAV (UGREEN : Panneau de configuration › Services de fichiers › WebDAV), créez un dossier partagé, par exemple « Sauvegardes ». " +
        "Adresse : http://<adresse IP du NAS>:<port WebDAV>/<dossier>/Moni-vie — par exemple http://192.168.1.20:5005/Sauvegardes/Moni-vie. Le dossier Moni-vie est créé tout seul.",
        style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
    OutlinedTextField(url, { url = it }, label = { Text("Adresse du dossier") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
    OutlinedTextField(user, { user = it }, label = { Text("Utilisateur du NAS") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(pass, { pass = it }, label = { Text(if (saved) "Mot de passe (vide : inchangé)" else "Mot de passe du NAS") }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth())
    Button(onClick = {
        scope.launch {
            testing = true
            val p = pass.ifEmpty { app.backup.savedWebdavPass() }
            val r = withContext(Dispatchers.IO) { runCatching { app.backup.webdav(url, user, p).check() } }
            testing = false
            r.onSuccess {
                app.backup.saveWebdav(url, user, p)
                pass = ""
                onNote("Connexion au NAS réussie : réglage enregistré. Les sauvegardes y iront chaque jour.")
            }.onFailure { onNote((it as? BackupException)?.message ?: "Connexion impossible : ${it.message}") }
        }
    }, enabled = enabled && url.isNotBlank() && !testing, modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent)) { Text(if (testing) "Test…" else "Tester et enregistrer") }
    if (saved) TextButton(onClick = { app.backup.saveWebdav("", "", ""); url = ""; user = ""; pass = ""; open = false }) {
        Text("Retirer le NAS", color = c.textSecondary)
    }
}

@Composable
private fun RestoreCard(onNote: (String) -> Unit, onRestored: () -> Unit) {
    val c = Palette.colors
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var file by remember { mutableStateOf<Uri?>(null) }
    var pw by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) { file = uri; pw = "" } }

    MvCard {
        Text("Restaurer", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text("Sur un nouveau téléphone : installez Moni-vie, puis choisissez une sauvegarde (depuis Proton Drive, téléchargez-la d'abord dans « Téléchargements »). " +
            "Toutes les données et réglages de Moni-vie sont remplacés par ceux de la sauvegarde. L'historique Health Connect de l'ancien téléphone apparaît comme source « Sauvegarde restaurée ».",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { pick.launch(arrayOf("*/*")) }, enabled = !running, modifier = Modifier.fillMaxWidth()) {
            Text("Choisir une sauvegarde…", color = c.text)
        }
    }

    file?.let { uri ->
        AlertDialog(
            onDismissRequest = { if (!running) file = null },
            title = { Text("Restaurer cette sauvegarde ?") },
            text = {
                Column {
                    Text("Les données actuelles de Moni-vie seront remplacées.")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(pw, { pw = it }, label = { Text("Mot de passe de la sauvegarde") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    if (running) LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp), color = c.accent)
                }
            },
            confirmButton = {
                TextButton(enabled = pw.isNotEmpty() && !running, onClick = {
                    scope.launch {
                        running = true
                        val r = runCatching { app.backup.restore(uri, pw) }
                        running = false
                        r.onSuccess {
                            file = null; onRestored()
                            val day = Instant.ofEpochMilli(it.created).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMMM yyyy 'à' HH:mm", Locale.FRENCH))
                            onNote("Sauvegarde du $day restaurée (${it.rows} valeurs). Moni-vie relit maintenant Health Connect et Withings.")
                        }.onFailure { onNote((it as? BackupException)?.message ?: "Restauration impossible : ${it.message}") }
                    }
                }) { Text("Restaurer") }
            },
            dismissButton = { TextButton(enabled = !running, onClick = { file = null }) { Text("Annuler") } },
        )
    }
}
