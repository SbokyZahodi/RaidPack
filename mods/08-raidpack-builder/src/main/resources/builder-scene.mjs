const axes = ['x', 'y', 'z'];
export const key = p => p.join(',');
const cube = [0, 0, 0, 1, 1, 1];
const air = { block: 'minecraft:air', air: true, collision: [], outline: [], model: { known: true, boxes: [] } };
const fullCubes = new Set(['stone','cobblestone','mossy_cobblestone','stone_bricks','cracked_stone_bricks','mossy_stone_bricks','bricks','andesite','polished_andesite','diorite','granite','dirt','grass_block','gravel','sand','oak_planks','spruce_planks','birch_planks','dark_oak_planks','iron_block','deepslate','cobbled_deepslate','smooth_stone']);
const vector = v => Array.isArray(v) && v.length === 3 && v.every(Number.isInteger);
const inside = (p, size) => p.every((v, i) => v >= 0 && v < size[axes[i]]);
const translated = (box, pos) => box.map((v, i) => v + pos[i % 3]);
const intersects = (a, b, epsilon = .001) => [0,1,2].every(i => a[i] < b[i + 3] - epsilon && a[i + 3] > b[i] + epsilon);

export function decodeScene(context) {
  const raw = context.scene;
  if (!raw) return null; // CLI smoke-test and legacy clients lack a server snapshot.
  const size = axes.map(a => raw.size?.[a]).every(Number.isInteger) ? axes.map(a => raw.size[a]) : raw.size;
  if (!vector(raw.origin) || !vector(size) || size.some(v => v < 1) || size.reduce((a,b)=>a*b,1) > 131072
      || !Array.isArray(raw.palette) || !Array.isArray(raw.runs)) throw new Error('Неверный снимок сцены');
  const cells = new Map();
  const total = size.reduce((a,b)=>a*b,1);
  let offset = 0;
  for (const run of raw.runs) {
    if (!Array.isArray(run) || run.length !== 2 || !run.every(Number.isInteger) || run[0] < -1 || run[0] >= raw.palette.length
        || run[1] < 1 || offset + run[1] > total) throw new Error('Неверная RLE-геометрия');
    for (let n = 0; n < run[1]; n++, offset++) {
      const p = [offset % size[0] + raw.origin[0], Math.floor(offset / (size[0]*size[2])) + raw.origin[1], Math.floor(offset / size[0]) % size[2] + raw.origin[2]];
      cells.set(key(p), { pos: p, state: run[0] < 0 ? null : raw.palette[run[0]] });
    }
  }
  if (offset !== total) throw new Error('Неполный снимок: геометрию нельзя угадывать');
  const byId = new Map();
  for (const cell of cells.values()) if (cell.state) {
    if (!byId.has(cell.state.block)) byId.set(cell.state.block, []);
    if (!byId.get(cell.state.block).includes(cell.state)) byId.get(cell.state.block).push(cell.state);
  }
  return { cells, byId, origin: raw.origin, size, selection: context.size, protected: new Set((raw.protected || []).map(key)) };
}

export function stateFor(block, context, before) {
  if (block.block === 'minecraft:air') return air;
  const info = context.zcraft_geometry?.[block.block];
  if (info) {
    const base = info.default;
    const props = { ...(base.properties || {}), ...(block.properties || {}) };
    for (const [name, value] of Object.entries(props)) if (!info.allowed_properties?.[name]?.includes(value)) throw new Error(`Неверное свойство ${block.block}: ${name}=${value}`);
    const variant = props.facing ? info.facings?.[props.facing] : base;
    for (const candidate of [variant,...(info.variants || []),...(info.partners || [])].filter(Boolean))
      if (JSON.stringify(Object.entries(candidate.properties || {}).sort()) === JSON.stringify(Object.entries(props).sort())) return {...candidate,...(block.camo ? {camo:block.camo} : {})};
    return { block: block.block, properties: props, shape_unknown: true, model: { known: false } };
  }
  for (const state of before.byId.get(block.block) || []) {
    const props = { ...(state.properties || {}), ...(block.properties || {}) };
    if (JSON.stringify(Object.entries(state.properties || {}).sort()) === JSON.stringify(Object.entries(props).sort())) return state;
  }
  const id = block.block.replace(/^minecraft:/, '');
  if (block.block.startsWith('minecraft:') && (fullCubes.has(id) || /^(white|orange|magenta|light_blue|yellow|lime|pink|gray|light_gray|cyan|purple|blue|brown|green|red|black)_concrete$/.test(id)))
    return { block: block.block, properties: block.properties, solid_top: true, collision: [cube], model: { known: true, boxes: [cube], bounds: cube } };
  return { block: block.block, properties: block.properties, shape_unknown: true, model: { known: false } };
}

