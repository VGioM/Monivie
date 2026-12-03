package app.monivie

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.monivie.data.Db
import app.monivie.data.HealthConnect
import app.monivie.data.Metric
import app.monivie.data.Period
import app.monivie.data.Prefs
import app.monivie.data.Repo
import app.monivie.data.Sources
import app.monivie.data.Withings
import app.monivie.ui.longTerm
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Fiche d'une mesure, « Sur le long terme » : années passées, début, records, courbe mensuelle. */
@RunWith(AndroidJUnit4::class)
class LongTermTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun threeYearsOfWeight() {
        ctx.getSharedPreferences("test_long", 0).edit().clear().commit()
        val prefs = Prefs(ctx, "test_long")
        val db = Db(ctx, null)
        val repo = Repo(prefs, db, HealthConnect(ctx), Withings(prefs, db, OkHttpClient()), CoroutineScope(Dispatchers.IO))
        val day = LocalDate.of(2026, 6, 15)
        val first = day.minusYears(3).withDayOfMonth(1)   // 1er juin 2023
        // Poids : 90 kg au début, 1 kg de moins par an ; record haut un jour de 2024, bas la veille de « day »
        var d = first
        val rows = mutableListOf<Db.Daily>()
        while (!d.isAfter(day)) {
            val years = java.time.temporal.ChronoUnit.DAYS.between(first, d) / 365.0
            rows += Db.Daily(Metric.WEIGHT, d, Sources.WITHINGS, 90.0 - years)
            d = d.plusDays(3)
        }
        rows += Db.Daily(Metric.WEIGHT, LocalDate.of(2024, 2, 1), Sources.WITHINGS, 95.0)
        rows += Db.Daily(Metric.WEIGHT, day.minusDays(1), Sources.WITHINGS, 85.0)
        db.putDaily(rows)

        val lt = longTerm(repo, Metric.WEIGHT, Period.MONTH, day, null)!!
        assertEquals(first, lt.firstDay)
        assertEquals(listOf(1, 2, 3), lt.yearsAgo.map { it.first })
        assertEquals(88.0, lt.yearsAgo.single { it.first == 1 }.second!!, 0.2)
        assertEquals(90.0, lt.yearsAgo.single { it.first == 3 }.second!!, 0.2)
        assertEquals(90.0, lt.firstMean!!, 0.1)
        assertEquals(95.0, lt.max.second, 1e-9); assertEquals(LocalDate.of(2024, 2, 1), lt.max.first)
        assertEquals(85.0, lt.min.second, 1e-9)
        assertEquals(37, lt.months.size)                     // juin 2023 → juin 2026
        assertEquals("2023", lt.months.first().label)
        assertEquals("2024", lt.months[7].label)              // janvier 2024
        assertNotNull(lt.months.last().value)
        assertNull(longTerm(repo, Metric.GLUCOSE, Period.MONTH, day, null))
    }
}
