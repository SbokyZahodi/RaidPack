import test from 'node:test';
import assert from 'node:assert/strict';
import { anomalyTypes, parseAnomalyZone, anomalyZoneType } from './public/anomaly-zones.js';

test('legacy and mixed profiles retain all selected types and density', () => {
  assert.deepEqual(parseAnomalyZone('anomaly_zone_steam'), { types: ['steam'], dense: false, tier: null });
  assert.deepEqual(parseAnomalyZone(' ANOMALY_ZONE_KISSEL_TRAMPOLINE_DENSE '), { types: ['kissel', 'trampoline'], dense: true, tier: null });
  assert.deepEqual(parseAnomalyZone('anomaly_zone_kissel_trampoline_kissel'), { types: ['kissel', 'trampoline'], dense: false, tier: null });
  assert.deepEqual(parseAnomalyZone('anomaly_zone_zharka_lighter'), { types: ['lighter'], dense: false, tier: null });
});

test('a tier suffix survives in any order with the density suffix', () => {
  const marsh = parseAnomalyZone('anomaly_zone_kissel_trampoline_t2');
  assert.deepEqual(marsh, { types: ['kissel', 'trampoline'], dense: false, tier: 2 });
  assert.deepEqual(parseAnomalyZone('anomaly_zone_kissel_trampoline_dense_t2'), { types: ['kissel', 'trampoline'], dense: true, tier: 2 });
  assert.deepEqual(parseAnomalyZone('anomaly_zone_kissel_trampoline_t2_dense'), { types: ['kissel', 'trampoline'], dense: true, tier: 2 });
  assert.equal(anomalyZoneType(['kissel', 'trampoline'], false, 2), 'anomaly_zone_kissel_trampoline_t2');
  assert.equal(anomalyZoneType(['kissel', 'trampoline'], true, 2), 'anomaly_zone_kissel_trampoline_dense_t2');
  assert.equal(anomalyZoneType(['kissel']), 'anomaly_zone_kissel');
  assert.throws(() => anomalyZoneType(['kissel'], false, 5));
  assert.throws(() => anomalyZoneType(['kissel'], false, 0));
  assert.equal(parseAnomalyZone('anomaly_zone_kissel_t9'), null);
});

test('unknown and empty selections cannot silently become a single hazard', () => {
  for (const token of [null, 'safe', 'anomaly_zone_', 'anomaly_zone_kissel_typo', 'anomaly_zone_kissel_', 'anomaly_zone__kissel']) {
    assert.equal(parseAnomalyZone(token), null);
  }
  assert.throws(() => anomalyZoneType([]));
  assert.throws(() => anomalyZoneType(['kissel', 'typo']));
});

test('all seven types survive JSON export/import without the former 32-character limit', () => {
  const types = anomalyTypes.map(([id]) => id);
  const type = anomalyZoneType(types, true);
  assert.ok(type.length > 32 && type.length <= 128);
  assert.deepEqual(parseAnomalyZone(JSON.parse(JSON.stringify({ type })).type), { types, dense: true, tier: null });
});
