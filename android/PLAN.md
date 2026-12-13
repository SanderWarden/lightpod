# Lightpod voor Android: plan

Stand: 13 december 2026. Bron: de iOS-app in deze repository (`MyApp/`, Swift/SwiftUI), stand commit `171af35`. De Android-app komt in deze map, `android/`.

## In het kort

- Lightpod is een kleine iOS-podcastspeler van Sander: ongeveer 1.900 regels Swift, zonder externe bibliotheken. Het doel is zo weinig mogelijk batterij te gebruiken.
- De Android-versie wordt dezelfde app met hetzelfde gedrag, gebouwd als native Android-app in Kotlin. Er komen geen nieuwe functies bij. Iets gaat alleen anders als Android dat vereist (zie hoofdstuk 3).
- Het werk is verdeeld in zes fasen. Na elke fase is er iets op een telefoon uit te proberen.
- Een paar beslissingen liggen nog open (hoofdstuk 5).

## 1. Wat de iOS-app doet (de checklist voor Android)

Bovenaan staan drie tabbladen: **Episodes**, **Podcasts** en **Playlist**.

### Episodes

- Een kaart met wat er nu speelt: hoesje (52×52), naam van de podcast, titel van de aflevering, een knop voor afspelen/pauze en een knop voor 15 seconden terug. Is er nog niets gekozen, dan staat er "Choose an episode in Podcasts".
  - Speelt de aflevering na een halve seconde nog niet, dan staat er "Starting…" onder de titel.
- Volg je nog geen podcasts, dan staat er in plaats van de lijst "You’re not following any podcasts yet." met de knop "Add podcasts", die naar het tabblad Podcasts gaat.
- **Recent Episodes**: afleveringen van gevolgde podcasts, nieuwste eerst, 50 tegelijk met de knop "Show More Episodes".
  - Een aflevering blijft één maand na publicatie zichtbaar. Ontbreekt de datum, dan telt de eerste keer dat de app hem zag.
  - Beluisterde afleveringen blijven altijd staan.
- **Verversknop**: zoekt alléén op jouw verzoek naar nieuwe afleveringen. Er is geen automatische controle op de achtergrond. Tijdens het verversen wordt de knop een stopknop.
- **Downloads**: gedownloade afleveringen van de afgelopen maand, plus de gedownloade afleveringen die al beluisterd zijn.
- Foutmeldingen staan als grijze tekst onderaan.

### Podcasts

- Een zoekveld voor een podcastnaam of een RSS-link.
  - Op naam zoeken gaat via Apple's podcastdirectory, met land NL en hooguit 25 resultaten.
  - Een geplakte RSS-link opent de feed direct.
- De lijst **Following** met gevolgde podcasts. Is die leeg, dan staat er een korte uitleg.
- De podcastpagina heeft:
  - een terugknop, de titel en de knop Follow/Unfollow;
  - de schakelaar "All Episodes / Downloaded (n)", alleen als er downloads zijn;
  - afleveringen met hun datum, 50 tegelijk voor gevolgde podcasts.

### Playlist

- De afleveringen staan in de volgorde waarin je ze toevoegde.
- Speel je vanuit de playlist, dan start na afloop automatisch de volgende aflevering.

### Elke afleveringsregel

- Tikken = afspelen. Tik je op de aflevering die nu speelt, dan pauzeert hij.
- De aflevering die nu speelt heeft een teal titel. Op de podcastpagina wordt het play-icoontje dan een pauze-icoontje.
- **+** zet de aflevering in de playlist. Staat hij er al in, dan zie je ✓ (of – op het Playlist-tabblad).
- Met de downloadknop download je de aflevering. Tijdens het downloaden draait een wieltje, daarna verschijnt een mint pijltje.
- De prullenbak verwijdert de download.
- Bij grote letters schuiven de knoppen onder de titel, rechts uitgelijnd.

### Afspelen

