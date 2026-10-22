// Inspect generated render data without opening a browser or starting Minecraft.
import { readFile } from 'node:fs/promises';
import { gunzipSync } from 'node:zlib';
import assert from 'node:assert/strict';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.join(path.dirname(fileURLToPath(import.meta.url)), '.local/web/maps');
const cameraTile = 'tiles/0/x-1/6/2/z7/0.prbm.gz'; // x=-5178, z=2268
async function inspect(map) {
  const textures = JSON.parse(gunzipSync(await readFile(path.join(root, map, 'textures.json.gz'))));
  const buffer = gunzipSync(await readFile(path.join(root, map, cameraTile)));
  assert.equal(buffer[0], 1);
  const flags = buffer[1], vertices = buffer.readUIntLE(2, 3), indices = buffer.readUIntLE(5, 3);
  assert.equal(flags & 32, 0, 'Expected little-endian render');
  const widths = {1:4, 3:1, 4:2, 6:4, 7:1, 8:2, 10:4};
  let offset = 8, fractionalY = 0;
  for (let index = 0; index < (flags & 31); index++) {
    const end = buffer.indexOf(0, offset), name = buffer.toString('utf8', offset, end);
    const attribute = buffer[end + 1], width = widths[attribute & 15], cardinality = ((attribute >> 4) & 3) + 1;
    assert.ok(width, 'Unknown render attribute encoding');
    offset = Math.ceil((end + 2) / 4) * 4;
    if (name === 'position') {
      assert.equal(attribute & 15, 1);
      for (let vertex = 0; vertex < vertices; vertex++) {
        const y = buffer.readFloatLE(offset + (vertex * cardinality + 1) * width);
        if (Math.abs(y - Math.round(y)) > .0001) fractionalY++;
      }
    }
    offset += vertices * cardinality * width;
  }
  offset = Math.ceil(offset / 4) * 4;
  if (flags & 128) offset += indices * ((flags & 64) ? 4 : 2);
  offset = Math.ceil(offset / 4) * 4;
  let frameVertices = 0, grassVertices = 0;
  while (offset + 12 <= buffer.length) {
    const material = buffer.readInt32LE(offset);
    if (material === -1) break;
    const count = buffer.readInt32LE(offset + 8), texture = textures[material]?.resourcePath ?? '';
    if (/^framedblocks:block\/framed_block/.test(texture)) frameVertices += count;
    if (texture.includes('grass_block_top')) grassVertices += count;
    offset += 12;
  }
  return { vertices, frameVertices, grassVertices, fractionalY };
}

const before = await inspect('smooth_agroprom-before-framedblocks');
const after = await inspect('smooth_agroprom');
assert.ok(before.frameVertices > 0, 'Reference tile did not contain frame textures');
assert.equal(after.frameVertices, 0, 'Frame placeholder is still present near screenshot location');
assert.ok(after.grassVertices > before.grassVertices, 'Camouflage grass was not applied');
assert.ok(after.fractionalY > before.fractionalY, 'Collapsed terrain heights were not applied');
console.log(JSON.stringify({ camera: {x:-5178,z:2268}, before, after }, null, 2));
