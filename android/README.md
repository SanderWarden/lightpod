# Lightpod voor Android

De Android-versie van Lightpod. Het doel is hetzelfde gedrag als de iOS-app in deze repository (`MyApp/`), met zo weinig mogelijk batterijgebruik.

Status: fase 6, publiceren voorbereid (zie [PUBLICEREN.md](PUBLICEREN.md)); er is nog niets gepubliceerd. Fase 5: batterij meten en afwerken. Hoe je meet staat in [BATTERIJ.md](BATTERIJ.md), de vergelijking met iOS in [VERGELIJKING.md](VERGELIJKING.md). De app heeft het Lightpod-icoon. Je kunt podcasts zoeken (of een RSS-link plakken), volgen en hun recente afleveringen zien en verversen. Tik op een aflevering om hem af te spelen: het afspelen begint meteen, het bewaren volgt daarna. De app onthoudt per aflevering waar je was. Afspelen werkt ook met het scherm uit, via de melding, het vergrendelscherm en de koptelefoonknoppen. Veeg een aflevering een stukje opzij voor een knop, of helemaal door om die meteen uit te voeren: naar rechts zet hem in de playlist en downloadt hem; naar links haalt hem weg (uit Recent Episodes, uit de playlist, of de download). Met Edit op Playlist sleep je de afleveringen in een andere volgorde. Na afloop start vanzelf de volgende aflevering uit de lijst waaruit je koos: Recent Episodes, een podcastpagina of de playlist. Dat werkt ook na een herstart van de app. Het ontwerp is dat van Ralf ("Lightpod – compact redesign"), op iOS en Android gelijk (tot en met iOS-commit `1b68762`): onderaan een platte spelerbalk met afspelen/pauze, en daaronder de tabbladen Episodes, Shows en Playlist met pictogram en naam. Tik op de spelerbalk voor het afspeelblad met de schuifbalk, een slaaptimer, 15 seconden terug en vooruit, en "…" met de shownotes. Afleveringen staan in de lijst met het hoesje van hun podcast ervoor; ook elke podcast toont zijn hoesje. Hoesjes laden hooguit twee tegelijk. Op Shows staat het zoekveld vast onderaan, ook op een podcastpagina, met links het land waarin je zoekt. Met grote systeemletters schuift het afspeelblad, zodat de knoppen bereikbaar blijven. Lukt afspelen niet, komt er binnen 15 seconden geen geluid, of hapert een stream langer dan 8 seconden, dan kun je het met Retry opnieuw proberen. Lukt een download op het toestel niet, dan kies je bij Retry "Download again" of "Stream episode"; een download telt alleen als het af te spelen audio is. Lukt het openen van de bibliotheek niet, dan staat er Try again. Een gedownloade aflevering speelt ook zonder internet. Een nieuwe download komt achteraan in de playlist, en op een podcastpagina kies je "Downloaded (n)". Een afgelopen aflevering verdwijnt uit Recent Episodes; door naar links te vegen haal je er zelf een weg, meteen en zonder Undo. De klok in de kop van Episodes toont de laatste tien afleveringen die je hebt afgespeeld ("Recently played"). Trek de afleveringenlijst omlaag om te verversen; tijdens het verversen staat er één wieltje in beeld. Houd een aflevering ingedrukt voor "Play next": hij speelt dan direct na wat er nu speelt. Onder de knoppen in het afspeelblad staat wat er daarna komt. Een afgelopen aflevering gaat uit de playlist en zijn download wordt verwijderd. Afleveringen waar je al in zat, tonen "Resume · N min in". Op Shows staan tijdens het typen hooguit drie suggesties. Is een tabblad leeg, dan staat er een rustige melding met pictogram, op elk tabblad even hoog. Het systeemgebaar Terug brengt je van een podcast naar de lijst. Alle teksten staan in `strings.xml`, en de kleuren zijn die van de iOS-app. Het werkplan staat in [PLAN.md](PLAN.md).

## Test-APK

Bij elke wijziging in `android/` bouwt GitHub een test-APK. Die vind je onder **Actions → Android → de laatste run → Artifacts → lightpod-test-apk**.

Het logo staat in `lightpod.svg`; het app-icoon (`app/src/main/res/drawable/ic_launcher_*.xml`) is daaruit gemaakt.

GitHub Actions gebruikt de vaste testsleutel uit `LIGHTPOD_DEBUG_KEYSTORE_BASE64`. Test-APK’s met deze sleutel kunnen elkaar bijwerken met behoud van gegevens. Een installatie met een vroegere, tijdelijke sleutel kan Android eenmalig alleen na verwijderen vervangen. Bij verwijderen gaan lokale gegevens verloren.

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
