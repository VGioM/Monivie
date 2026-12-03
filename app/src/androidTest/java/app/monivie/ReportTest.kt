package app.monivie

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.monivie.data.Db
import app.monivie.data.HealthConnect
import app.monivie.data.Metric
import app.monivie.data.Prefs
import app.monivie.data.Repo
import app.monivie.data.Sample
import app.monivie.data.Sources
import app.monivie.data.Withings
import app.monivie.report.Report
import app.monivie.report.ReportOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

/** Rapport PDF et export CSV sur des données connues ; les pages sont rendues en PNG pour contrôle visuel. */
@RunWith(AndroidJUnit4::class)
class ReportTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val zone = ZoneId.systemDefault()

    private fun fixture(): Triple<Repo, Prefs, Db> {
        ctx.getSharedPreferences("test_report", 0).edit().clear().commit()
        val prefs = Prefs(ctx, "test_report")
        prefs.name = "Jean Exemple"; prefs.birthDate = LocalDate.of(1990, 5, 14); prefs.sex = "H"; prefs.heightCm = 178.0
        prefs.doctor = "Dr Martin"
        val db = Db(ctx, null)
        val repo = Repo(prefs, db, HealthConnect(ctx), Withings(prefs, db, OkHttpClient()), CoroutineScope(Dispatchers.IO))
        val rnd = Random(7)
        val today = LocalDate.now(zone)
        val samples = mutableListOf<Sample>()
        val daily = mutableListOf<Db.Daily>()
        for (i in 0..120) {
            val d = today.minusDays(i.toLong())
            val t = d.atTime(7, 45).atZone(zone).toInstant().toEpochMilli()
            samples += Sample(Metric.WEIGHT, t, 76.0 + i * 0.02 + rnd.nextDouble(-0.3, 0.3), Sources.WITHINGS)
            if (i % 2 == 0) {
                val sys = 128.0 + rnd.nextInt(-10, 25); val dia = 82.0 + rnd.nextInt(-8, 14)
                samples += Sample(Metric.SYSTOLIC, t + 600_000, sys, Sources.WITHINGS)
                samples += Sample(Metric.DIASTOLIC, t + 600_000, dia, Sources.WITHINGS)
                samples += Sample(Metric.HR_SPOT, t + 600_000, 62.0 + rnd.nextInt(-5, 8), Sources.WITHINGS)
            }
            daily += Db.Daily(Metric.SLEEP_TOTAL, d, Sources.WITHINGS, 400.0 + rnd.nextInt(-60, 60))
            daily += Db.Daily(Metric.SLEEP_SCORE, d, Sources.WITHINGS, 70.0 + rnd.nextInt(-15, 20))
            daily += Db.Daily(Metric.AHI, d, Sources.WITHINGS, 4.0 + rnd.nextDouble(0.0, 14.0))
            daily += Db.Daily(Metric.HRV, d, Sources.WITHINGS, 50.0 + rnd.nextDouble(-10.0, 10.0))
            daily += Db.Daily(Metric.STEPS, d, "hc:com.example", 7000.0 + rnd.nextInt(0, 6000))
            daily += Db.Daily(Metric.SPO2, d, Sources.WITHINGS, 96.0 + rnd.nextDouble(0.0, 2.5))
        }
        db.putSamples(samples)
        db.putDaily(Db.dailyFromSamples(samples, zone))
        db.putDaily(daily)
        // Une saisie manuelle passe devant Withings le même jour
        repo.addManual(listOf(Metric.WEIGHT to 70.0), today.atTime(12, 0).atZone(zone).toInstant())
        repo.computeDerived()
        return Triple(repo, prefs, db)
    }

    @Test fun priorityAndManualDeletion() {
        val (repo, _, db) = fixture()
        val today = LocalDate.now(zone)
        assertEquals(70.0, repo.value(Metric.WEIGHT, today)!!, 1e-9)
        val manual = repo.samples(Metric.WEIGHT, today, today).first { it.source == Sources.MANUAL }
        repo.deleteSample(manual)
        assertTrue(repo.value(Metric.WEIGHT, today)!! > 75.0)
        // IMC recalculé
        val bmi = repo.value(Metric.BMI, today)!!
        assertEquals(repo.value(Metric.WEIGHT, today)!! / (1.78 * 1.78), bmi, 1e-6)
        db.close()
    }

    @Test fun pdfAndCsv() {
        val (repo, prefs, db) = fixture()
        val report = Report(ctx, repo, prefs)
        val today = LocalDate.now(zone)
        val pdf = report.pdf(ReportOptions(today.minusDays(89), today, notes = "Essoufflement à l'effort depuis octobre.\nTraitement : aucun."))
        assertTrue(pdf.length() > 10_000)
        val out = File(ctx.getExternalFilesDir(null), "report-test").apply { deleteRecursively(); mkdirs() }
        val renderer = PdfRenderer(ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY))
        assertTrue("pages : ${renderer.pageCount}", renderer.pageCount >= 2)
        for (i in 0 until renderer.pageCount) {
            renderer.openPage(i).use { page ->
                val bmp = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                File(out, "page-${i + 1}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        renderer.close()
        pdf.copyTo(File(out, pdf.name), overwrite = true)

        val csv = report.csv()
        val lines = csv.readLines()
        assertTrue(lines[0].endsWith("type;date;heure;mesure;valeur;unite;source"))
        assertTrue(lines.size > 500)
        assertTrue(lines.any { it.startsWith("mesure;") && it.contains("Tension systolique") })
        assertTrue(lines.any { it.contains("Health Connect (com.example)") })
        csv.copyTo(File(out, csv.name), overwrite = true)
        db.close()
    }

    @Test fun emptyReportStillWorks() {
        ctx.getSharedPreferences("test_report_empty", 0).edit().clear().commit()
        val prefs = Prefs(ctx, "test_report_empty")
        val db = Db(ctx, null)
        val repo = Repo(prefs, db, HealthConnect(ctx), Withings(prefs, db, OkHttpClient()), CoroutineScope(Dispatchers.IO))
        val pdf = Report(ctx, repo, prefs).pdf(ReportOptions(LocalDate.now().minusDays(29), LocalDate.now()))
        assertTrue(pdf.length() > 1000)
        db.close()
    }
}
