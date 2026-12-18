# Lightpod voor Android: plan

Stand: 13 december 2026. Bron: de iOS-app in deze repository (`MyApp/`, Swift/SwiftUI), stand commit `171af35`, bijgewerkt met `01ac5ca` (minispeler, schuifbalk en tussentijds opslaan) `a1a3bff` (blijven op het tabblad, Retry, alle downloads), `181c08d` (slaaptimer), `f9a91c4` (eenvoudiger schermen) en `86c484e` (tikken op de schuifbalk). De Android-app komt in deze map, `android/`.

## In het kort

- Lightpod is een kleine iOS-podcastspeler van Sander: ongeveer 1.900 regels Swift, zonder externe bibliotheken. Het doel is zo weinig mogelijk batterij te gebruiken.
- De Android-versie wordt dezelfde app met hetzelfde gedrag, gebouwd als native Android-app in Kotlin. Er komen geen nieuwe functies bij. Iets gaat alleen anders als Android dat vereist (zie hoofdstuk 3).
- Het werk is verdeeld in zes fasen. Na elke fase is er iets op een telefoon uit te proberen.
- Een paar beslissingen liggen nog open (hoofdstuk 5).

## 1. Wat de iOS-app doet (de checklist voor Android)

Bovenaan staan drie tabbladen: **Episodes**, **Podcasts** en **Playlist**.

### Episodes

- Geen grote titel en geen kaart met wat er nu speelt meer (sinds `f9a91c4`): dat laat de minispeler onderaan zien (zie Afspelen).
- Volg je nog geen podcasts, dan staat er in plaats van de lijst "You’re not following any podcasts yet." met de knop "Add podcasts", die naar het tabblad Podcasts gaat.
- **Recent Episodes**: afleveringen van gevolgde podcasts, nieuwste eerst, 50 tegelijk met de knop "Show More Episodes".
  - Een aflevering blijft één maand na publicatie zichtbaar. Ontbreekt de datum, dan telt de eerste keer dat de app hem zag.
  - Beluisterde afleveringen blijven altijd staan.
- **Verversknop**: zoekt alléén op jouw verzoek naar nieuwe afleveringen. Er is geen automatische controle op de achtergrond. Tijdens het verversen wordt de knop een stopknop.
- **Downloads**: alle gedownloade afleveringen, nieuwste download eerst (sinds `a1a3bff`; daarvoor alleen die van de afgelopen maand en de beluisterde).
- Foutmeldingen staan als grijze tekst onderaan.

### Podcasts

- Een zoekveld voor een podcastnaam of een RSS-link (sinds `f9a91c4` zonder de groene kop met de plaat erboven).
  - Op naam zoeken gaat via Apple's podcastdirectory, met land NL en hooguit 25 resultaten.
  - Een geplakte RSS-link opent de feed direct.
- De lijst **Following** met gevolgde podcasts. Is die leeg, dan staat er een korte uitleg.
- De podcastpagina heeft:
  - een terugknop, de titel (kleiner, zonder groene kaart sinds `f9a91c4`) en de knop Follow/Unfollow;
  - de schakelaar "All Episodes / Downloaded (n)", alleen als er downloads zijn;
  - afleveringen met hun datum, 50 tegelijk voor gevolgde podcasts.

### Playlist

- De afleveringen staan in de volgorde waarin je ze toevoegde. Met Edit zet je ze in een andere volgorde (sinds iOS `3704d72`).
- Speel je vanuit de playlist, dan start na afloop automatisch de volgende aflevering.

### Elke afleveringsregel

- Tikken = afspelen. Tik je op de aflevering die nu speelt, dan pauzeert hij.
- Links staat een rondje met een play-icoontje (sinds `f9a91c4` in elke regel, daarvoor alleen op de podcastpagina). De aflevering die nu speelt heeft een teal titel en een pauze-icoontje.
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
- Op het vergrendelscherm en met de koptelefoonknoppen werken afspelen, pauze, afspelen/pauze en 15 seconden terug of vooruit. Meer niet: geen schuiven en geen snelheid.
- Een telefoongesprek of ander geluid pauzeert de aflevering. Daarna speelt hij verder als het systeem dat aangeeft. Haal je de koptelefoon eruit, dan pauzeert hij.
- **Minispeler** (sinds iOS-commit `01ac5ca`): zodra er een aflevering gekozen is, staat onderaan elk tabblad een balk met:
  - de podcast, de titel en de status: "Starting…" als het na een halve seconde nog niet speelt, anders de resttijd ("12 min remaining");
  - de slaaptimer, 15 seconden terug, 15 seconden vooruit en afspelen/pauze;
  - een **schuifbalk** met de verstreken tijd en de lengte. Laat je de schuifbalk los, dan springt de aflevering naar die plek; tikken op de balk springt meteen (sinds `86c484e`).
- **Slaaptimer** (sinds `181c08d`): het maantje in de minispeler. Kies 15, 30, 45 of 60 minuten, of "End of episode"; daarna pauzeert de aflevering. Bij "End of episode" gaat de playlist niet verder, en kies je een andere aflevering, dan vervalt die keuze. Staat er een timer, dan is het maantje gevuld en staat in het menu wanneer hij stopt, met "Cancel timer".
- De schuifbalk en de resttijd lopen alleen mee (één keer per seconde) als de app in beeld is. Op de achtergrond wordt niets bijgewerkt.
- Na elke 5 minuten luisteren wordt de positie tussentijds opgeslagen. Op de achtergrond gebeurt dat met een markering op die plek in de aflevering, zonder steeds te controleren.
- Lukt afspelen niet, dan staat er "Couldn’t play episode" onder de titel en toont de minispeler in plaats van zijn knoppen de knop "Retry" (sinds `a1a3bff`).
- Kies je een aflevering op het tabblad Podcasts of Playlist, dan blijf je op dat tabblad; de minispeler laat zien wat er speelt (sinds `a1a3bff`; daarvoor ging de app naar Episodes).
- Voor ontwikkelaars: de tijd van "afspelen" tot "er klinkt geluid" is te meten ("Play to player start"; op Android in de profiler van Android Studio, vanaf Android 10). Er gaat niets het toestel uit.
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

### Bewust níet

Sanders regel is: "alleen functies die batterij besparen". Daarom zitten deze dingen er niet in:

- automatisch verversen of downloaden;
- meldingen bij nieuwe afleveringen;
- afspeelsnelheid en hoofdstukken (15 seconden vooruit kan sinds `01ac5ca` wel);
- synchronisatie en een account.

