package app.monivie.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.monivie.MonivieApp
import java.util.concurrent.TimeUnit

/**
 * Synchro (toutes les 6 h, si elle est activée) et sauvegarde automatique du jour, même si Moni-vie reste fermée : vérifiée toutes les 6 heures et vers
 * 23 h 50, écrite si celle d'aujourd'hui manque, réécrite si les données ont changé (sinon rien). Elle ne lit que la base du
 * téléphone : aucune synchro Withings ou Health Connect en arrière-plan.
 */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Freshness.armEvening(applicationContext, EveningReceiver::class.java)
        val app = applicationContext as MonivieApp
        // Synchro appli fermée (Withings, et Health Connect si Android l'autorise), puis sauvegarde si besoin
        if (app.prefs.backgroundSync && !tags.contains("soir")) runCatching { app.repo.syncNow(background = true) }
        runCatching { app.backup.autoIfDue() }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("sauvegarde-auto", ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<BackupWorker>(6, TimeUnit.HOURS).build())
            Freshness.armEvening(context, EveningReceiver::class.java)
        }
    }
}

/** Réveil vers 23 h 50 : dernière vérification de la journée. */
class EveningReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: android.content.Intent) {
        val req = androidx.work.OneTimeWorkRequestBuilder<BackupWorker>().addTag("soir")
        if (android.os.Build.VERSION.SDK_INT >= 31) req.setExpedited(androidx.work.OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        WorkManager.getInstance(context).enqueueUniqueWork("sauvegarde-soir", androidx.work.ExistingWorkPolicy.REPLACE, req.build())
    }
}
