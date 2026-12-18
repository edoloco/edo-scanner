# Edo-Scanner

App Android para llevar lo que escaneas en el teléfono al computador, sin instalar nada en el PC.

- Escáner de QR y códigos de barras (ML Kit, sin internet).
- Digitalizar texto: OCR sin internet o con Gemini (clave propia de Google AI Studio).
- Bandeja compartida: el teléfono sirve una página web en la red Wi‑Fi local; el PC la abre en el navegador con un PIN.
  Desde el PC se pueden subir archivos y textos al teléfono (quedan en Descargas/Edo-Scanner).
- "Compartir → Enviar al PC (Edo)" desde la galería u otras apps.
- Autoactualización: la app lee `release/latest.json` de este repositorio (público) una vez al día.

## Compilar
Requiere JDK 17+, Android SDK 35 y Gradle 8.13+.
Crea `keystore.properties` (storeFile, storePassword, keyAlias, keyPassword) y ejecuta `gradle assembleRelease`.

## Publicar una actualización
1. Sube `versionCode` y `versionName` en `app/build.gradle.kts`.
2. Compila con la MISMA firma (si cambia la firma, Android no acepta la actualización).
3. Copia la APK a `release/Edo-Scanner.apk` y cambia `version` y `notes` en `release/latest.json`.
4. Haz commit y push a `main`. Las apps instaladas verán la nueva versión en menos de un día (o al tocar "Buscar actualización ahora").

`apk` en `latest.json` también puede apuntar a una APK adjunta en un Release de GitHub.
