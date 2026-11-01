import test from 'node:test';
import assert from 'node:assert/strict';
import { EventEmitter } from 'node:events';
import { PassThrough } from 'node:stream';
import { Backend, validateRequest } from '../backend.mjs';

test('renderer commands cannot supply executables, URLs, tokens or unknown actions', () => {
  for (const action of ['exec', 'spawn', 'shell', 'download', 'keygen']) assert.throws(() => validateRequest(action));
  assert.throws(() => validateRequest('play', { accessToken: 'secret' }));
  assert.throws(() => validateRequest('settings', { dataDirectory: 'D:/ProjectY', memoryMb: -1, channel: 'stable' }));
  assert.deepEqual(validateRequest('settings', { dataDirectory: 'D:/ProjectY', memoryMb: 6144, channel: 'alpha', ignored: 'value' }), { dataDirectory: 'D:/ProjectY', memoryMb: 6144, channel: 'alpha' });
});
test('backend uses a fixed private JVM entry point and frames Unicode events over pipes', async () => {
  let invocation;
  const child = Object.assign(new EventEmitter(), { stdin: new PassThrough(), stdout: new PassThrough(), stderr: new PassThrough(), unref() {} });
  const core = new Backend('D:/Папка с пробелами/backend', (...args) => { invocation = args; return child; });
  assert.equal(invocation[2].shell, false); assert.equal(invocation[2].windowsHide, true);
  assert.deepEqual(invocation[1].slice(-2), ['dev.projecty.launcher.Main', 'bridge']);
  let wire = ''; child.stdin.on('data', data => wire += data);
  const id = core.command('check'); assert.equal(JSON.parse(wire).id, id);
  const event = new Promise(resolve => core.once('event', resolve));
  child.stdout.write('{"type":"notice","data":"Готово"}\n'); assert.equal((await event).data, 'Готово');
  core.detach(); assert.throws(() => core.command('play'));
});
