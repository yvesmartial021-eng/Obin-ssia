# OBIN’SS IA — compilation Android

## Version

- Application : OBIN’SS IA
- Version : 1.1.0 (code 2)
- Identifiant Android : `com.aistudio.obinssia.vjkt`
- Minimum Android : API 24

## Génération de l’APK Debug

Le workflow GitHub Actions `OBIN'SS IA Android - tests et APK` exécute les tests unitaires, construit `app-debug.apk` et publie l’artefact `OBINSS-IA-1.1.0-debug`.

## Configuration de Gemini

Le workflow lit le secret GitHub Actions `GEMINI_API_KEY` et l’écrit temporairement dans `.env` pendant la compilation. Ne jamais committer une clé API dans le dépôt.

Si le secret est absent, la compilation reste possible, mais l’application affiche clairement que l’IA en ligne n’est pas configurée. Elle ne remplace plus une réponse Gemini manquante par une réponse fictive.

## Nature de l’APK

L’artefact produit est un APK Debug signé avec une clé de débogage générée pour le workflow. Il sert aux essais et ne constitue pas une version Release signée pour une distribution publique.
