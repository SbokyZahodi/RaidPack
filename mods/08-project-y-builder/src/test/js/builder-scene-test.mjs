import assert from 'node:assert/strict';
import { mkdtemp, rm, readdir, readFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { inflateSync } from 'node:zlib';
import { decodeScene, project, audit, navigation, sceneBrief, stateFor, inspectRegions } from '../../main/resources/builder-scene.mjs';
import { validatePlan, prompt, geometryBrief, planningGeometry } from '../../main/resources/builder-plan.mjs';
import { runCycle } from '../../main/resources/builder-cycle.mjs';
const box=[0,0,0,1,1,1];
const air={block:'minecraft:air',air:true,collision:[],model:{known:true,boxes:[]}};
const stone={block:'minecraft:stone',solid_top:true,collision:[box],model:{known:true,boxes:[box],bounds:box}};
const cabinet={block:'zcraft_decorations:test',properties:{facing:'north'},solid_top:true,collision:[box],model:{known:true,boxes:[box],bounds:box}};
function context(size={x:7,y:5,z:7}, cell=(x,y,z)=>y===0?1:0, margin=1) {
  const sx=size.x+margin*2,sy=size.y+margin*2,sz=size.z+margin*2,runs=[];
  for(let y=-margin;y<size.y+margin;y++)for(let z=-margin;z<size.z+margin;z++)for(let x=-margin;x<size.x+margin;x++) {
    const value=cell(x,y,z);if(runs.length&&runs.at(-1)[0]===value)runs.at(-1)[1]++;else runs.push([value,1]);
  }
  return {request:'abandoned corner',size,palette:[],scene:{origin:[-margin,-margin,-margin],size:[sx,sy,sz],palette:[air,stone],runs,protected:[]},
    zcraft_catalog:[{blocks:[{id:cabinet.block,at:'corner'}]}],zcraft_geometry:{[cabinet.block]:{default:cabinet,facings:{north:cabinet},allowed_properties:{facing:['north']}}}};
}
const ctx=context(),before=decodeScene(ctx),put=(x,y,z,block='minecraft:stone')=>({x,y,z,block});
const outlineFloor={...stone,outline:[box],model:{known:false}};
const outlineCtx={...ctx,scene:{...ctx.scene,palette:[air,outlineFloor]}},outlineBefore=decodeScene(outlineCtx);
assert.equal(audit(outlineBefore,project(outlineBefore,[put(2,1,2,cabinet.block)],outlineCtx),[put(2,1,2,cabinet.block)],undefined,outlineCtx).errors.length,0,'Known structural outline supports props when visual assets are unavailable');
assert.equal(before.cells.get('0,0,0').state.block,'minecraft:stone');
assert.equal(before.cells.get('6,4,6').state.air,true);
assert.throws(()=>decodeScene({...ctx,scene:{...ctx.scene,runs:[[0,1]]}}),/Неполный/);
assert.throws(()=>decodeScene({...ctx,scene:{...ctx.scene,runs:[[-2,729]]}}),/RLE/);
const dense=context({x:24,y:8,z:24},(x,y,z)=>(x+y+z)%2?1:0,0);
assert.ok(dense.scene.runs.length>4000);assert.equal(decodeScene(dense).cells.size,4608);
const regions=inspectRegions(decodeScene(dense),[{from:[0,0,0],to:[23,7,23]}]);
assert.equal(regions.cells,4608);assert.ok(regions.parts.length>1);assert.ok(regions.parts.every(p=>p.runs.reduce((sum,r)=>sum+r[1],0)<=4096));
assert.throws(()=>inspectRegions(before,[{from:[0,0,0],to:[999,1,1]}]),/вне снимка/);
assert.equal(navigation(before).walk.size,49);
const barrier=validatePlan({fills:[{from:[3,1,0],to:[3,2,6],block:'minecraft:stone'}]},ctx);
const blocked=audit(before,project(before,barrier.blocks,ctx),barrier.blocks,undefined,ctx);
assert.ok(blocked.errors.some(e=>e.includes('Разорван')));
const protectedCtx={...ctx,scene:{...ctx.scene,protected:[[1,1,1]]}},protectedBefore=decodeScene(protectedCtx);
assert.ok(audit(protectedBefore,project(protectedBefore,[put(1,1,1)],ctx),[put(1,1,1)],undefined,ctx).errors.some(e=>e.includes('Защищ')));
const tall={...cabinet,model:{known:true,bounds:[0,0,0,2,3,1],boxes:[[0,0,0,2,3,1]]}};
const tallCtx={...ctx,zcraft_geometry:{[cabinet.block]:{default:tall,facings:{north:tall},allowed_properties:{facing:['north']}}}};
let edits=[put(6,1,2,cabinet.block)];
assert.ok(audit(before,project(before,edits,tallCtx),edits,undefined,tallCtx).errors.some(e=>e.includes('выходит')));
edits=[put(1,1,2,cabinet.block),put(2,1,2,cabinet.block)];
assert.ok(audit(before,project(before,edits,tallCtx),edits,undefined,tallCtx).errors.some(e=>e.includes('Пересечение')));
edits=[put(2,3,2,cabinet.block)];assert.ok(audit(before,project(before,edits,ctx),edits,undefined,ctx).errors.some(e=>e.includes('опоры')));
edits=[put(2,0,2,cabinet.block)];assert.ok(audit(before,project(before,edits,ctx),edits,undefined,ctx).errors.some(e=>e.includes('конструкцию')));
const tableId='zcraft_decorations:table_test',cupId='zcraft_decorations:cup_test';
const table={...cabinet,block:tableId,model:{known:true,boxes:[[0,0,0,1,.75,1]],bounds:[0,0,0,1,.75,1]}},cup={...cabinet,block:cupId,model:{known:true,boxes:[[.3,0,.3,.7,.3,.7]],bounds:[.3,0,.3,.7,.3,.7]}};
const tabletopCtx={...ctx,zcraft_catalog:[{blocks:[{id:tableId,at:'floor'},{id:cupId,at:'tabletop'}]}],zcraft_geometry:{[tableId]:{default:table,facings:{north:table},allowed_properties:{facing:['north']}},[cupId]:{default:cup,facings:{north:cup},allowed_properties:{facing:['north']}}}};
edits=[put(2,1,2,tableId),put(2,2,2,cupId)];assert.ok(audit(before,project(before,edits,tabletopCtx),edits,undefined,tabletopCtx).errors.some(e=>e.includes('столешницы')));
assert.throws(()=>stateFor({...put(1,1,1,cabinet.block),properties:{facing:'invented'}},ctx,before),/свойство/);
assert.equal(stateFor(put(1,1,1,'minecraft:stairs_unknown'),ctx,before).model.known,false);
const multilevel=context({x:5,y:7,z:5},(x,y,z)=>y===0||y===3?1:0);
assert.deepEqual(sceneBrief(decodeScene(multilevel)).floors,[1,4]);
const clears=validatePlan({blocks:[],fills:[],clears:[{from:[1,1,1],to:[2,1,1]}]},ctx);
assert.throws(()=>validatePlan({blocks:[put(1,1,1)],design:{zones:[{name:'lab',story:'research',access:[[2,1,2]]}]}},ctx),/design\.zones\[0\]\.access.*плоская/);
assert.throws(()=>validatePlan({blocks:[put(1,1,1)],design:{zones:[{name:'lab',story:'research',access:[7,1,2]}]}},ctx),/design\.zones\[0\]\.access.*координата x=7/);
assert.equal(clears.blocks.length,2);assert.equal(clears.blocks[0].block,'minecraft:air');
assert.throws(()=>validatePlan({fills:[{from:[0,0,0],to:[127,0,127],block:'minecraft:stone'}]},{size:{x:128,y:1,z:128}}),/Слишком много/);
const dir=await mkdtemp(join(tmpdir(),'project-y-builder-tests-'));
// Collision checks remain effective with unknown/custom visual models.
const collisionOnly={...cabinet,model:{known:false},collision:[[0,0,0,2,1,1]]};
const collisionCtx={...ctx,zcraft_geometry:{[cabinet.block]:{default:collisionOnly,facings:{north:collisionOnly},allowed_properties:{facing:['north']}}}};
edits=[put(1,1,2,cabinet.block),put(2,1,2)];
assert.ok(audit(before,project(before,edits,collisionCtx),edits,undefined,collisionCtx).errors.some(e=>e.includes('Пересечение коллизий')));
const framedId='framedblocks:framed_slope',material='minecraft:green_concrete';
const framedNorth={block:framedId,properties:{facing:'north',slope_type:'bottom',y_slope:'false'},collision:[[0,0,0,1,.5,1]],model:{known:true,approximate:true,boxes:[[0,0,0,1,.5,1]],bounds:[0,0,0,1,.5,1]}};
const framedTop={...framedNorth,properties:{...framedNorth.properties,slope_type:'top'},collision:[[0,.5,0,1,1,1]]};
const framedCtx={...ctx,framed_catalog:{shapes:[{id:framedId}],materials:[material]},zcraft_geometry:{[framedId]:{
  default:framedNorth,facings:{north:framedNorth},variants:[framedNorth,framedTop],
  allowed_properties:{facing:['north'],slope_type:['bottom','top'],y_slope:['false'],solid:['false','true']},
  editable_properties:{facing:['north'],slope_type:['bottom','top'],y_slope:['false']}}}};
const framedPlan={fills:[{from:[1,1,1],to:[2,1,1],block:framedId,camo:material,properties:{facing:'north',slope_type:'top'}}]};
const framedFlat=validatePlan(framedPlan,framedCtx);
assert.equal(framedFlat.blocks.length,2);assert.ok(framedFlat.blocks.every(b=>b.camo===material));
assert.deepEqual(stateFor(framedFlat.blocks[0],framedCtx,before).collision,framedTop.collision,'Full slope variant must match, not default facing alone');
assert.equal(stateFor(framedFlat.blocks[0],framedCtx,before).camo,material);
for (const bad of [
  {blocks:[{...put(1,1,1,framedId)}]},
  {blocks:[{...put(1,1,1,framedId),camo:'minecraft:water'}]},
  {blocks:[{...put(1,1,1),camo:material}]},
  {blocks:[{...put(1,1,1,framedId),camo:material,properties:{solid:'true'}}]},
  {blocks:[{...put(1,1,1,framedId),camo:material,properties:{slope_type:'invented'}}]}
]) assert.throws(()=>validatePlan(bad,framedCtx));
assert.match(prompt({...framedCtx,request:'построй БТР'}),/CUSTOM VEHICLE/);
assert.doesNotMatch(prompt(framedCtx),/No other mods/);
const denseMesh={...cabinet,model:{known:true,boxes:Array.from({length:96},()=>box),bounds:box}};
const brief=geometryBrief({[cabinet.block]:{default:denseMesh,allowed_properties:{}}});
assert.equal(brief[cabinet.block].default.model.boxes_omitted,96);
assert.deepEqual(brief[cabinet.block].default.model.bounds,box);
assert.equal(denseMesh.model.boxes.length,96,'Prompt compaction cannot mutate the full audit model');
const deduplicated=geometryBrief({[cabinet.block]:{default:cabinet,facings:{north:cabinet},variants:[cabinet],allowed_properties:{facing:['north']}}});
assert.deepEqual(deduplicated[cabinet.block].facings,{});
assert.deepEqual(deduplicated[cabinet.block].variants,[]);
assert.deepEqual(deduplicated[cabinet.block].default.properties,{facing:'north'});
// Dense meshes never enter the model request; all states, bounds and uncertainty survive.
const hugeCollision=Array.from({length:400},(_,n)=>[n/400,0,0,(n+1)/400,1,1]);
const east={...cabinet,properties:{facing:'east'},collision:hugeCollision};
const unknown={properties:{facing:'south'},shape_unknown:true,model:{known:false}};
const planningInput={[cabinet.block]:{default:denseMesh,facings:{north:denseMesh,east,south:unknown},
  variants:[east],partners:[{...cabinet,properties:{facing:'north',half:'upper'},double_block:true}],
  allowed_properties:{facing:['north','east','south'],half:['lower','upper']}}};
const preserved=JSON.stringify(planningInput), packed=planningGeometry(planningInput);
assert.equal(packed.blocks[cabinet.block].states.length,4);
const packedEast=packed.blocks[cabinet.block].states.find(s=>s[0].facing==='east');
assert.deepEqual(packedEast[2],box);
const packedUnknown=packed.blocks[cabinet.block].states.find(s=>s[0].facing==='south');
assert.equal(packedUnknown[1],null);assert.equal(packedUnknown[2],null);
assert.ok(packedUnknown[3].includes('visual_unknown'));assert.ok(packedUnknown[3].includes('shape_unknown'));
assert.ok(packed.blocks[cabinet.block].states.some(s=>s[0].half==='upper'&&s[3].includes('double_block')));
assert.ok(JSON.stringify(packed).length<JSON.stringify(planningInput).length/10);
assert.equal(JSON.stringify(planningInput),preserved,'Full local collision and visual models must remain unchanged');
try {
  // Invalid first projection must be revised; final result is the complete replacement, not a merged patch.
  const plan={blocks:[put(2,1,2,cabinet.block)],fills:[],design:{zones:[{name:'work',story:'abandoned cabinet',access:[1,1,2]}]}};
  let calls=0;
  const result=JSON.parse(await runCycle({...ctx,placement_mode:'strict'},async(context,images)=>{
    if(calls++===0)return {blocks:[put(6,1,2,cabinet.block)],fills:[]};
    assert.ok(context.review_brief);assert.ok(context.previous_plan);assert.equal(images.length,1);return plan;
  },true,dir));
  assert.equal(calls,2);assert.deepEqual(result.source_plan,plan);assert.equal(result.review.errors.length,0);
  const entries=await readdir(dir);assert.equal(entries.length,1);
  const image=await readFile(join(result.review.preview_path,'geometry.png'));
  assert.deepEqual([...image.subarray(0,8)],[137,80,78,71,13,10,26,10]);
  const width=image.readUInt32BE(16),height=image.readUInt32BE(20),idats=[];
  for(let at=8;at<image.length;){const length=image.readUInt32BE(at),type=image.toString('ascii',at+4,at+8);if(type==='IDAT')idats.push(image.subarray(at+8,at+8+length));at+=length+12;}
  assert.equal(inflateSync(Buffer.concat(idats)).length,(width*3+1)*height);
  // Fast mode needs one call; thorough mode reviews a clean plan, while invalid plans never export success.
  let validCalls=0;await runCycle(ctx,async()=>{validCalls++;return plan;},false,dir);assert.equal(validCalls,1);
  let thoroughCalls=0;await runCycle({...ctx,review_mode:"thorough"},async()=>{thoroughCalls++;return plan;},false,dir);assert.equal(thoroughCalls,2);
  let inspectionCalls=0;
  await runCycle(ctx,async(context)=>{
    if(inspectionCalls++===0)return {blocks:[],fills:[],inspect:[{from:[0,0,0],to:[4,3,4]}]};
    assert.equal(context.inspection_complete,true);assert.equal(context.inspected_regions.cells,100);return plan;
  },false,dir);assert.equal(inspectionCalls,2);
  const controller=new AbortController(); controller.abort();
  const cancelledCount=(await readdir(dir)).length;
  await assert.rejects(runCycle(ctx,async()=>{throw new Error('Must not call a cancelled model');},false,dir,controller.signal),/abort/i);
  assert.equal((await readdir(dir)).length,cancelledCount);
  const midway=new AbortController();
  await assert.rejects(runCycle(ctx,async()=>{midway.abort();return plan;},false,dir,midway.signal),/abort/i);
  assert.equal((await readdir(dir)).length,cancelledCount);
  let badCalls=0;const initialCount=(await readdir(dir)).length;
  await assert.rejects(runCycle(ctx,async()=>{badCalls++;return {blocks:[put(0,1,0)],fills:[]};},false,dir),/отклонён/);
  assert.equal(badCalls,2);assert.equal((await readdir(dir)).length,initialCount);

  // Local placement retains all props, fixes bounds/collisions/support/access without another model call.
  for(const [localContext,placements] of [
    [tallCtx,[put(6,1,2,cabinet.block)]],
    [tallCtx,[put(1,1,2,cabinet.block),put(2,1,2,cabinet.block)]],
    [ctx,[put(2,2,2,cabinet.block)]],
    [ctx,[put(0,1,3,cabinet.block)]]
  ]) {
    let localCalls=0;
    const fitted=JSON.parse(await runCycle(localContext,async()=>{localCalls++;return {blocks:placements,fills:[]};},false,dir));
    assert.equal(localCalls,1);
    assert.equal(fitted.blocks.length,placements.length,'Fitting must never drop props');
    assert.ok(fitted.review.local_repairs.length>0);
    assert.equal(fitted.review.error_count,0);
    const final=validatePlan(fitted.source_plan,localContext), scene=decodeScene(localContext);
    assert.deepEqual(final.blocks,fitted.blocks,'Preview source and applied blocks agree');
    assert.equal(audit(scene,project(scene,final.blocks,localContext),final.blocks,undefined,localContext).errors.length,0);
  }
  // Impossible support/tabletop height and protected construction stay rejected, with one correction at most.
  for(const [localContext,placements] of [
    [tabletopCtx,[put(2,1,2,tableId),put(2,2,2,cupId)]],
    [ctx,[put(2,0,2,cabinet.block)]],
    [protectedCtx,[put(1,1,1,cabinet.block)]],
    [ctx,[put(2,4,2,cabinet.block)]]
  ]) {
    let impossibleCalls=0;
    await assert.rejects(runCycle(localContext,async()=>{impossibleCalls++;return {blocks:placements,fills:[]};},false,dir),/отклонён/);
    assert.equal(impossibleCalls,2);
  }
  const dividedCtx=context({x:7,y:5,z:7},(x,y,z)=>y===0 || (x===5&&y>0&&y<5)?1:0);
  const dividedTall={...dividedCtx,zcraft_geometry:tallCtx.zcraft_geometry};
  for(const [localContext,source] of [
    [dividedTall,{blocks:[put(6,1,2,cabinet.block)],fills:[]}],
    [collisionCtx,{blocks:[put(6,1,2,cabinet.block)],fills:[]}],
    [tallCtx,{blocks:[],fills:[{from:[6,1,2],to:[6,1,2],block:cabinet.block}]}]
  ]) {
    let immutableCalls=0;
    await assert.rejects(runCycle(localContext,async(c)=>{
      immutableCalls++;
      if(c.previous_plan)assert.deepEqual(c.previous_plan,source,'Other rooms, unknown models and fill entries must never be moved');
      return source;
    },false,dir),/отклонён/);
    assert.equal(immutableCalls,2);
  }
  // The deadline aborts the active backend; another pass cannot reset its budget or export a result.
  const beforeTimeout=(await readdir(dir)).length;
  let timedCalls=0, wasAborted=false;
  await assert.rejects(runCycle({...ctx,budget_ms:100},async(c,images,signal)=>{
    timedCalls++;assert.ok(c.call_timeout_ms<=100);
    return new Promise((resolve,reject)=>signal.addEventListener('abort',()=>{wasAborted=true;reject(signal.reason);},{once:true}));
  },false,dir),/Лимит времени/);
  assert.equal(timedCalls,1);assert.equal(wasAborted,true);
  assert.equal((await readdir(dir)).length,beforeTimeout);
} finally {await rm(dir,{recursive:true,force:true});}
console.log('Builder scene: lossless snapshots, floors, protection, footprints, collisions, access, bounded fills, iterative review and PNG export passed');