Voor Android geldt hetzelfde.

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
   - In die melding komen alleen afspelen/pauze en 15 seconden terug en vooruit.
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
6. **Geen migratiecode.** iOS zet oude opslag (UserDefaults) om naar SQLite, in migraties 1 tot en met 3. Android heeft die oude opslag nooit gehad. Het begint dus schoon, met hetzelfde tabelontwerp en een eigen schemaversie. Komt er een tabel bij (versie 2: `hidden_recent`, iOS `21645f8`), dan voert Android bij de upgrade het hele schema opnieuw uit; alles daarin is "IF NOT EXISTS", net als iOS bij elke start.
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
9. **Automatisch verder in een lijst met het scherm uit.**
   - Op Android mag een app op de achtergrond alleen geluid blijven maken zolang de melding "op de voorgrond" staat. Media3 haalt de melding van de voorgrond zodra de speler stilstaat, en vanaf Android 12 mag een app op de achtergrond daar niet meer zelf naar terug.
   - Tussen het einde van een aflevering en het begin van de volgende uit de lijst (sinds iOS `b6ced42` elke lijst, daarvoor alleen de playlist) staat de speler even stil. Zonder maatregel zou de volgende aflevering met het scherm uit dus niet starten.
   - Daarom ziet de melding de speler tijdens die overstap als "aan het laden" (`Playback.advancing`, `SessionPlayer.handover` in `PlaybackService.kt`). Pauzeer je, gaat er iets mis of kies je iets anders, dan vervalt dat meteen.
   - Of er een volgende is, blijkt pas aan het eind: soms zoekt de app hem op in het archief. Is er geen, dan laat de melding meteen los.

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
- Uitgewerkt (december 2026), met Media3 1.11.1:
  - `Playback.kt` bevat alle keuzes van `Playback.swift`; de speler zit erachter (`AudioPlayer`), zodat de keuzes met een nepspeler te testen zijn.
  - `PlaybackService.kt` bevat de speler (ExoPlayer) en de mediadienst. Opdrachten van de melding, het vergrendelscherm en de koptelefoon lopen via `Playback`, net als `MPRemoteCommandCenter` op iOS. Alleen afspelen, pauze, afspelen/pauze en 15 seconden terug; er is geen schuifbalk.
  - Bij pauze gaat de dienst meteen van de voorgrond (Media3 wacht standaard 10 minuten). Veeg je de melding weg, dan laat de app de aflevering los en stopt de dienst.
  - De buffer laadt bij tot 40 seconden vooruit en begint pas weer onder 20 seconden. Tijdens pauze laadt hij niets.
  - Media3 regelt de audiofocus: een telefoontje onderbreekt en daarna gaat hij vanzelf verder; een andere app die gaat spelen pauzeert de aflevering. Tijdens een telefoontje blijft de pauzeknop staan (op iOS verandert hij in een afspeelknop): de aflevering is dan niet gepauzeerd, alleen onderbroken.
  - De positie, ook bij een onderbreking, wordt opgeslagen. De laatst gekozen aflevering staat in SharedPreferences.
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
- Uitgewerkt (december 2026):
  - Het tabblad Playlist (`ui/PlaylistScreen.kt`): de afleveringen in de volgorde van toevoegen, en de lege staat. (Na kiezen ging de app eerst naar Episodes; sinds iOS `a1a3bff` blijf je op het tabblad.) Kies je daar een aflevering, dan start na afloop de volgende uit de playlist zoals die op dat moment is (`Playback.select` met `PlaybackSource.Playlist`, sinds iOS `50d7d2f`; daarvoor `Playback.playFromPlaylist`). Is het de laatste, of haalde je hem intussen uit de playlist, dan stopt het afspelen.
  - Elke afleveringsregel heeft de knop + / ✓ (op het Playlist-tabblad –), met de labels "Add to playlist" en "Remove from playlist". De playlist staat in `collection_items`, net als op iOS, en blijft na een herstart bewaard.
  - Is de titel naast de knoppen smaller dan 186 punten (meegeschaald met de lettergrootte), dan schuiven de knoppen onder de titel, rechts uitgelijnd. Zo werkt `ViewThatFits` op iOS ook.
  - Alle teksten staan in `strings.xml`, ook de meldingen van `Library` en `Playback`. Die geven nu een melding-type door (`Message.kt`), en het scherm zoekt de zin op.
  - Kleuren: de waarden uit Apple's Human Interface Guidelines (juni 2025, iOS 26) voor de donkere stand. Mint is `#00DAC3`, teal `#00D2E0`, grijze tekst `#EBEBF5` op 60% en scheidingslijnen `#545458` op 60%. Op iOS 17 en 18 zien mint en teal er iets anders uit.
  - Knoppen zijn minstens 48 dp; de wisknop in het zoekveld was 40 dp.
  - Het automatisch verder spelen met het scherm uit vraagt een Android-maatregel (hoofdstuk 3, punt 9).
- **Klaar als** op de telefoon:
  - + zet een aflevering in de playlist, ✓ laat zien dat hij erin staat, en op het Playlist-tabblad haalt – hem eruit;
  - de playlist staat in de volgorde van toevoegen en is er na het wegvegen en weer openen van de app nog;
  - een aflevering kiezen in de playlist speelt hem af (je blijft op het tabblad, zie `a1a3bff`);
  - na afloop start de volgende uit de playlist vanzelf, ook met het scherm uit; na de laatste stopt het;
  - met grote letters (Instellingen → Lettergrootte op het grootst) schuift de knop onder de titel;
  - TalkBack leest de knoppen voor met dezelfde namen als op iOS;
  - alles uit hoofdstuk 1 behalve downloads en hoesjes werkt.

### Fase 4: downloads en hoesjes

