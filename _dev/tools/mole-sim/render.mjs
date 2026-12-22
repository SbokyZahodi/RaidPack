// Headless-рендер кадров внеигровой студии крота через Edge CDP + ffmpeg.
// Использование: node render.mjs --out <dir> --frames <n> --fps 30 [--w 1280 --h 720] [--gpu]
import { spawn, spawnSync } from 'node:child_process';
import { mkdtempSync, mkdirSync, writeFileSync, rmSync, existsSync } from 'node:fs';
import { createServer } from 'node:http';
import { readFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const args = Object.fromEntries(process.argv.slice(2).reduce((acc, a, i, arr) => {
  if (a.startsWith('--')) acc.push([a.slice(2), arr[i + 1] && !arr[i + 1].startsWith('--') ? arr[i + 1] : 'true']);
  return acc;
}, []));
const W = +(args.w || 1280), H = +(args.h || 720), FPS = +(args.fps || 30);
const FRAMES = +(args.frames || 0);
const START = +(args.start || 0);
const OUT = path.resolve(args.out || path.join(__dirname, 'frames'));
const PORT = +(args.port || 8765);
const DEBUG_PORT = +(args.dp || 9333);
const USE_GPU = args.gpu === 'true';
const MIME = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.mjs': 'text/javascript; charset=utf-8', '.png': 'image/png', '.jpg': 'image/jpeg', '.css': 'text/css' };

const server = createServer(async (req, res) => {
  try {
    const u = new URL(req.url, 'http://x');
    let p = path.join(__dirname, decodeURIComponent(u.pathname === '/' ? '/index.html' : u.pathname));
    if (!p.startsWith(__dirname)) { res.writeHead(403); res.end(); return; }
    const data = await readFile(p);
    res.writeHead(200, { 'content-type': MIME[path.extname(p)] || 'application/octet-stream' });
    res.end(data);
  } catch (e) { res.writeHead(404); res.end('nf'); }
});
await new Promise(r => server.listen(PORT, '127.0.0.1', r));

const edge = [
  'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
  'C:/Program Files/Microsoft/Edge/Application/msedge.exe',
].find(existsSync);
const profile = mkdtempSync(path.join(tmpdir(), 'mole-sim-edge-'));
const edgeArgs = [
  '--headless=new', '--disable-extensions', '--no-first-run', '--no-default-browser-check', '--mute-audio',
  '--hide-scrollbars', '--disable-background-timer-throttling', '--disable-renderer-backgrounding',
  `--user-data-dir=${profile}`, `--remote-debugging-port=${DEBUG_PORT}`,
  `--window-size=${W},${H}`, '--force-device-scale-factor=1',
  '--ignore-gpu-blocklist', '--enable-webgl', '--enable-unsafe-swiftshader',
  ...(USE_GPU ? ['--use-angle=d3d11', '--enable-gpu'] : ['--use-angle=swiftshader']),
  'about:blank',
];
const proc = spawn(edge, edgeArgs, { stdio: 'ignore' });
const sleep = ms => new Promise(r => setTimeout(r, ms));
let targets = null;
for (let i = 0; i < 60; i++) {
  try { const r = await fetch(`http://127.0.0.1:${DEBUG_PORT}/json`); targets = await r.json(); if (targets.some(t => t.type === 'page')) break; } catch {}
  await sleep(250);
}
const page = targets.find(t => t.type === 'page');
if (!page) throw new Error('no page target');
const ws = new WebSocket(page.webSocketDebuggerUrl);
await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
let mid = 0; const pending = new Map();
ws.onmessage = ev => { const m = JSON.parse(ev.data); if (m.id && pending.has(m.id)) { const p = pending.get(m.id); pending.delete(m.id); m.error ? p.rej(new Error(JSON.stringify(m.error))) : p.res(m.result); } };
const send = (method, params = {}) => new Promise((res, rej) => { const id = ++mid; pending.set(id, { res, rej }); ws.send(JSON.stringify({ id, method, params })); });
const evalJs = async (expr) => { const r = await send('Runtime.evaluate', { expression: expr, returnByValue: true, awaitPromise: true }); if (r.exceptionDetails) throw new Error(JSON.stringify(r.exceptionDetails.exception?.description || r.exceptionDetails)); return r.result.value; };
const logs = [];
await send('Runtime.enable'); await send('Page.enable');
ws.addEventListener('message', ev => { const m = JSON.parse(ev.data); if (m.method === 'Runtime.consoleAPICalled') logs.push(m.params.args.map(a => a.value ?? a.description).join(' ')); if (m.method === 'Runtime.exceptionThrown') logs.push('EXC ' + (m.params.exceptionDetails.exception?.description || m.params.exceptionDetails.text)); });
await send('Emulation.setDeviceMetricsOverride', { width: W, height: H, deviceScaleFactor: 1, mobile: false });
await send('Page.navigate', { url: `http://127.0.0.1:${PORT}/${args.page || 'index.html'}?frame=${START}` });
let ready = false;
const t0 = Date.now();
for (let i = 0; i < 400; i++) {
  try { ready = await evalJs('!!window.__ready'); } catch {}
  if (ready) break; await sleep(150);
}
if (!ready) { console.error('NOT READY', logs.join('\n')); proc.kill(); server.close(); process.exit(1); }
console.log('info:', await evalJs('window.__info ? window.__info() : "ok"'));
if (args.shot) {
  let shotExpr = args.shot;
  try { JSON.parse(shotExpr); } catch { shotExpr = JSON.stringify(shotExpr); }
  await evalJs(`window.__setShot && window.__setShot(${shotExpr})`);
}
if (FRAMES > 0) {
  mkdirSync(OUT, { recursive: true });
  const tStart = Date.now();
  for (let f = 0; f < FRAMES; f++) {
    const t = START + f / FPS;
    await evalJs(`window.__renderAt(${t.toFixed(5)})`);
    const shot = await send('Page.captureScreenshot', { format: 'jpeg', quality: 92 });
    writeFileSync(path.join(OUT, `f_${String(f).padStart(4, '0')}.jpg`), Buffer.from(shot.data, 'base64'));
    if (f % 30 === 0) console.log(`frame ${f}/${FRAMES}  ${((Date.now() - tStart) / 1000).toFixed(1)}s`);
  }
  console.log('frames done in', ((Date.now() - tStart) / 1000).toFixed(1), 's');
} else if (!args.noshot) {
  if (args.time) await evalJs(`window.__renderAt(${+args.time})`);
  const shot = await send('Page.captureScreenshot', { format: 'jpeg', quality: 93 });
  mkdirSync(OUT, { recursive: true });
  writeFileSync(path.join(OUT, 'still.jpg'), Buffer.from(shot.data, 'base64'));
  console.log('still written', path.join(OUT, 'still.jpg'));
}
if (logs.length) console.log('console:', logs.slice(0, 30).join('\n'));
ws.close(); proc.kill(); server.close();
try { await sleep(300); rmSync(profile, { recursive: true, force: true }); } catch {}
process.exit(0);
