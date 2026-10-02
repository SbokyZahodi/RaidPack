import { createServer } from 'node:http';
import { execFile } from 'node:child_process';
import { existsSync } from 'node:fs';
import { mkdtemp, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import assert from 'node:assert/strict';

const children = new Set();

function execWithInput(command, args, input, options = {}) {
  return new Promise((resolve, reject) => {
    let stage = 'запуск OpenCode';
    let eventError = '';
    const started = Date.now();
    const onEvent = options.onEvent;
    const child = execFile(command, args, { timeout: 600000, maxBuffer: 8 * 1024 * 1024, windowsHide: true, ...options }, (error, stdout, stderr) => {
      children.delete(child);
      if (error) {
        const detail = eventError || stderr.trim().split(/\r?\n/).filter(Boolean).at(-1) || error.code || 'unknown error';
        reject(new Error(error.killed ? `OpenCode: таймаут после ${Math.round((Date.now()-started)/1000)} с; этап: ${stage}.` : `OpenCode: ${String(detail).slice(0, 300)}`));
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
          if (event.type === 'step_start') stage = 'сессия запущена';
          if (event.type === 'text') stage = 'генерация ответа';
          if (event.type === 'tool') stage = 'обработка инструмента';
          if (event.type === 'step_finish') stage = 'завершение процесса';
          if (event.type === 'error') {
            eventError = event.error?.data?.message || event.error?.message || event.message || JSON.stringify(event.error || event).slice(0, 500);
          }
          if (onEvent) onEvent(event.type, Date.now() - started, event.part?.type);
        } catch { /* Non-JSON child output is allowed in self-tests. */ }
      }
      if (pending.length > 1_000_000) pending = '';
    });
    children.add(child);
    child.stdin.on('error', () => {}); // Early process exit is reported by the callback.
    child.stdin.end(input ?? '', 'utf8');
  });
}
const maxBody = 8 * 1024 * 1024;