- Downloaden en verwijderen, de lijst Downloads op Episodes, een gedownloade aflevering afspelen, "Downloaded (n)", de cache voor hoesjes en het uitsluiten van back-ups.
- Uitgewerkt (december 2026), naar `AudioCache.swift` en `Catalog.swift` van iOS-stand `86c484e`:
  - Downloaden gebeurt in de app zelf (`HttpURLConnection`, hoofdstuk 3 punt 7). Alleen antwoord 200 telt. De audio gaat eerst naar een tijdelijk bestand in de cache, en pas als alles binnen is naar de map `Podcasts` in de opslag van de app. De naam is de SHA-256 van de audiolink plus de extensie (anders `mp3`). Lukt het opslaan in de lijst niet, dan gaat het bestand weer weg.
  - Verwijderen zet het bestand eerst opzij. Lukt het weghalen uit de lijst niet, dan komt het terug; anders is het echt weg.
  - Bij het opstarten verdwijnen downloads waarvan het bestand ontbreekt uit de lijst (`availableDownloads`).
  - Elke afleveringsregel heeft de downloadknop (een wieltje tijdens downloaden, daarna een mint pijltje "Downloaded") en de prullenbak "Remove download", die uit staat zonder download. Dezelfde TalkBack-labels als iOS.
  - Episodes toont onder Recent Episodes alle downloads, nieuwste eerst (`a1a3bff`). De podcastpagina heeft de schakelaar "All Episodes / Downloaded (n)" als er downloads van die podcast zijn. Die schakelaar is zelf getekend, net als de schuifbalk.
  - Een gedownloade aflevering speelt van het toestel (`file:`, alleen de processor wakker); de rest wordt gestreamd.
  - Nieuw, omdat Android het anders niet doet: doorverwijzingen van `http` naar `https` worden gevolgd, bij downloaden, hoesjes en streamen. iOS doet dat vanzelf.
  - Hoesjes: zoals `Catalog.thumbnail`, hooguit 2 MB, verkleind tot 160 pixels, als PNG in de cache. Ze worden klaargezet bij verversen en bij het openen van een podcast. **Let op:** sinds `f9a91c4` toont de iOS-app ze nergens meer (geen kaart en geen hoesje bij Now Playing), maar haalt ze wel op. Android doet hetzelfde. Sander: weghalen in beide, of weer tonen?
  - Back-up: alleen de database en de instellingen (`res/xml/data_extraction_rules.xml` vanaf Android 12, `backup_rules.xml` daarvoor). Downloads en cache gaan niet mee.
  - Foutmeldingen met dezelfde zinnen als iOS: "Couldn’t download “…”. Try again." en "Couldn’t remove the download."
  - Unittests (`DownloadsTest`) met een kleine webserver op de bouw-pc en verzonnen audio: bestandsnaam, gelukt, doorverwijzing, alleen 200, databasefout bij downloaden en verwijderen, ontbrekende bestanden na herstart, volgorde, `downloads(for:)` (ook oude downloads zonder feed), afspelen van het toestel, en de grenzen van hoesjes (2 MB, 160 pixels). Het verkleinen zelf (Androids `BitmapFactory`) is alleen op de telefoon te testen.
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
- Uitgewerkt (december 2026):
  - De meetinstructie staat in [BATTERIJ.md](BATTERIJ.md): stap voor stap met `adb` (`dumpsys batterystats`, `dumpsys power`, `dumpsys activity services`) en de Energy Profiler, met per situatie wat goed en fout is. Ralf meet op zijn telefoon.
  - In de code nagelopen (zonder telefoon):
    - de teller van één seconde loopt alleen als de app in beeld is én er iets speelt (`Playback.configureTimeObserver`); `onPause` van de activity zet hem stil. Op de achtergrond is er alleen de markering na 5 minuten luisteren, die ExoPlayer zelf afgaat (geen controle elke seconde). Unittests in `PlaybackProgressTest`;
    - de slaaptimer wacht met `delay` op de hoofdthread. Dat maakt de telefoon niet wakker; liep hij af terwijl de telefoon sliep, dan pauzeert hij bij de volgende keer wakker worden (zoals iOS);
    - `PausedLoadControl` laadt alleen bij als er gespeeld moet worden (`playWhenReady`), tot 40 seconden vooruit en weer vanaf 20 seconden;
    - de wakelock (`WAKE_MODE_LOCAL` of `WAKE_MODE_NETWORK`) houdt Media3 alleen vast zolang er gespeeld wordt;
    - na pauze gaat de dienst meteen van de voorgrond (`setForegroundServiceTimeoutMs(0)`); wegvegen stopt hem; hij start niet vanzelf opnieuw (`START_NOT_STICKY`);
    - er zijn geen achtergrondtaken, wekkers of `WorkManager`: verversen, downloaden en hoesjes gebeuren alleen na een tik.
  - De buffer is niet aangepast: dat gebeurt alleen op basis van Ralfs metingen.
  - De release-build is verkleind met R8 (`isMinifyEnabled` en `isShrinkResources`). Media3, AndroidX en de coroutines leveren hun eigen regels mee; de app zelf gebruikt geen reflectie, dus `proguard-rules.pro` bevat alleen regels voor leesbare crashmeldingen. De workflow bouwt de release-build mee, zodat een fout met R8 meteen zichtbaar is.
  - De vergelijkingslijst voor Sander staat in [VERGELIJKING.md](VERGELIJKING.md).

### Fase 6: publiceren in Google Play

- Een ondertekeningssleutel (Play App Signing) en een release-bestand (AAB).
- Play Console:
  - de winkeltekst: de bestaande `AppStore/en-US/description.txt` werkt ook hier;
  - screenshots, een icoon van 512 px en de link naar het privacybeleid;
  - het formulier "Data safety": geen account en geen analytics. Zoektermen gaan naar Apple, feeds en audio naar de makers van de podcasts.
- We publiceren via Sanders Google Play-account. Is dat een persoonlijk account dat na 13 november 2023 is aangemaakt, dan eist Google eerst een gesloten test met minstens 12 testers, 14 dagen lang. Plan dat op tijd in. Voor een organisatie-account of een ouder persoonlijk account geldt die eis niet.
- Het privacybeleid (`PRIVACY.md`) klopt grotendeels ook voor Android. Alleen de zin over back-ups moet erbij voor Android.
- Voorbereid (december 2026), niets geüpload of gepubliceerd. Alles staat in [PUBLICEREN.md](PUBLICEREN.md):
  - de workflow `.github/workflows/android-release.yml` (alleen met de hand te starten) bouwt een ondertekend release-bestand (AAB) met de uploadsleutel uit vier GitHub-secrets, en stopt met een duidelijke melding als die er niet zijn. `app/build.gradle.kts` leest de sleutel alleen uit de omgeving;
  - hoe Sander de uploadsleutel maakt en de secrets aanmaakt (Play App Signing);
  - de winkeltekst (uit `AppStore/en-US/description.txt`, ongewijzigd) en een korte beschrijving;
  - de antwoorden voor "Data safety", de lijst met screenshots en het icoon van 512 px (`store/icon-512.png`, gemaakt uit `lightpod.svg`);
  - een voorstel voor de zin over Android-back-ups in `PRIVACY.md` (niet zelf aangepast);
  - targetSdk 36 voldoet aan de eis van Google Play sinds 31 augustus 2026.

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

### Nog open

1. **Wat voor Play-account het is.**
   - Een organisatie-account, of een persoonlijk account van vóór 13 november 2023: geen extra eis.
   - Een persoonlijk account van daarna: Google eist eerst een gesloten test met minstens 12 testers, 14 dagen lang (fase 6).
2. **Licentie** voor de repository, en een afspraak over het gebruik van de Android-code.

## 6. Gelijk blijven met iOS

- iOS en Android staan in dezelfde repository. De Android-versie gaat uit van de iOS-stand `1b68762`.
- `01ac5ca` (minispeler, schuifbalk, 15 seconden vooruit, tussentijds opslaan) is nagebouwd direct na fase 3:
  - de schuifbalk en de minispeler staan in `ui/MiniPlayer.kt`;
  - `Playback.setVisible` neemt de rol over van `scenePhase` op iOS;
  - het opslaan na 5 minuten op de achtergrond gebruikt een `PlayerMessage` van ExoPlayer op die plek, de tegenhanger van `addBoundaryTimeObserver`;
  - de schuifbalk is zelf getekend (een dunne lijn met een ronde witte knop, zoals een iOS-slider), niet de standaardbalk van Material.
