package app.monivie.data

import java.time.LocalDate
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Scores du jour, sur 100, à la manière des applis de récupération.
 * Ce sont des estimations de Moni-vie, pas des mesures médicales.
 */
object Scores {

    data class Score(val value: Int?, val label: String, val detail: String, val parts: List<String> = emptyList())

    /** Lecture d'une série : (mesure, début, fin) → jour → valeur. */
    fun interface Source { fun series(metric: Metric, from: LocalDate, to: LocalDate): Map<LocalDate, Double> }

    fun sleep(src: Source, day: LocalDate): Score {
        val withings = src.series(Metric.SLEEP_SCORE, day, day)[day]
        if (withings != null) {
            return Score(withings.roundToInt().coerceIn(0, 100), sleepWord(withings), "Score calculé par Withings.")
        }
        val total = src.series(Metric.SLEEP_TOTAL, day, day)[day]
            ?: return Score(null, "Pas de nuit enregistrée",
                "Le sommeil se mesure avec un appareil qui suit vos nuits : une montre (Withings ScanWatch…) ou le Sleep Analyzer " +
                "sous le matelas. Une balance ne le mesure pas. Dès qu'un tel appareil est relié (Withings ou Health Connect), " +
                "vos nuits et ce score apparaissent ici tout seuls.")
        val deep = src.series(Metric.SLEEP_DEEP, day, day)[day]
        val rem = src.series(Metric.SLEEP_REM, day, day)[day]
        val eff = src.series(Metric.SLEEP_EFFICIENCY, day, day)[day]
        val parts = mutableListOf<String>()
        // Durée : 50 points pour 8 h, moins au-delà de 10 h
        val durScore = 50 * (total / 480.0).coerceAtMost(1.0) - (if (total > 600) (total - 600) / 60 * 5 else 0.0)
        parts += "Durée ${Fmt.duration(total)} : ${durScore.roundToInt()}/50"
        // Phases : 30 points si profond + paradoxal ≥ 40 % de la nuit
        val phaseScore = if (deep != null && rem != null && total > 0) {
            30 * (((deep + rem) / total) / 0.40).coerceAtMost(1.0)
        } else 30 * (total / 480.0).coerceAtMost(1.0)
        parts += if (deep != null && rem != null) "Profond + paradoxal : ${phaseScore.roundToInt()}/30" else "Phases inconnues (estimé sur la durée) : ${phaseScore.roundToInt()}/30"
        // Efficacité : 20 points à 95 %, 0 à 70 %
        val effScore = if (eff != null) 20 * ((eff - 70) / 25).coerceIn(0.0, 1.0) else 20 * (total / 480.0).coerceAtMost(1.0)
        parts += if (eff != null) "Efficacité ${eff.roundToInt()} % : ${effScore.roundToInt()}/20" else "Efficacité inconnue : ${effScore.roundToInt()}/20"
        val v = (durScore + phaseScore + effScore).roundToInt().coerceIn(0, 100)
        return Score(v, sleepWord(v.toDouble()), "Estimé par Moni-vie.", parts)
    }

    private fun sleepWord(v: Double) = when {
        v >= 85 -> "Excellent"
        v >= 70 -> "Bon"
        v >= 50 -> "Moyen"
        else -> "Insuffisant"
    }

    /**
     * Récupération : VFC et fréquence cardiaque au repos comparées à vos 30 derniers jours,
     * plus le sommeil de la nuit. Il faut au moins 4 jours de référence.
     */
    fun recovery(src: Source, day: LocalDate): Score {
        val from = day.minusDays(30)
        val to = day.minusDays(1)
        val parts = mutableListOf<String>()
        var sum = 0.0
        var weights = 0.0

        fun z(metric: Metric, sign: Int, weight: Double, name: String) {
            val today = src.series(metric, day, day)[day] ?: return
            val base = src.series(metric, from, to).values
            if (base.size < 4) return
            val s = PeriodStats.of(base)
            val mean = s.mean ?: return
            val sd = max(s.sd ?: 0.0, mean * 0.05)
            val zv = ((today - mean) / sd).coerceIn(-2.5, 2.5) * sign
            sum += zv * weight
            weights += weight
            parts += "$name ${Fmt.value(metric, today)} (moyenne ${Fmt.value(metric, mean)})"
        }
        // VFC : RMSSD (Withings, Health Connect), sinon SDNN (Apple Watch)
        val hrvMetric = if (src.series(Metric.HRV, day, day)[day] != null) Metric.HRV else Metric.HRV_SDNN
        z(hrvMetric, +1, 0.5, "VFC")
        // Repos : la mesure dédiée, sinon la fréquence nocturne
        val restMetric = if (src.series(Metric.HR_RESTING, day, day)[day] != null) Metric.HR_RESTING else Metric.SLEEP_HR
        z(restMetric, -1, 0.3, "FC repos")
        if (weights == 0.0) {
            return Score(null, "Pas encore disponible",
                "La récupération se calcule avec votre variabilité cardiaque (VFC) et votre fréquence cardiaque au repos, mesurées " +
                "la nuit par une montre ou le Sleep Analyzer. Une balance ne les mesure pas. Avec un tel appareil, le score " +
                "apparaît après 4 nuits (il compare chaque nuit à vos habitudes).")
        }
        val sleep = sleep(src, day).value
        if (sleep != null) {
            sum += ((sleep - 70) / 15.0).coerceIn(-2.5, 2.5) * 0.2
            weights += 0.2
            parts += "Sommeil $sleep/100"
        }
        val v = (60 + 20 * (sum / weights)).roundToInt().coerceIn(1, 99)
        val word = when { v >= 67 -> "Bien récupéré"; v >= 34 -> "Récupération moyenne"; else -> "Fatigue probable" }
        return Score(v, word, "Comparé à vos 30 derniers jours. Estimation de Moni-vie.", parts)
    }

    /** Effort : activité du jour comparée à votre moyenne des 30 derniers jours. */
    fun strain(src: Source, day: LocalDate): Score {
        val metric = listOf(Metric.ACTIVE_KCAL, Metric.STEPS, Metric.ACTIVE_MIN).firstOrNull { src.series(it, day, day)[day] != null }
            ?: return Score(null, "Pas d'activité", "Aucune activité enregistrée pour ce jour.")
        val today = src.series(metric, day, day)[day]!!
        val base = src.series(metric, day.minusDays(30), day.minusDays(1)).values
        val ref = if (base.size >= 4) base.average() else when (metric) {
            Metric.STEPS -> 7000.0
            Metric.ACTIVE_KCAL -> 400.0
            else -> 30.0
        }
        if (ref <= 0) return Score(null, "Pas assez de données", "")
        val ratio = today / ref
        val v = (100 * (1 - exp(-0.9 * ratio))).roundToInt().coerceIn(0, 100)
        val word = when { v >= 75 -> "Journée intense"; v >= 50 -> "Journée active"; v >= 25 -> "Journée calme"; else -> "Repos" }
        return Score(v, word, if (base.size >= 4) "Comparé à votre moyenne des 30 derniers jours." else "Comparé à une référence générale (moins de 4 jours d'historique).",
            listOf("${metric.label} : ${Fmt.value(metric, today)} (référence ${Fmt.value(metric, ref)})"))
    }
}
