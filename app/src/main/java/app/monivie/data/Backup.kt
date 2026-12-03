package app.monivie.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import app.monivie.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.SecureRandom
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Erreur de sauvegarde à montrer telle quelle (déjà en français). */
class BackupException(message: String) : IOException(message)

/**
 * Chiffrement d'une sauvegarde par mot de passe : PBKDF2-SHA256 → AES-256-GCM.
 * Format : « MONIVIE1 » | itérations (4 octets) | sel (16) | IV (12) | données chiffrées.
 */
object BackupCrypto {
    private val MAGIC = "MONIVIE1".toByteArray()
    const val ITERATIONS = 210_000
    const val MIN_PASSWORD = 8

    fun encrypt(plain: ByteArray, password: CharArray, iterations: Int = ITERATIONS): ByteArray {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, derive(password, salt, iterations), GCMParameterSpec(128, iv))
        c.updateAAD(MAGIC)
        val ct = c.doFinal(plain)
        return ByteBuffer.allocate(MAGIC.size + 4 + 16 + 12 + ct.size).put(MAGIC).putInt(iterations).put(salt).put(iv).put(ct).array()
    }

    fun isBackup(data: ByteArray) = data.size > MAGIC.size + 32 && data.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)

    fun decrypt(data: ByteArray, password: CharArray): ByteArray {
        if (!isBackup(data)) throw BackupException("Ce fichier n'est pas une sauvegarde Moni-vie.")
        val b = ByteBuffer.wrap(data, MAGIC.size, data.size - MAGIC.size)
        val iterations = b.int
        if (iterations !in 1_000..10_000_000) throw BackupException("Sauvegarde abîmée ou d'un format inconnu.")
        val salt = ByteArray(16).also { b.get(it) }
        val iv = ByteArray(12).also { b.get(it) }
        val ct = ByteArray(b.remaining()).also { b.get(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, derive(password, salt, iterations), GCMParameterSpec(128, iv))
        c.updateAAD(MAGIC)
        return try { c.doFinal(ct) } catch (_: AEADBadTagException) {
            throw BackupException("Mot de passe incorrect (ou fichier abîmé).")
        }
    }

    private fun derive(password: CharArray, salt: ByteArray, iterations: Int): SecretKey {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally { spec.clearPassword() }
    }
}

/** Contenu d'une sauvegarde (avant chiffrement) : un zip avec la base, les réglages et une fiche. */
object BackupArchive {
    const val FORMAT = 1

    fun pack(db: ByteArray, prefsJson: String, created: Long, appVersion: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(name: String, bytes: ByteArray) { z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() }
            put("info.json", JSONObject().put("format", FORMAT).put("created", created).put("app", appVersion).toString().toByteArray())
            put("prefs.json", prefsJson.toByteArray())
            put("monivie.db", db)
        }
        return out.toByteArray()
    }

    class Content(val db: ByteArray, val prefsJson: String?, val created: Long, val appVersion: String)

    fun unpack(zip: ByteArray): Content {
        val files = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zip)).use { z ->
            while (true) { val e = z.nextEntry ?: break; files[e.name] = z.readBytes() }
        }
        val info = files["info.json"]?.let { JSONObject(String(it)) } ?: throw BackupException("Sauvegarde incomplète.")
        if (info.optInt("format") > FORMAT) throw BackupException("Sauvegarde faite par une version plus récente de Moni-vie : mettez l'appli à jour.")
        val db = files["monivie.db"] ?: throw BackupException("Sauvegarde incomplète.")
        return Content(db, files["prefs.json"]?.let { String(it) }, info.optLong("created"), info.optString("app"))
    }

    /** Nom de fichier d'une sauvegarde : trié par date dans n'importe quel explorateur. */
    fun fileName(time: LocalDateTime): String = "Moni-vie-" + time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH'h'mm")) + ".monivie"

    fun isBackupName(name: String) = name.startsWith("Moni-vie-") && name.endsWith(".monivie")

    /** Sauvegardes à effacer pour n'en garder que [keep] (les plus récentes, d'après le nom). */
    fun toPrune(names: Collection<String>, keep: Int): List<String> =
        names.filter(::isBackupName).sortedDescending().drop(keep)
}

