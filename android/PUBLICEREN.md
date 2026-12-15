# Publiceren in Google Play (fase 6)

Alles hieronder is voorbereid, maar er is **niets geüpload of gepubliceerd**. Dat doet Sander zelf in de Play Console. Alleen Sander kan secrets aanmaken en publiceren.

## 1. De uploadsleutel maken (eenmalig, op Sanders eigen computer)

Google Play gebruikt **Play App Signing**: Google bewaart de echte ondertekeningssleutel van de app. Wij ondertekenen alleen met een **uploadsleutel**. Raak je die kwijt, dan kan Google hem vervangen; dat is het voordeel boven een eigen sleutel.

1. Maak de sleutel (`keytool` zit in elke Java-installatie en in Android Studio):

   ```
   keytool -genkeypair -v -keystore lightpod-upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000
   ```

   Kies twee sterke wachtwoorden (van het sleutelbestand en van de sleutel; ze mogen gelijk zijn) en bewaar ze in je wachtwoordmanager. Bij de vragen naar naam en organisatie mag je je eigen naam invullen; die gegevens worden niet getoond in Google Play.

2. Bewaar `lightpod-upload.jks` op een veilige plek **buiten deze repository** (bijvoorbeeld in je wachtwoordmanager als bijlage). Zet hem nooit in Git.

3. Zet het bestand om naar tekst, zodat het in een GitHub-secret past:

   ```
   base64 -i lightpod-upload.jks | tr -d '\n' > lightpod-upload.txt
   ```

## 2. De vier GitHub-secrets aanmaken

GitHub → de repository → **Settings → Secrets and variables → Actions → New repository secret**:

| Naam | Inhoud |
|---|---|
| `LIGHTPOD_UPLOAD_KEYSTORE_BASE64` | de inhoud van `lightpod-upload.txt` |
| `LIGHTPOD_UPLOAD_STORE_PASSWORD` | het wachtwoord van het sleutelbestand |
| `LIGHTPOD_UPLOAD_KEY_ALIAS` | `upload` |
| `LIGHTPOD_UPLOAD_KEY_PASSWORD` | het wachtwoord van de sleutel |

Gooi `lightpod-upload.txt` daarna weg. GitHub laat secrets nooit zien in de logs.

## 3. Het release-bestand bouwen

1. Verhoog `versionCode` (en eventueel `versionName`) in `app/build.gradle.kts`. Google Play weigert een upload met een `versionCode` die al eerder gebruikt is.
2. GitHub → **Actions → Android release → Run workflow** (kies de tak).
3. De workflow draait de unittests, bouwt `app-release.aab` (verkleind met R8), controleert dat het bestand ondertekend is en haalt de sleutel weer weg. Het bestand staat 7 dagen onder **Artifacts → lightpod-release-aab**.
4. Zonder de secrets stopt de workflow meteen met een duidelijke melding.

Upload het AAB-bestand zelf in de Play Console (eerst naar **Testen → Gesloten test**, zie hoofdstuk 7).

## 4. Winkeltekst (Engels)

- **App-naam** (hooguit 30 tekens): `Lightpod`
- **Korte beschrijving** (hooguit 80 tekens), voorstel: `A lightweight podcast player built to use as little battery as possible.` (72 tekens). Sinds iOS `f81db92` heeft de App Store de ondertitel `Podcasts without the fluff` (26 tekens); of die ook hier komt, beslist Sander (IOS-SYNC.md).
- **Volledige beschrijving** (hooguit 4000 tekens): de tekst uit `AppStore/en-US/description.txt`. Sinds iOS `f81db92` staat daarin "Still using an older iPhone?"; die zin kan niet letterlijk naar Google Play. Voorstel: "older phone". Wacht op Sander (IOS-SYNC.md). De rest klopt ook voor Android: je kiest zelf wanneer je ververst en wat je downloadt, Lightpod speelt door met het scherm op slot en onthoudt waar je was.
- **Categorie**: Music & Audio (of: Muziek en audio).
- **Contact**: `hello@lightpod.nl` (staat ook in het privacybeleid).
- **Privacybeleid**: https://github.com/SanderWarden/lightpod/blob/main/PRIVACY.md

## 5. Formulier "Data safety" (Gegevensveiligheid)

Google rekent alles wat de app van het toestel stuurt als "verzameld", ook als het naar een ander dan de maker gaat. Lightpod heeft geen eigen server en de maker ontvangt niets. Voorstel voor de antwoorden:

