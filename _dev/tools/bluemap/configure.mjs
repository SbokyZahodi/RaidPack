import { copyFile, mkdir, readFile, readdir, rename, rm, stat, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { createHash } from 'node:crypto';
import { buildAnomalyMarkers, writeAnomalyIcons } from './anomaly-markers.mjs';
import { buildZoneMarkerSets } from './zone-markers.mjs';
import { syncRaidMaps } from './raid-maps.mjs';

const [local, instance, project] = process.argv.slice(2).map(value => path.resolve(value));
if (!local || !instance || !project) throw new Error('Expected local, instance and project directories.');
const minecraft = path.join(instance, 'minecraft');
const world = path.join(minecraft, 'saves', 'projecty-world');
await stat(path.join(world, 'level.dat'));
const config = path.join(local, 'config');
const packs = path.join(config, 'packs');
await mkdir(path.join(config, 'maps'), { recursive: true });
await mkdir(path.join(config, 'storages'), { recursive: true });
await mkdir(packs, { recursive: true });
const slash = value => value.replaceAll('\\', '/');
const writeConfig = (name, value) => writeFile(path.join(config, name), `${JSON.stringify(value, null, 2)}\n`);

const options = await readFile(path.join(minecraft, 'options.txt'), 'utf8');
const packLine = options.split(/\r?\n/).find(line => line.startsWith('resourcePacks:'));
const enabledPacks = JSON.parse(packLine?.slice('resourcePacks:'.length) ?? '[]');
const packManifest = [];
for (const [index, name] of enabledPacks.filter(name => name.startsWith('file/')).entries()) {
  const filename = name.slice('file/'.length);
  const source = path.resolve(minecraft, 'resourcepacks', filename);
  const packRoot = `${path.resolve(minecraft, 'resourcepacks')}${path.sep}`;
  if (!source.startsWith(packRoot)) throw new Error(`Invalid resource pack path: ${name}`);
  if (!(await stat(source)).isFile()) throw new Error(`Enable a ZIP resource pack for BlueMap: ${name}`);
  const bytes = await readFile(source);
  const sha256 = createHash('sha256').update(bytes).digest('hex');
  const target = `${String(index + 10).padStart(2, '0')}-${filename}`;
  let previousHash;
  try { previousHash = createHash('sha256').update(await readFile(path.join(packs, target))).digest('hex'); } catch {}
  if (previousHash !== sha256) await copyFile(source, path.join(packs, target));
  packManifest.push({ source: slash(source), file: target, sha256 });
}
const installedMods = (await readdir(path.join(minecraft, 'mods'))).filter(name => name.endsWith('.jar')).sort();
const newZonesFile = path.join(world, 'raidpack_zones.json');
const legacyZonesFile = path.join(world, 'project_y_zones.json');
let zonesFile = newZonesFile;
try { await stat(zonesFile); } catch { zonesFile = legacyZonesFile; }
const zones = JSON.parse(await readFile(zonesFile, 'utf8'));
if (!['raidpack-zone-studio', 'project-y-zone-studio'].includes(zones.format) || zones.version !== 1) throw new Error('Unsupported zone format.');
const objects = zones.objects.filter(object => object.dimensionId === 'minecraft:overworld');
const renderAreas = ['raid_boundary', 'svalka_boundary'].map(id => {
  const area = objects.find(object => object.id === id);
  if (!area?.min || !area?.max) throw new Error(`Missing render boundary: ${id}`);
  return {
    'min-x': area.min.x - 128, 'max-x': area.max.x + 128,
    'min-z': area.min.z - 128, 'max-z': area.max.z + 128,
  };
});
const center = {
  x: Math.round((Math.min(...renderAreas.map(area => area['min-x']))
    + Math.max(...renderAreas.map(area => area['max-x']))) / 2),
  z: Math.round((Math.min(...renderAreas.map(area => area['min-z']))
    + Math.max(...renderAreas.map(area => area['max-z']))) / 2),
};
const markerSets = buildZoneMarkerSets(objects);
markerSets['static-anomalies'] = await buildAnomalyMarkers(world, objects);
await writeAnomalyIcons(path.join(local, 'web'));

await writeConfig('core.conf', {
  'accept-download': true, data: 'data', 'render-thread-count': 4, 'render-thread-priority': 3,
  'update-cooldown': 30, 'full-update-interval': 1440, 'region-file-check-interval': 5,
  'scan-for-mod-resources': true, metrics: false,
});
await writeConfig('webserver.conf', { enabled: true, webroot: 'web', ip: '127.0.0.1', port: 8100, 'sse-enabled': true });
await writeConfig('webapp.conf', {
  enabled: true, webroot: 'web', 'update-settings-file': true, 'use-cookies': true,
  'default-to-flat-view': false, 'min-zoom-distance': 3, 'max-zoom-distance': 30000,
  'resolution-default': 1, 'hires-slider-max': 1500, 'hires-slider-default': 300,
  'hires-slider-min': 0, 'lowres-slider-max': 15000, 'lowres-slider-default': 3000,
  'lowres-slider-min': 500, scripts: [], styles: [],
});
await writeConfig('storages/file.conf', { 'storage-type': 'file', root: 'web/maps', compression: 'gzip' });
const common = {
  world: slash(world), dimension: 'minecraft:overworld', 'start-pos': center,
  'sky-color': '#7dabff', 'void-color': '#22252b', 'sky-light': 1, 'ambient-light': 0.15,
  'remove-caves-below-y': -10000, 'min-inhabited-time': 0, 'render-edges': false,
  'enable-perspective-view': true, 'enable-flat-view': true, 'enable-free-flight-view': true,
  'enable-hires': true, storage: 'file', 'ignore-missing-light-data': true, 'marker-sets': markerSets,
};
await writeConfig('maps/smooth-agroprom.conf', {
  ...common, name: 'projecty-world — Агропром и Свалка', sorting: 0,
  'render-mask': renderAreas.map(area => ({ type: 'box', ...area })),
});
// Preserve old configurations and caches; render only raid areas.
for (const filename of ['agroprom.conf', 'stalcraft-zone.conf', 'smooth.conf']) {
  const filenamePath = path.join(config, 'maps', filename);
  try {
    const previous = JSON.parse(await readFile(filenamePath, 'utf8'));
    const previousWorld = path.join(minecraft, 'saves', filename === 'smooth.conf' ? 'smooth' : 'STALCRAFT Zone');
    if (previous.world === slash(previousWorld)) {
      await rename(filenamePath, `${filenamePath}.disabled`);
    }
  } catch (error) { if (error.code !== 'ENOENT') throw error; }
}
// Disable only BlueMap's known generated examples; keep custom maps untouched.
for (const filename of ['overworld.conf', 'nether.conf', 'end.conf']) {
  const filenamePath = path.join(config, 'maps', filename);
  try {
    const content = await readFile(filenamePath, 'utf8');
    if (/world:\s*"world"/.test(content)) await rm(filenamePath);
  } catch (error) { if (error.code !== 'ENOENT') throw error; }
}
await writeFile(path.join(local, 'setup.json'), `${JSON.stringify({
  world: slash(world), mods: slash(path.join(minecraft, 'mods')), minecraftVersion: '1.20.1',
  url: 'http://127.0.0.1:8100/', maps: ['smooth_agroprom'], center,
  resourcePacks: packManifest, modCount: installedMods.length,
  zones: slash(zonesFile), markerCount: objects.length,
}, null, 2)}\n`);
console.log(`Configured ${objects.length} markers, ${installedMods.length} mods and ${packManifest.length} active resource packs.`);
console.log(`World: ${world}`);
const setup = JSON.parse(await readFile(path.join(local, 'setup.json'), 'utf8'));
await syncRaidMaps(local, setup, objects);
