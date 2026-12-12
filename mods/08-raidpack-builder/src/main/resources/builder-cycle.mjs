import { mkdtemp, mkdir, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { randomUUID } from 'node:crypto';
import { validatePlan } from './builder-plan.mjs';
import { decodeScene, sceneBrief, project, audit, sections, inspectRegions } from './builder-scene.mjs';
import { renderPreview } from './builder-preview.mjs';
import { fitDecor } from './builder-placement.mjs';

/** One deadline covers inspection, generation, repair and export. */
export async function runCycle(context, generate, attachImages=false, previewRoot=join(process.cwd(),'previews'), signal) {
  signal?.throwIfAborted();
  const budget=Number.isFinite(context.budget_ms)?Math.max(1,Math.min(300000,context.budget_ms)):300000;
  const controller=new AbortController(), deadline=Date.now()+budget;
  const cancel=()=>controller.abort(signal.reason);
  signal?.addEventListener('abort',cancel,{once:true});
  const expire=()=>controller.abort(new Error('Лимит времени AI Builder исчерпан (общий бюджет 5 минут); уменьшите задачу или выделение.'));
  const timer=setTimeout(expire,budget);
  const check=()=>{if(Date.now()>=deadline)expire();controller.signal.throwIfAborted();};
  try {
    return await cycle(context,async(c,images)=>{
      check();
      return generate({...c,remaining_budget_ms:Math.max(1,deadline-Date.now()),call_timeout_ms:Math.max(1,Math.min(180000,deadline-Date.now()))},images,controller.signal);
    },attachImages,previewRoot,controller.signal,check);
  } catch(error) {
    if(controller.signal.aborted)throw controller.signal.reason;
    throw error;
  } finally {clearTimeout(timer);signal?.removeEventListener('abort',cancel);}
}

/** AI supplies the layout; local placement resolves geometry before one AI correction. */
async function cycle(context, generate, attachImages, previewRoot, signal, check) {
  const before=decodeScene(context);
  const base={...context};delete base.scene;
  if(before)base.scene_brief=sceneBrief(before);
  const dir=await mkdtemp(join(tmpdir(),'project-y-review-'));
  let source, flat, after, report, reviewCalls=0, repairs=[], placementAttempts=0;
  try {
    source=await generate(base,[]);
    if(source?.inspect?.length) {
      if(!before)throw new Error('Нет снимка для изучения');
      base.inspected_regions=inspectRegions(before,source.inspect);
      base.inspection_complete=true;
      source=await generate(base,[]);
    }
    // Fast mode accepts a clean audited plan. Thorough mode adds an AI composition review.
    for(let pass=0;pass<2;pass++) {
      check();
      let failure;
      try {
        flat=validatePlan(source,context);
        if(before){
          after=project(before,flat.blocks,context);report=audit(before,after,flat.blocks,source.design,context);
          const fitted=fitDecor(before,source,context,{flat,after,report},signal);
          ({source,flat,after,report,repairs}=fitted);placementAttempts+=fitted.attempts;
        }
        else report={errors:[],warnings:['Нет снимка мира; только формат JSON'],unknown_models:flat.blocks.length};
      } catch(error) {failure=error.message;report={errors:[failure],warnings:[]};}
      if(!report.errors.length && (pass>0 || context.review_mode!=='thorough'))break;
      check();
      if(pass===1)throw new Error('Проект сцены отклонён после локальной проверки и одной доработки: '+report.errors.slice(0,8).join(' | '));
      let preview;
      if(after&&!failure)preview=await renderPreview(before,after,dir,(flat?.blocks || []).map(b=>b.y));
      const changedLevels=[...new Set((flat?.blocks || []).flatMap(b=>[b.y-1,b.y,b.y+1]))].filter(y=>y>=0&&y<context.size.y).sort((a,b)=>a-b);
      // Exact changed floor sections with a bounded prompt; complete snapshot stays in the bridge.
      const levels=changedLevels.slice(0,Math.max(1,Math.floor(65536/(context.size.x*context.size.z))));
      const {placement_issues,...modelReport}=report;
      const review={...base,inspection_complete:true,previous_plan:source,review_brief:{pass:pass+1,...modelReport,
        projection:preview?.metadata,after_sections:after?sections(after,levels):[],omitted_changed_levels:changedLevels.filter(y=>!levels.includes(y))}};
      source=await generate(review,attachImages?(preview?.images || []):[]);reviewCalls++;
      after=null;
    }
    check();
    report={...report,local_repairs:repairs,placement_attempts:placementAttempts};
    const output=join(previewRoot,randomUUID());
    await mkdir(output,{recursive:true});
    try {
      if(before)await renderPreview(before,after,output,flat.blocks.map(b=>b.y));
      await writeFile(join(output,'plan.json'),JSON.stringify(source,null,2));
      await writeFile(join(output,'review.json'),JSON.stringify({...report,review_calls:reviewCalls},null,2));
      check();
    } catch(error){await rm(output,{recursive:true,force:true});throw error;}
    return JSON.stringify({...flat,source_plan:source,review:{...report,review_calls:reviewCalls,preview_path:output}});
  } finally {await rm(dir,{recursive:true,force:true});}
}
