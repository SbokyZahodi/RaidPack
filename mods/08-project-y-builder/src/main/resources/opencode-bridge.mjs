import { prompt, validatePlan } from './builder-plan.mjs';
import { runCycle } from './builder-cycle.mjs';
import { createServer } from 'node:http';
import { execFile } from 'node:child_process';
import { existsSync } from 'node:fs';
import { readFile, mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import assert from 'node:assert/strict';
import { setTimeout as delay } from 'node:timers/promises';

const children = new Set();
function terminateTree(child) {
  if (!child.pid) return;
  if (process.platform === 'win32') execFile('taskkill', ['/PID', String(child.pid), '/T', '/F'], {windowsHide:true}, ()=>{});
  else child.kill();
}

function execWithInput(command, args, input, options = {}) {
  options.signal?.throwIfAborted();
  return new Promise((resolve, reject) => {
    let stage = 'запуск OpenCode';
    let eventError = '';
    let timedOut = false;
    const started = Date.now();
    const onEvent = options.onEvent;
    // Own cancellation kills the tree while its root PID is still alive.
    // Native execFile signal/timeout would kill only the root before taskkill /T.
    const child = execFile(command, args, { maxBuffer: 8 * 1024 * 1024, windowsHide: true, ...options, timeout:0, signal:undefined }, (error, stdout, stderr) => {
      clearTimeout(timer);
      children.delete(child);
      options.signal?.removeEventListener('abort', cancel);
      // OpenCode may exit successfully after exhausting its output budget, or
      // emit an API error as JSONL. Neither is a complete planning response.
      const responseError = outputError(stdout);
      if (options.signal?.aborted) { reject(options.signal.reason); }
      else if (timedOut || error || responseError) {
        const detail = responseError || eventError || stderr.trim().split(/\r?\n/).filter(Boolean).at(-1) || error?.code || 'unknown error';
        const failure = new Error(timedOut || error?.killed ? `OpenCode: таймаут после ${Math.round((Date.now()-started)/1000)} с; этап: ${stage}.` : `OpenCode: ${String(detail).slice(0, 300)}`);
        failure.retryable = timedOut || retryableOutput(stdout) || /ECONNRESET|ETIMEDOUT|EAI_AGAIN|ECONNREFUSED|fetch failed/i.test(String(error?.code || detail));
        reject(failure);
      } else resolve(stdout);
    });
    const cancel = () => terminateTree(child);
    const timer = setTimeout(()=>{timedOut=true;cancel();}, options.timeout ?? 180000);
    options.signal?.addEventListener('abort', cancel, {once:true});
    let pending = '';
    child.stdout.setEncoding('utf8');
    child.stdout.on('data', chunk => {
      pending += chunk;
      let newline;
      while ((newline = pending.indexOf('\n')) >= 0) {
        const line = pending.slice(0, newline); pending = pending.slice(newline + 1);
        try {
          const event = JSON.parse(line);
          if (event.type === 'step_start') stage = 'модель обрабатывает запрос (рассуждение передаётся после завершения)';
          if (event.type === 'reasoning') stage = 'модель обдумывает план';
          if (event.type === 'text') stage = 'генерация ответа';
          if (event.type === 'tool') stage = 'обработка инструмента';
          if (event.type === 'step_finish') stage = 'завершение процесса';
          if (event.type === 'error') {
            eventError = event.error?.data?.message || event.error?.message || event.message || JSON.stringify(event.error || event).slice(0, 500);
          }
          if (onEvent) onEvent(event.type, Date.now() - started, event.part?.type, event);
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

function opencodeCommand() {
  if (process.env.OPENCODE_CLI_PATH && existsSync(process.env.OPENCODE_CLI_PATH)) return process.env.OPENCODE_CLI_PATH;
  return process.platform === 'win32' ? 'opencode.exe' : 'opencode';
}

/** Тайминги идут в stderr, который наследуется в лог игры (redirectError INHERIT у моста). */
function logTiming(payload) {
  try { console.error('[project-y-builder] TIMING ' + JSON.stringify(payload)); } catch { /* лог не должен ронять запрос */ }
}

async function generate(context, images = [], execute = execWithInput, signal) {
  return withRecovery(context,signal,c=>generateOnce(c,images,execute,signal));
}

/** Retries share the job deadline and never switch models or bypass validation. */
async function withRecovery(context, signal, operation, wait = ms=>delay(ms,undefined,{signal})) {
  const budget = context.remaining_budget_ms ?? context.call_timeout_ms ?? 180000;
  const deadline = Date.now()+budget;
  for (let attempt=1;attempt<=2;attempt++) {
    signal?.throwIfAborted();
    const remaining = deadline-Date.now();
    if (remaining<=0) throw new Error('Лимит времени AI Builder исчерпан');
    try {
      return await operation({...context,call_timeout_ms:Math.min(context.call_timeout_ms ?? 180000,remaining),backend_attempt:attempt});
    } catch(error) {
      signal?.throwIfAborted();
      if (attempt===2 || !error.retryable || deadline-Date.now()<=1000) throw error;
      logTiming({outcome:'retry',backend:'opencode',attempt,error:String(error.message).slice(0,200),remaining_ms:deadline-Date.now()});
      await wait(250);
    }
  }
}

async function generateOnce(context, images = [], execute = execWithInput, signal) {
  const started = Date.now();
  const promptText = prompt(context);
  const scopedConfig = await loadScopedConfig();
  const model = selectModel(process.env.PROJECT_Y_BUILDER_MODEL, scopedConfig.config.model);
  // Метки стадий OpenCode (мс от старта exec): step_start = процесс и сессия,
  // text = генерация ответа, step_finish = весь ответ готов.
  const marks = {};
  const itemCounts = {};
  let finish, tokens;
  const onEvent = (type, elapsed, itemType, event) => {
    if (marks[type] === undefined) marks[type] = elapsed;
    if (type === 'text' && itemType) itemCounts[itemType] = (itemCounts[itemType] || 0) + 1;
    if (type === 'step_finish') { finish = event?.part?.reason; tokens = event?.part?.tokens; }
  };
  const baseTiming = () => ({
    outcome: 'ok', backend: 'opencode', model, prompt_chars: promptText.length,
    marks, itemCounts, finish, tokens, opencode_ms: Date.now() - started,
  });
  try {
    const opencode = opencodeCommand();
    const args = ['run', '--format', 'json', '--thinking', '--model', model];
    if (process.env.PROJECT_Y_BUILDER_VARIANT) args.push('--variant', process.env.PROJECT_Y_BUILDER_VARIANT);
    // Текстовые вложения OpenCode проходят через Read и обрезаются по строкам.
    // stdin передаёт весь бриф напрямую как текст сообщения, без лимита командной строки.
    // --file оставляем только для PNG; '--' закрывает массив вложений.
    if (images.length) args.push('--file', ...images, '--');
    // Явно подключаем bridge-scoped конфиг: запрет инструментов не должен зависеть
    // от того, найдёт ли opencode config в родительском worktree.
    const env = executionEnv(model, scopedConfig.path);
    const stdout = await execute(opencode, args, promptText, { onEvent, env, signal, timeout:context.call_timeout_ms ?? 180000 });
    const failure = outputError(stdout);
    if (failure) throw Object.assign(new Error('OpenCode: ' + failure),{retryable:retryableOutput(stdout)});
    const candidates = collectText(stdout).filter(raw => raw && raw.trim()).reverse();
    if (candidates.length === 0) throw Object.assign(new Error('OpenCode вернул пустой ответ (нет text-частей в stdout JSONL)'),{retryable:true});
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
    // A malformed model response gets one fresh attempt, never a partial JSON repair.
    throw Object.assign(lastError,{retryable:true});
  } catch (error) {
    logTiming({ ...baseTiming(), outcome: 'error', error: String(error?.message || error).slice(0, 200) });
    throw error;
  }
}

/** DeepSeek's reasoning and JSON share one output budget; the CLI defaults to 32k. */
function executionEnv(model, configPath, inherited = process.env) {
  const env = { ...inherited };
  if (configPath) env.OPENCODE_CONFIG = configPath;
  if (model === 'opencode-go/deepseek-v4.1-flash' && !env.OPENCODE_EXPERIMENTAL_OUTPUT_TOKEN_MAX?.trim())
    env.OPENCODE_EXPERIMENTAL_OUTPUT_TOKEN_MAX = '65536';
  return env;
}

function jsonEvents(stdout) {
  return String(stdout ?? '').split(/\r?\n/).flatMap(line => {
    try { return [JSON.parse(line)]; } catch { return []; }
  });
}

/** Never parse a truncated response as a plan, even if it contains a complete JSON prefix. */
function outputError(stdout) {
  for (const event of jsonEvents(stdout)) {
    if (event?.type === 'error')
      return String(event.error?.data?.message || event.error?.message || event.message || event.error?.name || 'ошибка сервиса');
    if (event?.type === 'step_finish' && event.part?.reason === 'length') {
      const tokens = event.part.tokens || {};
      return `Исчерпан лимит ответа модели (finish=length; рассуждение: ${tokens.reasoning ?? '?'} токенов, текст: ${tokens.output ?? '?'}). JSON-план не завершён. Уменьшите выделение или увеличьте OPENCODE_EXPERIMENTAL_OUTPUT_TOKEN_MAX.`;
    }
  }
  return '';
}

function retryableOutput(stdout) {
  for (const event of jsonEvents(stdout)) {
    if (event?.type === 'error') {
      const data = event.error?.data || {};
      const message = String(data.message || event.error?.message || event.message || '');
      if (data.statusCode === 401 || data.statusCode === 403 || /quota|credit|balance|billing|authentication|unauthori[sz]ed|api.?key/i.test(message)) return false;
      return data.isRetryable === true || data.statusCode === 429 || data.statusCode >= 500
        || /ECONNRESET|ETIMEDOUT|EAI_AGAIN|fetch failed|temporarily unavailable/i.test(message);
    }
    if (event?.type === 'step_finish' && event.part?.reason === 'length') return true;
  }
  return false;
}

function selectModel(override, configured) {
  return override?.trim() || configured?.trim() || 'opencode-go/deepseek-v4.1-flash';
}

async function loadScopedConfig() {
  // Runtime uses opencode.json; direct CLI checks use the bundled configuration.
  const path = [join(process.cwd(), 'opencode.json'), fileURLToPath(new URL('./builder-opencode.json', import.meta.url))]
    .find(candidate => existsSync(candidate));
  if (!path) return { config: {} };
  return { path, config: JSON.parse(await readFile(path, 'utf8')) };
}

async function plan(context, signal) {
  return runCycle(context, (c,images,s)=>generate(c,images,execWithInput,s), process.env.PROJECT_Y_BUILDER_IMAGES === '1', undefined, signal);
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

if (process.argv.includes('--smoke-test')) {
  const inputPath = process.argv[process.argv.indexOf('--smoke-test')+1];
  const context = inputPath ? JSON.parse(await readFile(inputPath,'utf8')) : {request:'Place four stone blocks in distinct positions. Return only the plan, do not use tools.',size:{x:11,y:4,z:27},palette:[{block:'minecraft:stone',count:1180}],state_palette:[{block:'minecraft:air',properties:{}}],geometry_runs:[[0,1188]],geometry_order:'x fastest, then z, then y',catalog:{'minecraft:stone':{properties:{}}}};
  const started = Date.now();
  const directory=await mkdtemp(join(tmpdir(),'project-y-smoke-'));
  try {
    const result=JSON.parse(await runCycle(context,(c,images,s)=>generate(c,images,execWithInput,s),false,directory));
    assert.equal(result.review.errors.length,0);
    console.log(JSON.stringify({smoke:'complete planning/audit/export cycle passed',seconds:Math.round((Date.now()-started)/1000),blocks:result.blocks.length,review_calls:result.review.review_calls,repairs:result.review.local_repairs?.length}));
  } finally {await rm(directory,{recursive:true,force:true});}
} else if (process.argv.includes('--self-test')) {
  assert.equal(selectModel(' custom/model ', 'configured/model'), 'custom/model');
  assert.equal(selectModel('  ', 'configured/model'), 'configured/model');
  assert.equal(selectModel(undefined, undefined), 'opencode-go/deepseek-v4.1-flash');
  assert.equal(executionEnv('opencode-go/deepseek-v4.1-flash', '/bridge/config.json', {}).OPENCODE_EXPERIMENTAL_OUTPUT_TOKEN_MAX, '65536');
  assert.equal(executionEnv('opencode-go/deepseek-v4.1-flash', undefined, {OPENCODE_EXPERIMENTAL_OUTPUT_TOKEN_MAX:'96000'}).OPENCODE_EXPERIMENTAL_OUTPUT_TOKEN_MAX, '96000');
  assert.equal(executionEnv('custom/model', undefined, {}).OPENCODE_EXPERIMENTAL_OUTPUT_TOKEN_MAX, undefined);
  assert.equal(executionEnv('custom/model', '/bridge/config.json', {}).OPENCODE_CONFIG, '/bridge/config.json');
  const exhausted = JSON.stringify({type:'step_finish',part:{reason:'length',tokens:{input:228124,output:0,reasoning:32000}}});
  const apiError = JSON.stringify({type:'error',error:{name:'APIError',data:{message:'Provider unavailable'}}});
  assert.match(outputError(exhausted), /finish=length.*32000.*текст: 0/);
  assert.equal(outputError(apiError), 'Provider unavailable');
  assert.equal(outputError(JSON.stringify({type:'step_finish',part:{reason:'stop'}})), '');
  const transient=JSON.stringify({type:'error',error:{name:'APIError',data:{message:'Service busy',statusCode:503,isRetryable:true}}});
  const permanent=JSON.stringify({type:'error',error:{name:'APIError',data:{message:'Invalid API key',statusCode:401}}});
  const quota=JSON.stringify({type:'error',error:{name:'APIError',data:{message:'Insufficient credits',statusCode:429,isRetryable:true}}});
  assert.equal(retryableOutput(transient),true);assert.equal(retryableOutput(permanent),false);assert.equal(retryableOutput(quota),false);
  let recoveryCalls=0, firstTimeout;
  assert.equal(await withRecovery({remaining_budget_ms:2000,call_timeout_ms:1500},undefined,async c=>{
    recoveryCalls++;if(recoveryCalls===1){firstTimeout=c.call_timeout_ms;throw Object.assign(new Error('timeout'),{retryable:true});}
    assert.ok(c.call_timeout_ms<=firstTimeout);return 'recovered';
  },async()=>{}),'recovered');
  assert.equal(recoveryCalls,2);
  let boundedCalls=0;
  await assert.rejects(withRecovery({remaining_budget_ms:2000},undefined,async()=>{boundedCalls++;throw Object.assign(new Error('temporary'),{retryable:true});},async()=>{}),/temporary/);
  assert.equal(boundedCalls,2);
  let permanentCalls=0;
  await assert.rejects(withRecovery({},undefined,async()=>{permanentCalls++;throw new Error('auth');},async()=>{}),/auth/);
  assert.equal(permanentCalls,1);
  const retryCancel=new AbortController();let cancelCalls=0;
  await assert.rejects(withRecovery({},retryCancel.signal,async()=>{cancelCalls++;throw Object.assign(new Error('temporary'),{retryable:true});},async()=>retryCancel.abort(new Error('cancelled during backoff'))),/cancelled during backoff/);
  assert.equal(cancelCalls,1);
  let tinyCalls=0;
  await assert.rejects(withRecovery({remaining_budget_ms:50},undefined,async()=>{tinyCalls++;throw Object.assign(new Error('timeout'),{retryable:true});},async()=>{}),/timeout/);
  assert.equal(tinyCalls,1,'Exhausted budgets cannot trigger another model call');
  // Both failures must survive a zero exit code and a final line without LF.
  for (const [event,pattern] of [[exhausted,/finish=length.*32000/],[apiError,/Provider unavailable/]])
    await assert.rejects(execWithInput(process.execPath, ['-e', 'process.stdout.write(process.argv[1])', event], '', {timeout:3000}), pattern);
  const bundled = JSON.parse(await readFile(new URL('./builder-opencode.json', import.meta.url), 'utf8'));
  assert.equal(bundled.provider['opencode-go'].models['deepseek-v4.1-flash'].options.reasoningEffort, 'medium');
  assert.equal(bundled.provider['opencode-go'].models['glm-5.3-flash'].options.reasoningEffort, 'medium');
  const input = 'Запрос с "кавычками" и новой строкой\nтест';
  const result = await execWithInput(process.execPath, ['-e', 'process.stdin.setEncoding("utf8"); let text=""; process.stdin.on("data", c => text+=c); process.stdin.on("end", () => process.stdout.write(text));'], input, { timeout: 3000 });
  if (result !== input) throw new Error('stdin transfer failed');
  // Long single-line scene/model JSON and complete replacement plans must reach
  // OpenCode via stdin, including their tails. Text --file silently truncates them.
  const largeContext = {request:'Обустрой исследовательский комплекс',size:{x:18,y:9,z:12},palette:[],
    scene_brief:{sections:Array.from({length:4000},(_,n)=>({y:1,row:n,data:'точная геометрия '.repeat(5)})),last_section:'scene_tail'},
    zcraft_geometry:Object.fromEntries(Array.from({length:2000},(_,n)=>[`zcraft_decorations:test_${n}`,{default:{model:{known:true,bounds:[-.5,0,-.5,1.5,2,1.5],boxes:Array.from({length:6},()=>[0,0,0,1,1,1])}}}])),
    previous_plan:{blocks:Array.from({length:3000},(_,n)=>({x:n%18,y:1,z:n%12,block:'zcraft_decorations:test_'+n})),fills:[]},
    review_brief:{errors:['Модель выходит за выделение: geometry_tail'],warnings:[]}};
  const largePrompt=prompt(largeContext);
  assert.ok(largePrompt.length>600000);
  const largeResult = await execWithInput(process.execPath, ['-e', 'process.stdin.setEncoding("utf8"); let text=""; process.stdin.on("data", c => text+=c); process.stdin.on("end", () => process.stdout.write(text));'], largePrompt, { timeout: 3000 });
  assert.equal(largeResult,largePrompt,'UTF-8 pipe must preserve the whole large prompt');
  for (const images of [[],['geometry sheet.png']]) {
    await generate(largeContext,images,async(command,args,stdin)=>{
      assert.equal(stdin,largePrompt,'Generation must send the whole prompt through stdin');
      assert.equal(args.includes('--file'),images.length>0,'Only images may be attached as files');
      if(images.length)assert.deepEqual(args.slice(args.indexOf('--file')+1),[...images,'--']);
      return JSON.stringify({type:'text',part:{type:'text',text:JSON.stringify({blocks:[{x:1,y:1,z:1,block:'minecraft:stone'}],fills:[]})}});
    });
  }
  await assert.rejects(execWithInput(process.execPath, ['-e', 'console.log(JSON.stringify({type:"step_start"}));console.log(JSON.stringify({type:"text",part:{type:"text",text:"x"}}));setTimeout(()=>{},10000)'], '', {timeout:300}), /таймаут.*генерация ответа/);
  await assert.rejects(execWithInput(process.execPath, ['-e', 'console.log(JSON.stringify({type:"step_start"}));console.log(JSON.stringify({type:"reasoning",part:{type:"reasoning",text:"thinking"}}));setTimeout(()=>{},10000)'], '', {timeout:300}), /таймаут.*обдумывает план/);
  const cancellation = new AbortController();
  const cancelledProcess = execWithInput(process.execPath, ['-e', 'setTimeout(()=>{},10000)'], '', {signal:cancellation.signal});
  setTimeout(()=>cancellation.abort(),100);
  await assert.rejects(cancelledProcess,/ABORT_ERR|abort|отмен/i);
  assert.equal(children.size,0,'Cancelled CLI must leave no tracked process');
  const context = {request:'decorate',size:{x:3,y:3,z:3},palette:[{block:'minecraft:test',count:5}]};
  const good = {blocks:[{x:0,y:1,z:2,block:'minecraft:test',properties:{facing:'south'}}]};
  const completeText = JSON.stringify({type:'text',part:{type:'text',text:JSON.stringify(good)}});
  let apiRecoveryCalls=0;
  assert.deepEqual(await generate(context,[],async()=>++apiRecoveryCalls===1?transient:completeText),good);
  assert.equal(apiRecoveryCalls,2,'A transient JSONL API error must actually recover through generation');
  let authCalls=0;
  await assert.rejects(generate(context,[],async()=>{authCalls++;return permanent;}),/Invalid API key/);
  assert.equal(authCalls,1);
  let emptyCalls=0;
  assert.deepEqual(await generate(context,[],async()=>++emptyCalls===1?'':completeText),good);
  assert.equal(emptyCalls,2);
  await assert.rejects(generate(context,[],async()=>completeText+'\n'+exhausted), /finish=length/);
  await assert.rejects(generate(context,[],async()=>apiError), /Provider unavailable/);
  assert.deepEqual(await generate(context,[],async()=>completeText+'\n'+JSON.stringify({type:'step_finish',part:{reason:'stop'}})),good);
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
