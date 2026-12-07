import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtemp, mkdir, writeFile, rm } from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { gzipSync } from 'node:zlib';
import { buildAnomalyMarkers, readPlacementNbt, resolveAnomaly } from './anomaly-markers.mjs';

const int = value => { const bytes = Buffer.alloc(4); bytes.writeInt32BE(value); return bytes; };
const string = value => {
  const bytes = Buffer.from(value);
  const length = Buffer.alloc(2);
  length.writeUInt16BE(bytes.length);
  return Buffer.concat([length, bytes]);
};
const tag = (type, name, bytes) => Buffer.concat([Buffer.from([type]), string(name), bytes]);
const compound = (...tags) => Buffer.concat([...tags, Buffer.from([0])]);
const point = (name, x, y, z) => tag(10, name, compound(tag(3, 'x', int(x)), tag(3, 'y', int(y)), tag(3, 'z', int(z))));
const placement = (id, type, dimension = 'minecraft:overworld') => compound(
  tag(8, 'id', string(id)), tag(8, 'type', string(type)), tag(8, 'dimension', string(dimension)),
  tag(8, 'shape', string('box')), point('min', -6, 70, 10), point('max', -4, 71, 12),
  tag(12, 'chunks', int(0)),
);
const savedData = entries => tag(10, '', compound(
  tag(3, 'DataVersion', int(3465)),
  tag(10, 'data', compound(tag(9, 'anomalies', Buffer.concat([Buffer.from([10]), int(entries.length), ...entries])))),
));

test('reads gzip and raw Minecraft SavedData, including Cyrillic IDs and negative coordinates', () => {
  const bytes = savedData([placement('электра', 'anomaly_electra')]);
  for (const input of [bytes, gzipSync(bytes)]) {
    const [entry] = readPlacementNbt(input);
    assert.equal(entry.id, 'электра');
    assert.equal(entry.min.x, -6);
    assert.equal(entry.max.z, 12);
  }
  assert.throws(() => readPlacementNbt(bytes.subarray(0, bytes.length - 5)));
});

test('resolves aliases and Java legacy hash without treating migrating zones as static fields', () => {
  assert.equal(resolveAnomaly('anomaly_zharka', 'a')[0], 'lighter');
  assert.equal(resolveAnomaly('anomaly', 'old_fire_field')[0], 'lighter');
  assert.equal(resolveAnomaly('anomaly', 'abc')[0], 'blackhole'); // Java hashCode("abc") = 96354.
  assert.equal(resolveAnomaly('anomaly', 'zzzzzz')[0], 'trampoline'); // Negative Java hashCode.
  assert.equal(resolveAnomaly('anomaly_zone_electra_dense', 'a'), undefined);
});

test('merges fixed regions and placements, filters dimensions, escapes details and clears removed fields', async () => {
  const world = await mkdtemp(path.join(os.tmpdir(), 'projecty-bluemap-test-'));
  try {
    await mkdir(path.join(world, 'data'));
    const filename = path.join(world, 'data', 'project_y_anomaly_placements.dat');
    await writeFile(filename, gzipSync(savedData([
      placement('<field>', 'anomaly_electra'), placement('nether', 'anomaly_steam', 'minecraft:the_nether'),
    ])));
    const objects = [{
      id: 'fixed', kind: 'region', type: 'anomaly_fire', dimensionId: 'minecraft:overworld',
      min: { x: 10, y: 64, z: 20 }, max: { x: 12, y: 65, z: 22 },
    }, {
      id: 'moving', kind: 'region', type: 'anomaly_zone_electra', dimensionId: 'minecraft:overworld',
    }];
    const { markers } = await buildAnomalyMarkers(world, objects);
    assert.deepEqual(Object.keys(markers), ['region:fixed', 'placement:<field>']);
    assert.equal(markers['placement:<field>'].position.x, -4.5);
    assert.match(markers['placement:<field>'].detail, /&lt;field&gt;/);
    assert.match(markers['region:fixed'].label, /^Жарка/);
    await writeFile(filename, gzipSync(savedData([])));
    assert.equal(Object.keys((await buildAnomalyMarkers(world)).markers).length, 0);
    await writeFile(filename, Buffer.from('corrupt'));
    await assert.rejects(buildAnomalyMarkers(world));
    await rm(filename);
    assert.equal(Object.keys((await buildAnomalyMarkers(world)).markers).length, 0);
  } finally {
    await rm(world, { recursive: true }); // Only the directory created by mkdtemp above.
  }
});