- `a1a3bff` is in dezelfde PR nagebouwd: blijven op het tabblad na kiezen, "Couldn’t play episode" en Retry, en de tijdmeting (`StartupTrace`, met Androids `Trace` in plaats van `OSSignposter`). Alle downloads tonen is in fase 4 gekomen.
- `181c08d`, `f9a91c4` en `86c484e` zijn ook in die PR nagebouwd:
  - de slaaptimer in `Playback` (`SleepTimer`). Hij kijkt op de klok in plaats van één keer te wachten. Liep hij af terwijl de telefoon sliep, dan vervalt hij bij de volgende keer afspelen, net als op iOS;
  - de kaart op Episodes, de kop op Podcasts en de grote titels zijn weg;
  - `86c484e` wacht op iOS met opslaan tot het springen klaar is (`seekRequest`). Media3 geeft na `seekTo` meteen de nieuwe positie door, dus dat hoeft op Android niet apart.
- `6471293` (handmatig verversen, eenvoudiger feedverzoeken, geen hoesjes meer ophalen tijdens het verversen) heeft Sander in dezelfde commit ook voor Android gedaan.
- `5185960` is nagebouwd in een eigen PR:
  - de tabbladen staan onderaan, onder de minispeler, met de teal streep aan de bovenkant. De tabbladen zorgen nu voor de ruimte boven de navigatiebalk (en boven het toetsenbord), niet meer de minispeler;
  - volg je niets, dan staat op Episodes een grote uitnodiging "Add podcasts" in plaats van de lijst; zonder downloads staat die midden op het scherm;
  - op Podcasts staat het zoekveld vast bovenaan, ook op een podcastpagina. Typen of opnieuw zoeken sluit de podcastpagina (`CatalogState.editQuery`);
  - wat je volgt staat er alleen als het zoekveld leeg is; volg je niets, dan staat de uitleg midden in de lijst, zonder kaart;
  - Follow/Unfollow staat rechts in de balk naast Terug (de navigatiebalk op iOS). Terug blijft een eigen knop, omdat Android geen navigatiebalk met terugknop heeft.
- `21e6f63`: zoeken per land heeft Sander in dezelfde commit voor Android gedaan (`CatalogState.selectRegion`, de landcode links in het zoekveld). De rest is nagebouwd in een eigen PR:
  - elke afleveringsregel toont links het hoesje van de podcast, met rechtsonder een klein afspeel- of pauzeteken; ook Following en de zoekresultaten tonen hun hoesje (`ui/CoverThumbnail.kt`, `Library.cover`). Een hoesje wordt één keer opgehaald, verkleind en in de cache bewaard; de laatste 96 blijven in het geheugen;
  - bovenaan staat de naam van het tabblad als grote titel, en de tabbladen heten Episodes, Shows en Playlists;
  - het zoekveld staat vast onderaan in plaats van bovenaan;
  - de teksten van de landkeuze staan nu ook in `strings.xml`.
- `b6ced42` (in dezelfde PR): na afloop speelt de volgende aflevering uit de lijst waaruit je koos: Recent Episodes, een podcastpagina, Downloads of de playlist (`Playback.select` met een `NextEpisode`; sinds `50d7d2f` met een `PlaybackSource`). Bij een gevolgde podcast komt de volgende uit het archief, ook voorbij de getoonde afleveringen. Lukt het opzoeken niet, dan staat er "Couldn’t load the next episode.".
- `c73fe4c` (in dezelfde PR): het hoesje in de regels is 63 punten en staat bovenaan naast de titel, die hooguit twee regels krijgt. Veeg je met het toetsenbord open duidelijk naar beneden, of wissel je van tabblad, dan gaat het toetsenbord dicht.
- `21645f8` is nagebouwd in een eigen PR:
  - een afgelopen aflevering verdwijnt uit Recent Episodes (`Playback.removeFromRecent`, tabel `hidden_recent`); op de podcastpagina blijft hij staan;
  - in Recent Episodes haalt de prullenbak de aflevering uit die lijst, in plaats van de download te verwijderen;
  - een regel naar links vegen haalt hem weg: in Recent Episodes uit de lijst, bij Downloads de download (`ui/SwipeToRemove.kt`, zelf getekend zoals `.swipeActions` op iOS);
  - de database gaat naar versie 2, zodat een bestaande installatie de nieuwe tabel krijgt.
- `0497cbe` (op verzoek van Sander, voor iOS en Android tegelijk gemaakt): in de minispeler staan podcast en titel bovenaan over de volle breedte, met daaronder de status en de knoppen. De uitnodiging "Add podcasts" is mint op 60%, wat rustiger.
- `aaa6e3b`: Ralfs ontwerp "Lightpod – compact redesign" (A, met de tabbladen van B), op verzoek van Ralf en met akkoord van Sander. Voor iOS en Android tegelijk gemaakt, op basis van het eerdere voorstel in PR #10:
  - de tabbladen onderaan hebben een pictogram en een naam (Episodes, Shows, Playlists); het gekozen tabblad is in de accentkleur. Bovenaan staat een kleine kop met de naam van het tabblad, op Episodes met de verversknop. De kop "Recent Episodes" is weg;
  - afleveringsregels zijn alleen tekst, zonder hoesje: de titel, daaronder podcast en datum (of de resterende tijd van wat nu speelt), met kleine tekens voor gedownload en in de playlist. Wat nu speelt is in de accentkleur, met balkjes;
  - naar links vegen toont Playlist en Download (of Remove voor een download). In Recent Episodes staat daar ook Dismiss, dat de aflevering uit die lijst haalt (`21645f8`). TalkBack biedt dezelfde knoppen als acties op de regel aan; `ui/SwipeToRemove.kt` is weg;
  - de spelerbalk onderaan is plat: een dunne voortgangslijn, titel, podcast met resterende tijd en één knop afspelen/pauze (of Retry). Tikken op de titel opent het afspeelblad met de schuifbalk (verstreken en resterende tijd), slaaptimer, 15 seconden terug en vooruit, en "…";
  - onder "…" staan Show notes, de playlist en downloaden of de download verwijderen. **Nieuw: shownotes.** De feedlezer bewaart per aflevering `description`, anders `content:encoded`, anders `itunes:summary`, hooguit 10.000 tekens (`Episode.notes`, in de JSON van het archief, dus zonder nieuwe databaseversie). Ze verschijnen na de volgende verversing of bij het openen van een podcast. De shownotes openen in een eigen blad; links zijn aan te tikken;
  - de accentkleur is `#63E6E2` in plaats van Apple's mint (`#00DAC3`);
  - verschillen tussen de twee: Android tekent de schuifbalk zelf (dun, met een klein bolletje), iOS houdt de gewone `Slider` in de accentkleur. Op een podcastpagina verbergt Android de kleine kop; iOS laat hem staan boven de navigatiebalk.