/** Petits secrets (mots de passe) chiffrés par une clé qui ne quitte pas le téléphone. */
object SecretBox {
    private const val ALIAS = "monivie_secrets"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    fun seal(text: String): String {
        if (text.isEmpty()) return ""
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(c.iv + c.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    fun open(sealed: String): String? = runCatching {
        if (sealed.isEmpty()) return null
        val b = Base64.decode(sealed, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12)) }
        String(c.doFinal(b, 12, b.size - 12))
    }.getOrNull()
}

/** Dossier WebDAV (NAS UGREEN, Synology, Nextcloud…) où déposer les sauvegardes. */
class WebDav(private val client: OkHttpClient, url: String, private val user: String, private val pass: String) {
    private val base: String = url.trim().trimEnd('/') + "/"

    init {
        val u = base.toHttpUrlOrNull() ?: throw BackupException("Adresse non valable : elle doit commencer par http:// ou https://")
        if (!u.isHttps && !isLocalHost(u.host))
            throw BackupException("Hors du réseau de la maison, l'adresse doit commencer par https:// (sinon le mot de passe circulerait en clair).")
    }

    private fun req(name: String = "") = Request.Builder().url(base + name)
        .header("User-Agent", "Moni-vie/${BuildConfig.VERSION_NAME}")
        .apply { if (user.isNotEmpty()) header("Authorization", Credentials.basic(user, pass)) }

    private fun call(r: Request): Pair<Int, String> = try {
        client.newCall(r).execute().use { it.code to it.body.string() }
    } catch (e: javax.net.ssl.SSLException) {
        throw BackupException("Connexion sécurisée refusée (certificat du NAS non reconnu). Essayez l'adresse en http:// sur le réseau de la maison.")
    } catch (e: java.net.UnknownHostException) {
        throw BackupException("NAS introuvable : vérifiez l'adresse, et que le téléphone est sur le même réseau.")
    } catch (e: java.net.ConnectException) {
        throw BackupException("Le NAS ne répond pas à cette adresse (allumé ? WebDAV activé ? bon port ?).")
    } catch (e: java.net.SocketTimeoutException) {
        throw BackupException("Le NAS met trop de temps à répondre.")
    }

    private fun fail(code: Int, what: String): Nothing = throw BackupException(when (code) {
        401 -> "Identifiant ou mot de passe refusé par le NAS."
        403 -> "Le NAS refuse l'accès à ce dossier (droits de l'utilisateur ?)."
        404, 409 -> "Dossier introuvable sur le NAS : vérifiez le chemin dans l'adresse."
        405 -> "Cette adresse n'est pas un dossier WebDAV."
        507 -> "Le NAS est plein."
        else -> "$what : le NAS a répondu $code."
    })

    private val propfindBody = "<?xml version=\"1.0\"?><d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/></d:prop></d:propfind>"
        .toRequestBody("application/xml".toMediaType())

    /** Vérifie l'accès ; crée le dossier s'il n'existe pas encore. */
    fun check() {
        val (code, _) = call(req().method("PROPFIND", propfindBody).header("Depth", "0").build())
        if (code == 207 || code == 200) return
        if (code == 404) {
            val (mk, _) = call(req().method("MKCOL", null).build())
            if (mk == 201 || mk == 405) return
            fail(mk, "Création du dossier")
        }
        fail(code, "Connexion")
    }

    fun list(): List<String> {
        val (code, body) = call(req().method("PROPFIND", propfindBody).header("Depth", "1").build())
        if (code != 207 && code != 200) fail(code, "Liste des fichiers")
        return Regex("""<(?:[A-Za-z0-9]+:)?href>([^<]+)</(?:[A-Za-z0-9]+:)?href>""", RegexOption.IGNORE_CASE).findAll(body)
            .map { URLDecoder.decode(it.groupValues[1].trimEnd('/').substringAfterLast('/'), "UTF-8") }.toList()
    }

    fun put(name: String, bytes: ByteArray) {
        val (code, _) = call(req(name).put(bytes.toRequestBody("application/octet-stream".toMediaType())).build())
        if (code !in 200..299) fail(code, "Envoi")
    }

    fun delete(name: String) { call(req(name).delete().build()) }

    companion object {
        /** Adresse du réseau local (http y est accepté : le fichier est de toute façon chiffré). */
        fun isLocalHost(host: String): Boolean {
            val h = host.lowercase()
            if (h == "localhost" || h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home") || !h.contains('.')) return true
            val p = h.split('.').mapNotNull { it.toIntOrNull() }
            if (p.size != 4) return false
            return p[0] == 10 || p[0] == 127 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31) || (p[0] == 169 && p[1] == 254)
        }
    }
}