- De app onthoudt per aflevering waar je was en gaat daar verder. De positie wordt opgeslagen bij pauze en zodra de app naar de achtergrond gaat.
- Een aflevering telt als "beluisterd" zodra hij begint te spelen.
- Pauzeer je terwijl een aflevering nog aan het starten is, dan stopt het laden helemaal.
- Lukt het niet om de opgeslagen positie te lezen, dan meldt de app "Couldn’t restore your listening position." en begint hij vooraan.
- Een gedownloade aflevering speelt van het toestel; de rest wordt gestreamd.
- Op het vergrendelscherm en met de koptelefoonknoppen werken afspelen, pauze, afspelen/pauze en 15 seconden terug. Vooruitspoelen en snelheid zitten er nog niet in (zie "Komt nog" en "Nog niet bevestigd" hieronder).
- Een telefoongesprek of ander geluid pauzeert de aflevering. Daarna speelt hij verder als het systeem dat aangeeft. Haal je de koptelefoon eruit, dan pauzeert hij.
- De app heeft nog **geen afspeelbalk** en toont niet hoeveel tijd er over is. Dat is geen bewuste keuze: Sander wil een afspeelbalk, en waarschijnlijk ook de resterende tijd (zie "Komt nog" hieronder).
- Na een herstart weet de app nog welke aflevering je het laatst koos.

### Onder de motorkap

- **RSS lezen**:
  - hooguit 150 afleveringen per feed;
  - dubbele audiolinks worden weggelaten;
  - een aflevering wordt herkend aan zijn audiolink of zijn `guid`;
  - het hoesje komt uit `itunes:image` of `image/url`.
- **Verversen**:
  - hooguit 3 feeds tegelijk, en hooguit 1 per server;
  - de app stuurt `If-None-Match`/`If-Modified-Since` mee, zodat een ongewijzigde feed niets downloadt (antwoord 304);
  - resultaten worden in groepjes van 5 opgeslagen.
- **Hoesjes**: hooguit 2 MB downloaden, verkleinen tot 160 px en als PNG in de cache bewaren.
- **Downloads**: in de opslag van de app. De bestandsnaam is de SHA-256 van de audiolink. Downloads gaan niet mee in back-ups.
- **Opslag**: één SQLite-database met de tabellen `podcasts`, `episodes`, `validators`, `history` en `collection_items`.
- **Uiterlijk**:
  - het donkere thema staat altijd aan;
  - de kaarten hebben donkergroen (≈ `#0B3330`). De accentkleur van de hele app is Apple's systeemkleur mint, met teal voor wat er nu speelt;
  - de inhoud is hooguit 520 punten breed (voor tablets).
- **Taal**: alleen Engels.
- Geen account, geen analytics, geen advertenties.

### Wat Sander zelf heeft vastgelegd

In de winkeltekst (`AppStore/en-US/description.txt`) schrijft Sander:

> "I only add new features if they save battery. If it uses more power, I leave it out."

In de winkeltekst en het privacybeleid (`PRIVACY.md`) staat verder:

- Je bepaalt zelf wanneer de app naar nieuwe afleveringen zoekt en welke afleveringen je downloadt. Er is dus geen automatisch verversen of downloaden, en daardoor ook geen melding bij nieuwe afleveringen.
- Je kunt luisteren zonder account.
- Geen analytics, advertenties of trackers.

Voor Android geldt hetzelfde.

### Komt nog (Sander, 13 december 2026)

Deze dingen ontbreken in de iOS-app, maar niet met opzet. Sander wil ze wel:

- **een afspeelbalk**: "Ja, die komt wel, ik stoorde me er al aan";
- **een knop voor 15 seconden vooruit**: "Ja, wil ik allemaal";
- **de resterende tijd**, bijvoorbeeld "51 min remaining". Sanders "wil ik allemaal" lijkt dit mee te nemen, maar hij heeft het niet apart bevestigd. Vraag het na, en spreek af hoe het eruitziet.

Ze komen eerst in de iOS-app en daarna op dezelfde manier in Android (hoofdstuk 6). Ook waar de vooruitknop komt (in de app, op het vergrendelscherm, in de melding) volgt de iOS-versie.

### Nog niet bevestigd

Een functie die in de iOS-app ontbreekt, is niet vanzelf een bewuste keuze. Van deze dingen weten we niet of Sander ze wil:

- afspeelsnelheid;
- hoofdstukken;
- synchronisatie tussen apparaten.

Bouw ze niet zonder overleg, maar noem ze ook geen bewuste keuze. Vraag het Sander (hoofdstuk 5).

