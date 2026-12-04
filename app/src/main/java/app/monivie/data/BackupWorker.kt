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
 * Sauvegarde automatique du jour, même si Moni-vie reste fermée : vérifiée toutes les heures et vers
 * 23 h 50, écrite si celle d'aujourd'hui manque, réécrite si les données ont changé (sinon rien). Elle ne lit que la base du
 * téléphone : aucune synchro Withings ou Health Connect en arrière-plan.
 */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Freshness.armEvening(applicationContext, EveningReceiver::class.java)
        runCatching { (applicationContext as MonivieApp).backup.autoIfDue() }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("sauvegarde-auto", ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.HOURS).build())
            Freshness.armEvening(context, EveningReceiver::class.java)
        }
    }
}

/** Réveil vers 23 h 50 : dernière vérification de la journée. */
class EveningReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: android.content.Intent) {
        val req = androidx.work.OneTimeWorkRequestBuilder<BackupWorker>()
        if (android.os.Build.VERSION.SDK_INT >= 31) req.setExpedited(androidx.work.OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        WorkManager.getInstance(context).enqueueUniqueWork("sauvegarde-soir", androidx.work.ExistingWorkPolicy.REPLACE, req.build())
    }
}
