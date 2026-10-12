/** Full mesh boxes remain in the bridge audit; the model needs a bounded footprint brief. */
export function geometryBrief(geometry) {
  const describe = state => {
    if (!state) return state;
    const model = {...state.model};
    if (model.boxes?.length > 8) { model.boxes_omitted = model.boxes.length; delete model.boxes; }
    return {properties:state.properties, collision:state.collision, solid_top:state.solid_top,
      shape_unknown:state.shape_unknown, double_block:state.double_block, bed:state.bed,
      model, ...(!model.known ? {outline:state.outline} : {})};
  };
  return Object.fromEntries(Object.entries(geometry).map(([id,info])=>{
    const defaultState=describe(info.default), seen=new Set([JSON.stringify(defaultState)]);
    const facings={};
    for(const [f,state] of Object.entries(info.facings || {})) {
      const brief=describe(state), identity=JSON.stringify(brief);
      if(!seen.has(identity)){facings[f]=brief;seen.add(identity);}
    }
    const distinct=states=>(states || []).map(describe).filter(state=>{
      const identity=JSON.stringify(state);if(seen.has(identity))return false;seen.add(identity);return true;
    });
    return [id,{allowed_properties:info.allowed_properties, editable_properties:info.editable_properties,
      default:defaultState,facings,...(info.variants?{variants:distinct(info.variants)}:{}),
      ...(info.partners?{partners:distinct(info.partners)}:{})}];
  }));
}

/** Planning uses footprints; exact meshes remain in context for the local audit. */
export function planningGeometry(geometry) {
  const bounds = boxes => {
    if (!boxes) return null;
    if (!boxes.length) return [];
    const result = [Infinity,Infinity,Infinity,-Infinity,-Infinity,-Infinity];
    for (const box of boxes) for (let i=0;i<6;i++)
      result[i] = i<3 ? Math.min(result[i],box[i]) : Math.max(result[i],box[i]);
    return result;
  };
  const blocks = {};
  for (const [id,info] of Object.entries(geometry)) {
    const defaults = info.default?.properties || {}, seen = new Set(), states = [];
    for (const state of [info.default,...Object.values(info.facings || {}),...(info.variants || []),...(info.partners || [])]) {
      if (!state) continue;
      const row = [
        Object.fromEntries(Object.entries(state.properties || {}).filter(([k,v])=>defaults[k]!==v)),
        state.model?.bounds || bounds(state.model?.known ? state.model.boxes : state.outline),
        bounds(state.collision),
        ['solid_top','double_block','bed','shape_unknown'].filter(flag=>state[flag])
          .concat(state.model?.approximate ? ['approximate'] : [],state.model?.known ? [] : ['visual_unknown']),
      ];
      const identity = JSON.stringify(row);
      if (!seen.has(identity)) { seen.add(identity); states.push(row); }
    }
    blocks[id] = {allowed:info.allowed_properties,editable:info.editable_properties,defaults,states};
  }
  return {fields:['property_overrides','visual_bounds','collision_bounds','flags'],blocks};
}

