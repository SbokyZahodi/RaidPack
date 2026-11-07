// Inspect the actual rockfall mesh and material groups without a game/browser.
import {readFile} from 'node:fs/promises';
import {gunzipSync} from 'node:zlib';
import assert from 'node:assert/strict';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
const root=path.dirname(fileURLToPath(import.meta.url));
const map=path.join(root,'.local/web/maps/kishka');
const textures=JSON.parse(gunzipSync(await readFile(path.join(map,'textures.json.gz'))));
const widths={1:4,3:1,4:2,6:4,7:1,8:2,10:4};
let rockVertices=0,highPassVertices=0;
for(const z of [100,101]) {
  // Hires tiles are 32 blocks; x=-92 starts at -2944, z=100 at 3200.
  const file=`tiles/0/x-9/2/z${String(z).split('').join('/')}.prbm.gz`;
  const b=gunzipSync(await readFile(path.join(map,file)));
  assert.equal(b[0],1);assert.equal(b[1]&32,0);
  const flags=b[1],count=b.readUIntLE(2,3),indices=b.readUIntLE(5,3);
  let offset=8;
  for(let i=0;i<(flags&31);i++) {
    const end=b.indexOf(0,offset),name=b.toString('utf8',offset,end),a=b[end+1];
    const width=widths[a&15],cardinality=((a>>4)&3)+1;assert.ok(width);
    offset=Math.ceil((end+2)/4)*4;
    if(name==='position') {
      assert.equal(a&15,1);
      for(let j=0;j<count;j++) {
        const x=b.readFloatLE(offset+j*cardinality*4)-2944;
        const y=b.readFloatLE(offset+(j*cardinality+1)*4);
        const worldZ=b.readFloatLE(offset+(j*cardinality+2)*4)+z*32;
        if(x>=-2934&&x<=-2924&&worldZ>=3205&&worldZ<=3248&&y>=80&&y<=90)highPassVertices++;
      }
    }
    offset+=count*cardinality*width;
  }
  offset=Math.ceil(offset/4)*4;
  if(flags&128)offset+=indices*((flags&64)?4:2);
  offset=Math.ceil(offset/4)*4;
  while(offset+12<=b.length) {
    const id=b.readInt32LE(offset);if(id===-1)break;
    const resource=textures[id]?.resourcePath??'';
    assert.ok(resource&&!/missing|unknown/.test(resource),'resolved material');
    if(/minecraft:block\/(stone|andesite|cobblestone|gravel)/.test(resource))rockVertices+=b.readInt32LE(offset+8);
    offset+=12;
  }
}
assert.ok(highPassVertices>100,'rockfall rises above the original Y57 road in actual mesh');
assert.ok(rockVertices>1000,'stone materials present in the pass tiles');
const config=JSON.parse(await readFile(path.join(root,'.local/config/maps/kishka.conf'),'utf8'));
assert.equal(config['ignore-missing-light-data'],false,'temporary render setting restored');
console.log(JSON.stringify({highPassVertices,rockVertices,offlineLighting:'approximate',gameTested:false}));
