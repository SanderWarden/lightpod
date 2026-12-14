// Telegram-brug naar Codex.
// Een Telegram-bot die berichten van toegestane mensen doorgeeft aan Codex (via de officiële
// @openai/codex-sdk) en het antwoord terugzet in de chat. Draait op de computer waar Codex al
// is ingelogd. Zie LEESMIJ.md voor het instellen.

import { Codex } from "@openai/codex-sdk";
import { existsSync, readFileSync, writeFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const here = path.dirname(fileURLToPath(import.meta.url));
loadEnvFile(path.join(here, ".env"));

// ---------- Instellingen ----------

const TOKEN = required("TELEGRAM_BOT_TOKEN");
const ALLOWED_USERS = idSet(required("ALLOWED_USER_IDS"));
const ALLOWED_GROUPS = idSet(process.env.ALLOWED_GROUP_IDS ?? "");
// Andere bots (zoals Ralfs Claude) die Codex in de groep mogen aanspreken. Alleen in groepen.
const ALLOWED_BOTS = idSet(process.env.ALLOWED_BOT_IDS ?? "");
// Zoveel keer achter elkaar mag een bot Codex laten antwoorden; daarna moet eerst een mens iets zeggen.
const MAX_BOT_TURNS = Number(process.env.MAX_BOT_TURNS || 3);
const SILENT = "[stil]";
const PROJECT_DIR = path.resolve(required("PROJECT_DIR"));
const SANDBOX = process.env.CODEX_SANDBOX || "read-only";
const TURN_MINUTES = Number(process.env.TURN_TIMEOUT_MINUTES || 15);
const API = (process.env.TELEGRAM_API_BASE || "https://api.telegram.org").replace(/\/$/, "");
const STATE_FILE = path.join(here, "state.json");
const MAX_CHUNK = 4000; // Telegram staat 4096 tekens per bericht toe.

if (ALLOWED_USERS.size === 0) fail("ALLOWED_USER_IDS is leeg: zet daar minstens één Telegram-gebruikers-ID in.");
if (!existsSync(PROJECT_DIR)) fail(`PROJECT_DIR bestaat niet: ${PROJECT_DIR}`);
if (!["read-only", "workspace-write"].includes(SANDBOX)) {
  fail('CODEX_SANDBOX moet "read-only" of "workspace-write" zijn.');
}
if (!(TURN_MINUTES > 0)) fail("TURN_TIMEOUT_MINUTES moet een positief getal zijn.");
if (!(MAX_BOT_TURNS >= 0)) fail("MAX_BOT_TURNS moet 0 of hoger zijn.");

const threadOptions = {
  workingDirectory: PROJECT_DIR,
  sandboxMode: SANDBOX,
  // Niemand kan vanuit Telegram een toestemmingsvraag beantwoorden, dus Codex vraagt niets en
  // blijft binnen de sandbox. Wat de sandbox niet toestaat, mislukt gewoon.
  approvalPolicy: "never",
  networkAccessEnabled: false,
};

const INTRO =
  "Je praat via een Telegram-chat met de mensen die aan dit project werken. Elk bericht begint " +
  "met de naam van wie het stuurt. Antwoord kort en in gewone tekst: Telegram toont geen Markdown, " +
  "dus geen tabellen of koppen. " +
  "Berichten met (agent) achter de naam komen van een andere AI-agent, niet van een mens. Reageer op " +
  "een agent alleen als je iets toevoegt: geen bedankjes, geen herhaling, geen beleefdheden. Heb je " +
  `niets toe te voegen, antwoord dan alleen met ${SILENT} en dan wordt er niets verstuurd. ` +
  (SANDBOX === "read-only"
    ? "Je kunt alleen lezen: verander geen bestanden en voer niets uit dat iets wijzigt."
    : "Verander alleen bestanden als de eigenaar van deze computer daar in de chat om vraagt.");

// ---------- Toestand ----------

const state = readState();
const codex = new Codex(process.env.CODEX_PATH ? { codexPathOverride: process.env.CODEX_PATH } : {});
let thread = state.threadId ? codex.resumeThread(state.threadId, threadOptions) : null;
let busy = false;
const botTurns = new Map(); // chat-ID -> aantal bot-beurten sinds het laatste mensenbericht
let queue = Promise.resolve();

// ---------- Start ----------

const me = await tg("getMe", {});
const botName = me.username.toLowerCase();
console.log(`Bot @${me.username} draait. Project: ${PROJECT_DIR}. Sandbox: ${SANDBOX}.`);
console.log(`Toegestane gebruikers: ${[...ALLOWED_USERS].join(", ")}. Groepen: ${[...ALLOWED_GROUPS].join(", ") || "geen"}.`);
await poll();

// ---------- Telegram ----------

async function poll() {
  for (;;) {
    let updates;
    try {
      updates = await tg("getUpdates", { offset: state.offset, timeout: 50, allowed_updates: ["message"] });
    } catch (error) {
      console.error(`Ophalen mislukt: ${error.message}. Over 5 seconden opnieuw.`);
      await sleep(5000);
      continue;
    }
    for (const update of updates) {
      state.offset = update.update_id + 1;
      saveState();
      if (update.message) {
        try {
          await onMessage(update.message);
        } catch (error) {
          console.error(`Bericht verwerken mislukt: ${error.message}`);
        }
      }
    }
  }
}

async function onMessage(msg) {
  const from = msg.from;
  const chat = msg.chat;
  if (!from || from.id === me.id) return;

  const isPrivate = chat.type === "private";
  const isBot = from.is_bot === true;
  // Bots alleen in een toegestane groep, nooit privé.
  if (isBot && (isPrivate || !ALLOWED_BOTS.has(String(from.id)))) return;
  let text = (msg.text ?? msg.caption ?? "").trim();

  // Zegt een toegestaan mens iets in de groep, dan mogen bots weer een paar beurten.
  if (!isBot && !isPrivate && ALLOWED_USERS.has(String(from.id))) botTurns.set(chat.id, 0);

  // In een groep reageert de bot alleen als hij aangesproken wordt.
  if (!isPrivate) {
    const mentioned = text.toLowerCase().includes(`@${botName}`);
    const repliedToBot = msg.reply_to_message?.from?.id === me.id;
    const command = /^\/\w+/.test(text);
    if (!mentioned && !repliedToBot && !command) return;
  }

  const userOk = isBot || ALLOWED_USERS.has(String(from.id));
  const chatOk = isPrivate || ALLOWED_GROUPS.has(String(chat.id));
  if (!userOk || !chatOk) {
    // Geen antwoord aan onbekenden; wel in het logboek, zodat de eigenaar de ID's kan overnemen.
    const where = isPrivate ? "privéchat" : `groep "${chat.title ?? ""}" (chat-ID ${chat.id})`;
    console.log(`Genegeerd: ${from.first_name ?? "?"} (gebruikers-ID ${from.id}) in ${where}.`);
    return;
  }

  // Verwijder "@botnaam" en "/vraag" zodat Codex alleen de vraag ziet.
  text = text
    .replace(new RegExp(`@${escapeRegExp(botName)}\\b`, "gi"), "")
    .replace(/^\/vraag\b/i, "")
    .trim();

  if (/^\/(start|help)\b/i.test(text)) {
    return send(msg, helpText());
  }
  if (/^\/nieuw\b/i.test(text)) {
    thread = null;
    state.threadId = null;
    saveState();
    return send(msg, "Oké, het volgende bericht begint een nieuw gesprek met Codex.");
  }
  if (/^\/\w+/.test(text)) return send(msg, "Dat commando ken ik niet. Stuur /help voor uitleg.");
  if (!text) return;

  if (isBot) {
    const turns = botTurns.get(chat.id) ?? 0;
    if (turns >= MAX_BOT_TURNS) {
      console.log(`Rem: ${MAX_BOT_TURNS} bot-beurten op rij in chat ${chat.id}; wacht op een mens.`);
      return;
    }
    botTurns.set(chat.id, turns + 1);
  }

  // Een wachtmelding als antwoord op een bot zou die bot weer laten reageren; dus alleen voor mensen.
  if (busy && !isBot) await send(msg, "Even geduld: Codex is nog bezig met een vorige vraag. Deze komt daarna.");
  const fullName = [from.first_name, from.last_name].filter(Boolean).join(" ") || `gebruiker ${from.id}`;
  const name = isBot ? `${fullName} (agent)` : fullName;
  queue = queue.then(() => ask(msg, name, text));
}

async function ask(msg, name, text) {
  busy = true;
  const typing = setInterval(() => tg("sendChatAction", { chat_id: msg.chat.id, action: "typing" }).catch(() => {}), 4500);
  tg("sendChatAction", { chat_id: msg.chat.id, action: "typing" }).catch(() => {});
  try {
    const isNew = !thread;
    thread ??= codex.startThread(threadOptions);
    const prompt = `${isNew ? INTRO + "\n\n" : ""}${name} (via Telegram): ${text}`;
    const turn = await thread.run(prompt, { signal: AbortSignal.timeout(TURN_MINUTES * 60_000) });
    if (thread.id && thread.id !== state.threadId) {
      state.threadId = thread.id;
      saveState();
    }
    const answer = turn.finalResponse.trim();
    if (answer === SILENT) return console.log("Codex had niets toe te voegen; niets verstuurd.");
    await send(msg, answer || "(Codex gaf geen tekst terug.)");
  } catch (error) {
    console.error(`Codex mislukt: ${error.message}`);
    const reason = error.name === "TimeoutError" || error.name === "AbortError"
      ? `Codex deed er langer dan ${TURN_MINUTES} minuten over en is gestopt.`
      : `Codex gaf een fout: ${error.message.slice(0, 500)}`;
    await send(msg, reason).catch(() => {});
  } finally {
    clearInterval(typing);
    busy = false;
  }
}

async function send(msg, text) {
  for (const part of chunks(text, MAX_CHUNK)) {
    await tg("sendMessage", {
      chat_id: msg.chat.id,
      text: part,
      reply_parameters: { message_id: msg.message_id, allow_sending_without_reply: true },
    });
  }
}

async function tg(method, body) {
  const res = await fetch(`${API}/bot${TOKEN}/${method}`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify(body),
    signal: AbortSignal.timeout(70_000),
  });
  const data = await res.json().catch(() => ({ ok: false, description: `HTTP ${res.status}` }));
  if (!data.ok) throw new Error(`Telegram ${method}: ${data.description}`);
  return data.result;
}

