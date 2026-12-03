# Moni-vie

**Un centre de santé pour Android, sans Google et sans compte.** Moni-vie rassemble toutes vos mesures de santé — sommeil, cœur, tension, poids, activité, nutrition — les compare dans le temps et en fait un rapport PDF à montrer à votre médecin. Pensé pour GrapheneOS, il fonctionne sur tout Android avec Health Connect.

[![Dernière version](https://img.shields.io/github/v/release/VGioM/Monivie?label=version&color=e5484d)](../../releases/latest)
![Android 9+](https://img.shields.io/badge/Android-9%2B-3ddc84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7f52ff?logo=kotlin&logoColor=white)
[![Licence GPL-3.0](https://img.shields.io/badge/licence-GPL--3.0-blue)](LICENSE)

<img src="docs/screenshots/1-aujourdhui.png" width="200" alt="Aujourd'hui : récupération, sommeil, effort" />
<img src="docs/screenshots/2-coeur-corps.png" width="200" alt="Corps, activité, respiration" />
<img src="docs/screenshots/3-tendances.png" width="200" alt="Tendances de la semaine" />
<img src="docs/screenshots/4-detail.png" width="200" alt="Détail d'une mesure sur un mois" />

## Ce que fait Moni-vie

- **L'essentiel** : en haut de l'écran, les mesures que vous choisissez (poids, pas, sommeil…) avec leur dernière valeur et la courbe des 30 derniers jours ; un appui ouvre le détail.
- **Aujourd'hui** : trois scores sur 100 (récupération, sommeil, effort) expliqués, la nuit en détail (profond, paradoxal, léger, éveils), puis chaque mesure comparée à votre moyenne des 30 derniers jours.
- **Plus de 60 mesures** : sommeil, fréquence cardiaque, VFC, tension, SpO₂, température, respiration, poids, masse grasse/musculaire/osseuse, hydratation, VO₂ max, pas, distance, calories, étages, exercice, apport calorique et macronutriments, glycémie…
- **Tendances et comparaisons** : jour, semaine, mois, année ; période précédente, même période l'an dernier, 30 derniers jours, 12 derniers mois. **Sur le long terme** : tout l'historique mois par mois, comparaison avec il y a 1, 2, 3 ans et plus, avec vos débuts et la moyenne depuis le début, records haut et bas datés.
- **Rapport pour le médecin** (PDF) : synthèse par catégorie avec évolution, tension classée selon les seuils de la Société européenne d'hypertension (mesure à domicile 135/85), tableau des mesures, sommeil et index d'apnées, courbes, vos notes. **Export CSV** de toutes les données.
- **Sport** : vos séances (course, vélo, natation, musculation…) venues de Health Connect, de Withings ou de l'export Apple Santé, sans doublon, avec bilan par semaine, mois ou année. Les calories brûlées sont celles de l'appareil quand il les mesure ; sinon Moni-vie les calcule d'après votre fréquence cardiaque (équation de Keytel), votre vitesse (équations de l'ACSM) ou le type d'activité (tables MET), et dit toujours comment. Une séance peut être ajoutée à la main et enregistrée aussi dans Health Connect.
- **Saisie manuelle** : tension, poids, glycémie, température, SpO₂… avec contrôle des valeurs.
- **Thème clair et sombre.**

<img src="docs/screenshots/5-rapport.png" width="200" alt="Préparation du rapport" />
<img src="docs/screenshots/9-rapport-pdf.png" width="283" alt="Rapport PDF pour le médecin" />
<img src="docs/screenshots/8-sombre.png" width="200" alt="Thème sombre" />
<img src="docs/screenshots/10-sport.png" width="200" alt="Séances de sport" />
<img src="docs/screenshots/11-long-terme.png" width="200" alt="Sur le long terme" />

## D'où viennent les données

| Source | Ce qu'elle apporte |
|---|---|
| **Health Connect** | Toutes les applis qui y écrivent (Withings, MyFitnessPal, montres…). Moni-vie gère les autorisations et les applis connectées depuis ses réglages, sans fouiller dans ceux d'Android. Lecture seule. |
| **Withings** (en direct) | Via l'API officielle et votre propre accès développeur gratuit : balance, Sleep Analyzer, tensiomètre, montres. Score de sommeil, VFC nocturne, index d'apnées, température… que Health Connect ne transmet pas toujours. Sans abonnement. |
| **Apple Santé** | Import du fichier `export.zip` de l'iPhone (historique iPhone + Apple Watch). |
| **Saisie manuelle** | Ce que vous mesurez vous-même. |

Quand plusieurs sources donnent la même mesure le même jour, l'ordre de priorité se règle dans *Réglages › Sources et données*.

<img src="docs/screenshots/6-health-connect.png" width="200" alt="Gestion de Health Connect" />
<img src="docs/screenshots/7-withings.png" width="200" alt="Connexion Withings" />

### Withings : mise en place (une seule fois)

1. Créez un compte gratuit sur le [tableau de bord développeur Withings](https://developer.withings.com/dashboard/) et une application « Public API integration ».
2. Dans *Callback URL*, collez l'adresse donnée par Moni-vie (`https://example.com/monivie/withings` : elle n'est jamais ouverte, l'appli intercepte la réponse).
3. Recopiez le *Client ID* et le *Client Secret* dans *Réglages › Withings*, puis connectez-vous.

### Apple Santé

Sur l'iPhone : *Santé › photo de profil › Exporter toutes les données de santé*, envoyez `export.zip` sur le téléphone Android, puis *Réglages › Sources et données › Importer*.

## Confidentialité

Les données restent sur le téléphone, dans le stockage privé de l'appli (sauvegarde Android désactivée). Pas de compte, pas de publicité, pas de statistiques. Les seules connexions : l'API Withings si vous la reliez, et GitHub pour vérifier les mises à jour.

> Moni-vie n'est pas un dispositif médical. Les scores sont des estimations ; parlez de vos mesures à un professionnel de santé.

## Installation

Téléchargez `Moni-vie-x.y.z.apk` dans les [releases](../../releases/latest) et ouvrez-le. L'appli se met ensuite à jour elle-même depuis les releases (désactivable).

## Compiler

```
./gradlew :app:assembleDebug              # version de test (app.monivie.debug)
./gradlew :app:testDebugUnitTest          # tests unitaires
./gradlew :app:connectedDebugAndroidTest  # tests sur émulateur (Health Connect réel, faux serveur Withings, PDF)
scripts/release.sh 1.0.1 "notes"          # version signée + release GitHub
```

## Licence

[GPL-3.0](LICENSE)
