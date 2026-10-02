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
    const started = Date.now();
    const onEvent = options.onEvent;
    const child = execFile(command, args, { timeout: 600000, maxBuffer: 8 * 1024 * 1024, windowsHide: true, ...options }, (error, stdout, stderr) => {
      children.delete(child);
      if (error) {
        const detail = stderr.trim().split(/\r?\n/).filter(Boolean).at(-1) || error.code || 'unknown error';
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
  const model = process.env.CODEX_MODEL || 'gpt-5.6-terra';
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
    // Дефолт модуля: gpt-5.6-terra со средним рассуждением — быстрее глобального
    // config.toml (luna + xhigh), который иначе наследовался бы молча.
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
        // Возвращаем раскрытый план (fills -> blocks), а не сырой текст модели:
        // Java-сторона работает только с плоским списком blocks.
        const validated = JSON.stringify(validatePlan(parsed, context));
        logTiming({ ...baseTiming(), output_chars: raw.length,
          blocks: JSON.parse(validated).blocks.length });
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
  validatePlan(JSON.parse(await plan(context)), context);
  console.log(`Real Codex plan validated in ${Math.round((Date.now()-started)/1000)} seconds`);
} else if (process.argv.includes('--self-test')) {
  const input = 'Запрос с "кавычками" и новой строкой\nтест';
  const result = await execWithInput(process.execPath, ['-e', 'process.stdin.setEncoding("utf8"); let text=""; process.stdin.on("data", c => text+=c); process.stdin.on("end", () => process.stdout.write(text));'], input, { timeout: 3000 });
  if (result !== input) throw new Error('stdin transfer failed');
  await assert.rejects(execWithInput(process.execPath, ['-e', 'console.log(JSON.stringify({type:"turn.started"}));setTimeout(()=>{},10000)'], '', {timeout:300}), /таймаут.*генерация плана/);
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
  catch (error) { assert.match(error.message, /Битый JSON от Codex/); }
  // agentMessages: собираем последнее текстовое сообщение из JSONL.
  const jsonl = '{"type":"thread.started"}\nnot json\n{"type":"item.completed","item":{"type":"agent_message","text":"' + canonical.replace(/"/g, '\\"') + '"}}\n';
  assert.deepEqual(agentMessages(jsonl), [canonical]);
  assert.deepEqual(agentMessages(''), []);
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
