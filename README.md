# Moni-vie

Application Android de santé qui centralise toutes vos données, sans Google et sans compte :

- **Health Connect** (intégré à Android 14+, donc à GrapheneOS) : toutes les applis qui y écrivent (Withings, MyFitnessPal…). Lecture seule.
- **Withings** en direct (API officielle, avec votre accès développeur gratuit) : balance, Sleep Analyzer, tensiomètre, montres, thermomètre — score de sommeil, VFC nocturne, index d'apnées, vitesse d'onde de pouls…
- **Apple Santé** : import de l'export de l'iPhone (historique iPhone + Apple Watch).
- **Saisie manuelle** : tension, poids, glycémie, température, SpO₂…

Fonctions : tableau de bord du jour (récupération, sommeil, effort), plus de 60 mesures, tendances et comparaisons (jour, semaine, mois, année, période précédente, an dernier), rapport PDF pour le médecin (synthèse, tension classée selon l'ESH, apnées, courbes), export CSV complet.

Les données restent sur le téléphone. Moni-vie n'est pas un dispositif médical.

## Compiler

```
./gradlew :app:assembleDebug          # version de test (app.monivie.debug)
./gradlew :app:testDebugUnitTest      # tests unitaires
./gradlew :app:connectedDebugAndroidTest  # tests sur émulateur (Health Connect réel, faux serveur Withings)
scripts/release.sh 1.0.1 "notes"      # version signée + release GitHub
```
