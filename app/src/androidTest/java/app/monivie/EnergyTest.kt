package app.monivie

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.monivie.data.Db
import app.monivie.data.Energy
import app.monivie.data.HealthConnect
import app.monivie.data.Metric
import app.monivie.data.Prefs
import app.monivie.data.Repo
import app.monivie.data.Sample
import app.monivie.data.Sources
import app.monivie.data.Withings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

/** Bilan énergétique sans montre : métabolisme estimé, activité d'après les pas, besoin, et priorité des vraies mesures. */
@RunWith(AndroidJUnit4::class)
class EnergyTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.now(zone)

    private fun fixture(profile: Boolean): Pair<Repo, Db> {
        ctx.getSharedPreferences("test_energy", 0).edit().clear().commit()
        val prefs = Prefs(ctx, "test_energy")
        if (profile) { prefs.birthDate = today.minusYears(35).minusDays(30); prefs.sex = "H"; prefs.heightCm = 180.0 }
        val db = Db(ctx, null)
        val repo = Repo(prefs, db, HealthConnect(ctx), Withings(prefs, db, OkHttpClient()), CoroutineScope(Dispatchers.IO))
        // Une pesée il y a 10 jours (balance seule), des pas chaque jour, des repas MyFitnessPal
        db.putSamples(listOf(Sample(Metric.WEIGHT, today.minusDays(10).atTime(7, 0).atZone(zone).toInstant().toEpochMilli(), 80.0, Sources.WITHINGS)))
        db.rebuildDaily(Metric.WEIGHT, today.minusDays(10), Sources.WITHINGS, zone)
        for (i in 0..10) db.putDaily(listOf(Db.Daily(Metric.STEPS, today.minusDays(i.toLong()), "hc:android", 8000.0)))
        db.putDaily(listOf(Db.Daily(Metric.ENERGY_IN, today.minusDays(1), "hc:com.myfitnesspal.android", 2100.0)))
        repo.computeDerived()
        return repo to db
    }

    @Test fun estimatesWithoutWatch() {
        val (repo, db) = fixture(profile = true)
        val y = today.minusDays(1)
        val bmr = 10 * 80 + 6.25 * 180 - 5 * 35 + 5   // 1755
        assertEquals(bmr, repo.value(Metric.BMR, y)!!, 0.01)
        assertEquals(8000 * 80 * 0.0005, repo.value(Metric.ACTIVE_KCAL, y)!!, 0.01)    // 320 kcal
        assertEquals(bmr + 320, repo.value(Metric.TOTAL_KCAL, y)!!, 0.01)
        // Aujourd'hui : le repos n'est compté que jusqu'à maintenant
        assertTrue(repo.value(Metric.TOTAL_KCAL, today)!! <= bmr + 320 + 0.01)
        val e = repo.energy(y)
        assertEquals(2100.0, e.eaten!!, 0.01)
        assertEquals(bmr * Energy.THERMIC + 320, e.need!!, 0.5)
        assertTrue(e.notes.joinToString().contains("Mifflin"))
        // Une vraie mesure (montre, Withings) passe avant l'estimation
        db.putDaily(listOf(Db.Daily(Metric.ACTIVE_KCAL, y, Sources.WITHINGS, 500.0), Db.Daily(Metric.TOTAL_KCAL, y, Sources.WITHINGS, 2400.0)))
        repo.computeDerived()
        assertEquals(500.0, repo.value(Metric.ACTIVE_KCAL, y)!!, 0.01)
        assertEquals(2400.0, repo.value(Metric.TOTAL_KCAL, y)!!, 0.01)
    }

    @Test fun profileMissingIsReported() {
        val (repo, _) = fixture(profile = false)
        val e = repo.energy(today.minusDays(1))
        assertNull(e.need)
        assertTrue(e.profileMissing)
        assertEquals(2100.0, e.eaten!!, 0.01)
    }
}