- `fce986f` (Sander, op het iOS-ontwerp): de teksten groeien mee met de lettergrootte van het systeem, en het afspeelblad schuift als het met grote letters niet meer past, zodat de knoppen bereikbaar blijven. Op Android groeiden de teksten al mee (ze staan in `sp`); nieuw is dat het afspeelblad schuift. Verschil: bij de grootste letters staat het iOS-blad op schermhoogte; op Android is het blad zo hoog als de inhoud, hooguit 90% van het scherm, en schuift het daarboven. (Tot `12b5d1c` kon je het iOS-blad ook omhoog trekken tot schermhoogte.)
- `3704d72` (Sander, iOS build 16): de playlist in een andere volgorde zetten, en eruit halen met vegen:
  - op Playlists staat vanaf twee afleveringen Edit in de kop (Done om te stoppen). In Edit heeft elke regel rechts een greep; daaraan sleep je een aflevering naar een andere plek. Bij de rand van de lijst schuift de lijst mee. Edit gaat uit op een ander tabblad of als er minder dan twee afleveringen over zijn;
  - de nieuwe volgorde staat meteen in beeld en wordt daarna bewaard (`EpisodeArchive.orderPlaylist`, `Library.reorderPlaylist`): net als op iOS ruilen de afleveringen hun plaatsnummers, steeds na de vorige keer opslaan. Lukt opslaan niet, dan de melding "Couldn’t save your playlist order." en, als er intussen niet opnieuw gesleept is, weer de opgeslagen volgorde;
  - naar links vegen in de playlist toont "Remove from playlist" (rood) en Download (of Remove voor een download), zonder de knop Playlist. Helemaal doorvegen haalt de aflevering meteen uit de playlist;
  - verschil: TalkBack biedt in Edit "Move up" en "Move down" op de regel. iOS heeft dat voor VoiceOver ingebouwd; Android niet. Het bouwnummer van iOS (16) geldt niet voor Android: `versionCode` gaat pas omhoog bij een upload (PUBLICEREN.md).
- `1a2ad11`: alleen de tekstlijst van Xcode bijgewerkt. Op Android niets te doen; de teksten stonden al in `strings.xml`.
- `50d7d2f` (Sander, iOS build 17): doorspelen na een herstart, en Retry bij een haperende stream:
  - elke lijst geeft bij het kiezen zijn naam mee (`PlaybackSource`: Recent, Playlist, Downloads, een gevolgde podcast, de downloads van één podcast, of een niet-gevolgde podcast). De aflevering wordt samen met die lijst bewaard (SharedPreferences `playbackSession`, zoals UserDefaults op iOS); de oude losse aflevering (`episode`) wordt nog gelezen. Na een herstart gaat het afspelen na afloop dus verder in dezelfde lijst. Daarvoor krijgt `Playback` de bibliotheek (`attach`);
  - een niet-gevolgde podcast: de getoonde afleveringen gaan in een eigen bestand (`show-queue-…` in de opslag van de app), dat weer verdwijnt als je uit een andere lijst kiest. Lukt bewaren niet, dan de melding "Couldn’t save the show queue.";
  - Recent Episodes zoekt de volgende nu vanaf het moment van zoeken, niet meer vanaf het moment dat de lijst getoond werd (zoals iOS);
  - hapert een stream na het begin (de speler wacht weer op audio terwijl hij moet spelen), en komt er binnen 8 seconden geen geluid, dan stopt het afspelen met "Couldn’t play episode" en Retry. Retry gaat verder op de plek waar het haperde. Verschil: Media3 kent geen aparte melding voor haperen zoals iOS; Android telt elk wachten op audio na het eerste geluid, dus ook na schuiven tijdens het spelen. Dat wachten duurt normaal veel korter dan 8 seconden;
  - de tijdmeting "Play to player start" zegt nu of de aflevering van het toestel of als stream speelt (Source op iOS);
  - `PLAYBACK-MEASUREMENTS.md` is van iOS; het iOS-bouwnummer (17) geldt niet voor Android.
- `7ff6539`: alleen meetresultaten van iOS in `PLAYBACK-MEASUREMENTS.md`. Op Android niets te doen.
- `939ce3c` (Sander, iOS build 18): afleveringsregels tonen weer het hoesje van de podcast (56 punten, `CoverThumbnail`), links van de titel, met 10 punten ertussen. De regel is compacter: 4 punten ruimte boven en onder in plaats van 10, en geen vaste minimale hoogte meer. Dit geldt voor alle lijsten met afleveringen, ook de podcastpagina en de playlist. Het iOS-bouwnummer (18) geldt niet voor Android.
- `babe014` (Sander, iOS build 19): sneller starten na een tik, en hoesjes laden met mate:
  - kiezen start het afspelen meteen. Pas daarna wordt de keuze met zijn lijst bewaard (`Playback.storeSession`), buiten de hoofdthread en één voor één in de volgorde van de keuzes;
  - bij een niet-gevolgde podcast komt eerst het bestand met de afleveringen, dan de keuze zelf. Zo wijst een bewaarde keuze nooit naar een lijst die er niet is. Het bestand van een vorige niet-gevolgde podcast gaat pas weg als de nieuwe keuze bewaard is;
  - lukt bewaren niet, dan blijft de vorige keuze staan en volgt "Couldn’t save your listening queue." (was "Couldn’t save the show queue."), maar alleen als je intussen niets anders koos;
  - na een herstart wordt de lijst van een niet-gevolgde podcast buiten de hoofdthread gelezen. Koos je intussen uit een andere lijst, dan telt hij niet meer;
  - hoesjes in de lijsten (`CoverQueue`): hooguit twee tegelijk ophalen en inlezen, in de volgorde van de regels. Schuift een regel uit beeld voordat zijn hoesje aan de beurt is, dan vervalt die aanvraag. Lukt een hoesje niet, dan wordt het een minuut lang niet opnieuw geprobeerd. iOS laadt ook geen hoesjes in een verborgen tabblad; op Android bestaat alleen het tabblad in beeld, dus dat was al zo;
  - de tijdmeting "Play to player start" begint al bij de tik op een regel (`Playback.handleRowTap`). Ze zegt download of stream volgens de bibliotheek, zonder op het toestel naar het bestand te kijken. Nieuwe uitkomsten zijn "Already active" en "Unused selection". Metingen mogen elkaar nu overlappen (`StartupTrace.Interval`);
  - niet nagebouwd, want Android heeft het niet nodig: iOS houdt de audiosessie actief bij de overstap naar een andere of de volgende aflevering, zodat hij niet opnieuw (traag) aangevraagd hoeft te worden. Op Android vraagt Media3 de audiofocus zelf, meteen bij afspelen, en de melding bleef bij de overstap al staan (`advancing`);
  - de koptelefoon eruit tijdens een telefoongesprek: iOS gaat na het gesprek niet meer vanzelf verder. Op Android zet Media3 het afspelen dan uit, dus daar gaat het ook niet vanzelf verder. Dat moet nog op een telefoon worden nagegaan;
  - het iOS-bouwnummer (19) geldt niet voor Android; `PLAYBACK-MEASUREMENTS.md` is van iOS (de Android-kant staat in BATTERIJ.md).