function prompt(context) {
  const size = context.size || { x: 1, y: 1, z: 1 };
  const palette = (context.palette || []).map(e => typeof e === 'string' ? e : `${e.block}×${e.count}`).join(', ');
  const lines = [];
  lines.push('You are a STALKER Zone set-dresser for modded Minecraft 1.20.1 (Forge). Return ONLY a JSON object {"blocks":[...],"fills":[...]}. "blocks" are single detailed placements: {"x":0,"y":0,"z":0,"block":"minecraft:stone","properties":{}}. "fills" are whole rectangular boxes filled with one block, inclusive bounds: {"from":[0,0,0],"to":[4,0,4],"block":"minecraft:stone","properties":{}}. Always include both keys, use [] when empty. No markdown, no fences, no commentary.');
  lines.push(`FORMAT: use a fill for EVERY uniform rectangular area (floors, walls, ceilings) — one fill replaces hundreds of entries; "blocks" only for individual placements. Up to 8192 placements after expansion. Integer coordinates relative to selection min, 0-based inside size x:${size.x} y:${size.y} z:${size.z} (max index = size-1), from <= to on every axis. Place ONLY new or changed blocks; do not re-list blocks already present. NEVER place air, water, lava, bedrock, barrier, command blocks, structure blocks, jigsaw, spawners, portals, piston heads or fire. Doors, beds and tall plants: output ONLY the lower-half coordinate; the game places the second half automatically. Omit properties for defaults; properties look like {"facing":"north"} with facing=north|south|east|west. Never write an empty properties array.`);
  lines.push('SCENARIO (read TASK, default = abandoned): ABANDONED (заброшка/покинут/сталкер/больница/школа/склад/морг): 60% broken/decay/trash, 30% intact storage, 10% human traces; dim broken light. LIVING (база/жилой/торговец/рабочий медпункт/мастерская): clean clusters, working lamps, stocked shelves, almost no trash/blood. EXTERIOR (улица/двор/блокпост/периметр): barriers/containers/pallets/tyres/barrels, vehicles ONLY outside with gaps; NEVER put vehicles, gabions or craters inside rooms.');
  lines.push('COMPOSITION (mandatory, this fixes sterility): 1) split the area into 2-4 functional zones (sleep / work / eat / medical / checkpoint / storage) — each zone gets its own cluster. 2) NOTHING stands alone: every prop belongs to a cluster of 3+ related blocks within 2 cells (bed + backpack + open medkit; table + 2 chairs FACING it + cup + papers; shelf back-to-wall + 2 crates beside it). Single scattered items are FORBIDDEN. 3) Anchor tall furniture backs to walls/corners; chairs face tables; shelves face the room. 4) Keep the door path and room center mostly empty — piles hug walls/corners. A half-empty room with 2 strong stories beats a full room of random junk.');
  lines.push('DECAY LAYERS (abandoned): bottom = floor litter in piles of 2-5 along walls (trash, broken brick, glass shards, scattered papers/boards); middle = max 1-2 broken/overturned pieces per room (broken chair/table, overturned stool/cabinet, fallen door leaned at the doorway — never in the center); top = 2-4 tabletop traces per cluster (cup, papers, shells, radio). Blood 0-5 cells, corpses 0-2 per room, ALWAYS paired with a story (body + shells, body + open medkit, blood trail toward the door). NEVER symmetric grids, NEVER rows of identical crates, NEVER blood/corpses without context, NEVER one-of-each souvenir shelf.');
  lines.push(`PALETTE (blocks already in this room, guaranteed to exist — reuse for construction): ${palette || '(empty room, build from catalog below)'}. Use ONLY IDs from palette, zcraft catalog, existence-check list, or well-known minecraft:* — invented IDs fail validation.`);
  const catalog = Array.isArray(context.zcraft_catalog) ? context.zcraft_catalog : [];
  if (catalog.length > 0) {
    const text = catalog.map(group => `${group.group} [${group.placing}] = ${(group.blocks || []).map(b => `${b.id} (${b.ru}, ${b.at})`).join(', ')}`).join('\n');
    lines.push(`ZCRAFT CATALOG (copy id EXACTLY as written; "at" tells where it belongs: floor/tabletop/wall/corner/scatter; mood both/abandoned/living/exterior):\n${text}`);
    lines.push('ZCRAFT RULE: furniture, storage, shelves, lamps, beds, decor, props and litter MUST be zcraft_decorations from the catalog. Vanilla minecraft:* ONLY for construction (floors, walls, ceilings, stairs, glass) and rubble. No other mods. Properties must be an object like {"facing":"north"}; omit entirely when defaults are fine.');
  }
  const moddedIds = context.modded_ids || [];
  if (moddedIds.length > 0) {
    lines.push(`EXISTENCE CHECK (every listed zcraft ID exists — prefer the grouped catalog above, this list only proves spelling): ${moddedIds.join(', ')}. Property names per ID (omit for defaults): ${JSON.stringify(context.modded_props || {})}`);
  }
  if (context.geometry_omitted) {
    lines.push('ROOM: snapshot omitted (room too complex to encode); work around existing blocks using the palette.');
  } else {
    lines.push(`ROOM: decode geometry_runs using state_palette and geometry_order ("${context.geometry_order || ''}"). state_palette=${JSON.stringify(context.state_palette || [])} runs=${JSON.stringify(context.geometry_runs || [])}`);
  }
  if (context.feedback && Array.isArray(context.feedback.errors) && context.feedback.errors.length > 0) {
    lines.push(`PREVIOUS PLAN REJECTED with these validation errors: ${context.feedback.errors.join(' | ')}. Fix ONLY these problems, keep everything else from the previous plan. Previous plan excerpt: ${(context.feedback.previous || '').slice(0, 2000)}`);
  }
  lines.push('EXAMPLE (abandoned medpost 7x4x7 — two zones, clusters, decay along walls, ONE story: last stand at the door): {"blocks":[{"x":0,"y":1,"z":0,"block":"zcraft_decorations:medicalbed_1","properties":{"facing":"east"}},{"x":0,"y":1,"z":1,"block":"zcraft_decorations:sfz_diaozhen"},{"x":1,"y":1,"z":0,"block":"zcraft_decorations:sfz_dakaideyiliaoxiang"},{"x":1,"y":1,"z":1,"block":"zcraft_decorations:sfz_sanluoyaopin"},{"x":5,"y":1,"z":5,"block":"zcraft_decorations:broken_chair_1","properties":{"facing":"north"}},{"x":5,"y":1,"z":0,"block":"zcraft_decorations:sfz_laji"},{"x":6,"y":1,"z":0,"block":"zcraft_decorations:sfz_laji_4"},{"x":6,"y":1,"z":1,"block":"zcraft_decorations:sfz_sanluodebaozhi"},{"x":3,"y":1,"z":6,"block":"zcraft_decorations:blood_1"},{"x":4,"y":1,"z":6,"block":"zcraft_decorations:bulletshell_1"},{"x":0,"y":1,"z":6,"block":"zcraft_decorations:fallen_door_1","properties":{"facing":"east"}}],"fills":[{"from":[0,0,0],"to":[6,0,6],"block":"minecraft:cobblestone"}]}');
  lines.push('EXAMPLE (living stash corner 5x3x5 — shelf back-to-wall, crates beside, table cluster with lamp): {"blocks":[{"x":0,"y":1,"z":0,"block":"zcraft_decorations:sfz_huojia","properties":{"facing":"east"}},{"x":1,"y":1,"z":0,"block":"zcraft_decorations:sfz_wuqimuxiang"},{"x":2,"y":1,"z":0,"block":"zcraft_decorations:sfz_csdanyaoxiang"},{"x":3,"y":1,"z":2,"block":"zcraft_decorations:sfz_zhuozi"},{"x":3,"y":1,"z":1,"block":"zcraft_decorations:sfz_dengzi","properties":{"facing":"south"}},{"x":3,"y":2,"z":2,"block":"zcraft_decorations:sfz_taidengai"},{"x":3,"y":2,"z":3,"block":"zcraft_decorations:coffeecup_1"}],"fills":[]}');
  lines.push(`TASK: ${context.request || ''}`);
  lines.push('NAMESPACE CHECK before answering (critical): the decor mod id is exactly "zcraft_decorations" — letters Z-C-R-A-F-T, NO letter T after CRAF. Every decor ID MUST start with "zcraft_decorations:". Writing "zcraft_decorations:" (with T) fails validation for EVERY block. Copy IDs byte-identical from the catalog above.');
  return lines.join('\n');
}

