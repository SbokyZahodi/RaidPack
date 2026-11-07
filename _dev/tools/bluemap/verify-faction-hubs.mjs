// Read the actual hires meshes and material groups; no browser or game is used.
import {readFile, readdir} from 'node:fs/promises';
import {gunzipSync} from 'node:zlib';
import assert from 'node:assert/strict';
import path from 'node:path';
import {fileURLToPath} from 'node:url';

const root = path.dirname(fileURLToPath(import.meta.url));
const hubs = process.argv.slice(2);
if (!hubs.length) hubs.push('scientists', 'stalker_channel');
const widths = {1:4, 3:1, 4:2, 6:4, 7:1, 8:2, 10:4};
async function files(dir) {
  const result = [];
  for (const entry of await readdir(dir, {withFileTypes:true})) {
    const file = path.join(dir, entry.name);
    if (entry.isDirectory()) result.push(...await files(file));
    else if (entry.name.endsWith('.prbm.gz')) result.push(file);
  }
  return result;
}
for (const hub of hubs) {
  const map = path.join(root, '.local/web/maps', 'hub_' + hub);
  const textures = JSON.parse(gunzipSync(await readFile(path.join(map, 'textures.json.gz'))));
  const meshes = await files(path.join(map, 'tiles/0'));
  let vertices = 0, decorated = 0, missing = 0, legacyFrameIndices = 0;
  const materials = new Set();
  const unresolved = new Map();
  for (const mesh of meshes) {
    const b = gunzipSync(await readFile(mesh));
    assert.equal(b[0], 1, 'supported mesh version');
    const flags = b[1], count = b.readUIntLE(2,3), indices = b.readUIntLE(5,3);
    assert.equal(flags & 32, 0, 'little endian');
    vertices += count;
    let offset = 8;
    for (let i=0; i < (flags & 31); i++) {
      const end = b.indexOf(0, offset), attribute = b[end+1];
      const width = widths[attribute & 15], cardinality = ((attribute >> 4) & 3) + 1;
      assert.ok(width, 'known attribute');
      offset = Math.ceil((end+2)/4)*4 + count*cardinality*width;
    }
    offset = Math.ceil(offset/4)*4;
    if (flags & 128) offset += indices*((flags & 64) ? 4 : 2);
    offset = Math.ceil(offset/4)*4;
    while (offset+12 <= b.length) {
      const id = b.readInt32LE(offset);
      if (id === -1) break;
      const n = b.readInt32LE(offset+8), texture = textures[id]?.resourcePath ?? '';
      materials.add(texture);
      if (texture.startsWith('zcraft_decorations:')) decorated += n;
      if (/^framedblocks:block\/framed_block/.test(texture)) legacyFrameIndices += n;
      if (/missing|unknown/.test(texture)) {
        missing += n; unresolved.set(texture, (unresolved.get(texture) ?? 0) + n);
      }
      offset += 12;
    }
  }
  assert.ok(meshes.length && vertices > 1000, 'nonempty hires base geometry');
  assert.ok(decorated > 0, 'ZCraft props appear in the actual material groups');
  if (missing) console.log(JSON.stringify({hub, unresolved:Object.fromEntries(unresolved)}));
  // Existing non-collapsible FramedBlocks can use BlueMap's generic frame texture.
  // Hub transactions introduce no FramedBlocks; report that renderer limitation separately.
  assert.equal(missing, 0, 'no unresolved textures in hub meshes');
  const config = JSON.parse(await readFile(path.join(root,'.local/config/maps','hub_'+hub+'.conf'),'utf8'));
  assert.equal(config['ignore-missing-light-data'], false, 'temporary light approximation restored');
  console.log(JSON.stringify({hub, meshes:meshes.length, vertices, zcraftIndices:decorated,
    materials:materials.size, missing, legacyFrameIndices}));
}
