// PocketKey-Browser-Addon: holt Logins über Native Messaging aus der laufenden PocketKey-App am PC.
// Ausgefüllt wird nur nach Klick, nur im Hauptframe und nur, wenn die Seite noch dieselbe Herkunft hat.
'use strict';

const HOST = 'app.pocketkey.host';
const main = document.getElementById('main');

// ---------- Verbindung zur App ----------
let port = null;
let pending = [];
let hostGone = null;

function connect() {
  port = chrome.runtime.connectNative(HOST);
  port.onMessage.addListener((m) => { const p = pending.shift(); if (p) p.resolve(m); });
  port.onDisconnect.addListener(() => {
    hostGone = chrome.runtime.lastError ? chrome.runtime.lastError.message : 'getrennt';
    for (const p of pending) p.resolve({ status: 'no_host', message: hostGone });
    pending = [];
    port = null;
  });
}

function send(msg) {
  if (!port) {
    if (hostGone) return Promise.resolve({ status: 'no_host', message: hostGone });
    connect();
  }
  return new Promise((resolve) => { pending.push({ resolve }); port.postMessage(msg); });
}

// ---------- Addon-Schlüssel (einmal erzeugt, bleibt im Browser) ----------
const hex = (b) => Array.from(new Uint8Array(b), (x) => x.toString(16).padStart(2, '0')).join('');

async function client() {
  const s = await chrome.storage.local.get('client');
  if (s.client && /^[0-9a-f]{64}$/.test(s.client.key)) return s.client;
  const c = { id: hex(crypto.getRandomValues(new Uint8Array(12))), key: hex(crypto.getRandomValues(new Uint8Array(32))) };
  await chrome.storage.local.set({ client: c });
  return c;
}

async function checkCode(key) {
  const h = hex(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(key))).slice(0, 8).toUpperCase();
  return h.slice(0, 4) + '-' + h.slice(4);
}

// ---------- Oberfläche ----------
function el(tag, cls, text) {
  const e = document.createElement(tag);
  if (cls) e.className = cls;
  if (text != null) e.textContent = text;
  return e;
}

function show(...nodes) { main.replaceChildren(...nodes); }

function retryButton() {
  const b = el('button', 'btn', 'Erneut versuchen');
  b.addEventListener('click', () => run());
  return b;
}

// ---------- In die Seite einsetzen (läuft im Tab) ----------
function fillPage(origin, username, password) {
  if (location.origin !== origin) return { ok: false, reason: 'origin' };
  const visible = (e) => {
    if (e.disabled || e.readOnly) return false;
    const r = e.getBoundingClientRect();
    const s = getComputedStyle(e);
    return r.width > 0 && r.height > 0 && s.visibility !== 'hidden' && s.display !== 'none';
  };
  const set = (e, v) => {
    const proto = Object.getPrototypeOf(e);
    const setter = Object.getOwnPropertyDescriptor(proto, 'value')?.set;
    e.focus();
    if (setter) setter.call(e, v); else e.value = v;
    e.dispatchEvent(new Event('input', { bubbles: true }));
    e.dispatchEvent(new Event('change', { bubbles: true }));
  };
  const inputs = Array.from(document.querySelectorAll('input')).filter(visible);
  const pw = inputs.find((e) => e.type === 'password');
  const isUser = (e) => ['text', 'email', 'tel', ''].includes(e.type) &&
    !/search|suche|captcha|code|otp/i.test((e.name || '') + ' ' + (e.id || '') + ' ' + (e.autocomplete || ''));
  let user = null;
  if (pw) {
    const before = inputs.slice(0, inputs.indexOf(pw)).filter(isUser);
    const sameForm = before.filter((e) => e.form && e.form === pw.form);
    user = sameForm.pop() || before.pop() || null;
  } else {
    user = inputs.find((e) => /username|email/i.test(e.autocomplete || '')) || inputs.find(isUser) || null;
  }
  if (user && username) set(user, username);
  if (pw && password) set(pw, password);
  return { ok: !!(user || pw), user: !!user, pw: !!pw };
}