## 2. Technische keuze

**Besloten: een native Android-app in Kotlin.**

| iOS (Sander) | Android |
|---|---|
| SwiftUI | Jetpack Compose |
| AVPlayer + AVAudioSession | Media3 ExoPlayer |
| MPRemoteCommandCenter / Now Playing | Media3 `MediaSessionService` (melding, vergrendelscherm, koptelefoonknoppen) |
| SQLite3, rechtstreeks | Androids ingebouwde SQLite, rechtstreeks, met dezelfde tabellen en queries |
| URLSession | `HttpURLConnection` (ingebouwd) |
| XMLParser | SAX-parser (`javax.xml.parsers`, ingebouwd; werkt net als XMLParser element voor element) |
| CryptoKit SHA256 | `MessageDigest` (ingebouwd) |
| ImageIO-miniatuur | `BitmapFactory` (ingebouwd) |
| UserDefaults | `SharedPreferences` (ingebouwd) |

De enige externe bibliotheken zijn AndroidX/Compose en Media3, allebei van Google. (Kotlin-coroutines, voor werk op de achtergrond, zitten al in Compose en worden alleen bij naam genoemd.) Room, OkHttp, Coil, Hilt, Firebase en analytics gebruiken we niet. Dat sluit aan bij de iOS-versie, die ook niets van buiten gebruikt.

Alleen de unittests gebruiken drie hulpmiddelen die niet in de app komen: JUnit, een gewone SQLite (`sqlite-jdbc`) en `org.json`. De tests draaien op de bouw-pc, waar Androids eigen SQLite en JSON ontbreken.

**Waarom niet Expo/React Native?**

- Er draait dan een extra JavaScript-motor mee. Dat kost geheugen en batterij, en juist daar draait Lightpod om.
- Achtergrondaudio zou dan via een extra bibliotheek lopen. Media3 is Googles eigen standaard daarvoor.
- De Swift-code laat zich bijna regel voor regel naar Kotlin vertalen, zodat Sander beide versies naast elkaar kan lezen.
- Het nadeel: iOS en Android blijven twee aparte codebases. Elke wijziging moet in beide gemaakt worden.

**Bestandsindeling**, met dezelfde namen als in iOS waar dat kan:

```
android/app/src/main/java/nl/sandergrootendorst/lightpod/
  MainActivity.kt      ← MyApp.swift
  Catalog.kt           ← Catalog.swift        (zoeken, RSS, hoesjes)
  EpisodeArchive.kt    ← EpisodeArchive.swift (SQLite)
  Library.kt           ← AudioCache.swift     (bibliotheek, downloads, verversen)
  Playback.kt          ← Playback.swift       (afspeelstatus in de app)
  PlaybackService.kt   ← nieuw: de mediadienst van Android
  ui/                  ← ContentView.swift    (schermen)
```

**Minimale Android-versie**: Android 8.0 (API 26), besloten.

- De iOS-code gebruikt in vier queries SQL-"UPSERT" (`ON CONFLICT … DO UPDATE`): positie opslaan, als beluisterd markeren, de feed-validators opslaan en afleveringen samenvoegen. Androids ingebouwde SQLite kent dat pas vanaf Android 11.
- Die queries schrijven we om naar `INSERT OR IGNORE` + `UPDATE`. Dan werkt alles vanaf Android 8.
- De rest van de SQL werkt vanaf Android 8 (rijvergelijkingen, expressie-index, partiële index).

**targetSdk**: wat Google Play eist op het moment dat we publiceren. Dat controleren we in fase 6.

## 3. Wat op Android anders moet

1. **Een melding tijdens het afspelen.**
   - Android staat achtergrondaudio alleen toe met een zichtbare mediamelding (een foreground service van het type `mediaPlayback`).
   - In die melding komen dezelfde knoppen als op het vergrendelscherm van iOS. Nu zijn dat afspelen/pauze en 15 seconden terug.
   - Mediameldingen hebben op Android 13+ geen toestemmingsvraag nodig.
   - Bij pauze mag je de melding wegvegen, en dan stopt de dienst.
