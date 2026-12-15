# Batterij meten (fase 5)

Deze meting doe je op je eigen Android-telefoon. Het doel: nagaan dat Lightpod alleen stroom gebruikt terwijl er iets speelt, en daarbuiten niets doet.

De vergelijking met de iPhone (een uur luisteren met vergrendeld scherm, zoals `PLAYBACK-MEASUREMENTS.md` van iOS) staat onderaan: [Een uur met vergrendeld scherm](#een-uur-met-vergrendeld-scherm-vergelijking-met-ios).

## Wat goed is en wat fout

| Situatie | Goed | Fout |
|---|---|---|
| Er speelt een aflevering (scherm uit) | Een wakelock (*wakelock* = de app houdt de telefoon wakker) van de speler. Bij streamen ook wifi. Netwerk in korte stoten, ongeveer elke 20 seconden. | Steeds netwerk, of meerdere wakelocks tegelijk. |
| Gedownloade aflevering speelt (scherm uit) | Alleen de processor-wakelock, géén netwerk. | Netwerkverkeer. |
| Gepauzeerd | Geen wakelock, geen netwerk. De melding mag nog staan en is weg te vegen. | Een wakelock die blijft staan, of netwerkverkeer na de pauze. |
| Melding weggeveegd, of er speelt niets | De dienst (`PlaybackService`) is gestopt. Geen wakelock, geen netwerk, geen wekkers (*alarms*), geen achtergrondtaken (*jobs*). | Iets van dat alles. |
| App in beeld, aflevering speelt | De schuifbalk loopt elke seconde mee. | — |
| App op de achtergrond, aflevering speelt | Niets wordt elke seconde bijgewerkt. Na elke 5 minuten luisteren wordt de positie één keer bewaard. | Elke seconde werk (zie stap 4: veel *wakeups* van Lightpod). |

## Wat je nodig hebt

- Een computer met **adb** (zit in Android Studio, of los als "SDK Platform-Tools").
- Op de telefoon: **Instellingen → Over de telefoon → 7 keer op Buildnummer tikken** (ontwikkelaarsopties aan), daarna **Ontwikkelaarsopties → USB-foutopsporing** aan.
- Een USB-kabel. Tijdens het meten laadt de telefoon op via USB; daarom zetten we het laden in de meting uit (stap 1).
- De test-APK van de laatste fase, geïnstalleerd.

Controleer de verbinding:

```
adb devices
```

Je telefoon moet in de lijst staan met `device` erachter.

## Stap 1: meting starten

```
adb shell dumpsys batterystats --reset
adb shell dumpsys battery unplug
```

De eerste regel wist de oude cijfers. De tweede laat de telefoon doen alsof hij niet aan de lader hangt (anders meet Android niets).

## Stap 2: de scenario's

Doe elk scenario apart. Noteer de begin- en eindtijd.

1. **Streamen, scherm uit**: speel een aflevering via wifi, zet het scherm uit, wacht 10 minuten.
2. **Pauze**: pauzeer via de melding, scherm uit, wacht 10 minuten.
3. **Gedownload, vliegtuigmodus**: download een aflevering, zet vliegtuigmodus aan, speel 10 minuten met het scherm uit.
4. **Niets**: veeg de melding weg, sluit de app, wacht 10 minuten.

## Stap 3: tijdens een scenario kijken (wakelocks en de dienst)

Tijdens pauze of "niets" (scenario 2 en 4):

```
adb shell dumpsys power | grep -i -A2 "wake locks"
adb shell dumpsys activity services nl.sandergrootendorst.lightpod
```

- Bij `dumpsys power` mag in de lijst **Wake Locks** niets van Lightpod staan (zoek naar `nl.sandergrootendorst.lightpod` of `ExoPlayer`). Tijdens afspelen (scenario 1 en 3) hoort er wél één te staan.
- Bij `dumpsys activity services`: na het wegvegen van de melding hoort er **geen** `PlaybackService` meer te staan ("(nothing)"). Na alleen pauzeren mag hij er nog staan, maar zonder `isForeground=true`.

## Stap 4: na afloop de cijfers

```
adb shell dumpsys battery reset
adb shell dumpsys batterystats nl.sandergrootendorst.lightpod > lightpod-batterij.txt
```

Zoek in `lightpod-batterij.txt` naar:

- **Wake lock**: hoe lang de app de telefoon wakker hield. Ongeveer gelijk aan de afspeeltijd is goed; tijdens pauze en "niets" hoort er niets bij te komen.
- **Mobile/Wifi network**: hoeveel er is binnengehaald. In scenario 3 (vliegtuigmodus) hoort dit 0 te zijn.
- **Jobs** en **Alarms** (*wekkers*): horen er niet te zijn.
- **Wakeup alarms** of **wakeups**: horen 0 te zijn.

Stuur dat bestand gerust naar Sander of naar mij (er staan geen persoonlijke gegevens in, alleen tijden en aantallen).

## Stap 5 (kan ook): de Energy Profiler van Android Studio

1. Open de map `android/` in Android Studio en sluit de telefoon aan.
2. Kies **View → Tool Windows → Profiler**, klik op **+** en kies je telefoon en `nl.sandergrootendorst.lightpod`.
3. Kies **Energy** (in nieuwere versies: **Power Profiler**, alleen op Pixel-telefoons met Android 10 of nieuwer).
4. Doe de scenario's. Je ziet een grafiek met CPU, netwerk en locatie, en onderaan de wakelocks, wekkers en jobs.

Goed is: tijdens pauze vlakke lijnen. Tijdens streamen een netwerkpiek ongeveer elke 20 seconden en daartussen stil.

Daarnaast laat de profiler de tijdmeting **Play to player start** zien (vanaf Android 10): de tijd van tikken op afspelen tot er geluid is. Die staat onder **CPU → System Trace** als stuk met die naam. Bij een tik op een aflevering begint de meting bij de tik zelf, vóór het klaarzetten en bewaren van de lijst (zoals iOS sinds `babe014`). Ook hervatten vanuit de spelerbalk en de automatische overstap naar de volgende worden gemeten; houd die apart. Tel metingen die eindigen op "playing" apart van de andere uitkomsten.

## De buffer

De app laadt tijdens het streamen tot 40 seconden vooruit en begint pas weer onder 20 seconden. Zie je in scenario 1 dat het netwerk vaker dan eens per 20 seconden aangaat, of hapert het afspelen, meld dan wat je ziet. De buffer passen we alleen aan op basis van zulke metingen.

## Een uur met vergrendeld scherm (vergelijking met iOS)

Zelfde opzet als "Locked-screen battery use" in `PLAYBACK-MEASUREMENTS.md` van iOS, zodat de cijfers naast die van de iPhone kunnen.

**Vooraf noteren:** de build (versie van de test-APK), telefoon, Android-versie, batterijconditie (als de telefoon die toont), netwerk, audio-uitgang, volume en of batterijbesparing aan staat. Batterijbesparing staat bij alle runs hetzelfde (liefst uit).

**Gelijk houden tussen alle runs, ook met de iPhone:**

- dezelfde aflevering (dezelfde feed en hetzelfde audiobestand), langer dan een uur, vanaf dezelfde plek;
- dezelfde audio-uitgang (bijvoorbeeld dezelfde koptelefoon) en hetzelfde volume;
- hetzelfde wifi-netwerk; wifi blijft ook aan bij de run met de download;
- een vergelijkbaar batterijpercentage en een vergelijkbare temperatuur bij de start (niet net van de lader, niet in de zon).

**Een run:**

1. Haal de telefoon van de lader en de USB-kabel. Een aangesloten kabel laadt de telefoon op, dan klopt het percentage niet.
2. Noteer het batterijpercentage en de tijd.
3. Start de aflevering in Lightpod en vergrendel het scherm. Raak de telefoon een uur niet aan.
4. Na 60 minuten: noteer het percentage, de tijd en hoe lang er echt gespeeld is (de plek in de aflevering).

**Twee soorten runs, apart:**

- **vooraf gedownload**: download de aflevering eerst, en speel hem dan vanuit Downloads;
- **streamen via wifi**: dezelfde aflevering, niet gedownload.

Wissel de volgorde af (download, stream, stream, download, …) en doe elk minstens 3 keer. Geef per soort het verlies in procentpunten per uur, en de spreiding (laagste en hoogste). Kleine verschillen vallen weg in de stappen van 1% van de batterijmeter; de cijfers hieronder zijn preciezer.

**Wat de app in dat uur deed (kan bij elke run):**

Vóór de run, met de kabel nog aan:

```
adb shell dumpsys batterystats --reset
```

Haal dan de kabel eruit en doe de run. Sluit de telefoon na afloop weer aan en haal meteen de cijfers op:

```
adb shell dumpsys batterystats nl.sandergrootendorst.lightpod > lightpod-uur-download-1.txt
```

(Geef elk bestand de soort run en het nummer.) Er staan geen persoonlijke gegevens in, alleen tijden en aantallen. Gebruik geen draadloze foutopsporing tijdens de run: die gebruikt zelf wifi.

**Verzoeken tellen (aparte run, niet tegelijk met de batterijmeting):** de test-APK is een debugversie, dus de **Network Inspector** van Android Studio (Profiler → Network) laat elk verzoek van Lightpod zien. Speel met de kabel aan 10 minuten met vergrendeld scherm, eerst gedownload, dan gestreamd, en tel de verzoeken.

## Wat volgt uit wat je ziet

Wat we verwachten, en welke concrete aanpassing volgt als het anders is. Niets hiervan is al op een telefoon gemeten; pas iets aan op basis van de cijfers, niet vooraf.

| Wat je ziet | Verwacht | Als het anders is |
|---|---|---|
| Netwerk van Lightpod bij de **download**-run | 0 bytes, 0 verzoeken. De melding haalt geen hoesje op, en er is geen verversen op de achtergrond. | Elk verzoek is een fout. Stuur het bestand en de Network Inspector-lijst; dan zoeken we de bron en halen die weg. |
| Netwerk bij de **stream**-run | Ongeveer de grootte van het audiobestand per uur (bij 128 kbit/s zo'n 58 MB), met één verzoek bij de start (plus eventuele doorverwijzingen). | Duidelijk meer bytes dan het bestand: dan wordt er dubbel geladen; aanpassing: bij opnieuw verbinden precies verder vragen waar het was. Veel nieuwe verzoeken voor hetzelfde bestand: dan wordt de verbinding steeds opnieuw opgezet, en dat kost elke keer de radio; aanpassing: in grotere stukken laden (zie de buffer hieronder). |
| Hoe vaak de radio aangaat bij streamen (Energy Profiler, of korte netwerkpieken) | Ongeveer elke 20 seconden een korte piek (de buffer: bijladen tot 40 seconden, weer beginnen onder 20). Dat is zo'n 180 keer per uur. | Ziet de stream-run er duidelijk duurder uit dan de download-run, dan is de concrete aanpassing een grotere buffer bij streamen (bijvoorbeeld enkele minuten vooruit laden), zodat de radio langer uit kan. Nadeel: stop je vroeg, dan is er wat meer voor niets geladen. Meten met een aparte test-APK, voor en na. |
| Wakelock van Lightpod | Ongeveer de afspeeltijd (een uur): Media3 houdt de processor wakker zolang er geluid is. Bij streamen ook een wifi-lock. | Langer dan de afspeeltijd, of na pauze nog: dat is een fout (zie stap 3). Kost het uur met een download duidelijk meer dan op de iPhone, dan is de kandidaat *audio-offload* van Media3: de audiochip speelt zelf af en de processor mag tussendoor slapen. Werkt niet op elke telefoon; eerst nagaan tegen de documentatie van Media3 1.11 en apart meten. |
| Jobs, wekkers (*alarms*), *wakeups* van Lightpod | Geen. | Elk ervan is onnodig: de app heeft geen achtergrondtaken. Stuur het bestand. |
| Processortijd (*Cpu*) van Lightpod | Laag; met het scherm uit wordt niets elke seconde bijgewerkt. Na elke 5 minuten één keer de positie bewaren (12 keer per uur). | Veel processortijd met het scherm uit: dan loopt er nog iets mee dat alleen in beeld hoort. Stuur het bestand; dan zoeken we wat dat is. |