async function fill(tab, origin, c, login) {
  const r = await send({ type: 'fill', url: tab.url, id: login.id, client: c });
  if (r.status !== 'ok') return status(r);
  let res;
  try {
    [res] = await chrome.scripting.executeScript({ target: { tabId: tab.id }, func: fillPage, args: [origin, r.username || '', r.password || ''] });
  } catch (e) {
    return show(el('p', 'err', 'Auf dieser Seite kann nicht ausgefüllt werden.'));
  } finally { r.password = ''; }
  const out = res && res.result;
  if (!out || !out.ok) {
    return show(el('p', 'err', out && out.reason === 'origin' ? 'Die Seite hat gewechselt – bitte nochmals öffnen.' : 'Kein Anmeldefeld auf dieser Seite gefunden.'));
  }
  if (r.totp) {
    const code = el('div', 'code', r.totp);
    const b = el('button', 'btn', 'Zwei-Faktor-Code kopieren');
    b.addEventListener('click', async () => {
      await navigator.clipboard.writeText(r.totp);
      b.textContent = 'Kopiert ✓';
      setTimeout(() => window.close(), 600);
    });
    return show(el('p', 'ok', 'Ausgefüllt ✓'), el('p', 'hint', 'Zwei-Faktor-Code:'), code, b);
  }
  window.close();
}

function status(r) {
  switch (r.status) {
    case 'no_host':
      return show(
        el('p', 'err', 'PocketKey-App nicht gefunden.'),
        el('p', 'hint', 'Installiere PocketKey auf diesem PC und schalte unter Einstellungen → Browser-Addon „Browser-Addon erlauben“ ein. Danach den Browser neu starten.'),
      );
    case 'no_app':
      return show(el('p', 'err', 'PocketKey läuft nicht.'), el('p', 'hint', 'Starte die PocketKey-App am PC.'), retryButton());
    case 'locked':
      return show(el('p', 'err', 'PocketKey ist gesperrt.'), el('p', 'hint', 'Entsperre die App am PC und versuch es nochmals.'), retryButton());
    case 'unsupported':
      return show(el('p', 'hint', 'Nur auf Webseiten (http/https) verfügbar.'));
    case 'denied':
      return show(el('p', 'err', 'In PocketKey abgelehnt.'), retryButton());
    default:
      return show(el('p', 'err', r.message || 'Fehler'), retryButton());
  }
}

async function associate(c) {
  const code = await checkCode(c.key);
  const b = el('button', 'btn', 'Mit PocketKey verbinden');
  b.addEventListener('click', async () => {
    b.disabled = true;
    b.textContent = 'Bitte in der App bestätigen …';
    const r = await send({ type: 'associate', client: c });
    if (r.status === 'ok') run(); else status(r);
  });
  show(
    el('p', null, 'Dieses Addon ist noch nicht mit PocketKey verbunden.'),
    el('p', 'hint', 'Prüfcode – muss in der App genau gleich angezeigt werden:'),
    el('div', 'code', code),
    b,
  );
}

async function run() {
  show(el('p', 'hint', 'Verbinde …'));
  const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
  let origin = null;
  try { const u = new URL(tab.url); if (u.protocol === 'https:' || u.protocol === 'http:') origin = u.origin; } catch (e) { /* keine Webseite */ }
  if (!origin) return status({ status: 'unsupported' });
  const c = await client();
  const r = await send({ type: 'logins', url: tab.url, client: c });
  if (r.status === 'not_associated') return associate(c);
  if (r.status !== 'ok') return status(r);

  const site = el('p', 'site', new URL(tab.url).host);
  if (!r.logins.length) {
    return show(site, el('p', 'hint', 'Kein Login für diese Seite im Tresor.'), el('p', 'hint', 'Lege in PocketKey einen Eintrag mit dieser Adresse an.'));
  }
  const list = el('div', 'list');
  for (const l of r.logins) {
    const b = el('button', 'item');
    const t = el('div', 'txt');
    t.append(el('div', 't', l.title || '(ohne Titel)'), el('div', 'u', l.username || '–'));
    b.append(t);
    if (l.totp) b.append(el('span', 'badge', '2FA'));
    b.addEventListener('click', () => fill(tab, origin, c, l));
    list.append(b);
  }
  show(site, list);
  list.querySelector('button')?.focus();
}

run();
