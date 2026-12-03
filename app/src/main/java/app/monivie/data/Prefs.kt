package app.monivie.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/** Réglages et état de synchronisation (privés à l'appli, jamais sauvegardés ailleurs). */
class Prefs(context: Context, name: String = "monivie") {
    private val sp: SharedPreferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    // --- Profil (rapport médecin, IMC) ---
    var name: String by string("profile_name")
    var birthDate: LocalDate?
        get() = sp.getString("profile_birth", null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        set(v) = sp.edit { putString("profile_birth", v?.toString()) }
    /** Taille en cm : saisie, sinon la dernière connue (Withings ou Health Connect). */
    var heightCm: Double
        get() = sp.getFloat("profile_height", 0f).toDouble()
        set(v) = sp.edit { putFloat("profile_height", v.toFloat()) }
    var heightManual: Boolean
        get() = sp.getBoolean("profile_height_manual", false)
        set(v) = sp.edit { putBoolean("profile_height_manual", v) }
    /** "", "F" ou "H". */
    var sex: String by string("profile_sex")
    var doctor: String by string("profile_doctor")

    // --- Affichage ---
    /** 0 = comme le système, 1 = clair, 2 = sombre. */
    private val _theme = MutableStateFlow(sp.getInt("theme", 0))
    val theme: StateFlow<Int> = _theme.asStateFlow()
    fun setTheme(v: Int) { sp.edit { putInt("theme", v) }; _theme.value = v }

    // --- Priorité des sources ---
    /** Écran Aujourd'hui : ordre des blocs (clés de TodaySection), blocs masqués, mesures masquées. */
    var todayOrder: List<String>
        get() = sp.getString("today_order", null)?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
        set(v) = sp.edit { putString("today_order", v.joinToString(",")) }
    var todayHidden: Set<String>
        get() = sp.getString("today_hidden", null)?.split(",")?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
        set(v) = sp.edit { putString("today_hidden", v.joinToString(",")) }
    var hiddenMetrics: Set<String>
        get() = sp.getString("hidden_metrics", null)?.split(",")?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
        set(v) = sp.edit { putString("hidden_metrics", v.joinToString(",")) }
    /** Mesures du bloc « L'essentiel », dans l'ordre. */
    var todayEssentials: List<String>
        get() = sp.getString("today_essentials", null)?.split(",")?.filter { it.isNotBlank() } ?: listOf("weight", "steps", "hr_resting", "sleep_total")
        set(v) = sp.edit { putString("today_essentials", v.joinToString(",")) }
    fun resetTodayLayout() = sp.edit { remove("today_order"); remove("today_hidden"); remove("hidden_metrics"); remove("today_essentials") }

    var sourceOrder: List<String>
        get() = sp.getString("source_order", null)?.split(",")?.filter { it in Sources.defaultOrder }
            ?.let { it + (Sources.defaultOrder - it.toSet()) } ?: Sources.defaultOrder
        set(v) = sp.edit { putString("source_order", v.joinToString(",")) }

    // --- Health Connect ---
    var hcEnabled: Boolean
        get() = sp.getBoolean("hc_enabled", true)
        set(v) = sp.edit { putBoolean("hc_enabled", v) }
    /** Dernier jour entièrement relu ; null = jamais (première lecture : tout l'historique). */
    /** Version du format des données lues : si elle change, Health Connect est relu en entier. */
    var hcDataVersion: Int
        get() = sp.getInt("hc_data_version", 1)
        set(v) = sp.edit { putInt("hc_data_version", v) }

    var hcChangesToken: String?
        get() = sp.getString("hc_changes", null)
        set(v) = sp.edit { putString("hc_changes", v) }

    /** Bilan de la dernière synchro Withings (affiché dans Réglages › Withings). */
    var withingsLastReport: String?
        get() = sp.getString("withings_report", null)
        set(v) = sp.edit { putString("withings_report", v) }

    var hcSyncedUntil: LocalDate?
        get() = sp.getString("hc_synced", null)?.let { LocalDate.parse(it) }
        set(v) = sp.edit { putString("hc_synced", v?.toString()) }

    // --- Withings ---
    var withingsClientId: String by string("w_client_id")
    var withingsSecret: String by string("w_secret")
    var withingsRedirect: String
        get() = sp.getString("w_redirect", null)?.takeIf { it.isNotBlank() } ?: DEFAULT_REDIRECT
        set(v) = sp.edit { putString("w_redirect", v.trim()) }
    var withingsAccess: String by string("w_access")
    var withingsRefresh: String by string("w_refresh")
    var withingsExpires: Long
        get() = sp.getLong("w_expires", 0)
        set(v) = sp.edit { putLong("w_expires", v) }
    var withingsUser: String by string("w_user")
    /** Horodatage (s) de la dernière lecture des mesures ; 0 = jamais. */
    var withingsMeasSince: Long
        get() = sp.getLong("w_meas_since", 0)
        set(v) = sp.edit { putLong("w_meas_since", v) }
    var withingsSyncedUntil: LocalDate?
        get() = sp.getString("w_synced", null)?.let { LocalDate.parse(it) }
        set(v) = sp.edit { putString("w_synced", v?.toString()) }
    val withingsConnected: Boolean get() = withingsRefresh.isNotBlank()

    fun clearWithingsSession() = sp.edit {
        remove("w_access"); remove("w_refresh"); remove("w_expires"); remove("w_user")
        remove("w_meas_since"); remove("w_synced")
    }

    // --- Synchronisation ---
    var lastSync: Long
        get() = sp.getLong("last_sync", 0)
        set(v) = sp.edit { putLong("last_sync", v) }

    // --- Mises à jour ---
    var autoCheckUpdates: Boolean
        get() = sp.getBoolean("auto_updates", true)
        set(v) = sp.edit { putBoolean("auto_updates", v) }

    private fun string(key: String) = object : kotlin.properties.ReadWriteProperty<Any, String> {
        override fun getValue(thisRef: Any, property: kotlin.reflect.KProperty<*>): String = sp.getString(key, "") ?: ""
        override fun setValue(thisRef: Any, property: kotlin.reflect.KProperty<*>, value: String) = sp.edit { putString(key, value) }
    }

    companion object {
        /**
         * Adresse de retour par défaut, à déclarer telle quelle chez Withings. Elle n'est jamais
         * ouverte : Moni-vie intercepte la réponse avant (Withings refuse localhost et les IP).
         */
        const val DEFAULT_REDIRECT = "https://example.com/monivie/withings"
    }
}