export function project(before, blocks, context) {
  const cells = new Map(before.cells);
  const added = new Set(blocks.map(b=>key([b.x,b.y,b.z])));
  for (const block of blocks) {
    const pos = [block.x, block.y, block.z], state = stateFor(block, context, before);
    cells.set(key(pos), {pos, state, changed: true});
    let partner;
    if (state.double_block) {
      if(state.properties?.half === 'upper')throw new Error('План должен содержать только нижнюю половину у '+key(pos));
      partner = [pos[0], pos[1] + 1, pos[2]];
    }
    if (state.bed) {
      if(state.properties?.part === 'head')throw new Error('План должен содержать только ножную часть кровати у '+key(pos));
      const step = {north:[0,0,-1],south:[0,0,1],east:[1,0,0],west:[-1,0,0]}[state.properties?.facing || 'north'];
      partner = pos.map((v,i)=>v+step[i]);
    }
    if (partner) {
      if (!inside(partner, before.selection) || added.has(key(partner))) throw new Error('Нет места для второй половины блока у '+key(pos));
      added.add(key(partner));
      if(added.size>8192)throw new Error('Слишком много изменений после раскрытия вторых половин');
      const partnerProps={...(state.properties || {}),...(state.bed?{part:'head'}:{half:'upper'})};
      cells.set(key(partner), {pos:partner, state:stateFor({...block,properties:partnerProps},context,before), changed:true});
    }
  }
  return {...before, cells};
}

/** Spatial index includes protruding models/collision from adjacent anchors. */
export function volumes(scene, kind) {
  const index = new Map(), boxes = [];
  let references = 0;
  for (const cell of scene.cells.values()) {
    if (!cell.state || cell.state.air) continue;
    const source = kind === 'collision' ? cell.state.collision : cell.state.model?.known ? cell.state.model.boxes : cell.state.outline;
    for (const local of source || []) {
      if (!Array.isArray(local) || local.length !== 6 || !local.every(Number.isFinite) || local.some((v,i)=>i<3 && v>local[i+3])) throw new Error('Неверные размеры блока');
      const box = translated(local, cell.pos), value = {box, cell};
      boxes.push(value);
      for (let x = Math.floor(box[0]); x < Math.ceil(box[3]); x++)
        for (let y = Math.floor(box[1]); y < Math.ceil(box[4]); y++)
          for (let z = Math.floor(box[2]); z < Math.ceil(box[5]); z++) {
            if (++references > 2_000_000) throw new Error('Слишком сложная геометрия моделей');
            const k = key([x,y,z]);
            if (!index.has(k)) index.set(k, []);
            index.get(k).push(value);
          }
    }
  }
  return { index, boxes };
}

export function near(index, box) {
  const result = new Set();
  for (let x = Math.floor(box[0]); x < Math.ceil(box[3]); x++)
    for (let y = Math.floor(box[1]); y < Math.ceil(box[4]); y++)
      for (let z = Math.floor(box[2]); z < Math.ceil(box[5]); z++)
        for (const value of index.get(key([x,y,z])) || []) result.add(value);
  return [...result];
}