const ID_PATTERN = /^[a-z0-9_.-]+:[a-z0-9_/.-]+$/;
const MAX_BLOCKS = 8192;        // total placements after fill expansion
const MAX_BLOCK_ENTRIES = 8192; // raw "blocks" entries in the model answer
const MAX_FILL_ENTRIES = 512;   // raw "fills" entries in the model answer

function validateBlockId(block) {
  const object = value => value !== null && typeof value === 'object' && !Array.isArray(value);
  // Существование ID проверяет сервер по реестру Forge (там же denylist); мост ловит только мусорный формат.
  if (typeof block.block !== 'string' || !ID_PATTERN.test(block.block)) throw new Error(`Мусорный ID блока: ${String(block.block).slice(0, 80)}`);
  if (block.properties !== undefined) {
    if (!object(block.properties)) throw new Error('Неверные свойства');
    for (const [name, value] of Object.entries(block.properties)) {
      if (typeof value !== 'string' || !/^[a-z0-9_]+$/.test(name)) throw new Error(`Недопустимое свойство блока: ${name}`);
    }
  }
  return { block: block.block, properties: block.properties };
}

function coordinateInBounds(value, axis, limit) {
  if (!Number.isInteger(value) || value < 0 || value >= limit) throw new Error(`Неверная координата ${axis}=${value} при размере ${limit}`);
  return value;
}

