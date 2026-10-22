import test from 'node:test';
import assert from 'node:assert/strict';
import { buildZoneMarkerSets } from './zone-markers.mjs';
import { buildAnomalyMarkers } from './anomaly-markers.mjs';

test('a converted mixed zone refreshes its full contour and loses its old static marker', async () => {
  const objects = [{ kind: 'region', id: 'western_marsh_kissel', type: 'anomaly_zone_kissel_funnel',
    label: 'Кисель и Воронки', dimensionId: 'minecraft:overworld', shape: 'polygon',
    min: { x: -5590, y: 64, z: 2364 }, max: { x: -5499, y: 89, z: 2671 },
    points: [{ x: -5590, y: 64, z: 2364 }, { x: -5499, y: 64, z: 2364 },
      { x: -5499, y: 64, z: 2671 }, { x: -5590, y: 64, z: 2671 }] }];
  const sets = buildZoneMarkerSets(objects);
  const marker = sets.anomaly.markers.western_marsh_kissel;
  assert.equal(marker.type, 'shape');
  assert.deepEqual(marker.shape, objects[0].points.map(({ x, z }) => ({ x, z })));
  assert.match(marker.detail, /anomaly_zone_kissel_funnel/);
  assert.equal(marker.label, 'Кисель и Воронки');
  const statics = await buildAnomalyMarkers('nonexistent-test-world', objects);
  assert.deepEqual(statics.markers, {});
});
