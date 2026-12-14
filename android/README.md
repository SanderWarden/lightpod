# Lightpod voor Android

De Android-versie van Lightpod. Het doel is hetzelfde gedrag als de iOS-app in deze repository (`MyApp/`), met zo weinig mogelijk batterijgebruik.

Status: fase 1, zoeken en volgen. De app heeft het Lightpod-icoon. Je kunt podcasts zoeken (of een RSS-link plakken), volgen en hun recente afleveringen zien en verversen. Afspelen komt in fase 2. Het werkplan staat in [PLAN.md](PLAN.md).

## Test-APK

Bij elke wijziging in `android/` bouwt GitHub een test-APK. Die vind je onder **Actions → Android → de laatste run → Artifacts → lightpod-test-apk**.

Het logo staat in `lightpod.svg`; het app-icoon (`app/src/main/res/drawable/ic_launcher_*.xml`) is daaruit gemaakt.

Een test-APK heeft voorlopig steeds een andere testsleutel. Verwijder de oude app daarom eerst voordat je een nieuwe installeert.

## Zelf bouwen

Je hebt JDK 17 of nieuwer en de Android SDK nodig (bijvoorbeeld via Android Studio).

```
cd android
./gradlew assembleDebug
```

De APK staat dan in `app/build/outputs/apk/debug/`.

De unittests (met verzonnen feeds) draai je met:

```
./gradlew testDebugUnitTest
```

| Onderdeel | Versie |
|---|---|
| Android Gradle Plugin | 9.5.3 |
| Gradle | 9.6.1 |
| Kotlin | 2.4.21 |
| Compose BOM | 2026.12.00 |
| minSdk / targetSdk / compileSdk | 26 (Android 8.0) / 36 (Android 16) / 37.2 |
