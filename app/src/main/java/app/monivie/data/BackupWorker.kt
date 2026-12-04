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
 * Sauvegarde automatique du jour, même si Moni-vie reste fermée : vérifiée toutes les 6 heures, faite
 * si celle d'aujourd'hui manque (une par jour, même sans nouvelle mesure). Elle ne lit que la base du
 * téléphone : aucune synchro Withings ou Health Connect en arrière-plan.
 */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { (applicationContext as MonivieApp).backup.autoRefresh() }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("sauvegarde-auto", ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<BackupWorker>(6, TimeUnit.HOURS).build())
        }
    }
}
