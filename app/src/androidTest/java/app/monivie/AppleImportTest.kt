package app.monivie

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.monivie.data.AppleHealthImport
import app.monivie.data.Db
import app.monivie.data.Metric
import app.monivie.data.Prefs
import app.monivie.data.Sources
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class AppleImportTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val zone = ZoneId.of("Europe/Paris")

    private val xml = """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE HealthData [<!ELEMENT HealthData (ExportDate,Me,(Record|Correlation|Workout)*)>]>
<HealthData locale="fr_FR">
 <ExportDate value="2026-12-01 10:00:00 +0100"/>
 <Me HKCharacteristicTypeIdentifierBiologicalSex="HKBiologicalSexMale"/>
 <Record type="HKQuantityTypeIdentifierHeight" sourceName="Santé" unit="cm" startDate="2025-01-01 10:00:00 +0100" endDate="2025-01-01 10:00:00 +0100" value="178"/>
 <Record type="HKQuantityTypeIdentifierBodyMass" sourceName="Santé" unit="lb" startDate="2026-11-28 07:30:00 +0100" endDate="2026-11-28 07:30:00 +0100" value="170"/>
 <Record type="HKQuantityTypeIdentifierBodyFatPercentage" sourceName="Santé" unit="%" startDate="2026-11-28 07:30:00 +0100" endDate="2026-11-28 07:30:00 +0100" value="0.2"/>
 <Record type="HKQuantityTypeIdentifierStepCount" sourceName="iPhone de G" unit="count" startDate="2026-11-28 09:00:00 +0100" endDate="2026-11-28 10:00:00 +0100" value="3000"/>
 <Record type="HKQuantityTypeIdentifierStepCount" sourceName="iPhone de G" unit="count" startDate="2026-11-28 15:00:00 +0100" endDate="2026-11-28 16:00:00 +0100" value="2000"/>
 <Record type="HKQuantityTypeIdentifierStepCount" sourceName="Apple Watch de G" unit="count" startDate="2026-11-28 09:00:00 +0100" endDate="2026-11-28 10:00:00 +0100" value="3100"/>
 <Record type="HKQuantityTypeIdentifierStepCount" sourceName="Apple Watch de G" unit="count" startDate="2026-11-28 15:00:00 +0100" endDate="2026-11-28 16:00:00 +0100" value="2200"/>
 <Record type="HKQuantityTypeIdentifierDistanceWalkingRunning" sourceName="Apple Watch de G" unit="km" startDate="2026-11-28 09:00:00 +0100" endDate="2026-11-28 16:00:00 +0100" value="3.9"/>
 <Record type="HKQuantityTypeIdentifierActiveEnergyBurned" sourceName="Apple Watch de G" unit="kcal" startDate="2026-11-28 09:00:00 +0100" endDate="2026-11-28 16:00:00 +0100" value="420"/>
 <Record type="HKQuantityTypeIdentifierBasalEnergyBurned" sourceName="Apple Watch de G" unit="kcal" startDate="2026-11-28 00:00:00 +0100" endDate="2026-11-28 23:59:00 +0100" value="1700"/>
 <Record type="HKQuantityTypeIdentifierHeartRate" sourceName="Apple Watch de G" unit="count/min" startDate="2026-11-28 09:00:00 +0100" endDate="2026-11-28 09:00:00 +0100" value="60"/>
 <Record type="HKQuantityTypeIdentifierHeartRate" sourceName="Apple Watch de G" unit="count/min" startDate="2026-11-28 12:00:00 +0100" endDate="2026-11-28 12:00:00 +0100" value="100"/>
 <Record type="HKQuantityTypeIdentifierRestingHeartRate" sourceName="Apple Watch de G" unit="count/min" startDate="2026-11-28 07:00:00 +0100" endDate="2026-11-28 07:00:00 +0100" value="55"/>
 <Record type="HKQuantityTypeIdentifierHeartRateVariabilitySDNN" sourceName="Apple Watch de G" unit="ms" startDate="2026-11-28 03:00:00 +0100" endDate="2026-11-28 03:01:00 +0100" value="40"/>
 <Record type="HKQuantityTypeIdentifierHeartRateVariabilitySDNN" sourceName="Apple Watch de G" unit="ms" startDate="2026-11-28 05:00:00 +0100" endDate="2026-11-28 05:01:00 +0100" value="60"/>
 <Record type="HKQuantityTypeIdentifierOxygenSaturation" sourceName="Apple Watch de G" unit="%" startDate="2026-11-28 04:00:00 +0100" endDate="2026-11-28 04:00:00 +0100" value="0.97"/>
 <Record type="HKQuantityTypeIdentifierBodyTemperature" sourceName="Santé" unit="degF" startDate="2026-11-28 08:00:00 +0100" endDate="2026-11-28 08:00:00 +0100" value="98.6"/>
 <Record type="HKQuantityTypeIdentifierBloodGlucose" sourceName="Santé" unit="mg/dL" startDate="2026-11-28 08:00:00 +0100" endDate="2026-11-28 08:00:00 +0100" value="90.08"/>
 <Record type="HKQuantityTypeIdentifierDietaryEnergyConsumed" sourceName="MyFitnessPal" unit="kcal" startDate="2026-11-28 12:30:00 +0100" endDate="2026-11-28 12:30:00 +0100" value="650"/>
 <Record type="HKQuantityTypeIdentifierDietaryEnergyConsumed" sourceName="MyFitnessPal" unit="kcal" startDate="2026-11-28 20:00:00 +0100" endDate="2026-11-28 20:00:00 +0100" value="800"/>
 <Record type="HKQuantityTypeIdentifierDietaryProtein" sourceName="MyFitnessPal" unit="g" startDate="2026-11-28 12:30:00 +0100" endDate="2026-11-28 12:30:00 +0100" value="45"/>
 <Record type="HKQuantityTypeIdentifierDietaryWater" sourceName="Santé" unit="mL" startDate="2026-11-28 12:30:00 +0100" endDate="2026-11-28 12:30:00 +0100" value="500"/>
 <Correlation type="HKCorrelationTypeIdentifierBloodPressure" sourceName="Santé" startDate="2026-11-28 08:10:00 +0100" endDate="2026-11-28 08:10:00 +0100">
  <Record type="HKQuantityTypeIdentifierBloodPressureSystolic" sourceName="Santé" unit="mmHg" startDate="2026-11-28 08:10:00 +0100" endDate="2026-11-28 08:10:00 +0100" value="126"/>
  <Record type="HKQuantityTypeIdentifierBloodPressureDiastolic" sourceName="Santé" unit="mmHg" startDate="2026-11-28 08:10:00 +0100" endDate="2026-11-28 08:10:00 +0100" value="81"/>
 </Correlation>
 <Record type="HKCategoryTypeIdentifierSleepAnalysis" sourceName="iPhone de G" startDate="2026-11-27 23:00:00 +0100" endDate="2026-11-28 07:00:00 +0100" value="HKCategoryValueSleepAnalysisInBed"/>
 <Record type="HKCategoryTypeIdentifierSleepAnalysis" sourceName="Apple Watch de G" startDate="2026-11-27 23:10:00 +0100" endDate="2026-11-28 00:10:00 +0100" value="HKCategoryValueSleepAnalysisAsleepCore"/>
 <Record type="HKCategoryTypeIdentifierSleepAnalysis" sourceName="Apple Watch de G" startDate="2026-11-28 00:10:00 +0100" endDate="2026-11-28 01:40:00 +0100" value="HKCategoryValueSleepAnalysisAsleepDeep"/>
 <Record type="HKCategoryTypeIdentifierSleepAnalysis" sourceName="Apple Watch de G" startDate="2026-11-28 01:40:00 +0100" endDate="2026-11-28 01:50:00 +0100" value="HKCategoryValueSleepAnalysisAwake"/>
 <Record type="HKCategoryTypeIdentifierSleepAnalysis" sourceName="Apple Watch de G" startDate="2026-11-28 01:50:00 +0100" endDate="2026-11-28 05:50:00 +0100" value="HKCategoryValueSleepAnalysisAsleepCore"/>
 <Record type="HKCategoryTypeIdentifierSleepAnalysis" sourceName="Apple Watch de G" startDate="2026-11-28 05:50:00 +0100" endDate="2026-11-28 06:50:00 +0100" value="HKCategoryValueSleepAnalysisAsleepREM"/>
 <Workout workoutActivityType="HKWorkoutActivityTypeRunning" duration="32" durationUnit="min" sourceName="Apple Watch de G" startDate="2026-11-28 18:00:00 +0100" endDate="2026-11-28 18:32:00 +0100"/>
</HealthData>
"""

    @Test fun importZip() = runBlocking {
        ctx.getSharedPreferences("test_apple", 0).edit().clear().commit()
        val prefs = Prefs(ctx, "test_apple")
        val db = Db(ctx, null)
        val zip = File(ctx.cacheDir, "export.zip")
        ZipOutputStream(zip.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("apple_health_export/export_cda.xml")); z.write("<x/>".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("apple_health_export/export.xml")); z.write(xml.toByteArray()); z.closeEntry()
        }
        val imp = AppleHealthImport(ctx, db, prefs)
        imp.import(Uri.fromFile(zip), zone)
        val st = imp.state.value
        assertTrue("$st", st is AppleHealthImport.State.Done)
        val d = LocalDate.of(2026, 11, 28)
        fun v(m: Metric) = db.daily(m, d, d)[d]?.get(Sources.APPLE)
        assertEquals(77.11, v(Metric.WEIGHT)!!, 0.01)           // 170 lb
        assertEquals(20.0, v(Metric.FAT_RATIO)!!, 1e-6)          // 0,2 → 20 %
        assertEquals(5300.0, v(Metric.STEPS)!!, 1e-6)            // montre (5 300) et non iPhone + montre
        assertEquals(3900.0, v(Metric.DISTANCE)!!, 1e-6)
        assertEquals(2120.0, v(Metric.TOTAL_KCAL)!!, 1e-6)       // 420 actives + 1 700 base
        assertEquals(80.0, v(Metric.HR_AVG)!!, 1e-6)
        assertEquals(100.0, v(Metric.HR_MAX)!!, 1e-6)
        assertEquals(50.0, v(Metric.HRV_SDNN)!!, 1e-6)
        assertNull(v(Metric.HRV))                                 // SDNN ≠ RMSSD
        assertEquals(97.0, v(Metric.SPO2)!!, 1e-6)
        assertEquals(37.0, v(Metric.BODY_TEMP)!!, 0.01)          // 98,6 °F
        assertEquals(5.0, v(Metric.GLUCOSE)!!, 0.01)             // 90 mg/dL
        assertEquals(1450.0, v(Metric.ENERGY_IN)!!, 1e-6)
        assertEquals(45.0, v(Metric.PROTEIN)!!, 1e-6)
        assertEquals(0.5, v(Metric.HYDRATION)!!, 1e-6)
        assertEquals(126.0, v(Metric.SYSTOLIC)!!, 1e-6)
        assertEquals(81.0, v(Metric.DIASTOLIC)!!, 1e-6)
        // Séance de course : dans la liste des séances (les minutes de sport en sont déduites)
        val run = db.workouts(0, Long.MAX_VALUE).single()
        assertEquals(app.monivie.data.Sport.RUNNING, run.sport)
        assertEquals(32.0, run.minutes, 1e-6)
        // Nuit : 60 + 240 min léger, 90 profond, 60 paradoxal, 10 éveil
        assertEquals(450.0, v(Metric.SLEEP_TOTAL)!!, 1e-6)
        assertEquals(90.0, v(Metric.SLEEP_DEEP)!!, 1e-6)
        assertEquals(300.0, v(Metric.SLEEP_LIGHT)!!, 1e-6)
        assertEquals(10.0, v(Metric.SLEEP_AWAKE)!!, 1e-6)
        assertEquals(178.0, prefs.heightCm, 1e-6)
        // Un second import remplace le premier (pas de doublon)
        imp.import(Uri.fromFile(zip), zone)
        assertEquals(1, db.samples(Metric.WEIGHT, 0, Long.MAX_VALUE).size)
        db.close()
    }

    @Test fun badFileReportsError() = runBlocking {
        val f = File(ctx.cacheDir, "pas-un-export.zip")
        ZipOutputStream(f.outputStream()).use { z -> z.putNextEntry(ZipEntry("photo.jpg")); z.write(ByteArray(10)); z.closeEntry() }
        val imp = AppleHealthImport(ctx, Db(ctx, null), Prefs(ctx, "test_apple2"))
        imp.import(Uri.fromFile(f), zone)
        assertTrue(imp.state.value is AppleHealthImport.State.Error)
    }
}