- `a2cdfa2` (Sander, iOS build 20): wegvegen, de playlist en feeds steviger gemaakt:
  - helemaal doorvegen werkt nu ook in Recent Episodes (Dismiss) en in lijsten met downloads (Remove), naast Remove from playlist in de playlist. De regel gaat meteen weg, zonder Undo; de knop Dismiss doet hetzelfde;
  - wegvegen wordt één voor één bewaard. Twee keer dezelfde aflevering telt één keer. Pas als alles bewaard is, laadt Recent Episodes één keer opnieuw (`Playback.pendingDismissals`). Lukt bewaren niet, dan komt de aflevering daarbij terug, met "Couldn’t save your listening history.";
  - Recent Episodes staat in `ui/RecentRows.kt`. Een geladen lijst telt niet als de vraag intussen veranderde, of als er nog wegvegen bewaard wordt. "Show More Episodes" laadt de volgende 50 na de laatste regel en kan pas weer als dat klaar is;
  - slepen in Edit telt alleen als de playlist tijdens het slepen niet veranderde (bijvoorbeeld door een afgelopen aflevering). Anders blijft de playlist zoals hij is;
  - een feed mag hooguit 8 MB zijn: met een grotere opgegeven lengte wordt hij niet gelezen, en het lezen stopt zodra het meer wordt (`Catalog.MAXIMUM_FEED_BYTES`). Verschil: Android leest een feed als stroom en stopt na 150 afleveringen; staan die in de eerste 8 MB, dan lukt een grotere feed zonder opgegeven lengte op Android wel, op iOS niet (IOS-SYNC.md);
  - de regels in Downloads hebben al een eigen sleutel per lijst ("download:"), zoals iOS nu ook heeft;
  - nieuwe tests uit het iOS-meetprotocol ("Playback recovery" in `PLAYBACK-MEASUREMENTS.md`): de middelste aflevering van de playlist na een herstart, met een nieuwe volgorde; Recent Episodes en een gevolgde podcast na een herstart; Retry na een afgebroken stream op dezelfde plek, ook na een herstart; een download zonder netwerk na een herstart, met nul verzoeken; een download van een onbereikbare bron. Die tests vervangen de telefooncheck niet;
  - het iOS-bouwnummer (20) geldt niet voor Android.
- `f81db92` (Sander, iOS build 21): sneller starten en steviger openen van de bibliotheek:
  - het laden van een aflevering begint al terwijl de bewaarde plek gelezen wordt. Daarna gaat hij naar die plek, bewaart hem en speelt pas dan (`Playback.moveToStart`). Vooruit, terug of schuiven tijdens het starten wordt onthouden en daar begint hij (`requestedPosition`). Zolang hij niet op zijn plek staat, telt de positie van de speler niet bij bewaren. Tijdens het voorbereiden laadt Media3 alleen het begin van het bestand (`PausedLoadControl` laadt pas bij met afspelen aan);
  - komt er 15 seconden na het starten nog geen geluid, dan verschijnt Retry ("Couldn’t play episode");
  - aan het einde wordt de plek 0 bewaard zonder eerst nog terug te springen;
  - dezelfde lijst van een niet-gevolgde podcast nog eens kiezen houdt zijn bestand, en dat wordt niet opnieuw geschreven;
  - lukt het openen van de bibliotheek niet, dan staat er de fout met Try again (`Library.loadError`). Recent Episodes en Shows tonen de lijst zodra de playlist er is (`collectionsReady`), ook als de downloads nog nagekeken worden. Lukt het opruimen van een ontbrekende download niet, dan volgt "Couldn’t clean up a missing download." en opent de bibliotheek gewoon. Een download valt alleen af als zeker is dat het bestand weg is;
  - downloaden en verwijderen kan pas als de bibliotheek geladen is; tot dan zijn de knoppen grijs. Een download komt eerst in de lijst en daarna op zijn plek; een oud bestand op die plek wordt vervangen. Lukt dat laatste niet, dan gaat hij weer uit de lijst;
  - zoeken en een podcast openen in Shows geven het na 20 seconden op met "The server took too long to respond. Try again." (`Catalog.TooSlow`). Verversen houdt zijn eigen tijden;
  - het archief: een guid die in de feed dubbel staat of bij twee opgeslagen afleveringen hoort, telt niet als herkenning. Verhuist een aflevering naar een nieuwe audiolink, dan gaan de plek, beluisterd en weggeveegd mee (`copyListeningState`; de oude link houdt zijn stand voor downloads en de playlist). Een kapotte regel wordt overgeslagen, en een pagina telt alleen goede regels;
  - niet nagebouwd: het overnemen van oude gegevens uit `UserDefaults` (`legacy_recovery`), want de Android-app heeft die nooit gehad; het afbreken van het laden bij het verlaten van een podcastpagina, want op Android blijft die toestand bewaard bij het wisselen van tabblad; een mislukte sprong vóór het starten, want Media3 meldt dat als afspeelfout en dan volgt al Retry;
  - de winkelteksten in `AppStore/` zijn veranderd. De beschrijving noemt nu een "older iPhone"; voor Google Play staat dat als vraag in IOS-SYNC.md en PUBLICEREN.md;
  - het iOS-bouwnummer (21) geldt niet voor Android.
- `6c698b5` (Sander, iOS build 22): de kop "Following" boven de gevolgde podcasts op Shows is weg. Het iOS-bouwnummer (22) geldt niet voor Android.
- `12b5d1c` (Sander, iOS build 23): één teken bij verversen, en een afspeelblad zo hoog als zijn inhoud:
  - de regel "Checking for new episodes…" boven Recent Episodes is weg. Na omlaag trekken staat alleen het trekrondje bovenaan; na de verversknop in de kop een los wieltje midden in beeld, zonder tekst, waar je doorheen kunt tikken. Trek je omlaag terwijl er al ververst wordt, dan neemt het trekrondje het over. Voorheen stonden op Android bij omlaag trekken het trekrondje én de regel in beeld;
  - het afspeelblad op iOS is nu zo hoog als zijn inhoud (was: half scherm, op te trekken tot vol scherm). Op Android was het blad al zo hoog als de inhoud, dus daar verandert niets. Bij de grootste letters staat het iOS-blad op schermhoogte; het Android-blad groeit mee tot 90% van het scherm en schuift daarboven (zie `fce986f`);
  - het iOS-bouwnummer (23) geldt niet voor Android.
