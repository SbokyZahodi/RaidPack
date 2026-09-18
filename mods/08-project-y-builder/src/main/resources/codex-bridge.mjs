import { createServer } from 'node:http';
import { execFile } from 'node:child_process';
import { existsSync } from 'node:fs';
import { mkdtemp, readFile, readdir, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import assert from 'node:assert/strict';

const children = new Set();

function execWithInput(command, args, input, options = {}) {
  return new Promise((resolve, reject) => {
    let stage = 'запуск Codex';
    let eventError = '';
    const started = Date.now();
    const onEvent = options.onEvent;
    const child = execFile(command, args, { timeout: 600000, maxBuffer: 8 * 1024 * 1024, windowsHide: true, ...options }, (error, stdout, stderr) => {
      children.delete(child);
      if (error) {
        const detail = eventError || stderr.trim().split(/\r?\n/).filter(Boolean).at(-1) || error.code || 'unknown error';
        reject(new Error(error.killed ? `Codex: таймаут после ${Math.round((Date.now()-started)/1000)} с; этап: ${stage}.` : `Codex: ${String(detail).slice(0, 300)}`));
      } else resolve(stdout);
    });
    let pending = '';
    child.stdout.on('data', chunk => {
      pending += chunk;
      let newline;
      while ((newline = pending.indexOf('\n')) >= 0) {
        const line = pending.slice(0, newline); pending = pending.slice(newline + 1);
        try {
          const event = JSON.parse(line);
          if (event.type === 'thread.started') stage = 'сессия запущена';
          if (event.type === 'turn.started') stage = 'генерация плана';
          if (event.type === 'item.started') stage = 'обработка ' + (event.item?.type || 'ответа');
          if (event.type === 'item.completed') stage = 'получен ' + (event.item?.type || 'ответ');
          if (event.type === 'turn.completed') stage = 'завершение процесса';
          if (event.type === 'error' || event.type === 'turn.failed') {
            eventError = event.message || event.error?.message || event.error?.code || JSON.stringify(event.error || event).slice(0, 500);
          }
          if (onEvent) onEvent(event.type, Date.now() - started, event.item?.type);
        } catch { /* Non-JSON child output is allowed in self-tests. */ }
      }
      if (pending.length > 1_000_000) pending = '';
    });
    children.add(child);
    child.stdin.on('error', () => {}); // Early process exit is reported by the callback.
    child.stdin.end(input, 'utf8');
  });
}
const maxBody = 8 * 1024 * 1024;

function prompt(context) {
  const size = context.size || { x: 1, y: 1, z: 1 };
  const detailTarget = Math.max(10, Math.min(36, Math.ceil(size.x * size.z / 4)));
  const palette = (context.palette || []).map(e => typeof e === 'string' ? e : `${e.block}×${e.count}`).join(', ');
  const lines = [];
  lines.push('You are the architect and builder for modded Minecraft 1.20.1 Forge in Project Y — a STALKER-like abandoned Zone. First decide a coherent layout, then encode it. Return ONLY one JSON object with exactly: design, blocks, fills, hollow_boxes, lines, repeats, mirrors, clears. Every key is required; use [] when unused. No markdown or commentary.');
  lines.push('SETTING (always applies unless the task explicitly asks for clean/new/cozy/vanilla/showroom): this is a forgotten post-Soviet Zone — derelict labs, looted warehouses, stalker rest stops. Treat generic verbs such as furnish/decorate/arrange (обустрой/обставь/оформи) as environmental storytelling, not a checklist of household furniture. Convey abandonment through the construction itself: worn concrete/brick/metal, patched or partly missing surfaces, rust and grime via block choice, broken/damaged ZCraft furniture (broken_chair_*, broken_table_*, brickbroken_*, old_*, trash_bag_*, blood_1), crooked asymmetry, cluttered corners, empty or toppled shelves and traces of looting. Make the scene layered and inhabited rather than sparse, while preserving readable paths and a few breathing spaces. Never build a clean IKEA showroom or neat rows of vanilla beds/barrels/chests/furnaces as decoration.');
  lines.push(`SPACE: coordinates are relative to selection min and 0-based. Size x:${size.x} y:${size.y} z:${size.z}; valid maxima ${size.x-1},${size.y-1},${size.z-1}. +X=east, -X=west, +Z=south, -Z=north, +Y=up. Preserve entrances and two-block-high walking routes. Never obstruct protected anchors. Place only new or changed blocks. Up to 8192 changed positions after expansion.`);
  lines.push('DESIGN: {"summary":"former use; what happened here; focal composition and supporting evidence","entrances":[[x,y,z]],"zones":[{"name":"story beat, not furniture category","purpose":"how this area supports the same scene","from":[x,y,z],"to":[x,y,z]}]}. Before placing blocks, infer clues from the existing room; if there are none and TASK is generic, choose ONE plausible former use (checkpoint, looted office, field clinic, workshop, guard post, shelter or utility room) and ONE specific abandonment event. Commit to them instead of mixing themes. Entrances are feet-level walkable cells. Every functional zone must contain walkable space reachable from an entrance.');
  lines.push(`COMPOSITION AND DENSITY: Build one readable focal cluster visible from the main entrance plus two to four supporting clusters distributed between the perimeter, corners and circulation route. For this ${size.x}×${size.z} footprint, aim for about ${detailTarget} individual ZCraft decor/detail placements in addition to structural fills; use fewer only when existing geometry or safe circulation truly prevents it. Put roughly one third to one half of those details on or immediately above the floor as irregular evidence clusters: scattered papers/newspapers, bottles/cans, broken brick or rubble, trash bags, dropped containers, fallen doors, loose boards or pallets chosen from the real catalog. Furniture must be less than half of the detail count. NEVER place chairs, tables, desks or beds on top of one another and never use furniture as a pile, barricade or substitute for floor debris. Use short trails, corner accumulations and spill patterns with varied gaps, never an even grid or uniform random noise. Arrange every cluster causally: a chair belongs to a purposeful desk, opened containers create a looting spill, debris leads from localized damage, personal litter marks where someone stayed. Repeat related small props inside a cluster when that makes the trace readable. Preserve a clear two-block-high route, but do not leave the rest of the room bare. Use architecture and localized damage alongside clutter. These density, floor-clutter and no-stacked-furniture rules are validated and rejected plans must be revised.`);
  lines.push('OPERATIONS: fills are inclusive solid boxes. hollow_boxes create only the shell of an inclusive box using thickness. lines are axis-aligned inclusive lines. repeats place one block from start, adding step each time for count placements. mirrors copy already planned set-blocks inside from/to across axis x or z at plane (integer or half-integer) and correct mirrored facing/hinge/shape properties. clears are inclusive boxes to turn into air; use them only for requested openings/remodelling. Operation order is fills, hollow_boxes, lines, repeats, mirrors, clears, then individual blocks; later stages win. Use blocks only for detail.');
  lines.push('BLOCK RULES: NEVER set air, liquids, bedrock, barrier, command/structure blocks, jigsaw, spawners, portals, piston heads or fire. Use clears instead of air. Doors, beds and tall plants: output only the lower/foot coordinate; the server creates the other half. Every block operation requires properties as [{"name":"facing","value":"north"}]; use [] for defaults. Never provide half or bed part. Ensure every attached/decorative block has support in the final plan.');
  lines.push(`PALETTE (blocks present in this room, guaranteed to exist — prefer them for the shell): ${palette || '(empty room, use structure + ZCraft IDs)'}. You may also use other minecraft:* IDs you are confident exist in 1.20.1${context.state_palette ? ', and block IDs already listed in state_palette below' : ''} — mainly for structure/shell (concrete, bricks, stone, planks, glass, doors). FURNITURE RULE: for all furniture/decor/storage/lighting always prefer zcraft_decorations IDs from RELEVANT MODDED BLOCKS over vanilla equivalents (ZCraft crates, military boxes, broken tables/chairs, old wardrobes instead of minecraft:bed/barrel/chest/furnace). Vanilla furniture only when the task explicitly asks for vanilla/new, or when no ZCraft analogue exists. Use ONLY IDs from palette, relevant modded catalog, state_palette or well-known minecraft:* — invented mod IDs fail validation.`);
  const moddedCatalog = context.modded_catalog || [];
  if (moddedCatalog.length > 0) {
    lines.push(`RELEVANT MODDED BLOCKS (all guaranteed registered; properties list valid values): ${JSON.stringify(moddedCatalog)}`);
  }
  if (context.geometry_omitted) {
    lines.push('ROOM: snapshot omitted (room too complex to encode); work around existing blocks using the palette.');
  } else {
    lines.push(`ROOM: decode geometry_runs using state_palette and geometry_order ("${context.geometry_order || ''}"). state_palette=${JSON.stringify(context.state_palette || [])} runs=${JSON.stringify(context.geometry_runs || [])}`);
  }
  if (context.scene) lines.push(`DERIVED SCENE (prefer this over manually decoding RLE): ${JSON.stringify(context.scene)}`);
  if (context.halo) lines.push(`TWO-BLOCK OUTSIDE HALO (sparse non-air coordinates may be outside selection bounds): ${JSON.stringify(context.halo)}`);
  if (context.player_context) lines.push(`PLAYER/ORIENTATION: ${JSON.stringify(context.player_context)}`);
  if (context.feedback && Array.isArray(context.feedback.errors) && context.feedback.errors.length > 0) {
    lines.push(`PREVIOUS PLAN REJECTED: ${context.feedback.errors.join(' | ')}. Revise the full previous compact plan, changing only what is necessary: ${(context.feedback.previous || '').slice(0, 20000)}`);
  }
  lines.push('EXAMPLE (composition and density, not a template): {"design":{"summary":"Former document checkpoint abandoned during a forced evacuation; the focal desk controls the entrance while spilled files, litter and breach rubble show the hurried departure","entrances":[[3,1,4]],"zones":[{"name":"checkpoint focal beat","purpose":"a battered duty desk faces and explains control of the entrance","from":[0,1,0],"to":[2,2,2]},{"name":"evacuation trail","purpose":"scattered files and personal litter lead toward the exit","from":[0,1,2],"to":[3,1,3]},{"name":"breach debris","purpose":"a tight rubble cluster explains how the room was entered and looted","from":[4,1,0],"to":[4,1,2]}]},"blocks":[{"x":1,"y":1,"z":1,"block":"zcraft_decorations:broken_table_1","properties":[]},{"x":1,"y":1,"z":2,"block":"zcraft_decorations:broken_chair_1","properties":[]},{"x":2,"y":1,"z":1,"block":"zcraft_decorations:filebox_1","properties":[]},{"x":2,"y":1,"z":2,"block":"zcraft_decorations:paper_1","properties":[]},{"x":2,"y":1,"z":3,"block":"zcraft_decorations:paper_2","properties":[]},{"x":3,"y":1,"z":3,"block":"zcraft_decorations:newspaper_1","properties":[]},{"x":0,"y":1,"z":2,"block":"zcraft_decorations:beer_bottle_1","properties":[]},{"x":0,"y":1,"z":3,"block":"zcraft_decorations:beer_bottle_2","properties":[]},{"x":4,"y":1,"z":0,"block":"zcraft_decorations:brickbroken_1","properties":[]},{"x":4,"y":1,"z":1,"block":"zcraft_decorations:brickbroken_2","properties":[]},{"x":4,"y":1,"z":2,"block":"zcraft_decorations:brickbroken_3","properties":[]}],"fills":[{"from":[0,0,0],"to":[4,0,4],"block":"minecraft:stone_bricks","properties":[]}],"hollow_boxes":[],"lines":[],"repeats":[],"mirrors":[],"clears":[{"from":[3,1,4],"to":[3,2,4]}]}');
  lines.push(`TASK: ${context.request || ''}`);
  return lines.join('\n');
}

const ID_PATTERN = /^[a-z0-9_.-]+:[a-z0-9_/.-]+$/;
const MAX_BLOCKS = 8192;        // total placements after fill expansion
const MAX_BLOCK_ENTRIES = 8192; // raw "blocks" entries in the model answer
const MAX_FILL_ENTRIES = 512;   // raw "fills" entries in the model answer
const PLAN_KEYS = ['design', 'blocks', 'fills', 'hollow_boxes', 'lines', 'repeats', 'mirrors', 'clears'];

function validateBlockId(block) {
  const object = value => value !== null && typeof value === 'object' && !Array.isArray(value);
  // Существование ID проверяет сервер по реестру Forge (там же denylist); мост ловит только мусорный формат.
  if (typeof block.block !== 'string' || !ID_PATTERN.test(block.block)) throw new Error(`Мусорный ID блока: ${String(block.block).slice(0, 80)}`);
  if (block.properties !== undefined) {
    let properties = block.properties;
    if (Array.isArray(properties)) {
      const converted = {};
      for (const entry of properties) {
        if (!object(entry) || Object.keys(entry).some(k => !['name','value'].includes(k))
            || typeof entry.name !== 'string' || typeof entry.value !== 'string' || entry.name in converted)
          throw new Error('Неверная запись properties');
        converted[entry.name] = entry.value;
      }
      properties = converted;
    }
    if (!object(properties)) throw new Error('Неверные свойства');
    for (const [name, value] of Object.entries(properties)) {
      if (typeof value !== 'string' || !/^[a-z0-9_]+$/.test(name)) throw new Error(`Недопустимое свойство блока: ${name}`);
    }
    return { block: block.block, properties };
  }
  return { block: block.block };
}

function coordinateInBounds(value, axis, limit) {
  if (!Number.isInteger(value) || value < 0 || value >= limit) throw new Error(`Неверная координата ${axis}=${value} при размере ${limit}`);
  return value;
}

function placement(x, y, z, validated) {
  return { x, y, z, block: validated.block, ...(validated.properties && Object.keys(validated.properties).length > 0 ? { properties: validated.properties } : {}) };
}

function mirroredBlock(block, axis) {
  const validated = validateBlockId(block);
  if (!validated.properties) return validated;
  const properties = { ...validated.properties };
  if (axis === 'x' && properties.facing === 'east') properties.facing = 'west';
  else if (axis === 'x' && properties.facing === 'west') properties.facing = 'east';
  else if (axis === 'z' && properties.facing === 'north') properties.facing = 'south';
  else if (axis === 'z' && properties.facing === 'south') properties.facing = 'north';
  if (properties.hinge === 'left') properties.hinge = 'right';
  else if (properties.hinge === 'right') properties.hinge = 'left';
  if (typeof properties.shape === 'string') {
    properties.shape = properties.shape.replace('left', '#').replace('right', 'left').replace('#', 'right');
  }
  return { block: validated.block, properties };
}

/** Expands compact architectural operations into one authoritative change set. */
function validatePlan(plan, context) {
  const size = context.size || { x: 1, y: 1, z: 1 };
  const object = value => value !== null && typeof value === 'object' && !Array.isArray(value);
  if (!object(plan) || PLAN_KEYS.some(k => !(k in plan)) || Object.keys(plan).some(k => !PLAN_KEYS.includes(k)))
    throw new Error('Неверная структура плана: нужны design, blocks, fills, hollow_boxes, lines, repeats, mirrors, clears');
  for (const key of PLAN_KEYS.slice(1)) if (!Array.isArray(plan[key])) throw new Error(`${key} должен быть массивом`);
  if (plan.blocks.length > MAX_BLOCK_ENTRIES || plan.fills.length > MAX_FILL_ENTRIES
      || plan.hollow_boxes.length > 256 || plan.lines.length > 512 || plan.repeats.length > 512 || plan.mirrors.length > 64 || plan.clears.length > 512)
    throw new Error('Слишком много операций в плане');
  const coordinate = (value, label) => {
    if (!Array.isArray(value) || value.length !== 3) throw new Error(`${label}: нужна координата [x,y,z]`);
    return value.map((entry, i) => coordinateInBounds(entry, ['x','y','z'][i], [size.x,size.y,size.z][i]));
  };
  const region = (value, label) => {
    if (!object(value) || !Array.isArray(value.from) || !Array.isArray(value.to)) throw new Error(`${label}: неверная область`);
    const from = coordinate(value.from, label + '.from');
    const to = coordinate(value.to, label + '.to');
    if (from.some((entry, i) => entry > to[i])) throw new Error(`${label}: from > to`);
    return { from, to };
  };
  const design = plan.design;
  if (!object(design) || Object.keys(design).some(k => !['summary','entrances','zones'].includes(k))
      || typeof design.summary !== 'string' || !design.summary.trim() || !Array.isArray(design.entrances) || !Array.isArray(design.zones))
    throw new Error('Неверный design');
  const entrances = design.entrances.map((entry, i) => coordinate(entry, `design.entrances[${i}]`));
  const zones = design.zones.map((zone, i) => {
    if (!object(zone) || Object.keys(zone).some(k => !['name','purpose','from','to'].includes(k))
        || typeof zone.name !== 'string' || !zone.name.trim() || typeof zone.purpose !== 'string' || !zone.purpose.trim())
      throw new Error(`Неверная зона design.zones[${i}]`);
    return { name: zone.name, purpose: zone.purpose, ...region(zone, `design.zones[${i}]`) };
  });
  const placed = new Map();
  const cleared = new Map();
  const put = (x, y, z, validated) => {
    const key = `${x},${y},${z}`;
    cleared.delete(key);
    placed.set(key, placement(x, y, z, validated));
  };
  const putRegion = (bounds, validated) => {
    for (let x = bounds.from[0]; x <= bounds.to[0]; x++)
      for (let y = bounds.from[1]; y <= bounds.to[1]; y++)
        for (let z = bounds.from[2]; z <= bounds.to[2]; z++) put(x, y, z, validated);
  };
  for (const [i, fill] of plan.fills.entries()) {
    if (!object(fill) || Object.keys(fill).some(k => !['from','to','block','properties'].includes(k))) throw new Error(`Неверный fills[${i}]`);
    putRegion(region(fill, `fills[${i}]`), validateBlockId(fill));
  }
  for (const [i, box] of plan.hollow_boxes.entries()) {
    if (!object(box) || Object.keys(box).some(k => !['from','to','thickness','block','properties'].includes(k))
        || !Number.isInteger(box.thickness) || box.thickness < 1 || box.thickness > 8) throw new Error(`Неверный hollow_boxes[${i}]`);
    const { from, to } = region(box, `hollow_boxes[${i}]`);
    const validated = validateBlockId(box);
    for (let x = from[0]; x <= to[0]; x++) for (let y = from[1]; y <= to[1]; y++) for (let z = from[2]; z <= to[2]; z++) {
      const shell = [x,y,z].some((value, axis) => value - from[axis] < box.thickness || to[axis] - value < box.thickness);
      if (shell) put(x, y, z, validated);
    }
  }
  for (const [i, line] of plan.lines.entries()) {
    if (!object(line) || Object.keys(line).some(k => !['from','to','block','properties'].includes(k))) throw new Error(`Неверный lines[${i}]`);
    const { from, to } = region(line, `lines[${i}]`);
    if (from.filter((entry, axis) => entry !== to[axis]).length > 1) throw new Error(`lines[${i}] должен идти по одной оси`);
    const validated = validateBlockId(line);
    const length = Math.max(...to.map((entry, axis) => entry - from[axis]));
    for (let step = 0; step <= length; step++) put(...from.map((entry, axis) => entry + (to[axis] === entry ? 0 : step)), validated);
  }
  for (const [i, repeat] of plan.repeats.entries()) {
    if (!object(repeat) || Object.keys(repeat).some(k => !['start','step','count','block','properties'].includes(k))) throw new Error(`Неверный repeats[${i}]`);
    const start = coordinate(repeat.start, `repeats[${i}].start`);
    if (!Array.isArray(repeat.step) || repeat.step.length !== 3 || repeat.step.some(n => !Number.isInteger(n))
        || repeat.step.every(n => n === 0) || !Number.isInteger(repeat.count) || repeat.count < 1 || repeat.count > 512)
      throw new Error(`Неверный шаг/count repeats[${i}]`);
    const validated = validateBlockId(repeat);
    for (let n = 0; n < repeat.count; n++) {
      const at = start.map((entry, axis) => entry + repeat.step[axis] * n);
      coordinate(at, `repeats[${i}]#${n}`);
      put(...at, validated);
    }
  }
  for (const [i, mirror] of plan.mirrors.entries()) {
    if (!object(mirror) || Object.keys(mirror).some(k => !['from','to','axis','plane'].includes(k))
        || !['x','z'].includes(mirror.axis) || typeof mirror.plane !== 'number' || !Number.isFinite(mirror.plane))
      throw new Error(`Неверный mirrors[${i}]`);
    const { from, to } = region(mirror, `mirrors[${i}]`);
    const axis = mirror.axis === 'x' ? 0 : 2;
    const source = [...placed.values()].filter(block => [block.x,block.y,block.z].every((entry, a) => entry >= from[a] && entry <= to[a]));
    for (const block of source) {
      const at = [block.x, block.y, block.z];
      at[axis] = 2 * mirror.plane - at[axis];
      coordinate(at, `mirrors[${i}] result`);
      put(...at, mirroredBlock(block, mirror.axis));
    }
  }
  for (const [i, clear] of plan.clears.entries()) {
    if (!object(clear) || Object.keys(clear).some(k => !['from','to'].includes(k))) throw new Error(`Неверный clears[${i}]`);
    const { from, to } = region(clear, `clears[${i}]`);
    for (let x = from[0]; x <= to[0]; x++) for (let y = from[1]; y <= to[1]; y++) for (let z = from[2]; z <= to[2]; z++) {
      const key = `${x},${y},${z}`;
      placed.delete(key);
      cleared.set(key, { x, y, z });
    }
  }
  for (const [i, block] of plan.blocks.entries()) {
    if (!object(block) || Object.keys(block).some(k => !['x','y','z','block','properties'].includes(k))) throw new Error(`Неверный blocks[${i}]`);
    const at = coordinate([block.x, block.y, block.z], `blocks[${i}]`);
    put(...at, validateBlockId(block));
  }
  if (placed.size + cleared.size === 0) throw new Error('План не содержит изменений');
  if (placed.size + cleared.size > MAX_BLOCKS) throw new Error(`Слишком много изменений после раскрытия операций: лимит ${MAX_BLOCKS}`);
  return { source: plan, design: { summary: design.summary, entrances, zones }, blocks: [...placed.values()], clears: [...cleared.values()] };
}

async function codexCommand() {
  if (process.env.CODEX_CLI_PATH && existsSync(process.env.CODEX_CLI_PATH)) return process.env.CODEX_CLI_PATH;
  const bin = join(process.env.LOCALAPPDATA || '', 'OpenAI', 'Codex', 'bin');
  try {
    const releases = await readdir(bin, { withFileTypes: true });
    for (const release of releases) {
      const executable = join(bin, release.name, process.platform === 'win32' ? 'codex.exe' : 'codex');
      if (release.isDirectory() && existsSync(executable)) return executable;
    }
  } catch { /* fall back to PATH for non-Desktop installations */ }
  return process.platform === 'win32' ? 'codex.exe' : 'codex';
}

/** Тайминги идут в stderr, который наследуется в лог игры (redirectError INHERIT у моста). */
function logTiming(payload) {
  try { console.error('[project-y-builder] TIMING ' + JSON.stringify(payload)); } catch { /* лог не должен ронять запрос */ }
}

async function plan(context) {
  const started = Date.now();
  const promptText = prompt(context);
  const model = process.env.CODEX_MODEL || 'gpt-6-astra';
  const reasoning = process.env.CODEX_REASONING || 'medium';
  // Метки стадий Codex (мс от старта exec): thread.started = процесс и сессия,
  // turn.started = конец префилла и начало генерации, turn.completed = весь ответ готов.
  const marks = {};
  const itemCounts = {};
  const onEvent = (type, elapsed, itemType) => {
    if (marks[type] === undefined) marks[type] = elapsed;
    if (type === 'item.completed' && itemType) itemCounts[itemType] = (itemCounts[itemType] || 0) + 1;
  };
  const baseTiming = () => ({
    outcome: 'ok', model, reasoning, prompt_chars: promptText.length,
    marks, itemCounts, codex_ms: Date.now() - started,
  });
  const dir = await mkdtemp(join(tmpdir(), 'project-y-codex-'));
  const output = join(dir, 'plan.json');
  try {
    const codex = await codexCommand();
    const baseArgs = ['exec', '--json', '--ephemeral', '--skip-git-repo-check', '--sandbox', 'read-only'];
    // Дефолт модуля: gpt-6-astra со средним рассуждением — настройки модуля
    // не наследуются молча из глобального config.toml.
    baseArgs.push('-m', model);
    baseArgs.push('-c', `model_reasoning_effort="${reasoning}"`);
    const schema = join(process.cwd(), 'plan-schema.json');
    const withSchema = existsSync(schema) ? [...baseArgs, '--output-schema', schema] : null;
    let stdout = '';
    let ranWithSchema = false;
    if (withSchema) {
      try {
        stdout = await execWithInput(codex, [...withSchema, '-o', output, '-'], promptText, { onEvent });
        ranWithSchema = true;
      } catch (error) {
        // Старый Codex без флага --output-schema или с несовместимой схемой: повторяем без
        // схемы, дальше сработает extractJson.
        if (!/unknown|unexpected|unrecognized|no such option|schema/i.test(error.message)) throw error;
        console.error('[project-y-builder] output schema unavailable, fallback to validated JSON: ' + String(error.message).slice(0, 500));
      }
    }
    if (!ranWithSchema) stdout = await execWithInput(codex, [...baseArgs, '-o', output, '-'], promptText, { onEvent });
    let fileText = '';
    try { fileText = await readFile(output, 'utf8'); } catch { /* Codex мог не создать файл */ }
    // -o пишет plain-text финального сообщения модели, а не гарантированный JSON,
    // поэтому кандидаты: файл, затем последний agent_message из stdout JSONL.
    const candidates = [fileText, ...agentMessages(stdout).reverse()].filter(raw => raw && raw.trim());
    if (candidates.length === 0) throw new Error('Codex вернул пустой ответ (нет -o файла и agent_message в stdout)');
    let lastError = null;
    for (const raw of candidates) {
      try {
        const { plan: parsed } = parsePlanJson(raw);
        const validated = JSON.stringify(validatePlan(parsed, context));
        const expanded = JSON.parse(validated);
        logTiming({ ...baseTiming(), output_chars: raw.length,
          blocks: expanded.blocks.length, clears: expanded.clears.length });
        return validated;
      } catch (error) { lastError = error; }
    }
    await saveRaw(fileText || candidates[0] || stdout);
    throw lastError;
  } catch (error) {
    logTiming({ ...baseTiming(), outcome: 'error', error: String(error?.message || error).slice(0, 200) });
    throw error;
  } finally {
    await rm(dir, { recursive: true, force: true });
  }
}

/** Вырезает JSON плана из plain-text ответа: снимает markdown-fences, преамбулы и висячие запятые. */
function extractJson(text) {
  let candidate = String(text ?? '');
  const fenced = candidate.match(/```(?:json)?\s*([\s\S]*?)```/i);
  if (fenced) candidate = fenced[1];
  const start = candidate.indexOf('{');
  const end = candidate.lastIndexOf('}');
  if (start < 0 || end <= start) throw new Error('В ответе Codex нет JSON-объекта; начало ответа: ' + snippet(candidate, 0));
  candidate = candidate.slice(start, end + 1);
  candidate = candidate.replace(/,\s*([}\]])/g, '$1');
  return candidate;
}

