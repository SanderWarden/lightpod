# iOS naast Android (fase 5)

Voor de vergelijkingsronde met Sander. Links het gedrag van de iOS-app (PLAN.md, hoofdstuk 1, stand `86c484e`), rechts wat de Android-app doet. In de laatste kolom: **=** gelijk, **≈** gelijk met een klein verschil, **≠** bewust anders (met de reden). Loop de lijst samen langs op een iPhone en een Android-telefoon en zet een vinkje als het klopt.

## Episodes

| iOS | Android | | ✓ |
|---|---|---|---|
| Geen grote titel en geen kaart bovenaan; de minispeler laat zien wat speelt. | Hetzelfde. | = | |
| Zonder gevolgde podcasts en zonder foutmelding: "+ Add podcasts" en "You’re not following any podcasts yet.", tikken opent Shows (sinds `66903e2` rustig, wit op 25%, met een bakje; sinds `4a16bcc` ook met downloads). | Hetzelfde. | = | |
| Lege tabbladen: één melding met pictogram, wit op 25%, op 39% van de hoogte, op Episodes, Playlist en Shows (sinds `806eda2`; kleur sinds `66903e2`, hoogte sinds `7b86d24`). | Hetzelfde; de pictogrammen zijn de Android-tegenhangers van de tabbladpictogrammen en de antenne. | ≈ | |
| Klok in de kop: "Recently played", de laatste tien afgespeelde afleveringen, nieuwste eerst; tikken speelt en sluit het blad (sinds `66903e2`). Met het hoesje als dat al op het toestel staat (sinds `4a16bcc`); naar rechts vegen zet hem in de playlist. | Hetzelfde, als eigen blad zoals het afspeelblad (Done, tikken erboven, omlaag vegen aan de kop of de terugknop sluit het); de klok is de Android-tegenhanger. | ≈ | |
| Recent Episodes: nieuwste eerst, 50 per keer, "Show More Episodes". | Hetzelfde. | = | |
| Veegknoppen van het systeem, één per kant (sinds `1b68762`): naar rechts "Add to playlist" of "Download" (in de playlist en downloaden); naar links "Dismiss" in Recent Episodes, elders "Remove from playlist" of "Remove download". Doorvegen voert de knop meteen uit, zonder Undo. | Zelf getekend, want Android heeft geen veegknoppen voor lijsten; doorvegen vanaf 60% van de breedte. TalkBack biedt dezelfde knoppen aan als acties. | ≈ | |
| Wegvegen wordt eerst bewaard; daarna laadt de lijst één keer opnieuw. Lukt bewaren niet, dan komt de aflevering terug met een melding (sinds `a2cdfa2`). | Hetzelfde. | = | |
| Een aflevering blijft een maand zichtbaar (zonder datum: vanaf de eerste keer gezien); beluisterde blijven staan. | Hetzelfde (zelfde SQL). | = | |
| Handmatig verversen met de knop of door omlaag te trekken. Tijdens verversen is er een stopknop. | Hetzelfde. | = | |
| De verversknop is tekst: "Pull to refresh", of "Cancel" tijdens verversen; alleen als er iets te verversen is (sinds `b29ff40`). | Hetzelfde; TalkBack noemt hem "Check for new episodes" of "Stop refreshing", zoals VoiceOver. | = | |
| Geen lijst Downloads en geen "Downloads (n)" meer: downloads staan in de playlist (sinds `4a16bcc`). | Hetzelfde. | = | |
| Eén teken bij verversen: na omlaag trekken het trekrondje, na de knop een wieltje midden in beeld, zonder tekst (sinds `12b5d1c`). | Hetzelfde. | = | |
| Foutmeldingen als grijze tekst onderaan. | Hetzelfde, dezelfde zinnen. | = | |
| Lukt het openen van de bibliotheek niet: de fout met Try again (sinds `f81db92`). Recent Episodes wacht niet op het nakijken van de downloads; Shows en Playlist sinds `4a16bcc` wel. | Hetzelfde. | = | |
| Downloaden en verwijderen kan pas als de bibliotheek geladen is (sinds `f81db92`). | Hetzelfde; tot dan is er geen veegknop naar rechts en staan die knoppen niet in het menu van het afspeelblad. | = | |

## Podcasts

| iOS | Android | | ✓ |
|---|---|---|---|
| Zoekveld voor naam of RSS-link; zoeken via Apple, land NL, hooguit 25. Het land en "Search" zijn grijze tekst (sinds `66903e2`). | Hetzelfde. | = | |
| Lijst met gevolgde podcasts, zonder kop "Following" (sinds `6c698b5`), met uitleg als die leeg is. | Hetzelfde. | = | |
| Tijdens het typen hooguit drie suggesties: gevolgde podcasts, dan eerdere zoekresultaten (sinds `b29ff40`). | Hetzelfde. | = | |
| Zoeken en een podcast openen geven het na 20 seconden op: "The server took too long to respond. Try again." (sinds `f81db92`). | Hetzelfde. | = | |
| Podcastpagina: terug, titel, Follow/Unfollow. | Hetzelfde. Daarnaast werkt de terugknop van Android. | ≈ | |
| Podcastpagina: grote titel, geen kop "Episodes"; gevolgd staat er "Gevolgd" op een donkere knop (sinds `b29ff40`). | Hetzelfde ("Gevolgd" letterlijk overgenomen, zie IOS-SYNC.md). | = | |
| "All Episodes / Downloaded (n)" alleen als er downloads zijn. | Hetzelfde; de schakelaar is zelf getekend en lijkt op die van iOS. | ≈ | |
| Afleveringen met datum, 50 per keer voor gevolgde podcasts. | Hetzelfde. | = | |

