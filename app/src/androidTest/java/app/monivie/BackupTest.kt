package app.monivie

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.monivie.data.Backup
import app.monivie.data.BackupException
import app.monivie.data.Db
import app.monivie.data.Metric
import app.monivie.data.Prefs
import app.monivie.data.Sample
import app.monivie.data.Sources
import app.monivie.data.Sport
import app.monivie.data.Workout
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/** Sauvegarde → restauration sur un « nouveau téléphone », et envoi vers un faux NAS WebDAV. */
@RunWith(AndroidJUnit4::class)
class BackupTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var server: MockWebServer
    private val files = ConcurrentHashMap<String, ByteArray>()
    @Volatile private var folderExists = false

    @Before fun setUp() {
        for (n in listOf("test_bk_old", "test_bk_new")) ctx.getSharedPreferences(n, 0).edit().clear().commit()
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.headers["Authorization"] == null) return MockResponse.Builder().code(401).build()
                val path = request.url.encodedPath
                val name = path.removePrefix("/dav/monivie/").removePrefix("/dav/monivie")
                return when (request.method) {
                    "PROPFIND" -> if (!folderExists) MockResponse.Builder().code(404).build() else {
                        val hrefs = (listOf("") + files.keys).joinToString("") { "<D:response><D:href>/dav/monivie/$it</D:href></D:response>" }
                        MockResponse.Builder().code(207).body("<?xml version=\"1.0\"?><D:multistatus xmlns:D=\"DAV:\">$hrefs</D:multistatus>").build()
                    }
                    "MKCOL" -> { folderExists = true; MockResponse.Builder().code(201).build() }
                    "PUT" -> { files[name] = request.body!!.toByteArray(); MockResponse.Builder().code(201).build() }
                    "DELETE" -> { files.remove(name); MockResponse.Builder().code(204).build() }
                    else -> MockResponse.Builder().code(405).build()
                }
            }
        }
        server.start()
    }

    @After fun tearDown() { server.close() }

    private fun backupOf(prefs: Prefs, db: Db, onRestore: () -> Unit = {}) = Backup(ctx, prefs, db, OkHttpClient(), onRestore)

    @Test fun backupThenRestoreOnNewPhone() = runBlocking {
        // Ancien téléphone : un peu de tout
        val oldPrefs = Prefs(ctx, "test_bk_old"); val oldDb = Db(ctx, null)
        val day = LocalDate.of(2026, 11, 20)
        oldDb.putDaily(listOf(
            Db.Daily(Metric.STEPS, day, "hc:com.google.android.apps.fitness", 8000.0),
            Db.Daily(Metric.WEIGHT, day, Sources.WITHINGS, 72.4),
            Db.Daily(Metric.WEIGHT, day.minusDays(1), Sources.MANUAL, 72.9),
        ))
        oldDb.putSamples(listOf(Sample(Metric.WEIGHT, 1_763_600_000_000, 72.4, Sources.WITHINGS)))
        val t = Instant.parse("2026-11-20T07:00:00Z")
        oldDb.putWorkouts(listOf(Workout("hc:abc", "hc:com.strava", Sport.of("running"), t, t.plusSeconds(1800), 5000.0, 350.0, 150.0, 170.0, "Footing")))
        oldPrefs.name = "Test"; oldPrefs.heightCm = 180.0; oldPrefs.setTheme(2)
        oldPrefs.withingsClientId = "client"; oldPrefs.hcChangesToken = "ancien-jeton"
        val old = backupOf(oldPrefs, oldDb)
        old.setPassword("motdepasse-solide")
        val file = old.buildForSharing()
        assertTrue(file.name.startsWith("Moni-vie-") && file.name.endsWith(".monivie"))
        val bytes = file.readBytes()
        // Le contenu est illisible sans le mot de passe
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains("withings"))

        // Nouveau téléphone
        val newPrefs = Prefs(ctx, "test_bk_new"); val newDb = Db(ctx, null)
        newDb.putDaily(listOf(Db.Daily(Metric.STEPS, day, Sources.MANUAL, 1.0)))   // remplacé par la restauration
        var restoredCallback = false
        val fresh = backupOf(newPrefs, newDb) { restoredCallback = true }
        try { fresh.restoreBytes(bytes, "mauvais"); fail() } catch (e: BackupException) { assertTrue(e.message!!.startsWith("Mot de passe incorrect")) }
        val r = fresh.restoreBytes(bytes, "motdepasse-solide")
        assertEquals(5, r.rows)
        assertTrue(restoredCallback)
        val steps = newDb.daily(Metric.STEPS, day, day)[day]!!
        assertEquals(mapOf("sauvegarde:hc:com.google.android.apps.fitness" to 8000.0), steps)
        assertEquals(72.4, newDb.daily(Metric.WEIGHT, day, day)[day]!![Sources.WITHINGS]!!, 0.001)
        assertEquals(72.9, newDb.daily(Metric.WEIGHT, day.minusDays(1), day.minusDays(1))[day.minusDays(1)]!![Sources.MANUAL]!!, 0.001)
        val w = newDb.workouts(0, Long.MAX_VALUE).single()
        assertEquals("sauvegarde:hc:com.strava", w.source); assertEquals(350.0, w.activeKcal!!, 0.01); assertEquals("Footing", w.title)
        // Réglages repris, sauf la synchro Health Connect de l'ancien téléphone
        assertEquals("Test", newPrefs.name); assertEquals(180.0, newPrefs.heightCm, 0.01); assertEquals(2, newPrefs.theme.value)
        assertEquals("client", newPrefs.withingsClientId)
        assertEquals(null, newPrefs.hcChangesToken)
        // Le mot de passe de la sauvegarde sert pour les suivantes
        assertTrue(fresh.hasPassword)
        // Une synchro Health Connect du nouveau téléphone n'efface pas l'historique restauré
        newDb.deleteRange(Sources.HEALTH_CONNECT, day.minusYears(5), day.plusDays(1))
        assertEquals(8000.0, newDb.daily(Metric.STEPS, day, day)[day]!!.values.single(), 0.1)
        // Pas de fichier temporaire laissé derrière
        assertFalse(java.io.File(ctx.cacheDir, "restore-db.tmp").exists())
        assertFalse(java.io.File(ctx.cacheDir, "backup-db.tmp").exists())
    }

    @Test fun webdavNas() = runBlocking {
        val prefs = Prefs(ctx, "test_bk_old"); val db = Db(ctx, null)
        db.putDaily(listOf(Db.Daily(Metric.WEIGHT, LocalDate.of(2026, 12, 1), Sources.MANUAL, 70.0)))
        val b = backupOf(prefs, db)
        b.setPassword("motdepasse-solide")
        val url = server.url("/dav/monivie").toString()
        // Mauvais identifiants → message clair
        try { b.webdav(url, "", "").check(); fail() } catch (e: BackupException) { assertEquals("Identifiant ou mot de passe refusé par le NAS.", e.message) }
        // Dossier absent → créé
        b.webdav(url, "nas", "secret").check()
        assertTrue(folderExists)
        b.saveWebdav(url, "nas", "secret")
        assertEquals("secret", b.savedWebdavPass())
        // 8 vieilles sauvegardes déjà là : il n'en reste que 7 après l'envoi
        for (d in 1..8) files["Moni-vie-2026-11-0${d}_10h00.monivie"] = ByteArray(1)
        files["autre-fichier.txt"] = ByteArray(1)
        assertTrue(b.runNow())
        val backups = files.keys.filter { it.endsWith(".monivie") }.sorted()
        assertEquals(7, backups.size)
        assertTrue(files.containsKey("autre-fichier.txt"))
        val newest = backups.last()
        assertTrue(newest.startsWith("Moni-vie-202") && files[newest]!!.size > 100)
        assertEquals("NAS", b.state.value.where); assertEquals("", b.state.value.error)
        // Le fichier envoyé se restaure
        val other = backupOf(Prefs(ctx, "test_bk_new"), Db(ctx, null))
        assertEquals(1, other.restoreBytes(files[newest]!!, "motdepasse-solide").rows)
        // Adresse publique en http refusée (mot de passe en clair)
        try { b.webdav("http://monnas.example.com/dav", "a", "b"); fail() } catch (e: BackupException) { assertTrue(e.message!!.contains("https://")) }
    }
}