2. **De telefoon wakker houden met het scherm uit.**
   - Speelt er een gedownloade aflevering, dan blijft alleen de processor aan (`WAKE_MODE_LOCAL`).
   - Bij streamen blijft ook de wifi aan (`WAKE_MODE_NETWORK`).
   - Dit geldt alleen zolang er iets speelt; bij pauze laat de app het los. Streamen kost dus meer batterij dan downloaden, net als op iOS.
3. **Bufferen tijdens pauze.**
   - iOS zet het netwerk uit tijdens pauze (`canUseNetworkResourcesForLiveStreamingWhilePaused = false`).
   - ExoPlayer laadt standaard tot ongeveer 50 seconden vooruit. Dat begrenzen we, en tijdens pauze laden we niets bij.
   - De precieze waarden meten we in fase 5.
4. **De terugknop van Android.**
   - Op een podcastpagina ga je terug naar de lijst.
   - Op een ander tabblad ga je naar Episodes.
   - Op Episodes sluit de app.
5. **Back-up.** De database en de instellingen gaan mee in Androids back-up, de downloads en de cache niet (via `dataExtractionRules`). Dat is hetzelfde als op iOS.
6. **Geen migratiecode.** iOS zet oude opslag (UserDefaults) om naar SQLite, in migraties 1 tot en met 3. Android heeft die oude opslag nooit gehad. Het begint dus schoon, met hetzelfde tabelontwerp en een eigen schemaversie.
7. **Downloads gebeuren in de app zelf, net als op iOS.**
   - Stopt Android de app op de achtergrond, dan stopt ook een lopende download en tik je opnieuw.
   - We stappen alleen over op de DownloadManager van het systeem als dit in de praktijk stoort.
8. **Het icoon.**
   - Android gebruikt een "adaptive icon": een voorgrond en een achtergrond, die het systeem uitsnijdt als cirkel of afgeronde vorm.
   - De achtergrond is `#0F3230`. De voorgrond is de teal play-driehoek (`#00C2AC`) met de veer.
   - Die voorgrond moet kleiner. De punten van de driehoek liggen nu op een cirkel van ongeveer 91% van de breedte, terwijl de veilige zone een cirkel van 61% is. Op ronde iconen zouden de punten dus worden afgesneden.
   - Daarom zetten we de driehoek opnieuw in het midden (nodig: een cirkel van ~83%) en verkleinen we hem tot ongeveer 70%. We controleren dat met een ronde en een afgeronde uitsnede.
   - Er komt ook een monochrome laag bij, voor de thema-iconen van Android 13+.
   - De bron is `android/lightpod.svg`. Uitgewerkt in fase 0: de driehoek staat op het middelpunt van zijn omsluitende cirkel en is verkleind tot een cirkel van 60 dp, zodat hij net zo groot oogt als op iOS en binnen de veilige zone van 66 dp blijft (`res/drawable/ic_launcher_*.xml`).

## 4. Fasen

Een fase is klaar als het bouwen en de tests lukken en de lijst onder "Klaar als" op een echte telefoon is nagelopen. Sander vergelijkt het gedrag met iOS.

### Fase 0: basis en bouwstraat

- Een Gradle-project in `android/` (Kotlin en Compose) met een versiecatalogus en een eigen `android/.gitignore`. Media3 komt er pas in fase 2 bij, als het afspelen gebouwd wordt.
- Een GitHub Actions-workflow (`.github/workflows/android.yml`) die alleen draait als er iets in `android/` verandert. Die bouwt een test-APK, te downloaden onder **Actions → laatste run → Artifacts**, zonder Android Studio. Voor deze openbare repository is dat gratis.
- Een vaste testsleutel als GitHub-secret, nooit in de code. Zo installeer je een nieuwe test-APK over de oude heen zonder eerst te verwijderen, en blijven de gegevens bewaard. Alleen Sander kan secrets instellen, want hij is de eigenaar.
- Bouwen op een eigen pc kan ook, met Android Studio of de Gradle-wrapper.
- In de cloudomgeving van Claude lukt bouwen niet, omdat de downloadserver van de Android SDK (`dl.google.com`) daar geblokkeerd is.
- **Klaar als:** de APK installeert en een leeg donker scherm met drie tabbladen toont.