function parsePlanJson(text) {
  const candidate = extractJson(text);
  try {
    return { plan: JSON.parse(candidate), canonical: candidate };
  } catch (error) {
    throw new Error(`Битый JSON от Codex: ${error.message}; фрагмент: ${snippet(candidate, errorPosition(error.message))}`);
  }
}

function errorPosition(message) {
  const match = /position (\d+)/i.exec(String(message || ''));
  return match ? Number(match[1]) : 0;
}

/** Окрестность позиции ошибки (или начало текста) для диагностики без дампа всего плана в чат. */
function snippet(text, position) {
  const value = String(text ?? '').replace(/\s+/g, ' ');
  if (value.length <= 240) return value || '<пусто>';
  const center = Math.min(Math.max(Number(position) || 0, 0), value.length);
  const from = Math.max(0, center - 120);
  const head = from > 0 ? '…' : '';
  const tail = from + 240 < value.length ? '…' : '';
  return head + value.slice(from, from + 240) + tail;
}

/** Последние текстовые сообщения агента из stdout JSONL (`codex exec --json`). Формат событий нестабилен, собираем эвристически. */
function agentMessages(stdout) {
  const result = [];
  for (const line of String(stdout ?? '').split(/\r?\n/)) {
    if (!line.trim()) continue;
    let event;
    try { event = JSON.parse(line); } catch { continue; }
    if (event?.type !== 'item.completed' || event?.item == null) continue;
    const item = event.item;
    if (typeof item.text === 'string' && item.text.trim()) result.push(item.text);
    else if (typeof item.content === 'string' && item.content.trim()) result.push(item.content);
  }
  return result;
}

