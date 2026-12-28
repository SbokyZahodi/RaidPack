import http from "node:http";
import { readdir, readFile, stat } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";

const PORT = Number(process.env.PROJECT_Y_ARMOR_PORT || 8771);
const HOST = process.env.PROJECT_Y_ARMOR_HOST || "127.0.0.1";
const APP_ROOT = path.dirname(fileURLToPath(import.meta.url));
const PUBLIC_ROOT = path.join(APP_ROOT, "public");
const ANIM_STUDIO_ROOT = path.resolve(APP_ROOT, "..", "anim-studio");
const ENGINE_ROOT = path.join(ANIM_STUDIO_ROOT, "engine");
const ANIM_PUBLIC_ROOT = path.join(ANIM_STUDIO_ROOT, "public");
const REPO_ROOT = path.resolve(APP_ROOT, "..", "..", "..");

const ASSETS_ROOT = path.join(
  REPO_ROOT,
  "mods",
  "05-raidpack-content",
  "src",
  "main",
  "resources",
  "assets",
  "raidpack"
);
const ARMOR_MODELS_ROOT = path.join(ASSETS_ROOT, "models", "armor");
const ARMOR_TEXTURES_ROOT = path.join(ASSETS_ROOT, "textures", "models", "armor");
const ARMOR_ICONS_ROOT = path.join(ASSETS_ROOT, "textures", "item", "armor");
const ARMOR_ITEMS_LEGACY_ICONS = path.join(ASSETS_ROOT, "textures", "items", "armor");
const CUSTOM_SOURCE_ROOT = path.join(REPO_ROOT, "_dev", "assets-source", "armor");

/** Curated Stalcraft 2019 references for side-by-side A/B comparison. */
const LEGACY_REFERENCES = [
  { id: "berill",     source: "sc2019_25041", name: "Берилл-5М (Stalcraft 2019)",  suitClass: "Боевой",          profile: "stalker", custom: false },
  { id: "bulat",      source: "sc2019_25075", name: "Булат (Stalcraft 2019)",      suitClass: "Боевой",          profile: "heavy",   custom: false },
  { id: "voskhod",    source: "sc2019_25052", name: "Восход (Stalcraft 2019)",     suitClass: "Тяжёлый",         profile: "heavy",   custom: false },
  { id: "exo",        source: "sc2019_25070", name: "Экзоскелет (Stalcraft 2019)", suitClass: "Экзоскелет",      profile: "heavy",   custom: false },
  { id: "zivcas",     source: "sc2019_25350", name: "ZIVCAS (Stalcraft 2019)",     suitClass: "Комбинированный", profile: "stalker", custom: false },
  { id: "zarya",      source: "sc2019_25033", name: "Заря (Stalcraft 2019)",       suitClass: "Комбинированный", profile: "stalker", custom: false },
  { id: "seva",       source: "sc2019_25050", name: "СЕВА (Stalcraft 2019)",       suitClass: "Научный",         profile: "stalker", custom: false },
  { id: "kyrtka",     source: "sc2019_25000", name: "Куртка новичка (SC 2019)",    suitClass: "Одежда",          profile: "stalker", custom: false },
  { id: "altyn",      source: "sc2019_25303", name: "Алтын (Stalcraft 2019)",      suitClass: "Боевой",          profile: "heavy",   custom: false },
  { id: "legion",     source: "sc2019_25078", name: "Легион (Stalcraft 2019)",     suitClass: "Боевой",          profile: "heavy",   custom: false },
];

const CUSTOM_LABELS = {
  rp_berill_5m: { name: "Берилл-5М (RaidPack Custom)", suitClass: "Боевой", profile: "stalker" },
};

const MIME_TYPES = {
  ".html": "text/html; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
  ".mjs": "text/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".json": "application/json; charset=utf-8",
  ".svg": "image/svg+xml",
  ".png": "image/png",
  ".jpg": "image/jpeg",
  ".obj": "text/plain; charset=utf-8",
};

function safeJoin(root, relPath) {
  const normalized = path.normalize(relPath).replace(/^(\.\.[/\\])+/, "");
  const resolved = path.resolve(root, normalized);
  if (!resolved.startsWith(root)) return null;
  return resolved;
}

async function fileExists(p) {
  try {
    const s = await stat(p);
    return s.isFile();
  } catch {
    return false;
  }
}

async function findIconPath(sourceId) {
  const candidates = [
    path.join(ARMOR_ICONS_ROOT, `${sourceId}.png`),
    path.join(ARMOR_ITEMS_LEGACY_ICONS, `${sourceId}.png`),
    path.join(CUSTOM_SOURCE_ROOT, sourceId, "icon.png"),
  ];
  for (const c of candidates) {
    if (await fileExists(c)) return c;
  }
  return null;
}