/**
 * Sauvegardes chiffrées de Moni-vie : vers un dossier choisi (téléphone, carte, cloud qui s'y affiche),
 * vers un NAS en WebDAV, ou à partager (Proton Drive…). Automatique au plus une fois par jour, après
 * la synchro qui suit l'ouverture de l'appli : rien ne tourne en arrière-plan.
 */
class Backup(
    private val context: Context,
    private val prefs: Prefs,
    private val db: Db,
    private val client: OkHttpClient,
    private val afterRestore: () -> Unit,
) {
    data class State(val running: Boolean = false, val last: Long = 0, val where: String = "", val error: String = "")

    private val _state = MutableStateFlow(State(last = prefs.backupLast, where = prefs.backupLastWhere, error = prefs.backupError))
    val state: StateFlow<State> = _state.asStateFlow()
    private val mutex = Mutex()

    val hasPassword: Boolean get() = SecretBox.open(prefs.backupSecret) != null
    val hasDestination: Boolean get() = prefs.backupFolder.isNotEmpty() || prefs.webdavUrl.isNotEmpty()

    fun setPassword(pw: String) { prefs.backupSecret = SecretBox.seal(pw) }

    fun setFolder(uri: Uri?, name: String) {
        prefs.backupFolder.takeIf { it.isNotEmpty() }?.let { old ->
            runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(old), FLAGS) }
        }
        if (uri != null) context.contentResolver.takePersistableUriPermission(uri, FLAGS)
        prefs.backupFolder = uri?.toString().orEmpty()
        prefs.backupFolderName = if (uri == null) "" else name
    }

    fun webdav(url: String = prefs.webdavUrl, user: String = prefs.webdavUser, pass: String? = null) =
        WebDav(client, url, user, pass ?: SecretBox.open(prefs.webdavPass).orEmpty())

    fun savedWebdavPass(): String = SecretBox.open(prefs.webdavPass).orEmpty()

    fun saveWebdav(url: String, user: String, pass: String) {
        prefs.webdavUrl = url.trim(); prefs.webdavUser = user.trim(); prefs.webdavPass = SecretBox.seal(pass)
    }

    /** Fabrique une sauvegarde chiffrée (en mémoire) et son nom de fichier. */
    private fun build(): Pair<String, ByteArray> {
        val pw = SecretBox.open(prefs.backupSecret) ?: throw BackupException("Choisissez d'abord un mot de passe de sauvegarde.")
        val tmp = File(context.cacheDir, "backup-db.tmp")
        try {
            db.exportTo(tmp)
            val zip = BackupArchive.pack(tmp.readBytes(), prefs.exportJson(), System.currentTimeMillis(), BuildConfig.VERSION_NAME)
            return BackupArchive.fileName(LocalDateTime.now()) to BackupCrypto.encrypt(zip, pw.toCharArray())
        } finally { tmp.delete() }
    }

    /** Sauvegarde dans un fichier temporaire, à partager (Proton Drive, e-mail…). */
    suspend fun buildForSharing(): File = withContext(Dispatchers.IO) {
        mutex.withLock {
            val (name, bytes) = build()
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            dir.listFiles()?.filter { BackupArchive.isBackupName(it.name) }?.forEach { it.delete() }
            File(dir, name).apply { writeBytes(bytes) }
        }
    }

    /** Envoie une sauvegarde vers le dossier et le NAS réglés. */
    suspend fun runNow(): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            _state.value = _state.value.copy(running = true)
            val done = mutableListOf<String>()
            val errors = mutableListOf<String>()
            try {
                if (!hasDestination) throw BackupException("Choisissez un dossier ou un NAS.")
                val (name, bytes) = build()
                if (prefs.backupFolder.isNotEmpty()) try {
                    toFolder(Uri.parse(prefs.backupFolder), name, bytes); done += prefs.backupFolderName.ifEmpty { "dossier" }
                } catch (t: Throwable) { Log.w(TAG, "dossier", t); errors += "Dossier : " + message(t) }
                if (prefs.webdavUrl.isNotEmpty()) try {
                    val w = webdav(); w.check(); w.put(name, bytes)
                    BackupArchive.toPrune(w.list(), KEEP).forEach { runCatching { w.delete(it) } }
                    done += "NAS"
                } catch (t: Throwable) { Log.w(TAG, "webdav", t); errors += "NAS : " + message(t) }
            } catch (t: Throwable) { errors += message(t) }
            if (done.isNotEmpty()) { prefs.backupLast = System.currentTimeMillis(); prefs.backupLastWhere = done.joinToString(" et ") }
            // Entrepôt (s'il est installé) envoie tout de suite la sauvegarde du dossier vers l'ordinateur
            if (prefs.backupFolder.isNotEmpty() && done.isNotEmpty())
                runCatching { context.sendBroadcast(android.content.Intent("app.entrepot.SAUVEGARDE_PRETE").setPackage("app.entrepot")) }
            prefs.backupError = errors.joinToString("\n")
            _state.value = State(false, prefs.backupLast, prefs.backupLastWhere, prefs.backupError)
            errors.isEmpty()
        }
    }

    /** Sauvegarde automatique : au plus une par jour, si elle est réglée. */
    suspend fun autoIfDue() {
        if (!prefs.backupAuto || !hasDestination || !hasPassword) return
        if (System.currentTimeMillis() - prefs.backupLast < DAY_MS) return
        // Après un échec, pas plus d'un essai toutes les 6 h (NAS éteint, hors de la maison…)
        if (prefs.backupError.isNotEmpty() && System.currentTimeMillis() - lastAttempt < 6 * 3600_000L) return
        lastAttempt = System.currentTimeMillis()
        runNow()
    }
    @Volatile private var lastAttempt = 0L

    private fun toFolder(tree: Uri, name: String, bytes: ByteArray) {
        val cr = context.contentResolver
        val dirId = DocumentsContract.getTreeDocumentId(tree)
        val dir = DocumentsContract.buildDocumentUriUsingTree(tree, dirId)
        val existing = children(tree)
        existing[name]?.let { DocumentsContract.deleteDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, it)) }
        val doc = DocumentsContract.createDocument(cr, dir, "application/octet-stream", name)
            ?: throw BackupException("Impossible de créer le fichier dans ce dossier.")
        (cr.openOutputStream(doc, "wt") ?: throw BackupException("Impossible d'écrire dans ce dossier.")).use { it.write(bytes) }
        val now = children(tree)
        BackupArchive.toPrune(now.keys, KEEP).forEach { n ->
            runCatching { DocumentsContract.deleteDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, now.getValue(n))) }
        }
    }

    /** Fichiers du dossier : nom → identifiant. */
    private fun children(tree: Uri): Map<String, String> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val out = mutableMapOf<String, String>()
        context.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) out[c.getString(1)] = c.getString(0)
        } ?: throw BackupException("Ce dossier n'est plus accessible : choisissez-le à nouveau.")
        return out
    }

    data class Restored(val rows: Int, val created: Long)

    /** Lit une sauvegarde et remplace les données et réglages de Moni-vie par les siens. */
    suspend fun restore(uri: Uri, password: String): Restored = withContext(Dispatchers.IO) {
        mutex.withLock {
            val data = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw BackupException("Impossible d'ouvrir ce fichier.")
            restoreBytes(data, password)
        }
    }

    fun restoreBytes(data: ByteArray, password: String): Restored {
        val content = BackupArchive.unpack(BackupCrypto.decrypt(data, password.toCharArray()))
        val tmp = File(context.cacheDir, "restore-db.tmp")
        try {
            tmp.writeBytes(content.db)
            val rows = db.restoreFrom(tmp, Sources::restored)
            content.prefsJson?.let { prefs.importJson(it) }
            // Le mot de passe de la sauvegarde devient celui des prochaines (s'il n'y en avait pas)
            if (!hasPassword) setPassword(password)
            afterRestore()
            return Restored(rows, content.created)
        } finally { tmp.delete(); File(tmp.path + "-journal").delete() }
    }

    private fun message(t: Throwable) = when (t) {
        is BackupException -> t.message.orEmpty()
        is SecurityException -> "Ce dossier n'est plus accessible : choisissez-le à nouveau."
        else -> t.message ?: t.javaClass.simpleName
    }

    companion object {
        private const val TAG = "Monivie"
        const val KEEP = 7
        const val DAY_MS = 24 * 3600_000L
        private const val FLAGS = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