- `b29ff40` (Sander, iOS build 24): "Play next", een betrouwbaardere playlist, hervatten in de lijsten en gecontroleerde downloads:
  - "Play next": ingedrukt houden op een aflevering (niet op wat er nu speelt) zet hem direct na wat er speelt in de playlist, of bovenaan als er niets uit de playlist speelt. Hij speelt na afloop als eerstvolgende, uit welke lijst je ook luistert, en daarna gaat het verder in de playlist. Er is er steeds één; een nieuwe zet de vorige terug op zijn oude plek. "Cancel play next" (in het afspeelblad) zet de volgorde terug; zelf de aflevering kiezen of hem uit de playlist halen maakt er een gewone aflevering van. Herschik je de playlist terwijl er een "Play next" is, dan wordt de aflevering direct na wat er speelt de "Play next", zonder oude plek om naar terug te gaan. De keuze staat in de nieuwe tabel `next_pick`, samen met de playlist in één transactie bewaard (`EpisodeArchive.saveQueue`). Op iOS is het een contextmenu; op Android een klein menu aan het hoesje, en TalkBack biedt "Play next" aan als actie bij ingedrukt houden;
  - de playlist verandert meteen in beeld en wordt daarna, één voor één, bewaard. Lukt bewaren niet, dan "Couldn’t save your playlist." en komt de bewaarde playlist terug; lukt ook dat niet, dan "Couldn’t reload your playlist." en wordt er niets meer bewaard tot dat lukt. De oude melding over de volgorde (`PlaylistOrderNotSaved`) is daarmee weg;
  - een afgelopen aflevering gaat uit de playlist, uit welke lijst je hem ook speelde. Haal je wat er uit de playlist speelt (of de aflevering daarna) zelf weg, dan gaat het na afloop verder met de aflevering die erna kwam (voorheen: stoppen);
  - onder de knoppen in het afspeelblad staat "Up next: …", of "Stops after this episode" als de slaaptimer op het einde van de aflevering staat. Tikken op de podcast boven de titel opent zijn pagina op Shows;
  - de lijsten tonen bij een aflevering met een bewaarde plek "Resume · N min in" (of "Resume" in de eerste minuut) in plaats van de datum. De resterende minuten staan er alleen nog bij zolang hij speelt. De plekken worden opgezocht zodra regels in beeld komen, hooguit 100 per keer, en onthouden (hooguit 512; wat speelt valt er nooit uit). Lukt het bewaren van een plek niet, dan valt hij ook uit dat geheugen;
  - een download telt alleen als het af te spelen audio is. Mislukt een download, dan heet de knop "Retry download". Lukt het afspelen van een download op het toestel niet, dan "Couldn’t play the downloaded file." en opent Retry een menu met "Download again" (opnieuw ophalen, de oude vervangen, en spelen) en "Stream episode" (van internet spelen). iOS controleert met de speler zelf (`AVURLAsset`); Android met de `MediaExtractor` van het systeem (`AndroidAudioCheck`), zonder extra bibliotheek. Een bestand dat MediaExtractor wel en Media3 niet kan lezen (of andersom), is denkbaar maar onwaarschijnlijk voor gewone podcastformaten;
  - op Episodes staat in de kop "Downloads (n)" zolang er downloads zijn: aan (mint) toont alleen de downloads, zonder Recent Episodes en zonder uitnodiging. De verversknop is nu tekst: "Pull to refresh", of "Cancel" tijdens verversen, en staat er alleen als er iets te verversen is. TalkBack noemt hem zoals voorheen ("Check for new episodes", "Stop refreshing"). Opnieuw laden van Recent Episodes laadt minstens zoveel regels als er stonden, en vervangt de lijst alleen als er iets veranderde;
  - op Shows staan tijdens het typen hooguit drie suggesties: eerst gevolgde podcasts, dan eerdere zoekresultaten (hooguit 100 onthouden). Tikken zet de naam in het zoekveld en opent de podcast. Op een podcastpagina is de titel groter (`title2`, vet) en is de kop "Episodes" weg. Gevolgd staat er "Gevolgd" in grijs op een donkere knop; TalkBack zegt "Unfollow" of "Follow". "Show More Episodes" staat er niet als je alleen de downloads bekijkt, en de schakelaar springt terug op alle afleveringen als er geen downloads meer zijn;
  - de database gaat naar versie 3 (de tabel `next_pick`). Er is geen overname van een oude losse "volgende" nodig: Android had die nooit;
  - niet nagebouwd: het bewaren van een plek waarheen iOS nog aan het springen is (`requestedPosition` in `save()`), want Media3 springt meteen en geeft daarna die plek; de scripts, `Tests/QueueRegression.swift` en `PLAYBACK-MEASUREMENTS.md` (die horen bij de iOS-build); de naam `CFBundleName` in `Playback-InfoPlist.xcstrings` (nu "Untitled Project"; de zichtbare naam blijft Lightpod);
  - het iOS-bouwnummer (24) geldt niet voor Android.
- `806eda2` (Sander, iOS build 25): de meldingen bij een leeg tabblad zien er overal hetzelfde uit, en "Up next" staat wat losser van de knoppen:
  - een nieuwe gedeelde melding (`EmptyTabMessage`): een grijs pictogram, een vette grijze titel en eventueel een regel uitleg, midden in beeld en hooguit 350 punten breed. Je tikt en veegt erdoorheen naar de lijst;
  - Playlists: "Swipe left on an episode to add it to your playlist." staat nu midden in beeld met het playlist-pictogram, in plaats van als grijze regel bovenaan;
  - Episodes: "Episodes from podcasts you follow appear here." staat midden in beeld met het Episodes-pictogram, alleen als Recent Episodes leeg is, er geen downloads en geen meldingen zijn en er niet ververst wordt. De uitnodiging "Add podcasts" staat er alleen nog als je niets volgt én geen downloads hebt; met downloads staat er geen uitnodiging meer boven de lijst;
  - Shows: "No podcasts followed yet" gebruikt dezelfde melding (het antennepictogram is nu grijs in plaats van mint, de titel iets kleiner) en verschijnt pas als de bibliotheek geladen is;
  - "Up next" en "Stops after this episode" in het afspeelblad staan 12 punten onder de knoppen (op Android was dat 6);
  - het iOS-bouwnummer (25) geldt niet voor Android.
- `66903e2` (Sander, iOS build 26): "Recently played", naar rechts vegen voor de playlist en rustigere lege schermen:
  - elke aflevering die begint te spelen, komt bovenaan in een nieuwe lijst van de laatste tien (de tabel `recent_plays`, met de hele aflevering erin). Het bijwerken gebeurt in dezelfde transactie als "beluisterd" (`EpisodeArchive.markHeard` krijgt nu de aflevering). De database gaat naar versie 4;
  - in de kop van Episodes staat een kleine grijze klok voor "Downloads (n)". Die opent het blad "Recently played": titel en podcast per regel; tikken speelt de aflevering (met de rest van de lijst, van oud naar nieuw, als vervolg) en sluit het blad. Lukt het lezen niet, dan "Couldn’t open your listening history."; is de lijst leeg, dan "No recently played episodes yet." De lijst laadt opnieuw als er iets bijkomt (`recentPlaysVersion`). Op iOS een systeemblad met "Done" in de navigatiebalk; op Android een eigen blad zoals het afspeelblad (Done, tikken erboven, omlaag vegen aan de kop of de terugknop sluit het). De klok is de Android-tegenhanger van `clock.arrow.circlepath`;
  - `Library.addToPlaylist`: achteraan in de playlist, alleen als hij er nog niet in staat (`togglePlaylist` gebruikt hem). In deze build kwam er een knop "Add to playlist" bij naar rechts vegen; `7b86d24` verving die meteen (zie hieronder), dus Android heeft alleen de versie van `7b86d24`;
  - de uitnodiging "Add podcasts" is rustig: een bakje, "+ Add podcasts" en "You’re not following any podcasts yet.", zonder antenne erachter en zonder mint. De lege-schermmeldingen en de uitnodiging zijn wit op 25% (`EmptyStateText`) in plaats van grijs;
  - op Shows is het land in het zoekveld grijs in plaats van mint, en is "Search" een gewone grijze tekst in plaats van een gevulde mintknop;
  - niet nagebouwd: de controle in `Tests/QueueRegression.swift` (Android heeft daarvoor een eigen unittest); het iOS-bouwnummer (26) geldt niet voor Android.