| Vraag | Antwoord | Waarom |
|---|---|---|
| Verzamelt of deelt de app een van de vereiste gebruikersgegevenstypen? | **Ja** | Zoektermen gaan naar Apple's podcastdirectory. |
| Gegevenstype | **App-activiteit → Zoekgeschiedenis in de app** | Wat je in het zoekveld typt, gaat naar `itunes.apple.com`. |
| Verzameld of gedeeld? | **Verzameld**, niet gedeeld | Delen met Apple valt onder de uitzondering "door de gebruiker gestarte actie die de gebruiker verwacht". |
| Tijdelijk verwerkt (ephemeral)? | **Nee** | Lightpod bewaart het niet, maar Apple mogelijk wel. Voorzichtig antwoorden. |
| Verplicht of optioneel? | **Optioneel** | Je kunt ook een RSS-link plakken of niets zoeken. |
| Doel | **App-functionaliteit** | Alleen om podcasts te vinden. |
| Versleuteld tijdens verzending? | **Te bevestigen voor alle verbindingen** | De zoekopdracht gebruikt HTTPS. Controleer ook RSS, audio en doorverwijzingen op het uiteindelijke toestel voordat je dit app-breed bevestigt. |
| Kunnen gebruikers verwijdering aanvragen? | **Nee / niet van toepassing** | Er is geen account en de maker bewaart niets. Lokale gegevens gaan weg bij verwijderen van de app. |
| Account aanmaken? | **Nee** | |
| Locatie, contacten, identificatoren, analytics, advertenties, crashrapporten | **Nee** | Niets daarvan zit in de app. |

Feeds en audio komen van de servers van de podcastmakers. Daarbij gaan je IP-adres en de gevraagde link mee, zoals bij elke webpagina; controleer ook of een dienst deze gegevens gebruikt om een apparaat of gebruiker te identificeren. Het privacybeleid noemt het wel.

Twijfelgeval voor Sander: sommige ontwikkelaars geven bij zoeken in een externe directory "niet verzameld" op, omdat de maker er niets van ontvangt. De strengere lezing hierboven is veiliger bij een controle door Google.

## 6. Afbeeldingen

- **Icoon 512 × 512 px** (32-bits PNG): `store/icon-512.png`, gemaakt uit `lightpod.svg`. Google maakt de hoeken zelf rond.
- **Feature graphic 1024 × 500 px** (verplicht): `store/feature-graphic.png`, met het icoon en de naam Lightpod. Geen tekst als "gratis" of "nummer 1" (mag niet van Google).
- **Telefoonscreenshots** (minstens 2, hooguit 8; verhouding 9:16, bijvoorbeeld 1080 × 1920 of een gewone schermafbeelding van een moderne telefoon). Voorstel, met dezelfde podcasts als de App Store-screenshots:
  1. Episodes met Recent Episodes en de minispeler onderaan;
  2. een podcastpagina met "Downloaded (n)" en een afspelende aflevering;
  3. Playlist met een paar afleveringen;
  4. de slaaptimer open in de minispeler;
  5. Podcasts met zoekresultaten.
  Maak ze op een telefoon in de donkere stand (de app is altijd donker), met de statusbalk netjes (vol, geen meldingen). Tablet-screenshots zijn niet verplicht.

## 7. Wat er verder in de Play Console moet

- **Inhoudsclassificatie** (IARC-vragenlijst): geen geweld enzovoort. Let op de vraag over toegang tot inhoud van internet/derden: podcasts komen uit een open directory en kunnen volwassen inhoud bevatten. Eerlijk "ja" antwoorden.
- **Doelgroep**: 18+ of 13+ (geen kinderapp; dat voorkomt de extra eisen voor kinderen).
- **Advertenties**: nee.
- **Foreground service** (`FOREGROUND_SERVICE_MEDIA_PLAYBACK`): de Play Console vraagt bij apps met targetSdk 34+ waarvoor de dienst dient. Antwoord: afspelen van audio die de gebruiker zelf start, met mediamelding. Mogelijk vraagt Google een korte video van afspelen met het scherm uit.
- **targetSdk**: Google Play eist sinds 31 augustus 2026 Android 16 (API 36) voor nieuwe apps en updates. Lightpod heeft `targetSdk = 36`: dat klopt.
- **Gesloten test**: zie hieronder.

Zie [de instructies van Google voor Data safety](https://support.google.com/googleplay/android-developer/answer/10787469) en [de voorwaarden voor de gesloten test](https://support.google.com/googleplay/android-developer/answer/14151465). De accounthouder bevestigt de uiteindelijke antwoorden in Play Console.

## 9. Open punten

1. **Soort Play-account.** Persoonlijk account aangemaakt na 13 november 2023? Dan eist Google eerst een gesloten test met minstens **12 testers, 14 dagen** achter elkaar ingeschreven, voordat je productietoegang kunt aanvragen. Organisatie-account of ouder persoonlijk account: die eis geldt niet.
2. **Licentie** voor de repository en afspraken over de Android-code.
3. **Privacybeleid**: gebruik de link uit hoofdstuk 4.
4. **Screenshots**: Ralfs agent maakt en controleert de telefoonscreenshots. De normale Android-workflow bouwt en test de app.
5. De **Data safety**-lezing (hoofdstuk 5) bevestigen.