export function prompt(context) {
  const size = context.size || { x: 1, y: 1, z: 1 };
  const palette = (context.palette || []).map(e => typeof e === 'string' ? e : `${e.block}×${e.count}`).join(', ');
  const lines = [];
  lines.push('You are a STALKER Zone set-dresser for modded Minecraft 1.20.1 (Forge). Return ONLY a JSON object {"blocks":[...],"fills":[...]}. "blocks" are single detailed placements: {"x":0,"y":0,"z":0,"block":"minecraft:stone","properties":{}}. "fills" are whole rectangular boxes filled with one block, inclusive bounds: {"from":[0,0,0],"to":[4,0,4],"block":"minecraft:stone","properties":{}}. Always include blocks and fills, use [] when empty. Optional clears use {"from":[0,0,0],"to":[0,0,0]} to remove existing blocks. Add design:{"zones":[{"name":"medical corner","story":"last aid station","access":[1,1,1]}]} to declare functional clusters and walkable access positions. No markdown, no fences, no commentary.');
  lines.push(`FORMAT: use a fill for EVERY uniform rectangular area (floors, walls, ceilings) — one fill replaces hundreds of entries; "blocks" only for individual placements. Up to 8192 placements after expansion. Integer coordinates relative to selection min, 0-based inside size x:${size.x} y:${size.y} z:${size.z} (max index = size-1), from <= to on every axis. Place ONLY new or changed blocks; do not re-list blocks already present. NEVER place air, water, lava, bedrock, barrier, command blocks, structure blocks, jigsaw, spawners, portals, piston heads or fire. Doors, beds and tall plants: output ONLY the lower-half coordinate; the game places the second half automatically. Omit properties for defaults; properties look like {"facing":"north"} with facing=north|south|east|west. Never write an empty properties array.`);
  lines.push('DESIGN FORMAT: design contains only zones (up to 8). Each zone contains only name (string up to 120 characters), story (string up to 600 characters), and access (ONE flat integer coordinate [x,y,z], never [[x,y,z]]). access must be a walkable cell connected to an existing entrance on that floor; use the exact scene components.');
  lines.push('SCENARIO (read TASK, default = abandoned): ABANDONED (заброшка/покинут/сталкер/больница/школа/склад/морг): choose wear appropriate to the site: age, dust, water damage, interrupted work and selective breakage; avoid filling 60% of the room with trash; dim broken light. LIVING (база/жилой/торговец/рабочий медпункт/мастерская): clean clusters, working lamps, stocked shelves, almost no trash/blood. EXTERIOR (улица/двор/блокпост/периметр): barriers/containers/pallets/tyres/barrels, vehicles ONLY outside with gaps; NEVER put vehicles, gabions or craters inside rooms.');
  lines.push('COMPOSITION (for rooms and set dressing; do not impose rooms or clutter on a requested vehicle): 1) split the area into 2-4 functional zones (sleep / work / eat / medical / checkpoint / storage) — each zone gets its own cluster. 2) NOTHING stands alone: every prop belongs to a cluster of related props (usually 2-5) at distances dictated by their real model footprints (bed + backpack + open medkit; table + 2 chairs FACING it + cup + papers; shelf back-to-wall + 2 crates beside it). A few deliberate isolated traces are allowed; avoid random one-of-each decoration. 3) Anchor tall furniture backs to walls/corners; chairs face tables; shelves face the room. 4) Keep the door path and room center mostly empty — piles hug walls/corners. A half-empty room with 2 strong stories beats a full room of random junk.');
  lines.push('DECAY LAYERS (abandoned): bottom = floor litter in piles of 2-5 along walls (trash, broken brick, glass shards, scattered papers/boards); middle = max 1-2 broken/overturned pieces per room (broken chair/table, overturned stool/cabinet, fallen door leaned at the doorway — never in the center); top = 2-4 tabletop traces per cluster (cup, papers, shells, radio). Blood 0-5 cells, corpses 0-2 per room, ALWAYS paired with a story (body + shells, body + open medkit, blood trail toward the door). Avoid accidental symmetry and grids; believable architecture and ordered workshop storage may repeat. NEVER NEVER rows of identical crates, NEVER blood/corpses without context, NEVER one-of-each souvenir shelf.');
  lines.push(`PALETTE (blocks already in this room, guaranteed to exist — reuse for construction): ${palette || '(empty room, build from catalog below)'}. Use ONLY IDs from palette, zcraft catalog, framed_catalog, existence-check list, or well-known minecraft:* — invented IDs fail validation.`);
  const catalog = Array.isArray(context.zcraft_catalog) ? context.zcraft_catalog : [];
  if (catalog.length > 0) {
    const text = catalog.map(group => `${group.group} (${group.title || group.group}) [${group.placing}] = ${(group.blocks || []).map(b => `${b.id} (${b.ru}, ${b.at}, ${b.mood})`).join(', ')}`).join('\n');
    lines.push(`ZCRAFT CATALOG (copy id EXACTLY as written; "at" tells where it belongs: floor/tabletop/wall/corner/scatter; mood both/abandoned/living/exterior):\n${text}`);
    lines.push('ZCRAFT PURPOSE: choose each prop by its Russian name, category and placing hint. A storage unit needs reachable access; a tabletop object needs the actual furniture surface; wall decor needs a wall. Decorative computers/generators/medical props convey a scene and do not imply working machines or usable inventories. Never use furniture as structural walls or filler.');
    lines.push('ZCRAFT RULE: furniture, storage, shelves, lamps, beds, decor, props and litter MUST be zcraft_decorations from the catalog. Vanilla minecraft:* ONLY for construction (floors, walls, ceilings, stairs, glass) and rubble. FramedBlocks from framed_catalog is allowed for custom structures and vehicles. Properties must be an object like {"facing":"north"}; omit entirely when defaults are fine.');
  }
  if (context.framed_catalog?.shapes?.length) {
    lines.push('FRAMEDBLOCKS: '+JSON.stringify(context.framed_catalog));
    lines.push('CUSTOM VEHICLE: when TASK asks for a car/APC/BTR, build its silhouette rather than choosing a premade ZCraft taxi. Define length/width/height, wheelbase and front direction; use mirrored left/right details, black tyres, thin roof/panels, slope hood/front/rear armour and corner slopes. Use the exact geometric variants from runtime geometry, including slope_type, facing and y_slope where offered. Each FramedBlocks placement/fill MUST include camo:"minecraft:green_concrete" (or another listed material); never leave an empty frame. Omit derived solid/glowing/skylight and waterlogged properties. Keep a custom vehicle free of unrelated room-decoration clusters. Shapes are fixed sloped forms, not arbitrary curves; choose a scale that gives a recognisable smooth silhouette.');
  }
  const moddedIds = context.modded_ids || [];
  if (moddedIds.length > 0) {
    const catalogIds=new Set(catalog.flatMap(g=>g.blocks || []).map(b=>b.id));
    const additional=moddedIds.filter(id=>!catalogIds.has(id));
    const properties=Object.fromEntries(Object.entries(context.modded_props || {}).filter(([id])=>!context.zcraft_geometry?.[id]));
    lines.push(`EXISTENCE CHECK: catalog IDs exist. Additional existing IDs: ${additional.join(', ') || '(none)'}. Property names not already in runtime geometry (omit for defaults): ${JSON.stringify(properties)}`);
  }
  lines.push('GEOMETRY: +x east, +z south, +y up. Y=0 is selection minimum, NOT an assumed floor. Read actual floor levels and section maps. Preserve walls, roof, doors, stairs and load-bearing structure unless TASK explicitly requests rebuilding them. Selection can contain several rooms/floors; do not merge them into one box.');
  if (context.scene_brief) lines.push('EXACT SCENE SECTIONS AND ANALYSIS: '+JSON.stringify(context.scene_brief));
  if (context.inspected_regions) lines.push('EXACT REQUESTED REGIONS: '+JSON.stringify(context.inspected_regions));
  if (context.scene_brief && !context.inspection_complete && !context.review_brief) lines.push('INSPECTION OPTION: if sections omit geometry you need, first return {"blocks":[],"fills":[],"inspect":[{"from":[0,0,0],"to":[3,3,3]}]} instead of a plan. Up to 6 regions within snapshot bounds (surroundings may use negative relative coordinates), total 65536 cells. Large regions are split losslessly. One inspection batch only; after receiving it you must return a complete plan.');
  if (context.zcraft_geometry) lines.push('RUNTIME BLOCK GEOMETRY (ZCraft and FramedBlocks): each state is a tuple in fields order. Merge property_overrides over defaults; allowed lists valid values, editable lists editable names. visual_bounds and collision_bounds are [minX,minY,minZ,maxX,maxY,maxZ] in block units relative to anchor; negative or >1 extends beyond the anchor cell. [] means empty, null means unknown, never assume a unit cube. Bounds are conservative footprints, NOT solid cuboids or exact surfaces. flags preserve unknown/approximate shapes and partners. ALL distinct orientations are listed. Full collision/visual meshes remain in the local audit. '+JSON.stringify(planningGeometry(context.zcraft_geometry)));
  if (context.previous_plan) lines.push('REVISE PREVIOUS COMPLETE PLAN: '+JSON.stringify(context.previous_plan)+'. Return a complete replacement plan against the fresh original scene, NOT a patch to this plan. Remove unwanted proposed entries by omitting them. clears removes existing world blocks only.');
  if (context.review_brief) lines.push('REVIEW PROJECTED RESULT: '+JSON.stringify(context.review_brief)+'. Inspect before/after section maps and attached geometry sheets if present. Correct errors, furniture scale/orientation, blocked passages, implausible support and sterile/random decoration. Return a COMPLETE replacement plan against ORIGINAL geometry, never a delta. Preserve good parts. This is a geometry projection, not a game screenshot; do not claim texture, lighting or gameplay verification.');
  lines.push('PLACEMENT: Do not assume facing means the visible front; use direction-specific geometry. Fit oversized models to the room, keep at least one-block walking lanes, preserve entrances and access to loot. Tabletop props require the ACTUAL height of the table surface, not anchorY+1 blindly. Prefer a different suitable prop to floating/intersecting furniture. Unknown model geometry must be treated cautiously.');
  if(context.placement_mode!=='strict')lines.push('LOCAL PLACEMENT: individual new ZCraft floor/corner/scatter/tabletop props may be fitted locally within two horizontal blocks in the same walking component, with exact audited orientation. Floor props may shift one vertical block to find support. The fitter never drops props or changes construction; impossible fits fail. Prefer a compact complete composition with fewer useful props to an oversized plan; use fills for architecture and individual blocks for decor.');
  lines.push('PLANNING BUDGET: choose a practical composition and return the complete compact JSON promptly. Do not manually enumerate mesh boxes or audit every collision in reasoning; the local geometry checker performs that work and can request a correction. Preserve requested intent; do not pad the answer with unchanged blocks.');
  if (context.feedback && Array.isArray(context.feedback.errors) && context.feedback.errors.length > 0) {
    lines.push(`PREVIOUS PLAN REJECTED with these validation errors: ${context.feedback.errors.join(' | ')}. Return the complete corrected plan, preserving valid intent. Previous plan: ${(context.feedback.previous || '').slice(0, 200000)}`);
  }
  lines.push('EXAMPLE of ID syntax only (not a layout to copy): zcraft_decorations:fallen_door_1. Use exact catalog IDs; all positions must come from this scene.');
  lines.push(`TASK: ${context.request || ''}`);
  lines.push('NAMESPACE CHECK: copy the exact namespace "zcraft_decorations:" and exact path from the runtime catalog.');
  return lines.join('\n');
}

