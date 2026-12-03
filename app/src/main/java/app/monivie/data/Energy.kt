package app.monivie.data

import java.time.LocalDate
import java.time.Period
import kotlin.math.roundToInt

/**
 * Bilan énergétique, sans montre si besoin.
 *
 * - Métabolisme de base : celui mesuré par un appareil, sinon la formule de Mifflin-St Jeor
 *   (poids, taille, âge, sexe du profil), la plus juste des formules courantes.
 * - Calories actives : celles d'une montre ou de Withings, sinon estimées d'après les pas
 *   (environ 0,5 kcal par kg et par 1 000 pas).
 * - Dépensées = métabolisme de base (au prorata de l'heure, pour aujourd'hui) + actives.
 * - Besoin = métabolisme × 1,1 (digestion) + activité moyenne des 30 derniers jours.
 */
object Energy {

    /** Métabolisme de base (kcal/jour) de Mifflin-St Jeor ; sexe inconnu : moyenne homme/femme. */
    fun mifflin(weightKg: Double, heightCm: Double, age: Int, sex: String): Double {
        val base = 10 * weightKg + 6.25 * heightCm - 5 * age
        return base + when (sex) { "H" -> 5.0; "F" -> -161.0; else -> -78.0 }
    }

    /** Calories actives estimées d'après les pas. */
    fun fromSteps(steps: Double, weightKg: Double): Double = steps * weightKg * 0.0005

    /** Digestion des repas (effet thermique) : environ 10 % de la dépense de repos. */
    const val THERMIC = 1.1

    fun age(birth: LocalDate, day: LocalDate): Int = Period.between(birth, day).years

    data class Day(
        val eaten: Double?,
        val burned: Double?,
        val need: Double?,
        val bmr: Double?,
        val active: Double?,
        /** Comment chaque valeur a été obtenue, pour l'explication. */
        val notes: List<String>,
        /** Il manque la date de naissance, le sexe ou la taille pour estimer le métabolisme. */
        val profileMissing: Boolean,
    ) {
        /** Ce qu'il reste à manger pour couvrir le besoin (négatif : au-delà). */
        val remaining: Double? get() = if (need != null && eaten != null) need - eaten else need
    }

    fun round(v: Double) = (v / 10).roundToInt() * 10.0
}
