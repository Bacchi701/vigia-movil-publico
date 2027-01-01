# Vigía Móvil

Monitor del teléfono para uso personal: qué está en marcha, qué apps usan cámara, micrófono, ubicación y
sensores, cuánto consume cada una, la red, y el historial de todo eso. Android 14 sin root.

**Sin permiso de internet y sin servicio permanente.** Los datos quedan en el teléfono.

El diseño, las decisiones, lo medido y lo que **no** se puede ver están en [ARQUITECTURA.md](ARQUITECTURA.md).
Los cambios de cada versión, en [CHANGELOG.md](CHANGELOG.md).

## Compilar

Hacen falta JDK 21 y el SDK de Android (plataforma 37.1). El SDK se indica en `local.properties`
(`sdk.dir=…`) o en la variable `ANDROID_HOME`.

```
./gradlew :core:test :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

Sin PC: hace falta acceso a `dl.google.com` (plugin de Android y SDK). Sin la clave de firma, el APK que sale
sirve para probar que compila, pero no se instala encima del que está en el teléfono. `:app:assemblePrueba` da
una app aparte, "Vigía prueba", que se instala al lado de la de uso sin tocarla.

## Instalar en el teléfono

Con la depuración USB activada:

```
adb install -r app/build/outputs/apk/release/app-release.apk
adb shell pm grant com.vigiamovil android.permission.DUMP
adb shell pm grant com.vigiamovil android.permission.PACKAGE_USAGE_STATS
adb shell pm grant com.vigiamovil android.permission.BATTERY_STATS
```

Después, en Vigía: Resumen → Permisos, para activar los avisos y dejar la batería sin restricciones.

## Con Shizuku, sin PC

Con [Shizuku](https://github.com/RikkaApps/Shizuku/releases) iniciado y con permiso para Vigía, la pantalla
Shizuku da los tres permisos de arriba y activa las funciones de control.

## La clave de firma

La versión de uso se firma con la clave de depuración del PC (`~/.android/debug.keystore`), que **no** está en
el repositorio. Compilada en otro PC lleva otra firma y Android no la instala encima: habría que desinstalar,
y con eso se borra el historial. Guarda una copia de esa clave, o exporta el historial desde la app antes.

Las copias del historial (`*.vigia`) tampoco van en el repositorio.

## Módulos

- `core/`: Kotlin puro. Lectores de los informes de Android, reglas y alertas, con sus pruebas.
- `app/`: pantallas (Compose y ViewModels), datos (fuentes, repositorio, SQLite) y la lectura periódica.