const ID_PATTERN = /^[a-z0-9_.-]+:[a-z0-9_/.-]+$/;
const MAX_BLOCKS = 8192;        // total placements after fill expansion
const MAX_BLOCK_ENTRIES = 8192; // raw "blocks" entries in the model answer
const MAX_FILL_ENTRIES = 512;   // raw "fills" entries in the model answer

function validateBlockId(block, context) {
  const object = value => value !== null && typeof value === 'object' && !Array.isArray(value);
  // Существование ID проверяет сервер по реестру Forge (там же denylist); мост ловит только мусорный формат.
  if (typeof block.block !== 'string' || !ID_PATTERN.test(block.block)) throw new Error(`Мусорный ID блока: ${String(block.block).slice(0, 80)}`);
  if (block.properties !== undefined) {
    if (!object(block.properties)) throw new Error('Неверные свойства');
    for (const [name, value] of Object.entries(block.properties)) {
      if (typeof value !== 'string' || !/^[a-z0-9_]+$/.test(name)) throw new Error(`Недопустимое свойство блока: ${name}`);
    }
  }
  const geometry = context.zcraft_geometry?.[block.block];
  if (geometry) for (const [name,value] of Object.entries(block.properties || {})) {
    const allowed = geometry.editable_properties || geometry.allowed_properties;
    if (!allowed?.[name]?.includes(value)) throw new Error('Недопустимое свойство '+block.block+': '+name+'='+value);
  }
  if (block.camo !== undefined || block.block.startsWith('framedblocks:')) {
    if (!context.framed_catalog?.shapes?.some(s=>s.id===block.block)) throw new Error('Форма отсутствует в framed_catalog: '+block.block);
    if (typeof block.camo !== 'string' || !context.framed_catalog.materials.includes(block.camo)) throw new Error('Нужен материал camo из framed_catalog.materials');
  }
  return { block: block.block, properties: block.properties, camo: block.camo };
}