async function resolveArmorPaths(sourceId) {
  if (!/^[a-z0-9_-]+$/i.test(sourceId)) return null;
  // 1. Runtime resources folder (mods/05-raidpack-content/...)
  const rtObj = safeJoin(ARMOR_MODELS_ROOT, path.join(sourceId, `${sourceId}.obj`));
  const rtTex = safeJoin(ARMOR_TEXTURES_ROOT, path.join(sourceId, "texture.png"));
  if (rtObj && rtTex && (await fileExists(rtObj)) && (await fileExists(rtTex))) {
    const icon = await findIconPath(sourceId);
    return { objPath: rtObj, texPath: rtTex, iconPath: icon, origin: "runtime" };
  }
  // 2. Source workspace folder (_dev/assets-source/armor/<id>/)
  const srcObj = safeJoin(CUSTOM_SOURCE_ROOT, path.join(sourceId, `${sourceId}.obj`));
  const srcTex = safeJoin(CUSTOM_SOURCE_ROOT, path.join(sourceId, "texture.png"));
  if (srcObj && srcTex && (await fileExists(srcObj)) && (await fileExists(srcTex))) {
    const icon = await findIconPath(sourceId);
    return { objPath: srcObj, texPath: srcTex, iconPath: icon, origin: "source" };
  }
  return null;
}

/** Parse OBJ quickly on the server for live QA diagnostics (polycount, bounds in MC px, groups). */
function inspectObjDiagnostics(objText) {
  const verts = [];
  const uvs = [];
  const groups = new Map();
  let cur = "default";
  let uvOutOfRange = 0;

  for (const raw of objText.split(/\r?\n/)) {
    const line = raw.trim();
    if (!line || line.startsWith("#")) continue;
    if (line.startsWith("v ")) {
      const p = line.split(/\s+/);
      verts.push([parseFloat(p[1]), parseFloat(p[2]), parseFloat(p[3])]);
    } else if (line.startsWith("vt ")) {
      const p = line.split(/\s+/);
      const u = parseFloat(p[1]);
      const v = parseFloat(p[2]);
      uvs.push([u, v]);
      if (u < -0.005 || u > 1.005 || v < -0.005 || v > 1.005) uvOutOfRange++;
    } else if (line.startsWith("o ") || line.startsWith("g ")) {
      cur = line.slice(2).trim().toLowerCase() || "default";
      if (!groups.has(cur)) groups.set(cur, { tris: 0, min: [1e9, 1e9, 1e9], max: [-1e9, -1e9, -1e9] });
    } else if (line.startsWith("f ")) {
      const toks = line.split(/\s+/).slice(1);
      if (toks.length < 3) continue;
      if (!groups.has(cur)) groups.set(cur, { tris: 0, min: [1e9, 1e9, 1e9], max: [-1e9, -1e9, -1e9] });
      const g = groups.get(cur);
      g.tris += toks.length - 2;
      for (const t of toks) {
        const vi = parseInt(t.split("/")[0], 10);
        const v = verts[vi < 0 ? verts.length + vi : vi - 1];
        if (!v) continue;
        for (let k = 0; k < 3; k++) {
          if (v[k] < g.min[k]) g.min[k] = v[k];
          if (v[k] > g.max[k]) g.max[k] = v[k];
        }
      }
    }
  }

  let totalTris = 0;
  const gMin = [1e9, 1e9, 1e9];
  const gMax = [-1e9, -1e9, -1e9];
  const groupSummary = {};
  for (const [name, g] of groups.entries()) {
    if (g.tris === 0) continue;
    totalTris += g.tris;
    for (let k = 0; k < 3; k++) {
      if (g.min[k] < gMin[k]) gMin[k] = g.min[k];
      if (g.max[k] > gMax[k]) gMax[k] = g.max[k];
    }
    groupSummary[name] = {
      tris: g.tris,
      minPx: g.min.map((x) => +(x * 16).toFixed(2)),
      maxPx: g.max.map((x) => +(x * 16).toFixed(2)),
    };
  }

  const required = ["head", "body", "arm_l", "arm_r", "leg_l", "leg_r"];
  const missingGroups = required.filter((r) => !groupSummary[r]);
  const armLMinY = groupSummary.arm_l ? groupSummary.arm_l.minPx[1] : null;
  const armRMinY = groupSummary.arm_r ? groupSummary.arm_r.minPx[1] : null;

  return {
    totalVerts: verts.length,
    totalUvs: uvs.length,
    totalTris,
    uvOutOfRange,
    boundsPx: totalTris > 0
      ? { min: gMin.map((x) => +(x * 16).toFixed(2)), max: gMax.map((x) => +(x * 16).toFixed(2)) }
      : null,
    heightPx: totalTris > 0 ? +((gMax[1] - gMin[1]) * 16).toFixed(2) : 0,
    widthPx: totalTris > 0 ? +((gMax[0] - gMin[0]) * 16).toFixed(2) : 0,
    depthPx: totalTris > 0 ? +((gMax[2] - gMin[2]) * 16).toFixed(2) : 0,
    missingGroups,
    closedHandsEstimate: armLMinY !== null && armRMinY !== null && armLMinY <= 12.6 && armRMinY <= 12.6,
    groups: groupSummary,
  };
}

