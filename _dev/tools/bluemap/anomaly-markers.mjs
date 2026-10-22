import { readFile, mkdir, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { gunzipSync } from 'node:zlib';

// Same order as AnomalyType.values(): legacy "anomaly" regions use Java's hashCode.
const types = [
  ['electra', 'Электра', '#71caff', 'Э'], ['kissel', 'Кисель', '#a7dc69', 'К'],
  ['carousel', 'Карусель', '#d6b4ff', 'Кр'], ['trampoline', 'Батут', '#ffcd74', 'Б'],
  ['steam', 'Пар', '#e0e8ed', 'П'], ['funnel', 'Воронка', '#b89eff', 'В'],
  ['lighter', 'Жарка', '#ff9566', 'Ж'], ['blackhole', 'Чёрная дыра', '#d398cb', 'ЧД'],
];
const escapeHtml = value => String(value).replace(/[&<>"']/g, char =>
  ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[char]);

export function resolveAnomaly(type, id) {
  let token = String(type ?? '').trim().toLowerCase();
  if (token === 'anomaly') {
    if (/lighter|zharka|жарк|fire/.test(id.toLowerCase())) return types[6];
    let hash = 0;
    for (let index = 0; index < id.length; index++) hash = (31 * hash + id.charCodeAt(index)) | 0;
    return types[((hash % types.length) + types.length) % types.length];
  }
  token = token.replace(/^anomaly_/, '');
  if (['zharka', 'жарка', 'fire'].includes(token)) token = 'lighter';
  return types.find(([key]) => key === token);
}

// Read Java SavedData without loading Minecraft or modifying the world.
export function readPlacementNbt(bytes) {
  const buffer = bytes[0] === 0x1f && bytes[1] === 0x8b ? gunzipSync(bytes) : bytes;
  let offset = 0;
  const number = (method, size) => { const value = buffer[method](offset); offset += size; return value; };
  const byte = () => number('readUInt8', 1);
  const int = () => number('readInt32BE', 4);
  const take = length => {
    if (length < 0 || offset + length > buffer.length) throw new Error('Invalid NBT length');
    const result = buffer.subarray(offset, offset + length);
    offset += length;
    return result;
  };
  const string = () => take(number('readUInt16BE', 2)).toString('utf8');
  const array = read => {
    const length = int();
    if (length < 0 || length > buffer.length) throw new Error('Invalid NBT array length');
    return Array.from({ length }, read);
  };
  function payload(type) {
    switch (type) {
      case 1: return number('readInt8', 1);
      case 2: return number('readInt16BE', 2);
      case 3: return int();
      case 4: return number('readBigInt64BE', 8);
      case 5: return number('readFloatBE', 4);
      case 6: return number('readDoubleBE', 8);
      case 7: return take(int());
      case 8: return string();
      case 9: { const itemType = byte(); return array(() => payload(itemType)); }
      case 10: {
        const result = Object.create(null);
        for (let itemType; (itemType = byte()) !== 0;) {
          const name = string();
          result[name] = payload(itemType);
        }
        return result;
      }
      case 11: return array(int);
      case 12: return array(() => number('readBigInt64BE', 8));
      default: throw new Error(`Unsupported NBT tag ${type}`);
    }
  }
  if (byte() !== 10) throw new Error('Expected NBT compound root');
  string();
  const root = payload(10);
  if (!Array.isArray(root.data?.anomalies)) throw new Error('Missing SavedData anomalies list');
  return root.data.anomalies;
}

export async function buildAnomalyMarkers(world, objects = []) {
  let placements;
  try {
    placements = readPlacementNbt(await readFile(path.join(world, 'data', 'project_y_anomaly_placements.dat')));
  } catch (error) {
    if (error.code !== 'ENOENT') throw error;
    placements = [];
  }
  const set = { label: 'Статичные аномалии', toggleable: true, 'default-hidden': false, sorting: 5, markers: {} };
  const entries = [
    ...objects.filter(object => object.kind === 'region').map(object => ({ ...object, source: 'region', dimension: object.dimensionId })),
    ...placements.map(object => ({ ...object, source: 'placement' })),
  ];
  for (const object of entries) {
    if (object.dimension !== 'minecraft:overworld') continue;
    const type = resolveAnomaly(object.type, object.id);
    if (!type) continue; // Migrating anomaly_zone_* populations have no static coordinates.
    const { min, max } = object;
    if (![min?.x, min?.y, min?.z, max?.x, max?.y, max?.z].every(Number.isInteger)
      || min.x > max.x || min.y > max.y || min.z > max.z) throw new Error(`Invalid anomaly bounds: ${object.id}`);
    const position = { x: (min.x + max.x + 1) / 2, y: min.y + 0.15, z: (min.z + max.z + 1) / 2 };
    const [key, title] = type;
    const coordinates = `X ${position.x} · Y ${min.y} · Z ${position.z}`;
    set.markers[`${object.source}:${object.id}`] = {
      type: 'poi', label: `${title} · ${coordinates}`, position,
      detail: `<b>${title}</b><br>Статичная аномалия<br>${coordinates}<br>${escapeHtml(object.id)}`,
      icon: `assets/projecty-anomaly-${key}.svg`, anchor: { x: 15, y: 15 },
    };
  }
  return set;
}

export async function writeAnomalyIcons(webRoot) {
  await mkdir(path.join(webRoot, 'assets'), { recursive: true });
  for (const [key, title, color, glyph] of types) {
    await writeFile(path.join(webRoot, 'assets', `projecty-anomaly-${key}.svg`),
      `<svg xmlns="http://www.w3.org/2000/svg" width="30" height="30" viewBox="0 0 30 30"><title>${title}</title><circle cx="15" cy="15" r="13" fill="#20252b" stroke="${color}" stroke-width="2"/><text x="15" y="19" text-anchor="middle" font-family="sans-serif" font-size="12" font-weight="bold" fill="${color}">${glyph}</text></svg>\n`);
  }
}