function coordinateInBounds(value, axis, limit) {
  if (!Number.isInteger(value) || value < 0 || value >= limit) throw new Error(`Неверная координата ${axis}=${value} при размере ${limit}`);
  return value;
}

function placement(x, y, z, validated) {
  return { x, y, z, block: validated.block, ...(validated.camo !== undefined ? {camo:validated.camo} : {}), ...(validated.properties && Object.keys(validated.properties).length > 0 ? { properties: validated.properties } : {}) };
}

/**
 * Валидирует план и раскрывает fills в плоский список blocks.
 * Порядок перекрытия: более поздние записи выигрывают; отдельные blocks
 * перекрывают fills. Это позволяет модели править свою же заливку, не
 * отбрасывая весь план из-за одного пересечения координат.
 */
export function validatePlan(plan, context) {
  const size = context.size || { x: 1, y: 1, z: 1 };
  const object = value => value !== null && typeof value === 'object' && !Array.isArray(value);
  if (!object(plan) || Object.keys(plan).some(k => !['blocks','fills','clears','design','inspect'].includes(k))) throw new Error('Неверная структура плана');
  if (plan.inspect !== undefined && (!Array.isArray(plan.inspect) || plan.inspect.length)) throw new Error('Изучение недоступно на стадии итогового плана');
  const blocks = plan.blocks ?? [];
  const fills = plan.fills ?? [];
  const clears = plan.clears ?? [];
  if (!Array.isArray(blocks) || !Array.isArray(fills) || !Array.isArray(clears) || clears.length > MAX_FILL_ENTRIES || blocks.length > MAX_BLOCK_ENTRIES
      || fills.length > MAX_FILL_ENTRIES || (blocks.length === 0 && fills.length === 0 && clears.length === 0))
    throw new Error(`Нужен хотя бы один блок (blocks до ${MAX_BLOCK_ENTRIES}, fills до ${MAX_FILL_ENTRIES})`);
  const placed = new Map();
  for (const clear of clears) {
    if (!object(clear) || Object.keys(clear).some(k=>!['from','to'].includes(k))) throw new Error('Неверная очистка');
  }
  for (const fill of [...clears.map(c=>({...c,block:'minecraft:air'})), ...fills]) {
    if (!object(fill) || Object.keys(fill).some(k => !['from','to','block','properties','camo'].includes(k))
        || !Array.isArray(fill.from) || !Array.isArray(fill.to) || fill.from.length !== 3 || fill.to.length !== 3)
      throw new Error('Неверная заливка fill');
    const from = [];
    const to = [];
    for (let i = 0; i < 3; i++) {
      const axis = ['x','y','z'][i];
      const limit = axis === 'x' ? size.x : axis === 'y' ? size.y : size.z;
      from.push(coordinateInBounds(fill.from[i], axis, limit));
      to.push(coordinateInBounds(fill.to[i], axis, limit));
      if (from[i] > to[i]) throw new Error(`from > to по оси ${axis} в заливке`);
    }
    const validated = validateBlockId(fill, context);
    for (let x = from[0]; x <= to[0]; x++)
      for (let y = from[1]; y <= to[1]; y++)
        for (let z = from[2]; z <= to[2]; z++)
          { const key = `${x},${y},${z}`; if (!placed.has(key) && placed.size >= MAX_BLOCKS) throw new Error('Слишком много блоков после раскрытия заливок'); placed.set(key, placement(x,y,z,validated)); }
  }
  for (const block of blocks) {
    if (!object(block) || Object.keys(block).some(k => !['x','y','z','block','properties','camo'].includes(k))) throw new Error('Неверная запись блока');
    for (const axis of ['x','y','z']) {
      const limit = axis === 'x' ? size.x : axis === 'y' ? size.y : size.z;
      coordinateInBounds(block[axis], axis, limit);
    }
    const key = `${block.x},${block.y},${block.z}`;
    if (!placed.has(key) && placed.size >= MAX_BLOCKS) throw new Error(`Слишком много блоков после раскрытия заливок: лимит ${MAX_BLOCKS}`);
    placed.set(key, placement(block.x, block.y, block.z, validateBlockId(block, context)));
  }
  if (placed.size > MAX_BLOCKS) throw new Error(`Слишком много блоков после раскрытия заливок: лимит ${MAX_BLOCKS}`);
  if (plan.design !== undefined) {
    if (!object(plan.design) || Object.keys(plan.design).some(k=>k!=='zones') || !Array.isArray(plan.design.zones) || plan.design.zones.length > 8) throw new Error('Неверный design');
    for (const [index,zone] of plan.design.zones.entries()) {
      const field=`design.zones[${index}]`;
      if (!object(zone)) throw new Error(`${field}: нужен объект функциональной зоны`);
      const extra=Object.keys(zone).filter(k=>!['name','story','access'].includes(k));
      if (extra.length) throw new Error(`${field}: недопустимые поля ${extra.join(', ')}`);
      if (typeof zone.name!=='string' || zone.name.length>120) throw new Error(`${field}.name: нужна строка до 120 символов`);
      if (typeof zone.story!=='string' || zone.story.length>600) throw new Error(`${field}.story: нужна строка до 600 символов`);
      if (!Array.isArray(zone.access) || zone.access.length!==3 || !zone.access.every(Number.isInteger)) throw new Error(`${field}.access: нужна одна плоская координата [x,y,z] из трёх целых чисел, не [[x,y,z]]`);
      try {
        for (let i=0;i<3;i++) coordinateInBounds(zone.access[i],['x','y','z'][i],size[['x','y','z'][i]]);
      } catch(error) { throw new Error(`${field}.access: ${error.message}`); }
    }
  }
  return { blocks: [...placed.values()] };
}