function placement(x, y, z, validated) {
  return { x, y, z, block: validated.block, ...(validated.properties && Object.keys(validated.properties).length > 0 ? { properties: validated.properties } : {}) };
}

/**
 * Валидирует план и раскрывает fills в плоский список blocks.
 * Порядок перекрытия: более поздние записи выигрывают; отдельные blocks
 * перекрывают fills. Это позволяет модели править свою же заливку, не
 * отбрасывая весь план из-за одного пересечения координат.
 */
function validatePlan(plan, context) {
  const size = context.size || { x: 1, y: 1, z: 1 };
  const object = value => value !== null && typeof value === 'object' && !Array.isArray(value);
  if (!object(plan) || Object.keys(plan).some(k => k !== 'blocks' && k !== 'fills')) throw new Error('Неверная структура плана');
  const blocks = plan.blocks ?? [];
  const fills = plan.fills ?? [];
  if (!Array.isArray(blocks) || !Array.isArray(fills) || blocks.length > MAX_BLOCK_ENTRIES
      || fills.length > MAX_FILL_ENTRIES || (blocks.length === 0 && fills.length === 0))
    throw new Error(`Нужен хотя бы один блок (blocks до ${MAX_BLOCK_ENTRIES}, fills до ${MAX_FILL_ENTRIES})`);
  const placed = new Map();
  for (const fill of fills) {
    if (!object(fill) || Object.keys(fill).some(k => !['from','to','block','properties'].includes(k))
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
    const validated = validateBlockId(fill);
    for (let x = from[0]; x <= to[0]; x++)
      for (let y = from[1]; y <= to[1]; y++)
        for (let z = from[2]; z <= to[2]; z++)
          placed.set(`${x},${y},${z}`, placement(x, y, z, validated));
  }
  for (const block of blocks) {
    if (!object(block) || Object.keys(block).some(k => !['x','y','z','block','properties'].includes(k))) throw new Error('Неверная запись блока');
    for (const axis of ['x','y','z']) {
      const limit = axis === 'x' ? size.x : axis === 'y' ? size.y : size.z;
      coordinateInBounds(block[axis], axis, limit);
    }
    const key = `${block.x},${block.y},${block.z}`;
    if (!placed.has(key) && placed.size >= MAX_BLOCKS) throw new Error(`Слишком много блоков после раскрытия заливок: лимит ${MAX_BLOCKS}`);
    placed.set(key, placement(block.x, block.y, block.z, validateBlockId(block)));
  }
  if (placed.size > MAX_BLOCKS) throw new Error(`Слишком много блоков после раскрытия заливок: лимит ${MAX_BLOCKS}`);
  return { blocks: [...placed.values()] };
}

function opencodeCommand() {
  if (process.env.OPENCODE_CLI_PATH && existsSync(process.env.OPENCODE_CLI_PATH)) return process.env.OPENCODE_CLI_PATH;
  return process.platform === 'win32' ? 'opencode.exe' : 'opencode';
}

/** Тайминги идут в stderr, который наследуется в лог игры (redirectError INHERIT у моста). */
function logTiming(payload) {
  try { console.error('[project-y-builder] TIMING ' + JSON.stringify(payload)); } catch { /* лог не должен ронять запрос */ }
}

async function plan(context) {
  const started = Date.now();
  const promptText = prompt(context);
  const model = process.env.PROJECT_Y_BUILDER_MODEL || 'opencode-go/glm-5.3-flash';
  // Метки стадий OpenCode (мс от старта exec): step_start = процесс и сессия,
  // text = генерация ответа, step_finish = весь ответ готов.
  const marks = {};
  const itemCounts = {};
  const onEvent = (type, elapsed, itemType) => {
    if (marks[type] === undefined) marks[type] = elapsed;
    if (type === 'text' && itemType) itemCounts[itemType] = (itemCounts[itemType] || 0) + 1;
  };
  const baseTiming = () => ({
    outcome: 'ok', backend: 'opencode', model, prompt_chars: promptText.length,
    marks, itemCounts, opencode_ms: Date.now() - started,
  });
  const dir = await mkdtemp(join(tmpdir(), 'project-y-opencode-'));
  const brief = join(dir, 'brief.txt');
  try {
    // Полный бриф не влезает в командную строку Windows, поэтому уходит вложением --file.
    await writeFile(brief, promptText, 'utf8');
    const opencode = opencodeCommand();
    const args = ['run', '--format', 'json', '--model', model];
    if (process.env.PROJECT_Y_BUILDER_VARIANT) args.push('--variant', process.env.PROJECT_Y_BUILDER_VARIANT);
    // --file принимает массив и иначе поглощает позиционное сообщение; '--' закрывает список вложений.
    args.push('--file', brief, '--', 'Read the attached brief file and answer with ONLY the JSON plan object it requests. Do not use any tools.');
    // Явно подключаем bridge-scoped конфиг: запрет инструментов не должен зависеть
    // от того, найдёт ли opencode config в родительском worktree.
    const scopedConfig = join(process.cwd(), 'opencode.json');
    const env = existsSync(scopedConfig) ? { ...process.env, OPENCODE_CONFIG: scopedConfig } : process.env;
    const stdout = await execWithInput(opencode, args, '', { onEvent, env });
    const candidates = collectText(stdout).filter(raw => raw && raw.trim()).reverse();
    if (candidates.length === 0) throw new Error('OpenCode вернул пустой ответ (нет text-частей в stdout JSONL)');
    let lastError = null;
    for (const raw of candidates) {
      try {
        const { plan: parsed } = parsePlanJson(raw);
        // Возвращаем раскрытый план (fills -> blocks), а не сырой текст модели:
        // Java-сторона работает только с плоским списком blocks.
        const validated = JSON.stringify(validatePlan(parsed, context));
        logTiming({ ...baseTiming(), output_chars: raw.length,
          blocks: JSON.parse(validated).blocks.length });
        return validated;
      } catch (error) { lastError = error; }
    }
    await saveRaw(candidates[0] || stdout);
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
  if (start < 0 || end <= start) throw new Error('В ответе OpenCode нет JSON-объекта; начало ответа: ' + snippet(candidate, 0));
  candidate = candidate.slice(start, end + 1);
  candidate = candidate.replace(/,\s*([}\]])/g, '$1');
  return candidate;
}

