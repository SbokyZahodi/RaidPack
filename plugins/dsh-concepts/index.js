/**
 * Host half of the Concepts bundle: one document store on disk, exposed twice —
 * as a JSON route the Concepts tab writes through, and as agent tools the model
 * reads and edits the same Markdown files with.
 */
import fs from 'node:fs';
import fsp from 'node:fs/promises';
import path from 'node:path';

export const name = '@local/dsh-concepts';

/** Tools are the agent-facing half; `webServer` is injected separately so the tools survive without it. */
export const inject = ['tools'];

const ROUTE = '/concepts';
const MAX_BODY_BYTES = 8 * 1024 * 1024;
const MAX_DOC_BYTES = 1024 * 1024;
const MAX_LIST = 500;

/** Rejection with an HTTP status; anything else becomes a 500. */
class StoreError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

/** Resolve the store directory once per activation. */
function resolveDir(config) {
  const configured = config && typeof config.dir === 'string' ? config.dir.trim() : '';
  const raw = configured || 'concepts';
  return path.resolve(process.cwd(), raw);
}

/**
 * Normalize one document name to a safe `*.md` file name inside the store.
 * @param raw - caller-supplied name, with or without the extension.
 * @returns the file name.
 */
function safeName(raw) {
  const trimmed = String(raw ?? '').trim().replace(/\\/g, '/');
  if (trimmed === '') throw new StoreError(400, 'пустое имя документа');
  const withExt = /\.md$/i.test(trimmed) ? trimmed : `${trimmed}.md`;
  if (withExt.length > 160) throw new StoreError(400, 'слишком длинное имя документа');
  if (/[<>:"/|?*\u0000-\u001f]/.test(withExt)) throw new StoreError(400, 'недопустимые символы в имени документа');
  if (withExt.startsWith('.') || withExt === '.md') throw new StoreError(400, 'имя не может начинаться с точки');
  if (/[. ]\.md$/i.test(withExt)) throw new StoreError(400, 'недопустимое имя документа');
  return withExt;
}

/** Human title of a document: its first `# heading`, else the file name. */
function titleOf(content, fallback) {
  const match = /^\s*#\s+(.+)$/m.exec(content);
  const heading = match ? match[1].replace(/[#\s]+$/, '').trim() : '';
  return heading === '' ? fallback : heading;
}

/** Read one document or throw a 404. */
async function readDoc(dir, rawName) {
  const name = safeName(rawName);
  const file = path.join(dir, name);
  let stat;
  try {
    stat = await fsp.stat(file);
  } catch (error) {
    if (error && error.code === 'ENOENT') throw new StoreError(404, `документ «${name}» не найден`);
    throw error;
  }
  if (!stat.isFile()) throw new StoreError(400, `«${name}» не является файлом`);
  if (stat.size > MAX_DOC_BYTES) throw new StoreError(413, `документ «${name}» больше ${MAX_DOC_BYTES} байт`);
  const content = await fsp.readFile(file, 'utf8');
  return { name, content, size: stat.size, mtime: stat.mtimeMs, title: titleOf(content, name.replace(/\.md$/i, '')) };
}

/** Atomically replace one document, creating the directory when needed. */
async function writeDoc(dir, rawName, content) {
  const name = safeName(rawName);
  const body = String(content ?? '');
  if (Buffer.byteLength(body, 'utf8') > MAX_DOC_BYTES) throw new StoreError(413, `документ «${name}» больше ${MAX_DOC_BYTES} байт`);
  await fsp.mkdir(dir, { recursive: true });
  const file = path.join(dir, name);
  const existed = await fsp.access(file).then(() => true, () => false);
  const temp = `${file}.${process.pid}.${Date.now()}.tmp`;
  await fsp.writeFile(temp, body, 'utf8');
  await fsp.rename(temp, file);
  const stat = await fsp.stat(file);
  return {
    name,
    action: existed ? 'updated' : 'created',
    size: stat.size,
    mtime: stat.mtimeMs,
    title: titleOf(body, name.replace(/\.md$/i, ''))
  };
}

/** List the store, newest first. */
async function listDocs(dir) {
  let entries;
  try {
    entries = await fsp.readdir(dir, { withFileTypes: true });
  } catch (error) {
    if (error && error.code === 'ENOENT') return [];
    throw error;
  }
  const items = [];
  for (const entry of entries) {
    if (!entry.isFile() || !/\.md$/i.test(entry.name) || entry.name.startsWith('.')) continue;
    const file = path.join(dir, entry.name);
    try {
      const stat = await fsp.stat(file);
      let title = entry.name.replace(/\.md$/i, '');
      if (stat.size <= MAX_DOC_BYTES && stat.size < 16384) {
        const head = await fsp.readFile(file, 'utf8');
        title = titleOf(head, title);
      }
      items.push({ name: entry.name, title, size: stat.size, mtime: stat.mtimeMs });
    } catch {
      continue;
    }
  }
  items.sort((a, b) => b.mtime - a.mtime);
  return items.slice(0, MAX_LIST);
}

/** Create a new document, refusing to overwrite an existing one. */
async function createDoc(dir, rawName) {
  await fsp.mkdir(dir, { recursive: true });
  const base = String(rawName ?? '').trim() || 'новый-концепт';
  const name = safeName(base);
  const file = path.join(dir, name);
  const exists = await fsp.access(file).then(() => true, () => false);
  if (exists) throw new StoreError(409, `документ «${name}» уже существует`);
  const title = name.replace(/\.md$/i, '');
  const content = `# ${title.charAt(0).toUpperCase()}${title.slice(1)}\n\n`;
  return writeDoc(dir, name, content);
}

/** Remove one document. */
async function removeDoc(dir, rawName) {
  const name = safeName(rawName);
  try {
    await fsp.unlink(path.join(dir, name));
  } catch (error) {
    if (error && error.code === 'ENOENT') throw new StoreError(404, `документ «${name}» не найден`);
    throw error;
  }
  return { name };
}

/** Dispatch one store call. */
async function call(dir, method, params) {
  switch (method) {
    case 'info':
      return { dir };
    case 'list':
      return { dir, items: await listDocs(dir) };
    case 'read':
      return await readDoc(dir, params.name);
    case 'write': {
      const written = await writeDoc(dir, params.name, params.content);
      return written;
    }
    case 'create':
      return await createDoc(dir, params.name);
    case 'delete':
      return await removeDoc(dir, params.name);
    default:
      throw new StoreError(404, `неизвестный метод «${String(method)}»`);
  }
}

/** Send one JSON body with the right status. */
function sendJson(res, status, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(status, {
    'content-type': 'application/json; charset=utf-8',
    'content-length': Buffer.byteLength(body, 'utf8'),
    'cache-control': 'no-store'
  });
  res.end(body);
}

/** Buffer the request body, refusing oversized payloads. */
async function readBody(req) {
  const chunks = [];
  let total = 0;
  for await (const chunk of req) {
    total += chunk.length;
    if (total > MAX_BODY_BYTES) throw new StoreError(413, 'слишком большой запрос');
    chunks.push(chunk);
  }
  return Buffer.concat(chunks).toString('utf8');
}

/**
 * Register the Concepts store on this deployment.
 * @param ctx - Host plugin context.
 * @param config - the bundle row's configuration; `dir` overrides the store location.
 */
export function apply(ctx, config) {
  const dir = resolveDir(config);
  const root = path.resolve(dir);
  const log = (...args) => {
    try {
      ctx.logger?.debug?.('[dsh-concepts]', ...args);
    } catch {
      /* logging never breaks the store */
    }
  };
  log('store at', root);

  // The store is one implementation; the route and the tools both call it.
  ctx.inject(['webServer'], (inner) => {
    inner.webServer.register({
      kind: 'exact',
      path: ROUTE,
      handler: (req, res) => {
        void handleRequest(req, res);
      }
    });

    async function handleRequest(req, res) {
      try {
        const connection = ctx.get?.('connection');
        const reject = connection && typeof connection.requestRejection === 'function' ? connection.requestRejection : undefined;
        if (reject) {
          const verdict = reject.call(connection, { headers: req.headers });
          if (verdict) {
            sendJson(res, verdict, { ok: false, error: 'доступ отклонён' });
            return;
          }
        }
        let method;
        let params = {};
        if ((req.method || 'GET').toUpperCase() === 'GET') {
          const url = new URL(req.url || ROUTE, 'http://localhost');
          method = url.searchParams.get('method') || 'list';
          params = { name: url.searchParams.get('name') || undefined };
        } else if ((req.method || '').toUpperCase() === 'POST') {
          const raw = await readBody(req);
          let payload;
          try {
            payload = raw.trim() === '' ? {} : JSON.parse(raw);
          } catch {
            throw new StoreError(400, 'тело запроса должно быть JSON');
          }
          method = payload && payload.method;
          params = payload || {};
          if (typeof method !== 'string' || method === '') throw new StoreError(400, 'не указан method');
        } else {
          throw new StoreError(405, 'поддерживаются GET и POST');
        }
        const result = await call(root, method, params);
        sendJson(res, 200, { ok: true, ...result });
      } catch (error) {
        const status = error instanceof StoreError ? error.status : 500;
        const message = error instanceof Error ? error.message : String(error);
        if (status !== 500) {
          sendJson(res, status, { ok: false, error: message });
          return;
        }
        log('route failure', error);
        sendJson(res, 500, { ok: false, error: `ошибка хранилища: ${message}` });
      }
    }
  });

  /** Shared JSON output schema for the tool results. */
  const documentSchema = {
    type: 'object',
    properties: {
      name: { type: 'string' },
      title: { type: 'string' },
      size: { type: 'number' },
      mtime: { type: 'number' }
    }
  };

  ctx.tools.register({
    name: 'concepts_list',
    description:
      'List the concept documents the user keeps in the DSH Concepts tab (Markdown files in one directory). ' +
      'Call this before reading or writing concepts, and again after a write to confirm the file landed.',
    parameters: { type: 'object', properties: {}, additionalProperties: false },
    output: {
      schema: {
        type: 'object',
        properties: {
          dir: { type: 'string' },
          items: { type: 'array', items: documentSchema }
        }
      },
      render: (args, value) => {
        const lines = value.items.map((item) => `- ${item.name} — ${item.title}`);
        const text = [`Каталог концептов: ${value.dir}`, lines.length === 0 ? 'Документов пока нет.' : lines.join('\n')].join('\n');
        return [{ type: 'text', text }];
      }
    },
    async execute() {
      return { dir: root, items: await listDocs(root) };
    }
  });

  ctx.tools.register({
    name: 'concepts_read',
    description:
      'Read one concept document by file name (e.g. "механика-зон.md"). ' +
      'Returns the full Markdown text the user sees in the Concepts tab.',
    parameters: {
      type: 'object',
      properties: {
        name: { type: 'string', description: 'File name of the concept, with or without ".md".' }
      },
      required: ['name'],
      additionalProperties: false
    },
    output: {
      schema: {
        type: 'object',
        properties: {
          name: { type: 'string' },
          title: { type: 'string' },
          content: { type: 'string' },
          mtime: { type: 'number' }
        }
      },
      render: (args, value) => [{ type: 'text', text: `# ${value.name}\n\n${value.content}` }]
    },
    async execute(args) {
      const doc = await readDoc(root, args.name);
      return { name: doc.name, title: doc.title, content: doc.content, mtime: doc.mtime };
    }
  });

  ctx.tools.register({
    name: 'concepts_write',
    description:
      'Create or fully replace one concept document with Markdown text. ' +
      'Pass the WHOLE document body, not a fragment: the file is overwritten. ' +
      'Use a descriptive file name; an existing document of the same name is replaced.',
    parameters: {
      type: 'object',
      properties: {
        name: { type: 'string', description: 'File name of the concept, with or without ".md".' },
        content: { type: 'string', description: 'The complete Markdown body of the document.' }
      },
      required: ['name', 'content'],
      additionalProperties: false
    },
    output: {
      schema: {
        type: 'object',
        properties: {
          name: { type: 'string' },
          action: { type: 'string' },
          size: { type: 'number' },
          mtime: { type: 'number' }
        }
      },
      render: (args, value) => [
        {
          type: 'text',
          text: `${value.action === 'created' ? 'Создан' : 'Обновлён'} концепт ${value.name} (${value.size} байт).`
        }
      ]
    },
    async execute(args) {
      const written = await writeDoc(root, args.name, args.content);
      return { name: written.name, action: written.action, size: written.size, mtime: written.mtime };
    }
  });

  ctx.tools.register({
    name: 'concepts_delete',
    description: 'Delete one concept document by file name. Confirm with the user first: deletion is not undoable.',
    parameters: {
      type: 'object',
      properties: {
        name: { type: 'string', description: 'File name of the concept, with or without ".md".' }
      },
      required: ['name'],
      additionalProperties: false
    },
    output: {
      schema: { type: 'object', properties: { name: { type: 'string' } } },
      render: (args, value) => [{ type: 'text', text: `Удалён концепт ${value.name}.` }]
    },
    async execute(args) {
      return await removeDoc(root, args.name);
    }
  });
}
