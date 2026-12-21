# Zeilennummern in Stack Traces erhalten
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Data-Model-Klassen für Firestore-Deserialisierung erhalten
-keep class de.familienwecker.famwake.model.** { *; }

# Firebase SDK, GMS und Lottie nutzen automatische Consumer ProGuard Rules; keine globale Wildcard-Keep-Rule für Lottie (erforderlich für >= 25 % R8-DEX-Optimierung).