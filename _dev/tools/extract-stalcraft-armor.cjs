// Extract the 2019 armor definitions without launching the original client.
// Usage: node extract-stalcraft-armor.cjs <assets/stalker> > armor-catalog.json
// The source bundle's core resource reader uses AES-CBC with this key and IV.
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');

const root = process.argv[2];
if (!root) throw new Error('Pass the original assets/stalker directory');
const key = Buffer.from([11, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 0, 12, 13, 14, 15]);
const iv = Buffer.from('0123456789ABCDFE');

function decode(file) {
  const cipher = crypto.createDecipheriv('aes-128-cbc', key, iv);
  return Buffer.concat([cipher.update(fs.readFileSync(file)), cipher.final()]).toString('utf8');
}
function walk(dir) {
  return fs.readdirSync(dir, { withFileTypes: true }).flatMap(entry => {
    const file = path.join(dir, entry.name);
    return entry.isDirectory() ? walk(file) : [file];
  });
}

const source = path.join(root, 'items', 'armor');
const records = walk(source).filter(file => file.endsWith('.t')).sort().map(file => {
  const text = decode(file);
  const header = text.match(/\barmor\s*(?:extends\s+(\d+))?\s*\{/i);
  if (!header) throw new Error(`Invalid armor definition: ${file}`);
  const attributes = Object.fromEntries(Array.from(
    text.matchAll(/^\s*([a-zA-Z_][a-zA-Z_0-9]*)\s*:\s*(.*?);/gm),
    match => [match[1], match[2].trim().replace(/^"|"$/g, '')]));
  if (!attributes.item_id || !attributes.name) throw new Error(`Missing id or name: ${file}`);
  return { source: path.relative(source, file).replaceAll('\\', '/'), parent: header[1] || null, attributes };
});
const byId = new Map();
for (const record of records) {
  if (byId.has(record.attributes.item_id)) throw new Error(`Duplicate armor id: ${record.attributes.item_id}`);
  byId.set(record.attributes.item_id, record);
}
function resolve(record, ancestors = new Set()) {
  const id = record.attributes.item_id;
  if (ancestors.has(id)) throw new Error(`Cyclic armor inheritance at ${id}`);
  ancestors.add(id);
  let inherited = {};
  if (record.parent) {
    const parent = byId.get(record.parent);
    if (!parent) throw new Error(`Unknown parent ${record.parent} for ${id}`);
    inherited = resolve(parent, ancestors);
  }
  return { ...inherited, ...record.attributes };
}
function materialInfo(attributes) {
  const relative = (attributes.material_lib || attributes.model || '').replace(/\.mc(?:mtl|sa)$/i, '.mcxd');
  const file = path.join(root, 'models', 'armor', relative);
  if (!fs.existsSync(file)) return { material_source: relative, materials: null };
  const text = decode(file);
  // Some packed resources concatenate their binary path header and the first
  // "newmtl" without a newline or word boundary.
  const sections = [...text.matchAll(/newmtl\s+([^\r\n]+)([\s\S]*?)(?=newmtl\s|$)/g)];
  const materials = {};
  for (const [, name, body] of sections) {
    const diffuse = body.match(/^\s*diffuse\s+map\s+([^\r\n]+)/m);
    const skin = /shader\s+hook\s+skin_mask/.test(body);
    const multiplier = body.match(/^\s*skin\s+multiplier\s+([\d.]+)/m);
    const grayscale = body.match(/^\s*base\s+grayscale\s+([\d.]+)/m);
    materials[name.trim()] = {
      diffuse: diffuse ? path.posix.normalize(path.posix.join(path.posix.dirname(relative), diffuse[1].trim().replace(/\.dds$/i, '.ol'))) : null,
      skin_mask: skin,
      skin_multiplier: multiplier ? Number(multiplier[1]) : 1,
      base_grayscale: grayscale ? Number(grayscale[1]) : 1,
      alpha_transparency: /alpha\s+transparency\s+true/.test(body),
    };
  }
  return { material_source: relative, materials };
}
// Skin items define the UV repeat used by the armor skin-mask shader.
const skinDirectory = path.join(root, '..', 'weapons', 'items', 'att');
const skinSpecs = new Map();
for (const file of ['skins_special.t', 'skins_onecolor.t', 'skins_camo.t', 'skins_uniq.t']) {
  const location = path.join(skinDirectory, file);
  if (!fs.existsSync(location)) continue;
  for (const [, body] of decode(location).matchAll(/\bitem_skin\s*\{([\s\S]*?)\}/g)) {
    const fields = Object.fromEntries(Array.from(
      body.matchAll(/^\s*([a-zA-Z_][a-zA-Z_0-9]*)\s*:\s*(.*?);/gm),
      match => [match[1], match[2].trim().replace(/^"|"$/g, '')]));
    if (fields.skin) skinSpecs.set(fields.skin, {
      scale_u: Number(fields.tile_scale_u || 1), scale_v: Number(fields.tile_scale_v || 1),
    });
  }
}
const armor = records.map(record => {
  const attributes = resolve(record);
  return { source: record.source, parent: record.parent, ...attributes, ...materialInfo(attributes),
    skin_spec: skinSpecs.get(attributes.default_skin) || { scale_u: 1, scale_v: 1 } };
});
process.stdout.write(JSON.stringify(armor, null, 2) + '\n');
