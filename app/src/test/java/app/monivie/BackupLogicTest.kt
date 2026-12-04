package app.monivie

import app.monivie.data.BackupArchive
import app.monivie.data.BackupCrypto
import app.monivie.data.BackupException
import app.monivie.data.Sources
import app.monivie.data.WebDav
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDateTime

class BackupLogicTest {
    @Test fun cryptoRoundTrip() {
        val data = ByteArray(100_000) { (it * 31).toByte() }
        val enc = BackupCrypto.encrypt(data, "correct horse".toCharArray(), iterations = 5_000)
        assertTrue(BackupCrypto.isBackup(enc))
        assertArrayEquals(data, BackupCrypto.decrypt(enc, "correct horse".toCharArray()))
        // Deux sauvegardes du même contenu ne se ressemblent pas (sel et IV aléatoires)
        assertFalse(enc.contentEquals(BackupCrypto.encrypt(data, "correct horse".toCharArray(), iterations = 5_000)))
    }

    @Test fun wrongPasswordOrTamperedFile() {
        val enc = BackupCrypto.encrypt("santé".toByteArray(), "motdepasse".toCharArray(), iterations = 5_000)
        try { BackupCrypto.decrypt(enc, "MotDePasse".toCharArray()); fail() } catch (e: BackupException) { assertTrue(e.message!!.startsWith("Mot de passe incorrect")) }
        val bad = enc.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        try { BackupCrypto.decrypt(bad, "motdepasse".toCharArray()); fail() } catch (e: BackupException) { assertTrue(e.message!!.contains("incorrect")) }
        try { BackupCrypto.decrypt("PK pas une sauvegarde du tout, juste du texte".toByteArray(), "x".toCharArray()); fail() }
        catch (e: BackupException) { assertEquals("Ce fichier n'est pas une sauvegarde Moni-vie.", e.message) }
    }

    @Test fun archive() {
        val db = ByteArray(5000) { it.toByte() }
        val zip = BackupArchive.pack(db, """{"theme":{"t":"i","v":2}}""", 1_764_770_000_000, "1.3.0")
        val c = BackupArchive.unpack(zip)
        assertArrayEquals(db, c.db)
        assertEquals("""{"theme":{"t":"i","v":2}}""", c.prefsJson)
        assertEquals(1_764_770_000_000, c.created)
        assertEquals("1.3.0", c.appVersion)
    }

    @Test fun namesAndPruning() {
        assertEquals("Moni-vie-2026-12-03_09h05.monivie", BackupArchive.fileName(LocalDateTime.of(2026, 12, 3, 9, 5)))
        val names = (1..9).map { BackupArchive.fileName(LocalDateTime.of(2026, 12, it, 10, 0)) } + listOf("photo.jpg", "Moni-vie-rapport.pdf")
        val prune = BackupArchive.toPrune(names.shuffled(), 7)
        assertEquals(listOf("Moni-vie-2026-12-02_10h00.monivie", "Moni-vie-2026-12-01_10h00.monivie"), prune)
    }

    @Test fun localNetwork() {
        for (h in listOf("192.168.1.20", "10.0.0.5", "172.20.1.1", "nas.local", "ugreen-nas", "localhost", "127.0.0.1"))
            assertTrue(h, WebDav.isLocalHost(h))
        for (h in listOf("8.8.8.8", "172.32.0.1", "example.com", "monnas.duckdns.org"))
            assertFalse(h, WebDav.isLocalHost(h))
    }

    @Test fun restoredSourcesAndOrder() {
        assertEquals("sauvegarde:hc:com.myfitnesspal.android", Sources.restored("hc:com.myfitnesspal.android"))
        assertEquals("sauvegarde:hc", Sources.restored("hc"))
        assertEquals("withings", Sources.restored("withings"))
        assertEquals("manuel", Sources.restored("manuel"))
        assertEquals("sauvegarde:hc:x", Sources.restored("sauvegarde:hc:x"))
        // Ordre réglé avant la 1.3.0 : la nouvelle source se place avant « calcul »
        assertEquals(listOf("hc", "manuel", "withings", "apple", "sauvegarde", "calcul"),
            Sources.completeOrder(listOf("hc", "manuel", "withings", "apple", "calcul")))
        assertEquals(Sources.defaultOrder, Sources.completeOrder(emptyList()))
        assertEquals(listOf("calcul", "manuel", "withings", "hc", "apple", "sauvegarde"), Sources.completeOrder(listOf("calcul", "manuel", "withings", "hc", "apple")))
    }

    @org.junit.Test fun calendarFolders() {
        org.junit.Assert.assertEquals(listOf("2026", "12 - Décembre", "Semaine 49 (30 nov. - 6 déc.)"), app.monivie.data.CalendarFolder.path(java.time.LocalDate.of(2026, 12, 3)))
        org.junit.Assert.assertEquals(java.time.LocalDate.of(2026, 12, 3), app.monivie.data.CalendarFolder.dateIn("Moni-vie-2026-12-03_08h30.monivie"))
    }
}
