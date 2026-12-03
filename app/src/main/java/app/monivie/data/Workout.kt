package app.monivie.data

import java.time.Duration
import java.time.Instant
import kotlin.math.max

/**
 * Sports reconnus. [met] : dépense type (Compendium des activités physiques, 2011) quand on ne
 * connaît ni la fréquence cardiaque ni la vitesse. [distance] : sport où la distance a un sens.
 */
enum class Sport(val key: String, val label: String, val met: Double, val distance: Boolean = false) {
    RUNNING("running", "Course à pied", 9.8, true),
    TREADMILL("treadmill", "Course sur tapis", 9.0, true),
    WALKING("walking", "Marche", 3.5, true),
    HIKING("hiking", "Randonnée", 6.0, true),
    CYCLING("cycling", "Vélo", 7.5, true),
    INDOOR_CYCLING("indoor_cycling", "Vélo d'appartement", 6.8),
    SWIMMING("swimming", "Natation", 7.0, true),
    STRENGTH("strength", "Musculation", 5.0),
    HIIT("hiit", "Fractionné (HIIT)", 8.0),
    YOGA("yoga", "Yoga", 2.8),
    PILATES("pilates", "Pilates", 3.0),
    ELLIPTICAL("elliptical", "Elliptique", 5.0),
    ROWING("rowing", "Aviron / rameur", 7.0),
    FOOTBALL("football", "Football", 7.0),
    BASKETBALL("basketball", "Basket", 6.5),
    TENNIS("tennis", "Tennis", 7.3),
    BADMINTON("badminton", "Badminton", 5.5),
    CLIMBING("climbing", "Escalade", 8.0),
    BOXING("boxing", "Boxe / arts martiaux", 7.8),
    DANCING("dancing", "Danse", 5.0),
    SKIING("skiing", "Ski", 7.0, true),
    OTHER("other", "Autre activité", 5.0);

    companion object {
        fun of(key: String?): Sport = entries.firstOrNull { it.key == key } ?: OTHER
    }
}

/**
 * Une séance de sport, quelle que soit sa source. Les calories sont les calories **actives**
 * (en plus du métabolisme de repos), comme « Calories actives » chez Apple.
 */
data class Workout(
    val id: String,
    val source: String,
    val sport: Sport,
    val start: Instant,
    val end: Instant,
    val distanceM: Double? = null,
    val activeKcal: Double? = null,
    val avgHr: Double? = null,
    val maxHr: Double? = null,
    val title: String? = null,
) {
    val minutes: Double get() = Duration.between(start, end).seconds / 60.0
    /** Vitesse moyenne (km/h), si la distance est connue. */
    val speedKmh: Double? get() = distanceM?.takeIf { it > 0 && minutes > 0 }?.let { it / 1000 / (minutes / 60) }
}

/** Calories d'une séance : celles de l'appareil, sinon une estimation expliquée. */
object WorkoutEnergy {

    enum class Method(val text: String) {
        MEASURED("Mesurées par l'appareil ou l'appli qui a enregistré la séance."),
        HEART_RATE("Estimées d'après votre fréquence cardiaque moyenne, votre âge, votre poids et votre sexe (équation de Keytel), comme le font les montres."),
        SPEED("Estimées d'après votre vitesse et votre poids (équations de l'American College of Sports Medicine)."),
        ACTIVITY("Estimées d'après le type d'activité, la durée et votre poids (tables MET). Ajoutez la fréquence cardiaque ou la distance pour plus de précision."),
    }

    data class Result(val activeKcal: Double, val totalKcal: Double, val method: Method)

