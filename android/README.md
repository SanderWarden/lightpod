# Lightpod voor Android

De Android-versie van Lightpod. Het doel is hetzelfde gedrag als de iOS-app in deze repository (`MyApp/`), met zo weinig mogelijk batterijgebruik.

Status: fase 6, publiceren voorbereid (zie [PUBLICEREN.md](PUBLICEREN.md)); er is nog niets gepubliceerd. Fase 5: batterij meten en afwerken. Hoe je meet staat in [BATTERIJ.md](BATTERIJ.md), de vergelijking met iOS in [VERGELIJKING.md](VERGELIJKING.md). De app heeft het Lightpod-icoon. Je kunt podcasts zoeken (of een RSS-link plakken), volgen en hun recente afleveringen zien en verversen. Tik op een aflevering om hem af te spelen; de app onthoudt per aflevering waar je was. Afspelen werkt ook met het scherm uit, via de melding, het vergrendelscherm en de koptelefoonknoppen. Met de knop + zet je een aflevering in de playlist; speel je vanuit de playlist, dan start na afloop vanzelf de volgende. Onderaan staat een minispeler met een slaaptimer, 15 seconden terug en vooruit, en een schuifbalk, zoals in de iOS-app (tot en met commit `86c484e`). Lukt afspelen niet, dan kun je het met Retry opnieuw proberen. Met de downloadknop zet je een aflevering op de telefoon; die speelt dan ook zonder internet, en de prullenbak haalt hem weer weg. Alle downloads staan onder Episodes, en op een podcastpagina kies je "Downloaded (n)". Hoesjes worden net als op iOS klaargezet in de cache. Alle teksten staan in `strings.xml`, en de kleuren zijn die van de iOS-app. Het werkplan staat in [PLAN.md](PLAN.md).

## Test-APK

Bij elke wijziging in `android/` bouwt GitHub een test-APK. Die vind je onder **Actions → Android → de laatste run → Artifacts → lightpod-test-apk**.

Het logo staat in `lightpod.svg`; het app-icoon (`app/src/main/res/drawable/ic_launcher_*.xml`) is daaruit gemaakt.

Zolang er geen vaste testsleutel is, heeft elke test-APK een andere sleutel. Android weigert dan een update met een andere sleutel, dus moet de oude app eerst weg (en daarmee je gegevens).

Een vaste testsleutel maakt Sander één keer (alleen hij kan secrets aanmaken):

```
keytool -genkeypair -v -keystore debug.keystore -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
base64 -i debug.keystore | tr -d '\n'
```

Zet de uitvoer van de tweede regel in GitHub → Settings → Secrets and variables → Actions als `LIGHTPOD_DEBUG_KEYSTORE_BASE64`. Dit is een testsleutel met het standaardwachtwoord van Android, niet de sleutel voor Google Play. Na de eerstvolgende test-APK hoeft de app daarna nooit meer verwijderd te worden voor een update.

## Zelf bouwen

Je hebt JDK 17 of nieuwer en de Android SDK nodig (bijvoorbeeld via Android Studio).

```
cd android
./gradlew assembleDebug
```

De APK staat dan in `app/build/outputs/apk/debug/`.

`./gradlew assembleRelease` maakt de verkleinde release-build (met R8). Die is nog niet ondertekend; zie fase 6.

De unittests (met verzonnen feeds, afleveringen en een nepspeler) draai je met:

```
./gradlew testDebugUnitTest
```

| Onderdeel | Versie |
|---|---|
| Android Gradle Plugin | 9.5.3 |
| Gradle | 9.6.1 |
| Kotlin | 2.4.21 |
| Compose BOM | 2026.12.00 |
| Media3 | 1.11.1 |
| minSdk / targetSdk / compileSdk | 26 (Android 8.0) / 36 (Android 16) / 37.2 |
