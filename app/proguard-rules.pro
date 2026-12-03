# Moni-vie : aucune réflexion dans le code de l'appli ; les bibliothèques fournissent leurs règles.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
# Date des enregistrements Health Connect lue par réflexion (suivi des changements)
-keepclassmembers class androidx.health.connect.client.records.** {
    public java.time.Instant getTime();
    public java.time.Instant getStartTime();
}