We wijken af van de oorspronkelijke volgorde (eerst de hele gegevenslaag, dan afspelen, dan alle schermen). Nu bouwen we per stuk dat op de telefoon te proberen is: eerst zoeken en volgen, dan afspelen.

### Fase 1: zoeken en volgen

- `Catalog.kt`: zoeken via Apple (land NL, hooguit 25 resultaten, alleen met feed) en de RSS-lezer met precies de regels van iOS.
- `EpisodeArchive.kt`: dezelfde tabellen en queries als iOS, met de UPSERT-omzetting. Volgen overleeft een herstart.
- `Library.kt`: volgen/ontvolgen en de verversknop (alleen op verzoek, 3 tegelijk, 1 per server, `If-None-Match`/`If-Modified-Since`, opslaan per 5).
- Schermen:
  - Podcasts: zoekveld (naam of RSS-link), zoekresultaten, de podcastpagina met Follow/Unfollow en de afleveringen (50 tegelijk voor gevolgde podcasts), de lijst Following en de lege staat;
  - Episodes: Recent Episodes (50 per pagina, Show More Episodes), de verversknop en de lege staat met "Add podcasts".
- Afleveringsregels tonen alleen tekst: titel met podcastnaam (Episodes) of datum (podcastpagina).
- Nog niet: afspelen, de nu-spelend-kaart, de knoppen voor playlist en downloaden, Downloads, hoesjes.
- Unittests met verzonnen feeds en zoekresultaten. Ze testen:
  - de grens van 150 afleveringen, dubbele audiolinks, herkenning op `guid`;
  - datums, hoesje-links, het 304-antwoord;
  - de verloopdatum van één maand, beluisterd blijft staan;
  - de paginering en de recente lijst;
  - volgen na een herstart, en het verversen (3 tegelijk, 1 per server, groepjes van 5, stoppen).
- De GitHub-workflow draait eerst de unittests en bouwt daarna de test-APK.
- **Klaar als** op de telefoon:
  - zoeken op naam resultaten geeft, en een geplakte RSS-link de podcast opent;
  - volgen werkt en de podcast na het wegvegen en opnieuw openen van de app nog onder Following staat;
  - de afleveringen onder Episodes staan, met Show More bij meer dan 50;
  - de verversknop nieuwe afleveringen ophaalt en tijdens het verversen een stopknop is;
  - de terugknop van Android werkt zoals in hoofdstuk 3.

### Fase 2: afspelen

- `PlaybackService` (Media3) en `Playback.kt` regelen:
  - kiezen, afspelen/pauze en 15 seconden terug;
  - de positie onthouden en herstellen (de twee overige UPSERT-queries: positie en beluisterd);
  - "beluisterd" markeren en de laatste aflevering onthouden;
  - een stream afspelen;
  - foutmeldingen.
- De kaart met wat er nu speelt, en tikken op een afleveringsregel.
- Heeft de iOS-app op dat moment al de afspeelbalk, 15 seconden vooruit of de resterende tijd (hoofdstuk 1, "Komt nog"), dan horen die ook in deze fase. Anders komen ze later, via `android/IOS-SYNC.md`.
- **Klaar als** dit op de telefoon werkt:
  - 30 minuten luisteren met het scherm uit;
  - pauze en verder via een Bluetooth-knop;
  - een telefoontje onderbreekt en daarna gaat het verder;
  - koptelefoon eruit betekent pauze;
  - na het wegvegen en weer openen van de app staat hij op dezelfde plek.

### Fase 3: playlist en afwerking van de schermen

- De Playlist, met automatisch verder in de playlist, en de knop + / ✓ / – in elke afleveringsregel.
- Foutteksten, het donkere thema en de kleuren. (Het icoon is al klaar, sinds fase 0.)
- De teksten staan in `strings.xml`, in het Engels en met dezelfde zinnen als iOS, zodat vertalen later makkelijk is.
- Toegankelijkheid: dezelfde knoplabels als op iOS (voor TalkBack) en knoppen van minstens 48 dp.
- **Klaar als:** alles uit hoofdstuk 1 behalve downloads en hoesjes op de telefoon werkt.

### Fase 4: downloads en hoesjes