- `7b86d24` (Sander, iOS build 27): vegen zonder knoppen, en de lege schermen op één hoogte:
  - er staan geen knoppen meer achter een regel (Playlist, Download/Remove, Dismiss, Remove from playlist zijn weg als veegknoppen). Helemaal doorvegen, over minstens de halve breedte en duidelijk meer opzij dan omhoog of omlaag, doet meteen iets:
    - naar rechts: achteraan in de playlist en downloaden, als de bibliotheek geladen is en de aflevering nog niet in de playlist staat, of wel maar nog niet gedownload is (en niet bezig);
    - naar links: in Recent Episodes Dismiss; op Playlists uit de playlist; elders de download verwijderen, of zonder download uit de playlist halen; anders niets;
    - de regel schuift niet mee en er komt geen knop in beeld, net als op iOS. In Edit op de playlist kun je niet vegen. In "Recently played" doet naar rechts hetzelfde en naar links niets;
  - TalkBack biedt hetzelfde aan als acties: "Add to playlist and download", en "Dismiss", "Remove from playlist" of "Remove download". De oude acties per knop (Add to playlist, Download episode, Remove from recent episodes) zijn weg;
  - de meldingen bij een leeg tabblad en de uitnodiging staan op 39% van de hoogte (`EmptyMessagePosition`), het pictogram in een vak van 44 hoog. Op Shows ligt "No podcasts followed yet" nu over het hele tabblad, zoekveld inbegrepen, en alleen als er geen podcastpagina open is;
  - de teksten "Download", "Playlist", "Remove" en "Remove from recent episodes" zijn weg uit `strings.xml`; "Add to playlist and download" is erbij;
  - twijfelgeval: de lege playlist zegt nog "Swipe left on an episode to add it to your playlist.", terwijl naar rechts vegen nu toevoegt. Android neemt de iOS-tekst letterlijk over; zie `IOS-SYNC.md`;
  - het iOS-bouwnummer (27) geldt niet voor Android.
- `4a16bcc` (Sander, iOS build 28): downloads horen bij de playlist, en een afgelopen aflevering verliest zijn download:
  - een nieuwe download komt achteraan in de playlist, behalve als je een bestaande download opnieuw ophaalt of hij er al in staat. Naar rechts vegen en "Add to playlist" in het afspeelblad zetten hem in de playlist en downloaden hem meteen (`Library.queueForListening`);
  - downloads die er al waren, gaan bij de eerste start eenmalig achteraan in de playlist (`EpisodeArchive.migrateDownloadedPlaylistItems`, migratie 5, in één transactie). Daarvoor is er de tabel `migration`; de database gaat naar versie 5. Shows en Playlist wachten daarom tot de downloads op het toestel nagekeken zijn;
  - na afloop gaat een aflevering uit de playlist en wordt zijn download verwijderd (`Library.finishListening`). Loopt de download dan nog, dan wordt hij verwijderd zodra hij klaar is, en komt hij niet in de playlist;
  - Episodes heeft geen lijst Downloads en geen "Downloads (n)" meer. De uitnodiging "Add podcasts" staat er als je niets volgt, ook met downloads; de melding bij een lege lijst ook met downloads. Allebei alleen zonder foutmelding;
  - het tabblad heet "Playlist" in plaats van "Playlists";
  - "Recently played" toont per regel het hoesje (44 punten), alleen als dat al op het toestel staat: zonder internet, en zonder het als mislukt te onthouden (`CoverThumbnail(localOnly = true)`);
  - in een regel staat het playlist-teken niet meer in de playlist zelf. Het pictogram voor wegvegen: een kruisje (Dismiss), "uit de playlist" (in de playlist, of zonder download) of de prullenbak;
  - het menu "…" in het afspeelblad toont alleen wat nu kan, in plaats van grijze knoppen: "Show notes" alleen met shownotes; "Remove from playlist" of "Add to playlist"; "Remove download" of "Download episode"/"Retry download", niet tijdens het downloaden;
  - teksten: "Add to playlist and download", "Downloads" en "Downloads (n)" zijn weg uit `strings.xml`; "Download" is erbij;
  - niet nagebouwd: de veegreactie van deze build (de regel schuift mee, met een kleur en een tik), want `1b68762` verving die meteen; de controle in `Tests/QueueRegression.swift` (Android heeft eigen unittests); het iOS-bouwnummer (28) geldt niet voor Android.
- `1b68762` (Sander, iOS build 29): de gewone veegknoppen van iOS zijn terug, met aan elke kant hooguit één knop:
  - naar rechts (mint): "Add to playlist", of "Download" als hij al in de playlist staat maar nog niet gedownload is. Zet hem in de playlist en downloadt hem;
  - naar links (rood): "Dismiss" in Recent Episodes, anders "Remove from playlist" of "Remove download";
  - een stukje vegen toont de knop; tikken erop of helemaal doorvegen voert hem uit. Tikken op een open regel sluit hem. In Edit kun je niet vegen. "Recently played" heeft alleen de knop naar rechts;
  - Android heeft geen veegknoppen voor lijsten zoals iOS; de app tekent ze zelf (`SwipeActionsRow` in `EpisodeSwipe.kt`). De knop groeit mee met het vegen; doorvegen voorbij 60% van de breedte voert hem uit. TalkBack biedt dezelfde knoppen aan als acties op de regel;
  - de vraag over vegen zonder zichtbare reactie (`7b86d24`) is daarmee beantwoord en weg uit `IOS-SYNC.md`;
  - het iOS-bouwnummer (29) geldt niet voor Android.
- Verandert er iets in het gedrag van de iOS-app, dan krijgt Android dezelfde wijziging, in dezelfde pull request of in een pull request er direct achteraan.
- Kan dat niet meteen, dan komt er een regel in `android/IOS-SYNC.md`, met de iOS-commit en wat er nog moet.
- Gedeelde bestanden (`PRIVACY.md`, `AppStore/`, het icoon) bestaan maar één keer.

## 7. Testen op een telefoon

- Na elke fase de lijst onder "Klaar als" nalopen.
- Een test-APK installeren gaat zo: GitHub → Actions → laatste run → Artifacts. Zet de APK op de telefoon en installeer hem. Daarvoor moet één keer "installeren uit onbekende bron" aan.