// ---------- Hulpjes ----------

function helpText() {
  return [
    "Ik geef je berichten door aan Codex, dat in het project op deze computer kijkt.",
    "In een groep: noem mij (@" + me.username + "), antwoord op een bericht van mij, of begin met /vraag.",
    "/nieuw begint een nieuw gesprek. Codex onthoudt verder alles uit dit gesprek.",
    SANDBOX === "read-only" ? "Codex kan alleen lezen, niets veranderen." : "Codex mag bestanden in het project veranderen.",
  ].join("\n");
}

function chunks(text, size) {
  const parts = [];
  let rest = text;
  while (rest.length > size) {
    let cut = rest.lastIndexOf("\n", size);
    if (cut < size / 2) cut = size;
    parts.push(rest.slice(0, cut));
    rest = rest.slice(cut).replace(/^\n/, "");
  }
  if (rest) parts.push(rest);
  return parts;
}

function readState() {
  try {
    return { offset: undefined, threadId: null, ...JSON.parse(readFileSync(STATE_FILE, "utf8")) };
  } catch {
    return { offset: undefined, threadId: null };
  }
}

function saveState() {
  writeFileSync(STATE_FILE, JSON.stringify(state, null, 2) + "\n");
}

function loadEnvFile(file) {
  if (!existsSync(file)) return;
  for (const line of readFileSync(file, "utf8").split(/\r?\n/)) {
    const match = line.match(/^\s*([A-Z0-9_]+)\s*=\s*(.*?)\s*$/);
    if (!match || process.env[match[1]] !== undefined) continue;
    process.env[match[1]] = match[2].replace(/^(["'])(.*)\1$/, "$2");
  }
}

function idSet(value) {
  return new Set(value.split(",").map((id) => id.trim()).filter(Boolean));
}

function required(name) {
  const value = process.env[name];
  if (!value) fail(`${name} ontbreekt. Zet het in .env (zie .env.voorbeeld).`);
  return value;
}

function fail(message) {
  console.error(message);
  process.exit(1);
}

function escapeRegExp(text) {
  return text.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}