/** Сохраняет сырой ответ для разбора руками; путь пишется в лог сервера при ошибке валидации. */
async function saveRaw(text) {
  try {
    const path = join(process.cwd(), 'last-plan-raw.txt');
    await writeFile(path, String(text ?? '').slice(0, 200_000), 'utf8');
  } catch { /* диагностика не должна ронять запрос */ }
}

if (process.argv.includes('--smoke-test')) {
  const context = {request:'Place four stone blocks in distinct positions. Return only the plan, do not use tools.',size:{x:11,y:4,z:27},palette:[{block:'minecraft:stone',count:1180}],state_palette:[{block:'minecraft:air',properties:{}}],geometry_runs:[[0,1188]],geometry_order:'x fastest, then z, then y',catalog:{'minecraft:stone':{properties:{}}}};
  const started = Date.now();
  const result = JSON.parse(await plan(context));
  assert.ok(Array.isArray(result.blocks) && Array.isArray(result.clears));
  console.log(`Real Codex plan validated in ${Math.round((Date.now()-started)/1000)} seconds`);
} else if (process.argv.includes('--self-test')) {
  const input = 'Запрос с "кавычками" и новой строкой\nтест';
  const result = await execWithInput(process.execPath, ['-e', 'process.stdin.setEncoding("utf8"); let text=""; process.stdin.on("data", c => text+=c); process.stdin.on("end", () => process.stdout.write(text));'], input, { timeout: 3000 });
  if (result !== input) throw new Error('stdin transfer failed');
  await assert.rejects(execWithInput(process.execPath, ['-e', 'console.log(JSON.stringify({type:"turn.started"}));setTimeout(()=>{},10000)'], '', {timeout:300}), /таймаут.*генерация плана/);
  const context = {request:'decorate',size:{x:3,y:3,z:3},palette:[{block:'minecraft:test',count:5}]};
  const emptyPlan = () => ({design:{summary:'test design',entrances:[],zones:[]},blocks:[],fills:[],hollow_boxes:[],lines:[],repeats:[],mirrors:[],clears:[]});
  const good = {...emptyPlan(),blocks:[{x:0,y:1,z:2,block:'minecraft:test',properties:{facing:'south'}}]};
  validatePlan(good,context);
  for (const bad of [null, [], {}, emptyPlan(), {...emptyPlan(),blocks:[{...good.blocks[0],x:0.5}]}, {...emptyPlan(),blocks:[{...good.blocks[0],x:'0'}]}, {...emptyPlan(),blocks:[{...good.blocks[0],x:3}]}, {...emptyPlan(),blocks:[{...good.blocks[0],properties:{facing:3}}]}, {...emptyPlan(),blocks:[{...good.blocks[0],block:'no-namespace'}]}, {...emptyPlan(),blocks:[{...good.blocks[0],block:42}]}]) assert.throws(()=>validatePlan(bad,context));
  // Повтор координат больше не ошибка: поздняя запись перекрывает раннюю.
  const overridden = validatePlan({...emptyPlan(),blocks:[good.blocks[0],{...good.blocks[0],block:'minecraft:test2'}]}, context);
  assert.equal(overridden.blocks.length, 1);
  assert.equal(overridden.blocks[0].block, 'minecraft:test2');
  // fills: заливка раскрывается, отдельные blocks перекрывают заливку.
  const withFill = validatePlan({...emptyPlan(),blocks:[{x:0,y:0,z:0,block:'minecraft:test',properties:{facing:'south'}}],fills:[{from:[0,0,0],to:[2,0,2],block:'minecraft:test'}]}, context);
  assert.equal(withFill.blocks.length, 9);
  assert.deepEqual(withFill.blocks.filter(b => b.x===0 && b.y===0 && b.z===0), [{x:0,y:0,z:0,block:'minecraft:test',properties:{facing:'south'}}]);
  const fillOnly = validatePlan({...emptyPlan(),fills:[{from:[0,0,0],to:[0,0,0],block:'minecraft:test'}]}, context);
  assert.equal(fillOnly.blocks.length, 1);
  assert.deepEqual(fillOnly.blocks[0], {x:0,y:0,z:0,block:'minecraft:test'});
  for (const fill of [{from:[0,0,0],to:[3,0,0],block:'minecraft:test'}, {from:[1,0,0],to:[0,0,0],block:'minecraft:test'}, {from:[0,0,0],to:[0,0,0],block:'no-namespace'}, {from:[0,0],to:[0,0,0],block:'minecraft:test'}, {from:[0,0,0],to:[0,0,0]}, {from:'0,0,0',to:[0,0,0],block:'minecraft:test'}]) assert.throws(()=>validatePlan({...emptyPlan(),fills:[fill]},context));
  const primitives = validatePlan({...emptyPlan(),
    blocks:[{x:1,y:0,z:1,block:'minecraft:detail'}],
    fills:[{from:[0,0,0],to:[0,0,1],block:'minecraft:fill'}],
    hollow_boxes:[{from:[0,0,0],to:[2,2,2],thickness:1,block:'minecraft:shell'}],
    lines:[{from:[0,1,0],to:[2,1,0],block:'minecraft:line'}],
    repeats:[{start:[0,2,0],step:[1,0,1],count:3,block:'minecraft:repeat'}],
    mirrors:[{from:[0,0,0],to:[0,2,1],axis:'x',plane:1}],
    clears:[{from:[0,0,1],to:[0,0,1]}]}, context);
  assert.equal(primitives.clears.length, 1);
  assert.equal(primitives.blocks.some(b => b.x===1 && b.y===1 && b.z===1 && b.block==='minecraft:shell'), false);
  const mirroredFacing = validatePlan({...emptyPlan(), lines:[{from:[0,0,0],to:[0,0,0],block:'minecraft:stairs',properties:{facing:'east',shape:'inner_left'}}], mirrors:[{from:[0,0,0],to:[0,0,0],axis:'x',plane:1}]}, context);
  assert.deepEqual(mirroredFacing.blocks.find(b => b.x===2).properties, {facing:'west',shape:'inner_right'});
  // extractJson: markdown-fences, преамбула и висячие запятые не должны ронять разбор.
  const canonical = JSON.stringify(good);
  assert.deepEqual(parsePlanJson('```json\n' + canonical + '\n```').plan, good);
  assert.deepEqual(parsePlanJson('Here is your plan:\n' + canonical + '\nEnjoy!').plan, good);
  assert.deepEqual(parsePlanJson('{"blocks":[{"x":0,"y":1,"z":2,"block":"minecraft:test","properties":{"facing":"south",},}]}').plan,
    {blocks:[{x:0,y:1,z:2,block:'minecraft:test',properties:{facing:'south'}}]});
  assert.throws(() => parsePlanJson('no json here'), /нет JSON-объекта/);
  try { parsePlanJson('{"blocks": difficulty}'); assert.fail('ожидалась ошибка битого JSON'); }
  catch (error) { assert.match(error.message, /Битый JSON от Codex/); }
  // agentMessages: собираем последнее текстовое сообщение из JSONL.
  const jsonl = '{"type":"thread.started"}\nnot json\n{"type":"item.completed","item":{"type":"agent_message","text":"' + canonical.replace(/"/g, '\\"') + '"}}\n';
  assert.deepEqual(agentMessages(jsonl), [canonical]);
  assert.deepEqual(agentMessages(''), []);
  // Надмировой стиль и ZCraft применяются даже к нейтральному запросу.
  const promptText = prompt({request:'Обустрой комнату',size:{x:5,y:3,z:5},palette:[{block:'minecraft:oak_planks',count:9}],modded_catalog:[{id:'zcraft_decorations:sfz_cangkuxiangzi',name:'crate',properties:{facing:['north','south']}}],feedback:{errors:['Неизвестные блоки (1): foo:bar'],previous:'{"blocks":[]}'}});
  assert.match(promptText, /oak_planks/);
  assert.match(promptText, /foo:bar/);
  assert.match(promptText, /EXAMPLE/);
  assert.match(promptText, /environmental storytelling/);
  assert.match(promptText, /always prefer zcraft_decorations/);
  assert.match(promptText, /choose ONE plausible former use/);
  assert.match(promptText, /aim for about 10 individual ZCraft decor\/detail placements/);
  assert.match(promptText, /one third to one half.*on or immediately above the floor/);
  assert.match(promptText, /NEVER place chairs, tables, desks or beds on top of one another/);
  assert.match(promptText, /Former document checkpoint abandoned during a forced evacuation/);
  // Без модового каталога секция отсутствует, но промпт валиден.
  assert.doesNotMatch(prompt({request:'x',size:{x:1,y:1,z:1},palette:[]}), /\nRELEVANT MODDED BLOCKS \(/);
  console.log('stdin EOF/UTF-8 and plan validation: passed');
} else createServer(async (request, response) => {
  if (!process.env.PROJECT_Y_BRIDGE_TOKEN || request.headers.authorization !== `Bearer ${process.env.PROJECT_Y_BRIDGE_TOKEN}`) { response.writeHead(403).end(); return; }
  if (request.method !== 'POST' || request.url !== '/build') { response.writeHead(404).end(); return; }
  try {
    let length = 0; const chunks = [];
    for await (const chunk of request) { length += chunk.length; if (length > maxBody) { response.writeHead(413).end(); return; } chunks.push(chunk); }
    const context = JSON.parse(Buffer.concat(chunks).toString('utf8'));
    if (!context.size || !Array.isArray(context.palette) || typeof context.request !== 'string') throw new Error('Неверный контекст');
    const result = await plan(context);
    response.writeHead(200, { 'Content-Type': 'application/json' }).end(result);
  } catch (error) {
    response.writeHead(502, { 'Content-Type': 'text/plain; charset=utf-8' }).end(error.message || String(error));
  }
}).listen(0, '127.0.0.1', function () {
  console.log(`READY ${this.address().port}`);
  process.stdin.resume();
  process.stdin.on('end', () => { for (const child of children) child.kill(); this.close(); process.exit(0); });
});