function parsePlanJson(text) {
  const candidate = extractJson(text);
  try {
    return { plan: JSON.parse(candidate), canonical: candidate };
  } catch (error) {
    throw new Error(`Битый JSON от OpenCode: ${error.message}; фрагмент: ${snippet(candidate, errorPosition(error.message))}`);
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

/** Текстовые части ответа OpenCode из stdout JSONL (`opencode run --format json`). */
function collectText(stdout) {
  const parts = new Map();
  const order = [];
  for (const line of String(stdout ?? '').split(/\r?\n/)) {
    if (!line.trim()) continue;
    let event;
    try { event = JSON.parse(line); } catch { continue; }
    if (event?.type !== 'text' || event.part == null) continue;
    const part = event.part;
    if (part.type !== 'text' || typeof part.text !== 'string' || !part.text.trim()) continue;
    const id = part.id || `#${order.length}`;
    if (!parts.has(id)) order.push(id);
    parts.set(id, part.text);
  }
  return order.map(id => parts.get(id));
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
  validatePlan(JSON.parse(await plan(context)), context);
  console.log(`Real OpenCode plan validated in ${Math.round((Date.now()-started)/1000)} seconds`);
} else if (process.argv.includes('--self-test')) {
  const input = 'Запрос с "кавычками" и новой строкой\nтест';
  const result = await execWithInput(process.execPath, ['-e', 'process.stdin.setEncoding("utf8"); let text=""; process.stdin.on("data", c => text+=c); process.stdin.on("end", () => process.stdout.write(text));'], input, { timeout: 3000 });
  if (result !== input) throw new Error('stdin transfer failed');
  await assert.rejects(execWithInput(process.execPath, ['-e', 'console.log(JSON.stringify({type:"step_start"}));console.log(JSON.stringify({type:"text",part:{type:"text",text:"x"}}));setTimeout(()=>{},10000)'], '', {timeout:300}), /таймаут.*генерация ответа/);
  const context = {request:'decorate',size:{x:3,y:3,z:3},palette:[{block:'minecraft:test',count:5}]};
  const good = {blocks:[{x:0,y:1,z:2,block:'minecraft:test',properties:{facing:'south'}}]};
  validatePlan(good,context);
  for (const bad of [null, [], {}, {blocks:[]}, {blocks:[{...good.blocks[0],x:0.5}]}, {blocks:[{...good.blocks[0],x:'0'}]}, {blocks:[{...good.blocks[0],x:3}]}, {blocks:[{...good.blocks[0],properties:{facing:3}}]}, {blocks:[{...good.blocks[0],block:'no-namespace'}]}, {blocks:[{...good.blocks[0],block:42}]}]) assert.throws(()=>validatePlan(bad,context));
  // Повтор координат больше не ошибка: поздняя запись перекрывает раннюю.
  const overridden = validatePlan({blocks:[good.blocks[0],{...good.blocks[0],block:'minecraft:test2'}]}, context);
  assert.equal(overridden.blocks.length, 1);
  assert.equal(overridden.blocks[0].block, 'minecraft:test2');
  // fills: заливка раскрывается, отдельные blocks перекрывают заливку.
  const withFill = validatePlan({blocks:[{x:0,y:0,z:0,block:'minecraft:test',properties:{facing:'south'}}],fills:[{from:[0,0,0],to:[2,0,2],block:'minecraft:test'}]}, context);
  assert.equal(withFill.blocks.length, 9);
  assert.deepEqual(withFill.blocks.filter(b => b.x===0 && b.y===0 && b.z===0), [{x:0,y:0,z:0,block:'minecraft:test',properties:{facing:'south'}}]);
  const fillOnly = validatePlan({blocks:[],fills:[{from:[0,0,0],to:[0,0,0],block:'minecraft:test'}]}, context);
  assert.equal(fillOnly.blocks.length, 1);
  assert.deepEqual(fillOnly.blocks[0], {x:0,y:0,z:0,block:'minecraft:test'});
  for (const badFill of [{blocks:[],fills:[{from:[0,0,0],to:[3,0,0],block:'minecraft:test'}]}, {blocks:[],fills:[{from:[1,0,0],to:[0,0,0],block:'minecraft:test'}]}, {blocks:[],fills:[{from:[0,0,0],to:[0,0,0],block:'no-namespace'}]}, {blocks:[],fills:[{from:[0,0],to:[0,0,0],block:'minecraft:test'}]}, {blocks:[],fills:[{from:[0,0,0],to:[0,0,0]}]}, {blocks:[],fills:[{from:'0,0,0',to:[0,0,0],block:'minecraft:test'}]}]) assert.throws(()=>validatePlan(badFill,context));
  // extractJson: markdown-fences, преамбула и висячие запятые не должны ронять разбор.
  const canonical = JSON.stringify(good);
  assert.deepEqual(parsePlanJson('```json\n' + canonical + '\n```').plan, good);
  assert.deepEqual(parsePlanJson('Here is your plan:\n' + canonical + '\nEnjoy!').plan, good);
  assert.deepEqual(parsePlanJson('{"blocks":[{"x":0,"y":1,"z":2,"block":"minecraft:test","properties":{"facing":"south",},}]}').plan, good);
  assert.throws(() => parsePlanJson('no json here'), /нет JSON-объекта/);
  try { parsePlanJson('{"blocks": difficulty}'); assert.fail('ожидалась ошибка битого JSON'); }
  catch (error) { assert.match(error.message, /Битый JSON от OpenCode/); }
  // collectText: собираем text-части из JSONL и склеиваем потоковые обновления по id.
  const jsonl = '{"type":"step_start"}\nnot json\n{"type":"text","part":{"id":"a","type":"text","text":"' + canonical.replace(/"/g, '\\"') + '"}}\n';
  assert.deepEqual(collectText(jsonl), [canonical]);
  assert.deepEqual(collectText(''), []);
  assert.deepEqual(collectText('{"type":"text","part":{"id":"a","type":"text","text":"1"}}\n{"type":"text","part":{"id":"a","type":"text","text":"12"}}'), ['12']);
  // prompt: палитра, каталог ZCraft, пример и feedback попадают в текст для модели.
  const promptText = prompt({request:'сделай склад из ZCraft',size:{x:5,y:3,z:5},palette:[{block:'minecraft:oak_planks',count:9}],zcraft_catalog:[{group:'sleep',placing:'Кровати к стене',blocks:[{id:'zcraft_decorations:bunk_bed',ru:'Двухъярусная кровать',at:'corner',mood:'both'}]}],modded_ids:['zcraft_decorations:sfz_xiangzi'],modded_namespaces:['zcraft_decorations'],modded_props:{'zcraft_decorations:sfz_xiangzi':['facing']},feedback:{errors:['Неизвестные блоки (1): foo:bar'],previous:'{"blocks":[]}'}});
  assert.match(promptText, /oak_planks/);
  assert.match(promptText, /foo:bar/);
  assert.match(promptText, /EXAMPLE/);
  assert.match(promptText, /zcraft_decorations:sfz_xiangzi/);
  assert.match(promptText, /ZCRAFT RULE/);
  assert.match(promptText, /COMPOSITION/);
  assert.match(promptText, /SCENARIO/);
  assert.match(promptText, /ZCRAFT CATALOG/);
  assert.match(promptText, /bunk_bed/);
  // Примеры — только реальные ID каталога, без выдуманных can_zhuo/bao_ting.
  assert.doesNotMatch(promptText, /can_zhuo_1|bao_ting_1|bao_zhuang_1/);
  assert.match(promptText, /fallen_door_1/);
  // Ловушка неймспейса: zcraft_ с T запрещён везде, кроме строки NAMESPACE CHECK.
  assert.match(promptText, /NAMESPACE CHECK/);
  const noCheck = promptText.split('\n').filter(l => !l.startsWith('NAMESPACE CHECK')).join('\n');
  const namespaces = noCheck.match(/zcraft_[A-Za-z_.-]*:/g) || [];
  assert.ok(namespaces.length > 0, 'в промпте должны быть zcraft ID');
  assert.deepEqual([...new Set(namespaces)], ['zcraft_decorations:']);
  // Без каталога и ID секции отсутствуют, но промпт валиден.
  assert.doesNotMatch(prompt({request:'x',size:{x:1,y:1,z:1},palette:[]}), /ZCRAFT CATALOG/);
  assert.doesNotMatch(prompt({request:'x',size:{x:1,y:1,z:1},palette:[]}), /EXISTENCE CHECK/);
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
    validatePlan(JSON.parse(result), context);
    response.writeHead(200, { 'Content-Type': 'application/json' }).end(result);
  } catch (error) {
    response.writeHead(502, { 'Content-Type': 'text/plain; charset=utf-8' }).end(error.message || String(error));
  }
}).listen(0, '127.0.0.1', function () {
  console.log(`READY ${this.address().port}`);
  process.stdin.resume();
  process.stdin.on('end', () => { for (const child of children) child.kill(); this.close(); process.exit(0); });
});