export function navigation(scene) {
  const collision = volumes(scene, 'collision');
  const walk = new Map(), entries = [];
  for (const cell of scene.cells.values()) {
    const p = cell.pos;
    if (!inside(p, scene.selection) || !cell.state || cell.state.shape_unknown || cell.state.fluid) continue;
    const floor = scene.cells.get(key([p[0], p[1]-1, p[2]]));
    const head = scene.cells.get(key([p[0], p[1]+1, p[2]]));
    if (!floor?.state?.solid_top || !head?.state || head.state.shape_unknown || head.state.fluid) continue;
    const body = [p[0]+.2,p[1]+.01,p[2]+.2,p[0]+.8,p[1]+1.8,p[2]+.8];
    if (near(collision.index, body).some(v=>intersects(body, v.box))) continue;
    walk.set(key(p), p);
    // Boundary openings must have free, known space outside the selection.
    for (const d of [[-1,0,0],[1,0,0],[0,0,-1],[0,0,1]]) {
      const q = p.map((v,i)=>v+d[i]);
      if (inside(q, scene.selection)) continue;
      const outside = scene.cells.get(key(q)), above = scene.cells.get(key([q[0],q[1]+1,q[2]])), ground = scene.cells.get(key([q[0],q[1]-1,q[2]]));
      if (!outside?.state || !above?.state || !ground?.state?.solid_top || outside.state.shape_unknown || above.state.shape_unknown) continue;
      const outsideBody = [q[0]+.2,q[1]+.01,q[2]+.2,q[0]+.8,q[1]+1.8,q[2]+.8];
      if (!near(collision.index,outsideBody).some(v=>intersects(outsideBody,v.box))) { entries.push(p); break; }
    }
  }
  const labels = new Map(), components = [];
  for (const [k,p] of walk) {
    if (labels.has(k)) continue;
    const id = components.length, queue = [p]; labels.set(k,id);
    for (let i=0;i<queue.length;i++) for (const d of [[-1,0,0],[1,0,0],[0,0,-1],[0,0,1]]) {
      const q = queue[i].map((v,a)=>v+d[a]), next = key(q);
      if (walk.has(next) && !labels.has(next)) { labels.set(next,id); queue.push(q); }
    }
    components.push({id, y:p[1], cells:queue.length, bounds: [0,1,2].map(a=>[Math.min(...queue.map(q=>q[a])),Math.max(...queue.map(q=>q[a]))]), entrances:[]});
  }
  for (const p of entries) components[labels.get(key(p))].entrances.push(p);
  return {walk, labels, entries, components};
}

export function sections(scene, ys) {
  const result = [];
  for (const y of ys) {
    const palette = [], symbols = new Map(), rows = [];
    for (let z=0;z<scene.selection.z;z++) {
      const row=[];
      for (let x=0;x<scene.selection.x;x++) {
        const state = scene.cells.get(key([x,y,z]))?.state;
        const identity = !state ? '?' : state.air ? '.' : JSON.stringify({block:state.block, properties:state.properties});
        if (identity === '?' || identity === '.') { row.push(identity); continue; }
        if (!symbols.has(identity)) { symbols.set(identity, palette.length); palette.push(JSON.parse(identity)); }
        row.push(symbols.get(identity));
      }
      // A row is exact RLE; indices reference this section's palette.
      const runs=[];
      for (const value of row) { if (runs.length && runs.at(-1)[0]===value) runs.at(-1)[1]++; else runs.push([value,1]); }
      rows.push(runs);
    }
    result.push({y, palette, rows});
  }
  return result;
}

/** Exact requested regions. Long boxes are partitioned; neither truncation nor chunk loading occurs. */
export function inspectRegions(scene, requests) {
  if (!Array.isArray(requests) || requests.length < 1 || requests.length > 6) throw new Error('Нужно 1-6 регионов для изучения');
  const parts=[], seen=new Set();let budget=0;
  const split=(from,to)=>{
    const lengths=from.map((v,i)=>to[i]-v+1), volume=lengths.reduce((a,b)=>a*b,1);
    if(volume>4096){const a=lengths.indexOf(Math.max(...lengths)),middle=Math.floor((from[a]+to[a])/2),left=to.slice(),right=from.slice();left[a]=middle;right[a]=middle+1;split(from,left);split(right,to);return;}
    const identity=key(from)+'/'+key(to);if(seen.has(identity))return;seen.add(identity);
    if((budget+=volume)>65536)throw new Error('Бюджет изучения превышен: 65536 клеток');
    const palette=[],indices=new Map(),runs=[];
    for(let y=from[1];y<=to[1];y++)for(let z=from[2];z<=to[2];z++)for(let x=from[0];x<=to[0];x++){
      const state=scene.cells.get(key([x,y,z]))?.state;
      let index=-1;
      if(state){const identity=JSON.stringify({block:state.block,properties:state.properties});if(!indices.has(identity)){indices.set(identity,palette.length);palette.push(JSON.parse(identity));}index=indices.get(identity);}
      if(runs.length&&runs.at(-1)[0]===index)runs.at(-1)[1]++;else runs.push([index,1]);
    }
    parts.push({from,to,palette,runs,order:'x fastest, then z, then y; -1 unknown'});
  };
  for(const request of requests){
    if(!request || Object.keys(request).some(k=>!['from','to'].includes(k)) || !vector(request.from) || !vector(request.to)
       || request.from.some((v,i)=>v>request.to[i]||v<scene.origin[i]||request.to[i]>=scene.origin[i]+scene.size[i]))throw new Error('Регион вне снимка или неверные целочисленные границы');
    split(request.from,request.to);
  }
  return {parts,cells:budget};
}

