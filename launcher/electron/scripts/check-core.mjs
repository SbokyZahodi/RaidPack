import { Backend } from '../backend.mjs';
import { spawn } from 'node:child_process';
import { mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import assert from 'node:assert/strict';

const directory = process.argv[2] ? path.resolve(process.argv[2]) : path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../backend');
const temporary = await mkdtemp(path.join(tmpdir(), 'projecty-electron-pipe-'));
const core = new Backend(directory, (exe, args, options) => spawn(exe, args, { ...options, env: { ...process.env, LOCALAPPDATA: temporary } }));
const exit = new Promise(resolve => core.child.once('exit', resolve));
const timeout = setTimeout(() => core.child.kill(), 20000);
try {
  const snapshot = await new Promise((resolve, reject) => {
    core.on('event', event => { if (event.type === 'snapshot') resolve(event.data); else if (event.type === 'error' || event.type === 'backend-exit') reject(new Error(event.data || 'Core exited')); });
  });
  assert.equal(snapshot.version, '0.2.0'); assert.equal(snapshot.configured, false);
  assert.equal(snapshot.settings.dataDirectory, path.join(temporary, 'ProjectY'));
  const response = new Promise(resolve => core.on('event', event => { if (event.type === 'error') resolve(event); }));
  core.command('check'); const error = await response;
  assert.match(error.data, /Канал обновлений ещё не подключён/);
  assert.throws(() => core.command('spawn'));
  console.log('Private bundled JVM pipe: UTF-8 snapshot, missing channel and command allowlist passed. No UI/game started.');
} finally { core.detach(); await exit; clearTimeout(timeout); await rm(temporary, { recursive: true, force: true }); }
