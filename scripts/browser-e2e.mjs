// Browser-Addon Ende-zu-Ende: echtes Chromium mit dem Addon, echter Native-Messaging-Host (PocketKey-JAR),
// laufende App mit Tresor (BrowserDemo). Prüft Verbinden (Prüfcode), Login-Liste, Ausfüllen, 2FA-Code,
// und dass auf einer fremden Seite nichts angeboten wird.
// Aufruf: node scripts/browser-e2e.mjs <PocketKey-linux.jar> <Ausgabeordner>
import { chromium } from 'playwright';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import http from 'node:http';
import { spawn } from 'node:child_process';

const [jar, outDir] = process.argv.slice(2);
const T = fs.mkdtempSync(path.join(os.tmpdir(), 'pkbrowser-'));
fs.mkdirSync(outDir, { recursive: true });
const log = (...a) => { console.log(...a); fs.appendFileSync(path.join(outDir, 'result.txt'), a.join(' ') + '\n'); };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const EXT_ID = 'bamllhbnhcdlhgjdgkanlljegkolkifm';
const PORT = 8099;
const SITE = `http://127.0.0.1:${PORT}`;
const OTHER = `http://localhost:${PORT}`;

// Testseite: Suchfeld, Login-Formular
const page = `<!doctype html><meta charset=utf-8><title>Login</title>
<input id=search name=q placeholder=Suche>
<form><input id=user type=email autocomplete=username><input id=pw type=password autocomplete=current-password><button>Anmelden</button></form>`;
const srv = http.createServer((q, s) => { s.setHeader('content-type', 'text/html'); s.end(page); }).listen(PORT);

// App mit Tresor und Brücke
const appDir = path.join(T, 'app');
fs.mkdirSync(appDir);
const app = spawn('./gradlew', ['--no-daemon', '-q', ':shared:desktopTest', '--tests', '*BrowserDemo*'], {
  env: { ...process.env, PK_BROWSER_DIR: appDir, PK_SITE: SITE }, stdio: ['ignore', fs.openSync(path.join(outDir, 'app.log'), 'w'), 'inherit'],
});
for (let i = 0; i < 600 && !fs.existsSync(path.join(appDir, 'ready')); i++) await sleep(500);
if (!fs.existsSync(path.join(appDir, 'ready'))) { log('FEHLER: App nicht bereit'); process.exit(1); }

// Native-Messaging-Host registrieren (wie die App es tut, aber mit Test-Datenordner)
const host = path.join(T, 'pocketkey-host.sh');
fs.writeFileSync(host, `#!/bin/sh\nexec java -Dpocketkey.data='${appDir}' -cp '${path.resolve(jar)}' app.pocketkey.NativeHost "$@" 2>>'${path.join(T, 'host.err')}'\n`, { mode: 0o755 });
const ud = path.join(T, 'profile');
const manifest = JSON.stringify({ name: 'app.pocketkey.host', description: 'PocketKey', path: host, type: 'stdio', allowed_origins: [`chrome-extension://${EXT_ID}/`] });
for (const d of [path.join(ud, 'NativeMessagingHosts'), path.join(os.homedir(), '.config/chromium/NativeMessagingHosts'), path.join(os.homedir(), '.config/google-chrome-for-testing/NativeMessagingHosts')]) {
  fs.mkdirSync(d, { recursive: true });
  fs.writeFileSync(path.join(d, 'app.pocketkey.host.json'), manifest);
}

// Addon-Kopie: im Test fehlt der Klick auf das Symbol (activeTab), daher Host-Recht für die Testseite
const ext = path.join(T, 'ext');
fs.cpSync('browser', ext, { recursive: true });
const mf = JSON.parse(fs.readFileSync(path.join(ext, 'manifest.json')));
mf.host_permissions = [`${SITE}/*`, `${OTHER}/*`];
fs.writeFileSync(path.join(ext, 'manifest.json'), JSON.stringify(mf));

