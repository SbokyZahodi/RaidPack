import { prompt, validatePlan } from './builder-plan.mjs';
import { runCycle } from './builder-cycle.mjs';
import { createServer } from 'node:http';
import { execFile } from 'node:child_process';
import { existsSync } from 'node:fs';
import { mkdtemp, readFile, readdir, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import assert from 'node:assert/strict';

const children = new Set();
function terminateTree(child) {
  if (!child.pid) return;
  if (process.platform === 'win32') execFile('taskkill', ['/PID', String(child.pid), '/T', '/F'], {windowsHide:true}, ()=>{});
  else child.kill();
}

function execWithInput(command, args, input, options = {}) {
  options.signal?.throwIfAborted();
  return new Promise((resolve, reject) => {
    let stage = 'запуск Codex';
    let timedOut = false;
    const started = Date.now();
    const onEvent = options.onEvent;
    // Own cancellation kills the tree while its root PID is still alive.
    const child = execFile(command, args, { maxBuffer: 8 * 1024 * 1024, windowsHide: true, ...options, timeout:0, signal:undefined }, (error, stdout, stderr) => {
      clearTimeout(timer);
      children.delete(child);
      options.signal?.removeEventListener('abort', cancel);
      if (options.signal?.aborted) { reject(options.signal.reason); }
      else if (timedOut || error) {
        const detail = stderr.trim().split(/\r?\n/).filter(Boolean).at(-1) || error?.code || 'unknown error';
        reject(new Error(timedOut || error?.killed ? `Codex: таймаут после ${Math.round((Date.now()-started)/1000)} с; этап: ${stage}.` : `Codex: ${String(detail).slice(0, 300)}`));
      } else resolve(stdout);
    });
    const cancel = () => terminateTree(child);
    const timer = setTimeout(()=>{timedOut=true;cancel();}, options.timeout ?? 180000);
    options.signal?.addEventListener('abort', cancel, {once:true});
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

async function generate(context, images = [], signal) {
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
    for (const path of images) baseArgs.push('--image', path);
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
        stdout = await execWithInput(codex, [...withSchema, '-o', output, '-'], promptText, { onEvent, signal, timeout:context.call_timeout_ms ?? 180000 });
        ranWithSchema = true;
      } catch (error) {
        // Старый Codex без флага --output-schema или с несовместимой схемой: повторяем без
        // схемы, дальше сработает extractJson.
        if (signal?.aborted || !/unknown|unexpected|unrecognized|no such option|schema/i.test(error.message)) throw error;
      }
    }
    if (!ranWithSchema) stdout = await execWithInput(codex, [...baseArgs, '-o', output, '-'], promptText, { onEvent, signal, timeout:context.call_timeout_ms ?? 180000 });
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
        const count = Array.isArray(parsed.blocks) ? parsed.blocks.length : 0;
        logTiming({ ...baseTiming(), output_chars: raw.length,
          block_entries: count });
        return parsed;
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

async function plan(context, signal) {
  return runCycle(context, (c,images,s)=>generate(c,images,s), true, undefined, signal);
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
  JSON.parse(await plan(context));
  console.log(`Real Codex plan validated in ${Math.round((Date.now()-started)/1000)} seconds`);
} else if (process.argv.includes('--self-test')) {
  const input = 'Запрос с "кавычками" и новой строкой\nтест';
  const result = await execWithInput(process.execPath, ['-e', 'process.stdin.setEncoding("utf8"); let text=""; process.stdin.on("data", c => text+=c); process.stdin.on("end", () => process.stdout.write(text));'], input, { timeout: 3000 });
  if (result !== input) throw new Error('stdin transfer failed');
  await assert.rejects(execWithInput(process.execPath, ['-e', 'console.log(JSON.stringify({type:"turn.started"}));setTimeout(()=>{},10000)'], '', {timeout:300}), /таймаут.*генерация плана/);
  const cancellation = new AbortController();
  const cancelledProcess = execWithInput(process.execPath, ['-e', 'setTimeout(()=>{},10000)'], '', {signal:cancellation.signal});
  setTimeout(()=>cancellation.abort(),100);
  await assert.rejects(cancelledProcess,/ABORT_ERR|abort|отмен/i);
  assert.equal(children.size,0,'Cancelled CLI must leave no tracked process');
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
    const controller = new AbortController();
    response.on('close',()=>{if(!response.writableFinished)controller.abort();});
    const result = await plan(context, controller.signal);
    if (!Array.isArray(JSON.parse(result).blocks)) throw new Error("Неверный результат цикла");
    response.writeHead(200, { 'Content-Type': 'application/json' }).end(result);
  } catch (error) {
    response.writeHead(502, { 'Content-Type': 'text/plain; charset=utf-8' }).end(error.message || String(error));
  }
}).listen(0, '127.0.0.1', function () {
  console.log(`READY ${this.address().port}`);
  process.stdin.resume();
  process.stdin.on('end', () => { for (const child of children) terminateTree(child); this.close(); process.exit(0); });
});
