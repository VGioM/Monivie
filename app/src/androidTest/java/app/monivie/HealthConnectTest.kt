package app.monivie

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Percentage
import androidx.health.connect.client.units.Pressure
import androidx.health.connect.client.units.Temperature
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.monivie.data.HealthConnect
import app.monivie.data.Metric
import app.monivie.data.Sources
import app.monivie.data.Sport
import app.monivie.data.Workout
import app.monivie.data.WorkoutEnergy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.sin
import kotlin.random.Random

/**
 * Écrit 60 jours de données de démonstration dans le vrai Health Connect de l'émulateur,
 * puis vérifie que Moni-vie les relit correctement (et laisse les données pour les captures).
 */
@RunWith(AndroidJUnit4::class)
class HealthConnectTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = ctx.applicationContext as MonivieApp
    private val zone = ZoneId.systemDefault()

    private fun grantAll() {
        val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        val perms = pm.getPackageInfo(ctx.packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions!!
        perms.filter { it.startsWith("android.permission.health.") }.forEach { p ->
            runCatching { ui.grantRuntimePermission(ctx.packageName, p) }
        }
    }

    @Test
    fun writeDemoDataThenReadIt() = runBlocking {
        assertEquals(HealthConnect.Status.AVAILABLE, app.hc.status())
        grantAll()
        val granted = app.hc.grantedPermissions()
        assertTrue("autorisations : $granted", granted.contains("android.permission.health.READ_WEIGHT"))

        val client = HealthConnectClient.getOrCreate(ctx)
        val today = LocalDate.now(zone)
        val start = today.minusDays(DAYS)
        // Données de démo précédentes : effacées pour un résultat stable
        listOf(WeightRecord::class, BodyFatRecord::class, HeightRecord::class, BloodPressureRecord::class, HeartRateRecord::class,
            RestingHeartRateRecord::class, HeartRateVariabilityRmssdRecord::class, OxygenSaturationRecord::class,
            BodyTemperatureRecord::class, RespiratoryRateRecord::class, SleepSessionRecord::class, StepsRecord::class,
            DistanceRecord::class, ActiveCaloriesBurnedRecord::class, TotalCaloriesBurnedRecord::class, ExerciseSessionRecord::class).forEach {
            client.deleteRecords(it, TimeRangeFilter.between(start.minusDays(5).atStartOfDay(zone).toInstant(), Instant.now().plusSeconds(86400)))
        }

        val rnd = Random(42)
        val records = mutableListOf<Record>()
        val meta = Metadata.manualEntry()
        fun at(d: LocalDate, h: Int, m: Int = 0): ZonedDateTime = d.atTime(h, m).atZone(zone)
        records += HeightRecord(time = at(start, 8).toInstant(), zoneOffset = at(start, 8).offset, height = Length.meters(1.78), metadata = meta)
        for (i in 0..DAYS) {
            val d = start.plusDays(i)
            val morning = at(d, 7, 30)
            val off = morning.offset
            // Poids : baisse lente de 78 à 76 kg
            val w = 78.0 - 2.0 * i / DAYS + rnd.nextDouble(-0.3, 0.3)
            records += WeightRecord(time = morning.toInstant(), zoneOffset = off, weight = Mass.kilograms(w), metadata = meta)
            records += BodyFatRecord(time = morning.toInstant(), zoneOffset = off, percentage = Percentage(21.0 - i * 0.02 + rnd.nextDouble(-0.4, 0.4)), metadata = meta)
            records += RestingHeartRateRecord(time = morning.toInstant(), zoneOffset = off, beatsPerMinute = (58 + rnd.nextInt(-3, 4)).toLong(), metadata = meta)
            records += HeartRateVariabilityRmssdRecord(time = at(d, 6).toInstant(), zoneOffset = off, heartRateVariabilityMillis = 48 + 8 * sin(i / 4.0) + rnd.nextDouble(-4.0, 4.0), metadata = meta)
            records += OxygenSaturationRecord(time = at(d, 6).toInstant(), zoneOffset = off, percentage = Percentage(96.0 + rnd.nextDouble(0.0, 2.5)), metadata = meta)
            records += RespiratoryRateRecord(time = at(d, 6).toInstant(), zoneOffset = off, rate = 14.0 + rnd.nextDouble(-1.0, 1.5), metadata = meta)
            if (i % 3 == 0L) {
                records += BloodPressureRecord(time = at(d, 8).toInstant(), zoneOffset = off, metadata = meta,
                    systolic = Pressure.millimetersOfMercury(124.0 + rnd.nextInt(-8, 14)), diastolic = Pressure.millimetersOfMercury(80.0 + rnd.nextInt(-6, 9)))
            }
            if (i % 7 == 0L) records += BodyTemperatureRecord(time = at(d, 9).toInstant(), zoneOffset = off, metadata = meta, temperature = Temperature.celsius(36.6 + rnd.nextDouble(-0.3, 0.4)))
            // Fréquence cardiaque de la journée (toutes les 30 min, de 8 h à 22 h)
            val hrStart = at(d, 8)
            val samples = (0 until 28).map { k -> HeartRateRecord.Sample(hrStart.plusMinutes(30L * k).toInstant(), (65 + rnd.nextInt(-8, 30)).toLong()) }
            records += HeartRateRecord(startTime = hrStart.toInstant(), startZoneOffset = off, endTime = hrStart.plusHours(14).toInstant(), endZoneOffset = off, samples = samples, metadata = meta)
            // Pas, distance, calories : une journée par record
            if (d.isBefore(today) || i == DAYS) {
                val steps = 6000L + rnd.nextLong(0, 7000) + (if (d.dayOfWeek.value >= 6) 3000 else 0)
                val endAct = if (d == today) ZonedDateTime.now(zone).minusMinutes(1) else at(d, 21)
                records += StepsRecord(startTime = at(d, 8).toInstant(), startZoneOffset = off, endTime = endAct.toInstant(), endZoneOffset = off, count = steps, metadata = meta)
                records += DistanceRecord(startTime = at(d, 8).toInstant(), startZoneOffset = off, endTime = endAct.toInstant(), endZoneOffset = off, distance = Length.meters(steps * 0.75), metadata = meta)
                records += ActiveCaloriesBurnedRecord(startTime = at(d, 8).toInstant(), startZoneOffset = off, endTime = endAct.toInstant(), endZoneOffset = off, energy = Energy.kilocalories(steps * 0.045), metadata = meta)
            }
            if (i % 2 == 0L && d.isBefore(today)) {
                records += ExerciseSessionRecord(startTime = at(d, 18).toInstant(), startZoneOffset = off, endTime = at(d, 18, 45).toInstant(), endZoneOffset = off,
                    exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, metadata = meta)
            }
            // Nuit se terminant ce jour-là
            val bed = d.minusDays(1).atTime(23, rnd.nextInt(0, 50)).atZone(zone)
            val stages = mutableListOf<SleepSessionRecord.Stage>()
            var t = bed
            val pattern = listOf(SleepSessionRecord.STAGE_TYPE_LIGHT to 40, SleepSessionRecord.STAGE_TYPE_DEEP to 60, SleepSessionRecord.STAGE_TYPE_LIGHT to 50,
                SleepSessionRecord.STAGE_TYPE_REM to 30, SleepSessionRecord.STAGE_TYPE_AWAKE to 8, SleepSessionRecord.STAGE_TYPE_LIGHT to 60,
                SleepSessionRecord.STAGE_TYPE_DEEP to 30, SleepSessionRecord.STAGE_TYPE_REM to 40, SleepSessionRecord.STAGE_TYPE_LIGHT to 50 + rnd.nextInt(0, 60),
                SleepSessionRecord.STAGE_TYPE_REM to 25)
            for ((stage, min) in pattern) {
                stages += SleepSessionRecord.Stage(t.toInstant(), t.plusMinutes(min.toLong()).toInstant(), stage)
                t = t.plusMinutes(min.toLong())
            }
            records += SleepSessionRecord(startTime = bed.toInstant(), startZoneOffset = bed.offset, endTime = t.toInstant(), endZoneOffset = t.offset, metadata = meta, stages = stages)
        }
        records.chunked(500).forEach { client.insertRecords(it) }

        // Lecture par Moni-vie
        app.prefs.hcSyncedUntil = null
        app.prefs.lastSync = 0
        app.repo.syncNow()
        val errs = app.repo.sync.value.errors
        assertTrue("erreurs : $errs", errs.isEmpty())

        val repo = app.repo
        val w = repo.series(Metric.WEIGHT, start, today)
        assertEquals(DAYS.toInt() + 1, w.size)
        assertTrue(w.values.all { it in 75.0..79.0 })
        val y = today.minusDays(1)
        assertNotNull(repo.value(Metric.STEPS, y))
        assertNotNull(repo.value(Metric.HR_AVG, y))
        assertNotNull(repo.value(Metric.EXERCISE_MIN, start.plusDays(2)))
        assertEquals(45.0, repo.value(Metric.EXERCISE_MIN, start.plusDays(2))!!, 0.5)
        val sleep = repo.value(Metric.SLEEP_TOTAL, y)!!
        assertTrue("sommeil $sleep", sleep in 380.0..480.0)
        assertEquals(8.0, repo.value(Metric.SLEEP_AWAKE, y)!!, 0.01)
        assertEquals(90.0, repo.value(Metric.SLEEP_DEEP, y)!!, 0.01)
        assertTrue(repo.series(Metric.SYSTOLIC, start, today).size >= 20)
        assertTrue(repo.samples(Metric.DIASTOLIC, start, today).size >= 20)
        assertEquals(178.0, app.prefs.heightCm, 0.01)
        val bmi = repo.value(Metric.BMI, y)!!
        assertTrue("IMC $bmi", bmi in 23.5..25.0)
        // Une seconde synchro ne duplique rien
        app.prefs.lastSync = 0
        repo.syncNow()
        assertEquals(DAYS.toInt() + 1, repo.series(Metric.WEIGHT, start, today).size)
        assertEquals(w[y]!!, repo.value(Metric.WEIGHT, y)!!, 1e-9)
        // Pas de montre qui mesure les calories totales : pas de « 1 500 kcal » estimées par Health Connect
        val hcTotal = app.db.daily(Metric.TOTAL_KCAL, start, today).values.flatMap { it.keys }.filter { it.startsWith("hc") }
        assertTrue("calories totales estimées par Health Connect : $hcTotal", hcTotal.isEmpty())
        // Une appli qui les enregistre vraiment : on les lit, au nom de cette appli
        val tk = at(y, 0)
        client.insertRecords(listOf(TotalCaloriesBurnedRecord(startTime = tk.toInstant(), startZoneOffset = tk.offset,
            endTime = at(y, 23, 59).toInstant(), endZoneOffset = tk.offset, energy = Energy.kilocalories(2150.0), metadata = meta)))
        app.prefs.lastSync = 0
        repo.syncNow()
        assertEquals(2150.0, repo.value(Metric.TOTAL_KCAL, y)!!, 0.5)
        assertTrue(repo.sources(Metric.TOTAL_KCAL, y, y).single().startsWith("hc:"))
        // Pas : l'appli d'origine est nommée quand elle est seule
        assertTrue(repo.sources(Metric.STEPS, y, y).single().startsWith("hc:"))
        // Une appli qui recopie un historique ancien après coup (comme Withings à la connexion) : il est relu
        val old = today.minusDays(200)
        val ot = at(old, 7)
        client.insertRecords(listOf(WeightRecord(time = ot.toInstant(), zoneOffset = ot.offset, weight = Mass.kilograms(81.3), metadata = meta)))
        app.prefs.lastSync = 0
        repo.syncNow()
        assertEquals(81.3, repo.value(Metric.WEIGHT, old)!!, 1e-6)
        client.deleteRecords(WeightRecord::class, TimeRangeFilter.between(old.atStartOfDay(zone).toInstant(), old.plusDays(1).atStartOfDay(zone).toInstant()))
        // Séance de course d'une autre appli : distance, pouls pendant la séance, minutes de sport
        val rs = at(y, 18); val re = at(y, 18, 40)
        val origin = client.insertRecords(listOf(
            ExerciseSessionRecord(startTime = rs.toInstant(), startZoneOffset = rs.offset, endTime = re.toInstant(), endZoneOffset = re.offset,
                exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, title = "Footing", metadata = meta),
            DistanceRecord(rs.toInstant(), rs.offset, re.toInstant(), re.offset, Length.meters(7200.0), meta),
            HeartRateRecord(rs.toInstant(), rs.offset, re.toInstant(), re.offset,
                (0 until 40).map { HeartRateRecord.Sample(rs.toInstant().plusSeconds(it * 60L), 140L + it % 20) }, meta),
        ))
        app.prefs.lastSync = 0
        repo.syncNow()
        val run = repo.workouts(y, y).single { it.title == "Footing" }
        assertEquals(Sport.RUNNING, run.sport)
        assertEquals(40.0, run.minutes, 0.01)
        assertTrue("distance ${run.distanceM}", run.distanceM!! >= 7200.0)
        assertTrue("pouls ${run.avgHr}", run.avgHr!! in 140.0..160.0)
        assertTrue(repo.value(Metric.EXERCISE_MIN, y)!! >= 40.0)
        // Calories estimées d'après le pouls (pas de calories dans la séance)
        assertTrue(repo.workoutEnergy(run).method != WorkoutEnergy.Method.MEASURED)

        // Séance saisie dans Moni-vie et écrite dans Health Connect : une seule fois, et effacée des deux côtés
        val ms = at(y, 7)
        val manual = Workout("manuel:test-velo", Sources.MANUAL, Sport.CYCLING,
            ms.toInstant(), ms.toInstant().plusSeconds(3600), 25_000.0, 600.0)
        assertNull(repo.addWorkout(manual, toHealthConnect = true))
        val inHc = client.readRecords(androidx.health.connect.client.request.ReadRecordsRequest(ExerciseSessionRecord::class,
            TimeRangeFilter.between(ms.toInstant(), ms.toInstant().plusSeconds(3600)))).records
        assertEquals(1, inHc.count { it.metadata.clientRecordId == "manuel:test-velo" })
        app.prefs.lastSync = 0
        repo.syncNow()
        assertEquals(1, repo.workouts(y, y).count { it.sport == Sport.CYCLING })
        repo.deleteWorkout(repo.workouts(y, y).single { it.sport == Sport.CYCLING })
        assertTrue(repo.workouts(y, y).none { it.sport == Sport.CYCLING })
        val left = client.readRecords(androidx.health.connect.client.request.ReadRecordsRequest(ExerciseSessionRecord::class,
            TimeRangeFilter.between(ms.toInstant(), ms.toInstant().plusSeconds(3600)))).records
        assertTrue(left.none { it.metadata.clientRecordId == "manuel:test-velo" })
        client.deleteRecords(ExerciseSessionRecord::class, origin.recordIdsList.take(1), emptyList())
        // Les écrans de Health Connect s'ouvrent
        assertTrue(app.hc.connectedApps().none { it.packageName == ctx.packageName })
    }

    companion object { const val DAYS = 60L }
}
