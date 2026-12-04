package app.monivie

import android.app.Application
import app.monivie.data.Db
import app.monivie.data.HealthConnect
import app.monivie.data.Prefs
import app.monivie.data.Repo
import app.monivie.data.Withings
import app.monivie.net.Http
import app.monivie.report.Report
import app.monivie.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MonivieApp : Application() {

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var prefs: Prefs; private set
    lateinit var db: Db; private set
    lateinit var hc: HealthConnect; private set
    lateinit var withings: Withings; private set
    lateinit var repo: Repo; private set
    lateinit var report: Report; private set
    lateinit var appleImport: app.monivie.data.AppleHealthImport; private set
    lateinit var updater: Updater; private set
    lateinit var backup: app.monivie.data.Backup; private set

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        db = Db(this)
        hc = HealthConnect(this)
        withings = Withings(prefs, db, Http.client)
        repo = Repo(prefs, db, hc, withings, scope)
        report = Report(this, repo, prefs)
        appleImport = app.monivie.data.AppleHealthImport(this, db, prefs) { repo.computeDerived(); repo.changed() }
        updater = Updater(this)
        backup = app.monivie.data.Backup(this, prefs, db, Http.client) { repo.computeDerived(); repo.changed(); repo.syncInBackground() }
        // Sauvegarde automatique (au plus une fois par jour) après chaque synchro terminée
        scope.launch {
            var wasRunning = false
            repo.sync.collect { s -> if (wasRunning && !s.running) backup.autoIfDue(); wasRunning = s.running }
        }
        scope.launch { if (prefs.autoCheckUpdates) updater.check() }
        // Et une vérification toutes les 6 h, même appli fermée, pour qu'aucun jour ne manque
        app.monivie.data.BackupWorker.schedule(this)
    }
}