async function discoverCatalog() {
  const customMap = new Map();
  // Auto-discover custom rp_* suits in both runtime and source folders
  for (const dirRoot of [ARMOR_MODELS_ROOT, CUSTOM_SOURCE_ROOT]) {
    let entries = [];
    try {
      entries = await readdir(dirRoot, { withFileTypes: true });
    } catch {
      continue;
    }
    for (const d of entries) {
      if (!d.isDirectory()) continue;
      if (d.name.startsWith("sc2019_")) continue;
      if (customMap.has(d.name)) continue;
      const resolved = await resolveArmorPaths(d.name);
      if (!resolved) continue;
      const meta = CUSTOM_LABELS[d.name] || {
        name: `${d.name} (Custom)`,
        suitClass: "Custom",
        profile: "stalker",
      };
      customMap.set(d.name, {
        id: d.name,
        source: d.name,
        ...meta,
        custom: true,
        origin: resolved.origin,
        modelUrl: `/api/armor/${d.name}/model.obj`,
        textureUrl: `/api/armor/${d.name}/texture.png`,
        iconUrl: resolved.iconPath ? `/api/armor/${d.name}/icon.png` : null,
      });
    }
  }

  const list = [...customMap.values()];
  for (const ref of LEGACY_REFERENCES) {
    const resolved = await resolveArmorPaths(ref.source);
    if (!resolved) continue;
    list.push({
      ...ref,
      origin: resolved.origin,
      modelUrl: `/api/armor/${ref.source}/model.obj`,
      textureUrl: `/api/armor/${ref.source}/texture.png`,
      iconUrl: resolved.iconPath ? `/api/armor/${ref.source}/icon.png` : null,
    });
  }
  return list;
}

const server = http.createServer(async (req, res) => {
  try {
    const reqUrl = new URL(req.url || "/", `http://${HOST}:${PORT}`);
    let pathname = decodeURIComponent(reqUrl.pathname);

    if (pathname === "/api/health") {
      res.writeHead(200, { "Content-Type": "application/json; charset=utf-8" });
      res.end(JSON.stringify({ ok: true, app: "project-y-armor-studio", port: PORT }));
      return;
    }

    if (pathname === "/api/armors") {
      const list = await discoverCatalog();
      res.writeHead(200, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
      res.end(JSON.stringify(list));
      return;
    }

    const armorMatch = pathname.match(/^\/api\/armor\/([a-z0-9_-]+)\/(model\.obj|texture\.png|icon\.png|stats)$/i);
    if (armorMatch) {
      const [, sourceId, assetName] = armorMatch;
      const resolved = await resolveArmorPaths(sourceId);
      if (!resolved) {
        res.writeHead(404, { "Content-Type": "text/plain; charset=utf-8" });
        res.end(`Armor not found: ${sourceId}`);
        return;
      }
      if (assetName === "stats") {
        const objText = await readFile(resolved.objPath, "utf-8");
        const diag = inspectObjDiagnostics(objText);
        res.writeHead(200, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
        res.end(JSON.stringify({ source: sourceId, origin: resolved.origin, hasIcon: Boolean(resolved.iconPath), ...diag }));
        return;
      }
      const targetPath =
        assetName === "model.obj" ? resolved.objPath
        : assetName === "texture.png" ? resolved.texPath
        : resolved.iconPath;
      if (!targetPath || !(await fileExists(targetPath))) {
        res.writeHead(404, { "Content-Type": "text/plain; charset=utf-8" });
        res.end(`Asset not found: ${sourceId}/${assetName}`);
        return;
      }
      const data = await readFile(targetPath);
      res.writeHead(200, {
        "Content-Type": assetName.endsWith(".png") ? "image/png" : "text/plain; charset=utf-8",
        "Cache-Control": "no-store",
      });
      res.end(data);
      return;
    }

    let filePath = null;
    if (pathname.startsWith("/engine/")) {
      filePath = safeJoin(ENGINE_ROOT, pathname.slice("/engine/".length));
    } else if (pathname === "/armor_loader.js" || pathname === "/mc_skins.js") {
      filePath = safeJoin(ANIM_PUBLIC_ROOT, pathname.slice(1));
    } else {
      if (pathname === "/" || pathname === "") pathname = "/index.html";
      filePath = safeJoin(PUBLIC_ROOT, pathname.slice(1));
    }

    if (!filePath || !(await fileExists(filePath))) {
      res.writeHead(404, { "Content-Type": "text/plain; charset=utf-8" });
      res.end(`Not found: ${pathname}`);
      return;
    }

    const ext = path.extname(filePath).toLowerCase();
    const content = await readFile(filePath);
    res.writeHead(200, {
      "Content-Type": MIME_TYPES[ext] || "application/octet-stream",
      "Cache-Control": "no-store",
    });
    res.end(content);
  } catch (err) {
    res.writeHead(500, { "Content-Type": "text/plain; charset=utf-8" });
    res.end(`Server error: ${err.message}`);
  }
});

server.listen(PORT, HOST, () => {
  console.log(`Project Y Armor Studio running at http://${HOST}:${PORT}`);
});