    /** MET d'après la vitesse, pour la marche, la course et le vélo. */
    fun metFromSpeed(sport: Sport, kmh: Double): Double? = when (sport) {
        // ACSM : VO₂ = 3,5 + 0,2 × v (course) ou 0,1 × v (marche), v en m/min ; 1 MET = 3,5 ml/kg/min
        Sport.RUNNING, Sport.TREADMILL -> (3.5 + 0.2 * kmh * 1000 / 60) / 3.5
        Sport.WALKING, Sport.HIKING -> (3.5 + 0.1 * kmh * 1000 / 60) / 3.5 + (if (sport == Sport.HIKING) 1.5 else 0.0)
        Sport.CYCLING -> when {
            kmh < 16 -> 4.0; kmh < 19 -> 6.8; kmh < 22 -> 8.0; kmh < 25 -> 10.0; kmh < 30 -> 12.0; else -> 15.8
        }
        else -> null
    }

    /**
     * Keytel et al. (2005), dépense brute en kcal/min d'après la fréquence cardiaque.
     * Sexe inconnu : moyenne des deux équations.
     */
    fun keytelPerMin(hr: Double, weightKg: Double, age: Int, sex: String): Double {
        val m = (-55.0969 + 0.6309 * hr + 0.1988 * weightKg + 0.2017 * age) / 4.184
        val f = (-20.4022 + 0.4472 * hr - 0.1263 * weightKg + 0.074 * age) / 4.184
        return when (sex) { "H" -> m; "F" -> f; else -> (m + f) / 2 }
    }

    /**
     * @param weightKg poids du jour (null : 70 kg par défaut)
     * @param age, sex : profil (âge null : 35 ans)
     * @param bmrPerDay métabolisme de base, pour séparer actif et total
     */
    fun estimate(w: Workout, weightKg: Double?, age: Int?, sex: String, bmrPerDay: Double?): Result {
        val kg = weightKg ?: 70.0
        val hours = w.minutes / 60
        val restPerHour = (bmrPerDay ?: (kg * 24.0)) / 24
        val rest = restPerHour * hours
        w.activeKcal?.takeIf { it > 0 }?.let { return Result(it, it + rest, Method.MEASURED) }
        // Fréquence cardiaque : seulement si elle traduit un vrai effort (au-delà de ~90 bpm)
        w.avgHr?.takeIf { it >= 90 && age != null }?.let { hr ->
            val gross = keytelPerMin(hr, kg, age!!, sex) * w.minutes
            if (gross > rest) return Result(gross - rest, gross, Method.HEART_RATE)
        }
        val bySpeed = w.speedKmh?.let { metFromSpeed(w.sport, it) }
        val met = bySpeed ?: w.sport.met
        val active = max(0.0, (met - 1) * kg * hours)
        return Result(active, active + rest, if (bySpeed != null) Method.SPEED else Method.ACTIVITY)
    }
}

/** Une même séance vue par plusieurs sources (Withings et Health Connect…) : une seule, complétée. */
object WorkoutMerge {
    private fun overlap(a: Workout, b: Workout): Double {
        val s = maxOf(a.start, b.start); val e = minOf(a.end, b.end)
        if (!e.isAfter(s)) return 0.0
        val shortest = minOf(a.minutes, b.minutes).coerceAtLeast(1.0)
        return Duration.between(s, e).seconds / 60.0 / shortest
    }

    /** [rank] : rang de la source (plus petit = prioritaire). */
    fun merge(list: List<Workout>, rank: (String) -> Int): List<Workout> {
        val sorted = list.sortedWith(compareBy<Workout> { rank(it.source) }.thenBy { it.start })
        val kept = mutableListOf<Workout>()
        for (w in sorted) {
            val i = kept.indexOfFirst { overlap(it, w) >= 0.5 }
            if (i < 0) { kept += w; continue }
            val k = kept[i]
            kept[i] = k.copy(
                sport = if (k.sport == Sport.OTHER) w.sport else k.sport,
                distanceM = k.distanceM ?: w.distanceM,
                activeKcal = k.activeKcal ?: w.activeKcal,
                avgHr = k.avgHr ?: w.avgHr,
                maxHr = k.maxHr ?: w.maxHr,
                title = k.title ?: w.title,
            )
        }
        return kept.sortedByDescending { it.start }
    }
}