export function sceneBrief(scene) {
  const nav = navigation(scene);
  const floors = [...new Set(nav.components.map(c=>c.y))].sort((a,b)=>a-b);
  // Sections are bounded, while floor summaries always cover the whole selection.
  const ys = [...new Set(floors.flatMap(y=>[y-1,y,y+1]))].slice(0,12);
  if (!ys.length) ys.push(0, Math.min(1,scene.selection.y-1));
  const maxSectionCells = 65536;
  const selected = ys.slice(0,Math.max(1,Math.floor(maxSectionCells/(scene.selection.x*scene.selection.z))));
  return {coordinates:'selection-relative, +x east / +z south, rows z then x; . air, ? unknown; numeric symbols index each palette',
    bounds:scene.selection, snapshot_origin:scene.origin, snapshot_size:scene.size, walking:'integer-height, two-block clearance, same-level connectivity only; not a stair/pathfinding simulation',
    floors, components:nav.components, sections:sections(scene,selected), omitted_section_levels:ys.filter(y=>!selected.includes(y)), protected:[...scene.protected]};
}

export function audit(before, after, blocks, design, context, beforeNavigation) {
  const errors=[], warnings=[], placementIssues=[];
  const visual=volumes(after,'visual');
  const collision=volumes(after,'collision');
  for (const cell of after.cells.values()) if (cell.changed && before.protected.has(key(cell.pos))) errors.push('Вторая половина задевает защищённый блок с данными: '+key(cell.pos));
  let unknown=0, approximate=0;
  for (const block of blocks) {
    const errorStart=errors.length;
    const p=[block.x,block.y,block.z], k=key(p), cell=after.cells.get(k);
    if (before.protected.has(k)) errors.push('Защищённый блок с данными: '+k);
    if (!cell.state.air && !cell.state.model?.known) unknown++;
    if (cell.state.model?.approximate) approximate++;
    if (!cell.state.air && cell.state.block.startsWith('zcraft_decorations:') && !cell.state.shape_unknown) {
      let clash;
      for (const local of cell.state.collision || []) {
        const box=translated(local,p);
        if ([0,1,2].some(i=>box[i]<-.001 || box[i+3]>context.size[axes[i]]+.001)) errors.push('Коллизия выходит за выделение: '+cell.state.block+' у '+k);
        clash=near(collision.index,box).find(v=>key(v.cell.pos)!==k && !v.cell.state.shape_unknown && intersects(box,v.box,.025));
        if(clash)break;
      }
      if(clash)errors.push('Пересечение коллизий: '+cell.state.block+' у '+k+' с '+clash.cell.state.block+' у '+key(clash.cell.pos));
    }
    if (!cell.state.air && cell.state.block.startsWith('zcraft_decorations:')) {
      const original=before.cells.get(k)?.state;
      if(original && !original.air && !original.block.startsWith('zcraft_decorations:')) errors.push('Декор заменяет существующую конструкцию: '+original.block+' у '+k);
      const bounds = cell.state.model?.bounds;
      if (bounds && [0,1,2].some(i=>p[i]+bounds[i]<-.001 || p[i]+bounds[i+3]>context.size[axes[i]]+.001)) errors.push('Модель выходит за выделение: '+cell.state.block+' у '+k);
      const below = after.cells.get(key([p[0],p[1]-1,p[2]]))?.state;
      const hint = (context.zcraft_catalog || []).flatMap(g=>g.blocks || []).find(b=>b.id===cell.state.block)?.at;
      if (['floor','corner','scatter','tabletop'].includes(hint) && bounds && cell.state.model?.known && !cell.state.model.approximate) {
        const footY=p[1]+bounds[1], bottom=[p[0]+bounds[0]+.01,footY-.06,p[2]+bounds[2]+.01,p[0]+bounds[3]-.01,footY+.01,p[2]+bounds[5]-.01];
        const contact=near(visual.index,bottom).some(v=>key(v.cell.pos)!==k
          && ((v.cell.state.model?.known&&!v.cell.state.model.approximate) || (v.cell.state.solid_top&&!v.cell.state.shape_unknown&&v.cell.state.outline?.length))
          &&v.box[4]<=footY+.01&&intersects(bottom,v.box));
        if(!contact) {
          if(Math.abs(bounds[1])<.05 && below && !below.shape_unknown)errors.push('Основание модели не касается опоры (проверьте высоту столешницы): '+cell.state.block+' у '+k);
          else warnings.push('Проверьте контакт смещённого основания модели с опорой: '+cell.state.block+' у '+k);
        }
      }
      if (['floor','corner','scatter','tabletop'].includes(hint) && below?.air) {
        const base=cell.state.model?.bounds?.[1] ?? 0;
        const contact=[p[0]+.15,p[1]+base-.15,p[2]+.15,p[0]+.85,p[1]+base+.05,p[2]+.85];
        const supported=near(visual.index,contact).some(v=>key(v.cell.pos)!==k&&v.box[4]<=contact[4]&&intersects(contact,v.box));
        if(!supported && base>=-.01)errors.push('Нет опоры под декором: '+cell.state.block+' у '+k);
        else if(!supported)warnings.push('Проверьте опору модели со смещённым основанием: '+cell.state.block+' у '+k);
      }
      if (cell.state.model?.known && !cell.state.model.approximate) {
        let clash;
        for (const local of cell.state.model.boxes) {
          const box=translated(local,p);
          clash=near(visual.index,box).find(v=>key(v.cell.pos)!==k && v.cell.state.model?.known && !v.cell.state.model.approximate && intersects(box,v.box,.025));
          if (clash) break;
        }
        if (clash) errors.push('Пересечение моделей: '+cell.state.block+' у '+k+' с '+clash.cell.state.block+' у '+key(clash.cell.pos));
      }
    }
    if(errors.length>errorStart)placementIssues.push({position:p,errors:errors.slice(errorStart)});
  }
  const navigationErrorStart=errors.length;
  const a=beforeNavigation || navigation(before), b=navigation(after);
  for (const p of a.entries) if (!b.walk.has(key(p))) errors.push('Перекрыт существующий проход у '+key(p));
  for (const component of a.components) {
    const surviving = component.entrances.filter(p=>b.walk.has(key(p)));
    if (new Set(surviving.map(p=>b.labels.get(key(p)))).size>1) errors.push('Разорван проход между входами на y='+component.y);
  }
  for (const zone of design?.zones || []) {
    const label=b.labels.get(key(zone.access));
    if (label===undefined) errors.push('Нет прохода к зоне '+zone.name+' у '+key(zone.access));
    else if (a.entries.some(p=>p[1]===zone.access[1]) && !b.components[label].entrances.length) errors.push('Зона отрезана от входа: '+zone.name);
  }
  if(errors.length>navigationErrorStart) {
    const noted=new Set(placementIssues.map(i=>key(i.position)));
    for(const block of blocks)if(block.block.startsWith('zcraft_decorations:') && !noted.has(key([block.x,block.y,block.z])))
      placementIssues.push({position:[block.x,block.y,block.z],errors:errors.slice(navigationErrorStart)});
  }
  if (unknown) warnings.push('Неизвестная визуальная геометрия у '+unknown+' новых блоков; не считать проверенной');
  if (approximate) warnings.push('Приближённые объёмы у '+approximate+' моделей; точные пересечения не гарантируются');
  if (!design?.zones?.length) warnings.push('Не описаны функциональные зоны/истории; оценить композицию при ревизии');
  const uniqueErrors=[...new Set(errors)];
  return {errors:uniqueErrors.slice(0,60), error_count:uniqueErrors.length, placement_issues:placementIssues, warnings:[...new Set(warnings)].slice(0,40), unknown_models:unknown, approximate_models:approximate,
    before_components:a.components, after_components:b.components};
}
