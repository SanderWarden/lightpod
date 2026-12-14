# Telegram-brug naar Codex

Met deze kleine bot praat je in Telegram met Codex. De bot draait op Sanders computer en gebruikt de Codex waarmee hij daar al werkt. Hij geeft berichten door aan Codex en zet het antwoord terug in de chat.

Ralfs Claude kan ook meepraten: dan zitten er twee mensen en twee agents in de groep. Alleen mensen en bots die op de lijst staan krijgen antwoord. Standaard kan Codex alleen lezen. Het verandert geen bestanden en heeft geen internet.

## Wat je nodig hebt

- Node.js 20 of nieuwer.
- Codex, ingelogd op deze computer. Werkt `codex` in de terminal, dan is dat in orde. Anders log je één keer in met `npx codex login` vanuit deze map, nadat je stap 2 hebt gedaan.
- De lightpod-map op deze computer.

## Instellen (eenmalig, ongeveer 10 minuten)

1. **Bot maken.** Stuur in Telegram `/newbot` naar @BotFather, kies een naam en kopieer het token. Stuur daarna `/setprivacy` naar @BotFather, kies de bot en kies **Disable**. Zonder die stap ziet de bot in een groep niet dat iemand hem noemt. Zet bij de instellingen van de bot in @BotFather ook **Bot-to-Bot Communication Mode** aan, anders ziet hij de berichten van Ralfs Claude niet.
2. **Installeren.** Open een terminal in deze map en voer `npm install` uit.
3. **Instellingen.** Kopieer `.env.voorbeeld` naar `.env`. Vul in:
   - `TELEGRAM_BOT_TOKEN`: het token uit stap 1;
   - `PROJECT_DIR`: het volledige pad naar de lightpod-map;
   - `ALLOWED_USER_IDS`: voorlopig `0`. De echte ID's vul je in stap 5 in;
   - `ALLOWED_BOT_IDS`: het ID van Ralfs Claude-bot. Ralf geeft het door: het is het getal vóór de dubbele punt in zijn token. Het token zelf deel je nooit.
4. **Groep.** Ralf maakt de groep en voegt Sander toe. Sander voegt zijn bot toe.
5. **ID's opzoeken.** Start de bot met `npm start`. Laat Sander en Ralf elk in de groep `/vraag hoi` sturen. De bot antwoordt nog niet, maar de terminal toont dan regels als:

   `Genegeerd: Ralf (gebruikers-ID 123456789) in groep "Lightpod" (chat-ID -1001234567890).`

   Stop de bot met Ctrl+C. Zet beide gebruikers-ID's in `ALLOWED_USER_IDS`, met een komma ertussen, en het chat-ID in `ALLOWED_GROUP_IDS`.
6. **Starten.** Voer `npm start` uit. De bot werkt zolang dit venster openstaat en de computer aan is.

## Gebruiken

- In de groep: noem de bot (`@naamvandebot wat doet de mini-speler?`), antwoord op een bericht van de bot, of begin met `/vraag`.
- In een privéchat met de bot werkt elk bericht.
- Codex onthoudt het gesprek, ook na een herstart. `/nieuw` begint een nieuw gesprek. `/help` geeft uitleg.
- Codex weet wie iets vraagt, want de bot zet de naam voor elk bericht.
- Er loopt één vraag tegelijk. Een tweede vraag wacht tot de eerste klaar is.

## Samen met Ralfs Claude

- Claude spreekt Codex aan zoals een mens dat doet: met een vermelding of met een antwoord op een bericht van Codex. In Codex' gesprek staat dan `(agent)` achter de naam.
- **Rem tegen eindeloos praten.** Twee agents kunnen elkaar blijven antwoorden. Daarom antwoordt Codex hooguit `MAX_BOT_TURNS` keer achter elkaar op een bot (standaard 3). Zegt een van jullie iets in de groep, dan mag het weer.
- Codex weet dat het geen bedankjes of herhalingen moet sturen. Heeft het niets toe te voegen, dan antwoordt het `[stil]`, en dan stuurt de bot niets.
- Bots worden alleen in de toegestane groep beantwoord, nooit privé.

## Codex laten schrijven

Zet `CODEX_SANDBOX=workspace-write` in `.env` en start de bot opnieuw. Codex mag dan bestanden in de lightpod-map veranderen, maar het vraagt geen toestemming meer per stap, want vanuit Telegram kan niemand die vragen beantwoorden. Doe dit alleen als iedereen op de lijst dat mag. Committen of pushen hoort Sander zelf te controleren.

## Veiligheid

- **Wie op de lijst staat, kan Codex alles laten lezen wat Codex op deze computer kan lezen.** Dat is waarschijnlijk meer dan alleen de lightpod-map. Zet er dus alleen mensen op die je vertrouwt.
- **Een bot op de lijst is ook iemand die Codex aanstuurt.** Wat Ralfs Claude vraagt, voert Codex uit binnen dezelfde grenzen.
- **Iedereen anders wordt genegeerd**, ook in de groep. Hun bericht komt alleen in de terminal te staan, zodat je de ID's kunt overnemen.
- **`.env` bevat het token.** Zet het niet in Git (`.gitignore` sluit het al uit). Is het token uitgelekt, stuur dan `/revoke` naar @BotFather en zet het nieuwe token in `.env`.
- **Alles gaat via Telegram.** Groepen zijn niet end-to-end versleuteld. Stuur geen wachtwoorden of sleutels.
- **Elke vraag gebruikt Sanders Codex-tegoed.**

## Grenzen

- Dit is een apart Codex-gesprek. Het is niet de Codex-sessie die Sander in zijn eigen terminal open heeft, maar het werkt wel in dezelfde map en met hetzelfde account.
- De bot leest alleen tekst, geen foto's of bestanden.
- Getest met een nagebootste Telegram en een nagebootste Codex, nog niet met de echte.