- Downloaden en verwijderen, de lijst Downloads op Episodes, een gedownloade aflevering afspelen, "Downloaded (n)", de cache voor hoesjes en het uitsluiten van back-ups.
- **Klaar als:**
  - een download in vliegtuigmodus afspeelt;
  - verwijderen het bestand echt weghaalt.

### Fase 5: batterij meten en afwerken

- Meten met `adb shell dumpsys batterystats` en de Energy Profiler van Android Studio. We controleren dat:
  - de app tijdens pauze de telefoon niet wakker houdt en niets via het netwerk doet;
  - de dienst stopt na pauze;
  - er niets op de achtergrond gebeurt als er niets speelt.
- De buffer bijstellen, en eventueel de APK verkleinen met R8.
- Een vergelijkingsronde met Sander: gedraagt de app zich zoals op iOS?

### Fase 6: publiceren in Google Play

- Een ondertekeningssleutel (Play App Signing) en een release-bestand (AAB).
- Play Console:
  - de winkeltekst: de bestaande `AppStore/en-US/description.txt` werkt ook hier;
  - screenshots, een icoon van 512 px en de link naar het privacybeleid;
  - het formulier "Data safety": geen account en geen analytics. Zoektermen gaan naar Apple, feeds en audio naar de makers van de podcasts.
- We publiceren via Sanders Google Play-account. Is dat een persoonlijk account dat na 13 november 2023 is aangemaakt, dan eist Google eerst een gesloten test met minstens 12 testers, 14 dagen lang. Plan dat op tijd in. Voor een organisatie-account of een ouder persoonlijk account geldt die eis niet.
- Het privacybeleid (`PRIVACY.md`) klopt grotendeels ook voor Android. Alleen de zin over back-ups moet erbij voor Android.

## 5. Beslissingen

### Besloten (13 december 2026)

- **Techniek:** een native Android-app in Kotlin (hoofdstuk 2).
- **Google Play:** we publiceren via Sanders Google Play-account.
- **Minimale Android-versie:** Android 8.0 (API 26).
- **Taal:** Engels, zoals de iOS-app.
- **Zoekland:** NL, zoals de iOS-app. Verandert dat in iOS, dan verandert het in Android mee.
- **Code:** iOS en Android staan in deze repository.
- **Pakketnaam (`applicationId`):** `nl.sandergrootendorst.lightpod`, net als de iOS-app (`PRODUCT_BUNDLE_IDENTIFIER`). Na de eerste publicatie in Google Play kan die niet meer veranderen.
- **Logo:** `android/lightpod.svg` is de bron van het Android-icoon.
- **Afspeelbalk en 15 seconden vooruit:** komen er, eerst in iOS (hoofdstuk 1, "Komt nog").

### Nog open

1. **Wat voor Play-account het is.**
   - Een organisatie-account, of een persoonlijk account van vóór 13 november 2023: geen extra eis.
   - Een persoonlijk account van daarna: Google eist eerst een gesloten test met minstens 12 testers, 14 dagen lang (fase 6).
2. **Licentie** voor de repository, en een afspraak over het gebruik van de Android-code.
3. **De resterende tijd:** komt die er, en hoe ziet hij eruit?
4. **Afspeelsnelheid, hoofdstukken en synchronisatie:** wil Sander die wel of niet (hoofdstuk 1, "Nog niet bevestigd")?

## 6. Gelijk blijven met iOS

- iOS en Android staan in dezelfde repository. De Android-versie gaat uit van de iOS-stand `171af35`.
- Verandert er iets in het gedrag van de iOS-app, dan krijgt Android dezelfde wijziging, in dezelfde pull request of in een pull request er direct achteraan.
- Kan dat niet meteen, dan komt er een regel in `android/IOS-SYNC.md`, met de iOS-commit en wat er nog moet.
- Gedeelde bestanden (`PRIVACY.md`, `AppStore/`, het icoon) bestaan maar één keer.

## 7. Testen op een telefoon

- Na elke fase de lijst onder "Klaar als" nalopen.
- Een test-APK installeren gaat zo: GitHub → Actions → laatste run → Artifacts. Zet de APK op de telefoon en installeer hem. Daarvoor moet één keer "installeren uit onbekende bron" aan.
