import { readFile, writeFile, copyFile, mkdir } from 'node:fs/promises';
import path from 'node:path';

// Stable map ids retain the existing rendered terrain caches.
export const raidMaps = [
  { id: 'smooth_agroprom', file: 'smooth-agroprom.conf', boundary: 'raid_boundary', label: 'Агропром' },
  { id: 'svalka', file: 'svalka.conf', boundary: 'svalka_boundary', label: 'Свалка' },
  { id: 'kishka', file: 'kishka.conf', boundary: 'kishka_boundary', label: 'Кишка' },
  { id: 'cordon', file: 'cordon.conf', boundary: 'cordon_boundary', label: 'Кордон' },
  { id: 'dark_valley', file: 'dark_valley.conf', boundary: 'dark_valley_boundary', label: 'Тёмная долина', optional: true, ambientLight: 0.85 },
];

export function raidArea(objects, boundary) {
  const area = objects.find(object => object.id === boundary);
  if (!area?.min || !area?.max) throw new Error(`Missing raid boundary: ${boundary}`);
  return {
    type: 'box', 'min-x': area.min.x - 128, 'max-x': area.max.x + 128,
    'min-z': area.min.z - 128, 'max-z': area.max.z + 128,
  };
}

export async function syncRaidMaps(local, setup, objects) {
  const mapsDir = path.join(local, 'config/maps');
  const base = JSON.parse(await readFile(path.join(mapsDir, raidMaps[0].file), 'utf8'));
  const destinations = [];
  for (const [index, raid] of raidMaps.entries()) {
    if (raid.optional && !objects.some(object => object.id === raid.boundary)) continue;
    const filename = path.join(mapsDir, raid.file);
    let config;
    try { config = JSON.parse(await readFile(filename, 'utf8')); }
    catch (error) { if (error.code !== 'ENOENT') throw error; }
    const area = raidArea(objects, raid.boundary);
    if (config && path.resolve(config.world) !== path.resolve(setup.world)) {
      throw new Error(`Raid map ${raid.id} points at another world`);
    }
    config ??= { ...base, 'render-mask': [area] };
    const covers = mask => mask.type === 'box' && mask['min-x'] <= area['min-x']
      && mask['max-x'] >= area['max-x'] && mask['min-z'] <= area['min-z'] && mask['max-z'] >= area['max-z'];
    // Keep custom render areas, including previously added hubs and terrain.
    if (!(config['render-mask'] ?? []).some(covers)) config['render-mask'] = [...(config['render-mask'] ?? []), area];
    config.name = raid.label;
    config.sorting = index;
    // The Dark Valley save includes chunks with no stored skylight.
    if (raid.ambientLight !== undefined) config['ambient-light'] = raid.ambientLight;
    // BlueMap reads start-pos as Vector2i; fractional values deserialize as zero.
    config['start-pos'] = {
      x: Math.round((area['min-x'] + area['max-x']) / 2),
      z: Math.round((area['min-z'] + area['max-z']) / 2),
    };
    config['marker-sets'] = { ...config['marker-sets'], ...base['marker-sets'] };
    await writeFile(filename, `${JSON.stringify(config, null, 2)}\n`);
    destinations.push({ id: raid.id, label: raid.label });
  }
  const web = path.join(local, 'web');
  await mkdir(path.join(web, 'assets'), { recursive: true });
  for (const file of ['raid-navigation.js', 'raid-navigation.css']) {
    await copyFile(path.join(import.meta.dirname, file), path.join(web, 'assets', file));
  }
  await writeFile(path.join(web, 'assets/raid-locations.json'), JSON.stringify(destinations));
  const webappFile = path.join(local, 'config/webapp.conf');
  const webapp = JSON.parse(await readFile(webappFile, 'utf8'));
  for (const [key, asset] of [['scripts', 'assets/raid-navigation.js'], ['styles', 'assets/raid-navigation.css']]) {
    webapp[key] = [...new Set([...(webapp[key] ?? []), asset])];
  }
  await writeFile(webappFile, `${JSON.stringify(webapp, null, 2)}\n`);
  setup.maps = destinations.map(raid => raid.id);
  await writeFile(path.join(local, 'setup.json'), `${JSON.stringify(setup, null, 2)}\n`);
}
