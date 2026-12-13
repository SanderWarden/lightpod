# Lightpod voor Android

Deze afspraken gelden voor alles in `android/`. Hier komt de Android-versie van Lightpod. De iOS-app staat in dezelfde repository (`MyApp/`, `Configuration/`, het Xcode-project). Het werkplan staat in PLAN.md.
Leg wijzigingen uit in begrijpelijk Nederlands, zonder vakjargon.

## Uitgangspunten

- Het gedrag is gelijk aan de iOS-app. Voeg geen functies toe en laat er geen weg zonder overleg met Sander. Iets mag alleen anders als Android dat vereist (PLAN.md, hoofdstuk 3).
- Ontbreekt iets in de iOS-app, dan is dat niet vanzelf een bewuste keuze. Noem iets alleen "bewust niet" als Sander dat zelf zegt of schrijft. Twijfel je, vraag het dan. Wat er nog komt en wat nog niet bevestigd is, staat in PLAN.md, hoofdstuk 1.
- Verander geen iOS-bestanden en geen gedeelde bestanden (`PRIVACY.md`, `AppStore/`, `.gitignore` in de root) zonder dat Sander erom vraagt.
- Batterij gaat boven alles:
  - geen achtergrondtaken buiten het afspelen;
  - geen automatisch verversen of downloaden;
  - geen wakelock tijdens pauze.
- Alleen AndroidX/Compose en Media3. Een andere bibliotheek komt er alleen bij met een concrete reden en na akkoord.
- Geen analytics, tracking, advertenties of account.
- Verandert het gedrag van de iOS-app, dan krijgt Android dezelfde wijziging. Lukt dat niet meteen, zet het dan in `android/IOS-SYNC.md`.

## Werkwijze

- Begin met de Git-status en de relevante diff. Behoud bestaand werk.
- Werk op een aparte tak en lever via een pull request. Push niet rechtstreeks naar `main`.
- Doe niet zonder opdracht:
  - committen of pushen;
  - publiceren of uploaden naar Google Play;
  - installeren op een telefoon.
- Deze repository is openbaar:
  - nooit sleutels, wachtwoorden of keystores in de code of in logs;
  - de ondertekeningssleutel staat alleen in GitHub-secrets of lokaal buiten Git.
- Controleer onbekende API's van Android, Media3 of Compose tegen de gebruikte versie en de primaire documentatie.
- Test met verzonnen feeds en fixtures. Gebruik geen echte luistergegevens van een toestel.
- De repository gebruikt het SHA-256-formaat van Git. Gebruik een recente Git-versie.

## Bouwen

- Draai nooit twee Gradle-builds tegelijk op dezelfde machine, en zet Gradle op hooguit 8 workers.
- Geef langlopende tooling een expliciete timeout, of laat het niet-interactief draaien.
- Builds en tests bewijzen geen werking van afspelen, achtergrond of meldingen. Daarvoor is de telefoonchecklist van de fase nodig (PLAN.md).
- Meld eerlijk welke checks ontbreken.