const ctx = await chromium.launchPersistentContext(ud, {
  channel: 'chromium', headless: true,
  args: [`--disable-extensions-except=${ext}`, `--load-extension=${ext}`],
});
let fail = 0;
const check = (ok, what) => { log((ok ? 'OK   ' : 'FAIL ') + what); if (!ok) fail++; };
try {
  const site = await ctx.newPage();
  await site.goto(SITE + '/login');

  // Popup als Seite öffnen; "aktiver Tab" = Testseite
  const openPopup = async (url) => {
    const p = await ctx.newPage();
    await p.addInitScript((u) => {
      const q = chrome.tabs.query.bind(chrome.tabs);
      chrome.tabs.query = () => q({ url: u + '/*' });
    }, url);
    await p.setViewportSize({ width: 340, height: 420 });
    await p.goto(`chrome-extension://${EXT_ID}/popup.html`);
    return p;
  };

  let popup = await openPopup(SITE);
  await popup.waitForSelector('text=Mit PocketKey verbinden', { timeout: 60000 });
  const code = (await popup.textContent('.code')).trim();
  await popup.screenshot({ path: path.join(outDir, '1-verbinden.png') });
  await popup.click('text=Mit PocketKey verbinden');
  await popup.waitForSelector('.item', { timeout: 60000 });
  const asked = fs.readFileSync(path.join(appDir, 'asked.txt'), 'utf8').trim();
  check(asked === code, `Prüfcode in App und Addon gleich (${code} / ${asked})`);
  const items = await popup.$$eval('.item .t', (e) => e.map((x) => x.textContent));
  check(items.length === 1 && items[0] === 'Testseite', `nur passender Login angeboten: ${JSON.stringify(items)}`);
  check(!(await popup.content()).includes('S3hr-geheim'), 'Liste enthält kein Passwort');
  await popup.screenshot({ path: path.join(outDir, '2-liste.png') });
  await popup.click('.item');
  await popup.waitForSelector('text=Ausgefüllt', { timeout: 30000 });
  const totp = (await popup.textContent('.code')).trim();
  check(/^\d{6}$/.test(totp), `2FA-Code angezeigt (${totp})`);
  await popup.screenshot({ path: path.join(outDir, '3-ausgefuellt.png') });
  check(await site.inputValue('#user') === 'anna@example.ch', 'Benutzername ausgefüllt');
  check(await site.inputValue('#pw') === 'S3hr-geheim!', 'Passwort ausgefüllt');
  check(await site.inputValue('#search') === '', 'Suchfeld unberührt');
  await site.screenshot({ path: path.join(outDir, '4-seite.png') });
  await popup.close();

  // Fremde Herkunft (localhost statt 127.0.0.1): nichts angeboten
  const other = await ctx.newPage();
  await other.goto(OTHER + '/login');
  popup = await openPopup(OTHER);
  await popup.waitForSelector('text=Kein Login für diese Seite', { timeout: 30000 });
  check(true, 'fremde Seite: kein Login angeboten');
  await popup.close();

  // Gesperrt-Meldung, wenn die App beendet ist
  fs.writeFileSync(path.join(appDir, 'stop'), '1');
  for (let i = 0; i < 40 && fs.existsSync(path.join(appDir, 'browser.json')); i++) await sleep(250);
  popup = await openPopup(SITE);
  await popup.waitForSelector('text=PocketKey läuft nicht', { timeout: 30000 });
  check(true, 'App beendet: Meldung "PocketKey läuft nicht"');
  await popup.screenshot({ path: path.join(outDir, '5-app-aus.png') });
} catch (e) {
  log('FEHLER: ' + (e.stack || e));
  fail++;
  for (const p of ctx.pages()) await p.screenshot({ path: path.join(outDir, `fehler-${ctx.pages().indexOf(p)}.png`) }).catch(() => {});
} finally {
  if (fs.existsSync(path.join(T, 'host.err'))) fs.copyFileSync(path.join(T, 'host.err'), path.join(outDir, 'host.err'));
  fs.writeFileSync(path.join(appDir, 'stop'), '1');
  await ctx.close();
  srv.close();
  app.kill();
}
log(fail ? `${fail} Fehler` : 'Alles bestanden');
process.exit(fail ? 1 : 0);