## Playlist

| iOS | Android | | ✓ |
|---|---|---|---|
| Volgorde van toevoegen. | Hetzelfde. | = | |
| Edit (vanaf twee): slepen in een andere volgorde, bewaard (sinds `3704d72`). | Hetzelfde, met een greep rechts; TalkBack heeft Move up en Move down. | = | |
| Naar links vegen: "Remove from playlist"; in Edit kun je niet vegen (sinds `1b68762`). | Hetzelfde. | = | |
| Een nieuwe download komt achteraan in de playlist; downloads van eerder gaan er bij de eerste start eenmalig in (sinds `4a16bcc`). | Hetzelfde. | = | |
| Slepen telt niet als de playlist intussen veranderde (sinds `a2cdfa2`). | Hetzelfde. | = | |
| Vanuit de playlist: na afloop de volgende. | Hetzelfde, ook met het scherm uit (daarvoor een Android-maatregel, PLAN.md hoofdstuk 3 punt 9). | = | |
| "Play next": direct na wat er speelt, één tegelijk, "Cancel play next" zet terug (sinds `b29ff40`). | Hetzelfde. | = | |
| Een afgelopen aflevering gaat uit de playlist, uit elke lijst (sinds `b29ff40`), en zijn download wordt verwijderd, ook als die nog liep (sinds `4a16bcc`). | Hetzelfde. | = | |
| Lukt bewaren niet, dan komt de bewaarde playlist terug met een melding (sinds `b29ff40`). | Hetzelfde. | = | |
| Na een herstart verder in dezelfde lijst (sinds `50d7d2f`). | Hetzelfde. | = | |

## Afleveringsregel

| iOS | Android | | ✓ |
|---|---|---|---|
| Tikken speelt; tikken op wat speelt pauzeert. | Hetzelfde. | = | |
| Hoesje van de podcast (56 punten) voor de titel, compacte regel (sinds `939ce3c`). | Hetzelfde. | = | |
| Rondje met afspelen/pauze links; wat speelt heeft een teal titel. | Hetzelfde. | = | |
| Een playlist-teken als de aflevering in de playlist staat, niet in de playlist zelf (sinds `4a16bcc`). | Hetzelfde. | = | |
| Downloadknop met wieltje, daarna een mint pijltje; prullenbak. | Hetzelfde. Het wieltje is het Android-wieltje. | ≈ | |
| Na een mislukte download heet de knop "Retry download" (sinds `b29ff40`). | Hetzelfde. | = | |
| Een bewaarde plek: "Resume · N min in" (of "Resume") in plaats van de datum; de resterende minuten alleen zolang hij speelt (sinds `b29ff40`). | Hetzelfde. | = | |
| Ingedrukt houden: contextmenu met "Play next", niet bij wat er speelt (sinds `b29ff40`). | Een klein menu aan het hoesje met "Play next"; TalkBack biedt het aan als actie bij ingedrukt houden. | ≈ | |
| Bij grote letters schuiven de knoppen onder de titel. | Hetzelfde (dezelfde grens van 186 punten). | = | |
| Knoppen 44 punten. | Knoppen minstens 48 dp (Androids richtlijn). | ≈ | |

## Afspelen

