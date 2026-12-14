# Batterij meten (fase 5)

Deze meting doe je op je eigen Android-telefoon. Het doel: nagaan dat Lightpod alleen stroom gebruikt terwijl er iets speelt, en daarbuiten niets doet.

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
