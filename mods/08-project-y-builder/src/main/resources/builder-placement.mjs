import { validatePlan } from './builder-plan.mjs';
import { audit, project, navigation, stateFor, key, volumes, near } from './builder-scene.mjs';

/** Resolve small set-dressing mistakes locally, retaining every prop and all construction.
 * Each accepted candidate passes the full audit and introduces no new hard errors.
 * Never move replacements, fills, unknown models, or objects into another walking component.
 */
export function fitDecor(before, source, context, initial, signal) {
  let result={source,...initial};
  const repairs=[];
  if(context.placement_mode==='strict' || !initial.report.errors.length)return {...result,repairs,attempts:0};
  const nav=navigation(before), deadline=Date.now()+3000;
  const hints=new Map((context.zcraft_catalog || []).flatMap(g=>g.blocks || []).map(b=>[b.id,b.at]));
  let attempts=0;
  const offsets=[];
  for(let radius=0;radius<=2;radius++)for(let dx=-radius;dx<=radius;dx++)for(let dz=-radius;dz<=radius;dz++)
    if(Math.abs(dx)+Math.abs(dz)===radius)offsets.push([dx,dz]);
  const floorAt=(p)=>[p[1],p[1]-1,p[1]-2].map(y=>({y,label:nav.labels.get(key([p[0],y,p[2]]))})).find(v=>v.label!==undefined);
  const tried=new Set();
  while(result.report.errors.length && result.report.error_count<=60 && attempts<256 && Date.now()<deadline) {
    const visual=volumes(result.after,'visual'), collision=volumes(result.after,'collision');
    let improved=false;
    for(const issue of result.report.placement_issues || []) {
      signal?.throwIfAborted();
      const origin=issue.position, identity=key(origin);
      if(tried.has(identity))continue;
      tried.add(identity);
      const index=(result.source.blocks || []).findLastIndex(b=>key([b.x,b.y,b.z])===identity);
      if(index<0 || before.protected.has(identity) || !before.cells.get(identity)?.state?.air)continue;
      const block=result.source.blocks[index], hint=hints.get(block.block);
      if(!block.block.startsWith('zcraft_decorations:') || !['floor','corner','scatter','tabletop'].includes(hint))continue;
      const state=stateFor(block,context,before), floor=floorAt(origin);
      if(!floor || !state.model?.known || state.model.approximate || state.shape_unknown || state.double_block || state.bed)continue;
      const facings=[block.properties?.facing ?? state.properties?.facing,
        ...Object.keys(context.zcraft_geometry?.[block.block]?.facings || {})].filter((v,i,a)=>a.indexOf(v)===i);
      const heights=hint==='tabletop'?[0]:[0,-1,1];
      candidates: for(const dy of heights)for(const [dx,dz] of offsets)for(const facing of facings) {
        signal?.throwIfAborted();
        if(attempts>=256 || Date.now()>=deadline)break candidates;
        const p=[origin[0]+dx,origin[1]+dy,origin[2]+dz], target=key(p);
        if(!before.cells.get(target)?.state?.air || before.protected.has(target))continue;
        if(nav.labels.get(key([p[0],floor.y,p[2]]))!==floor.label)continue;
        if(target!==identity && result.flat.blocks.some(b=>key([b.x,b.y,b.z])===target))continue;
        const candidate={...block,x:p[0],y:p[1],z:p[2],
          ...(facing?{properties:{...(block.properties || {}),facing}}:{})};
        if(JSON.stringify(candidate)===JSON.stringify(block))continue;
        attempts++;
        try {
          const sample=stateFor(candidate,context,before), bounds=sample.model?.bounds;
          if(!sample.model?.known || sample.model.approximate || sample.shape_unknown || !bounds)continue;
          if(p.some((v,i)=>v+bounds[i]<-.001 || v+bounds[i+3]>context.size[['x','y','z'][i]]+.001))continue;
          const overlaps=(boxes,index,known)=>boxes.some(local=>{
            const box=local.map((v,i)=>v+p[i%3]);
            return near(index,box).some(v=>key(v.cell.pos)!==identity && known(v.cell.state)
              && [0,1,2].every(i=>box[i]<v.box[i+3]-.025 && box[i+3]>v.box[i]+.025));
          });
          if(overlaps(sample.model.boxes || [],visual.index,s=>s.model?.known&&!s.model.approximate)
             || overlaps(sample.collision || [],collision.index,s=>!s.shape_unknown))continue;
          const foot=p[1]+bounds[1], bottom=[p[0]+bounds[0]+.01,foot-.06,p[2]+bounds[2]+.01,p[0]+bounds[3]-.01,foot+.01,p[2]+bounds[5]-.01];
          if(!near(visual.index,bottom).some(v=>key(v.cell.pos)!==identity && v.box[4]<=foot+.01
             && [0,1,2].every(i=>bottom[i]<v.box[i+3]-.001 && bottom[i+3]>v.box[i]+.001)))continue;
          const nextSource={...result.source,blocks:result.source.blocks.map((b,i)=>i===index?candidate:b)};
          const flat=validatePlan(nextSource,context), after=project(before,flat.blocks,context);
          const report=audit(before,after,flat.blocks,nextSource.design,context,nav);
          // Counts are untruncated; no hidden error may disappear from a capped report.
          if(report.error_count>=result.report.error_count || report.errors.some(e=>!result.report.errors.includes(e)))continue;
          repairs.push({block:block.block,from:origin,to:p,from_properties:block.properties || {},to_properties:candidate.properties || {}});
          result={source:nextSource,flat,after,report};improved=true;
          break candidates;
        } catch { /* Invalid states/partners/bounds remain rejected. */ }
      }
      if(improved)break;
    }
    if(!improved)break;
  }
  return {...result,repairs,attempts};
}