| iOS | Android | | ✓ |
|---|---|---|---|
| Positie per aflevering onthouden; bewaard bij pauze en naar de achtergrond. | Hetzelfde. | = | |
| "Beluisterd" zodra hij begint te spelen. | Hetzelfde. | = | |
| Pauze tijdens het starten stopt het laden. | Hetzelfde. | = | |
| "Couldn’t restore your listening position." en vooraan beginnen. | Hetzelfde. | = | |
| Gedownload speelt van het toestel, de rest streamt. | Hetzelfde. | = | |
| Vergrendelscherm en koptelefoon: afspelen, pauze, 15 s terug en vooruit. | Hetzelfde, via de mediamelding. | = | |
| Geen melding nodig. | Tijdens afspelen staat er een mediamelding; na pauze is hij weg te vegen, en dan stopt de dienst. | ≠ Android eist dat | |
| Telefoongesprek pauzeert; daarna verder. | Hetzelfde. Tijdens het gesprek blijft de pauzeknop staan (op iOS wordt het een afspeelknop). | ≈ | |
| Koptelefoon eruit = pauze. | Hetzelfde. | = | |
| Koptelefoon eruit tijdens een telefoongesprek: daarna niet vanzelf verder (sinds `babe014`). | Hetzelfde (Media3 zet het afspelen uit); nog na te gaan op een telefoon. | = | |
| Minispeler: podcast, titel, status, slaaptimer, 15 s terug/vooruit, afspelen/pauze, schuifbalk. Het afspeelblad is zo hoog als zijn inhoud (sinds `12b5d1c`). | Hetzelfde. (Ralf heeft een ander ontwerp voorgesteld, met een volledige speler: aparte PR, nog niet besloten.) | = | |
| Slaaptimer 15/30/45/60 min of einde aflevering. | Hetzelfde. | = | |
| Schuifbalk en resttijd lopen alleen mee als de app in beeld is. | Hetzelfde (`Playback.setVisible`). | = | |
| Na 5 minuten luisteren tussentijds opslaan; op de achtergrond met een markering. | Hetzelfde (`PlayerMessage` van ExoPlayer). | = | |
| "Couldn’t play episode" en Retry. | Hetzelfde. | = | |
| Een download die niet speelt: "Couldn’t play the downloaded file." en Retry met "Download again" of "Stream episode" (sinds `b29ff40`). | Hetzelfde. | = | |
| "…" in het afspeelblad toont alleen wat kan: "Show notes" (alleen met shownotes), "Add to playlist" of "Remove from playlist", "Download episode" of "Remove download" (sinds `4a16bcc`). | Hetzelfde. | = | |
| Afspeelblad: "Up next: …" of "Stops after this episode", 12 punten onder de knoppen (sinds `806eda2`); tikken op de podcast opent hem op Shows (sinds `b29ff40`). | Hetzelfde. | = | |
| Geen geluid binnen 15 seconden na het starten: Retry (sinds `f81db92`). | Hetzelfde. | = | |
| Het laden begint al terwijl de bewaarde plek gelezen wordt; vooruit of terug tijdens het starten gaat niet verloren (sinds `f81db92`). | Hetzelfde. | = | |
| Hapert een stream 8 seconden: Retry (sinds `50d7d2f`). | Hetzelfde; telt ook wachten na schuiven tijdens het spelen. | ≈ | |
| Na kiezen blijf je op het tabblad. | Hetzelfde. | = | |
| Kiezen start meteen; de keuze en de lijst worden daarna bewaard, in volgorde (sinds `babe014`). | Hetzelfde. | = | |
| Bij de overstap naar een andere aflevering blijft de audiosessie actief (sinds `babe014`). | Niet nodig: Media3 vraagt de audiofocus zelf, zonder aparte stap. | ≈ | |
| Na herstart weet de app de laatst gekozen aflevering. | Hetzelfde. | = | |
| Doorverwijzingen van http naar https bij audio worden gevolgd. | Hetzelfde (sinds fase 4 apart aangezet; Android doet het niet vanzelf). | = | |

## Onder de motorkap

| iOS | Android | | ✓ |
|---|---|---|---|
| RSS: hooguit 150, dubbele audiolinks weg, herkenning op link of guid, hoesje uit `itunes:image` of `image/url`. | Hetzelfde. | = | |
| Een guid die in de feed of in het archief dubbel voorkomt, telt niet als herkenning. Verhuist een aflevering naar een nieuwe link, dan gaan plek, beluisterd en weggeveegd mee (sinds `f81db92`). | Hetzelfde. | = | |
| Een kapotte regel in het archief wordt overgeslagen; een pagina blijft vol (sinds `f81db92`). | Hetzelfde. | = | |
| Een feed is hooguit 8 MB (sinds `a2cdfa2`). | Hetzelfde, maar Android stopt na 150 afleveringen met lezen; een grotere feed zonder opgegeven lengte kan daardoor op Android wel lukken (IOS-SYNC.md). | ≈ | |
| Verversen: 3 tegelijk, 1 per server, 304, groepjes van 5. | Hetzelfde. | = | |
| Tijdens verversen of openen worden geen hoesjes opgehaald. | Hetzelfde. | = | |
| Hoesjes in de lijsten: hooguit 2 tegelijk, een minuut niet opnieuw na een mislukking, niet in een verborgen tabblad (sinds `babe014`). | Hetzelfde; een verborgen tabblad bestaat op Android niet. | = | |
| Downloads: SHA-256 van de link, niet in de back-up. | Hetzelfde. | = | |
| Een download telt alleen als het af te spelen audio is, gecontroleerd met de speler (sinds `b29ff40`). | Gecontroleerd met de `MediaExtractor` van het systeem, niet met Media3 zelf. | ≈ | |
| Eén SQLite-database met dezelfde tabellen. | Hetzelfde; UPSERT omgeschreven voor Android 8. | ≈ | |
| Back-up: database en instellingen wel, downloads niet. | Hetzelfde (`data_extraction_rules.xml`). | = | |
| Altijd donker; mint en teal. | Hetzelfde (kleuren van iOS 26). | = | |
| Inhoud hooguit 520 punten breed. | Hetzelfde. | = | |
| Engels. | Hetzelfde. | = | |
| Geen account, analytics of advertenties. | Hetzelfde. | = | |

## Alleen op Android

- De terugknop: podcastpagina → lijst, ander tabblad → Episodes, Episodes → app dicht.
- Het icoon is een "adaptive icon" (PLAN.md, hoofdstuk 3 punt 8).
