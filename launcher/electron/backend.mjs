import { spawn } from 'node:child_process';
import { createInterface } from 'node:readline';
import { EventEmitter } from 'node:events';
import { randomUUID } from 'node:crypto';
import path from 'node:path';

export const actions = new Set(['snapshot', 'check', 'install', 'repair', 'verify', 'login', 'logout', 'play', 'settings', 'cancel', 'app-check', 'app-install']);
export function validateRequest(action, payload = {}) {
  if (!actions.has(action) || !payload || typeof payload !== 'object' || Array.isArray(payload)) throw new Error('Недопустимая команда');
  if (action === 'settings') {
    const { dataDirectory, channel, memoryMb } = payload;
    if (typeof dataDirectory !== 'string' || dataDirectory.length > 1024 || !['alpha', 'stable'].includes(channel)
      || !Number.isInteger(memoryMb) || memoryMb < 2048 || memoryMb > 32768) throw new Error('Проверьте папку, канал и объём памяти');
    return { dataDirectory, channel, memoryMb };
  }
  if (Object.keys(payload).length) throw new Error('У команды нет параметров');
  return {};
}
export class Backend extends EventEmitter {
  constructor(directory, launcher = spawn) {
    super(); this.snapshot = null; this.closed = false;
    const args = ['-Dfile.encoding=UTF-8', `-Dprojecty.bootstrap=${path.join(directory, 'bootstrap.json')}`,
      `-Djna.boot.library.path=${path.join(directory, 'app', 'natives')}`, '-Djna.nosys=true', '-Djna.nounpack=true',
      '-cp', path.join(directory, 'app', '*'), 'dev.projecty.launcher.Main', 'bridge'];
    this.child = launcher(path.join(directory, 'runtime', 'bin', 'java.exe'), args, { windowsHide: true, stdio: ['pipe', 'pipe', 'pipe'], shell: false });
    const lines = createInterface({ input: this.child.stdout });
    lines.on('line', line => {
      try {
        if (line.length > 1024 * 1024) throw new Error('Ответ ядра слишком велик');
        const event = JSON.parse(line);
        if (!['snapshot', 'progress', 'notice', 'error', 'done', 'cancelled', 'quit'].includes(event.type)) return;
        if (event.type === 'snapshot') this.snapshot = event.data;
        this.emit('event', event);
      } catch { this.emit('event', { type: 'error', data: 'Некорректный ответ ядра лаунчера' }); }
    });
    this.child.stderr.on('data', () => {}); // Auth internals and filesystem paths never enter renderer diagnostics.
    this.child.on('error', () => { this.closed = true; this.emit('event', { type: 'error', data: 'Не удалось запустить встроенное ядро. Проверьте комплект файлов лаунчера.' }); });
    this.child.on('exit', () => { this.closed = true; this.emit('event', { type: 'backend-exit', data: null }); });
    this.child.stdin.on('error', () => {});
  }
  command(action, payload = {}) {
    const clean = validateRequest(action, payload);
    if (this.closed || !this.child.stdin.writable) throw new Error('Ядро лаунчера недоступно');
    const id = randomUUID(); this.child.stdin.write(`${JSON.stringify({ id, action, payload: clean })}\n`); return id;
  }
  detach() { this.child.stdin.end(); this.child.unref(); }
}
