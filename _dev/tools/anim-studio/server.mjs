import http from "node:http";
import { readFile, stat } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";

const PORT = Number(process.env.PROJECT_Y_ANIM_PORT || 8770);
const HOST = process.env.PROJECT_Y_ANIM_HOST || "127.0.0.1";
const APP_ROOT = path.dirname(fileURLToPath(import.meta.url));
const PUBLIC_ROOT = path.join(APP_ROOT, "public");
const ENGINE_ROOT = path.join(APP_ROOT, "engine");
const REPO_ROOT = path.resolve(APP_ROOT, "..", "..", "..");
const ARMOR_MODELS_ROOT = path.join(
  REPO_ROOT,
  "mods",
  "05-raidpack-content",
  "src",
  "main",
  "resources",
  "assets",
  "raidpack",
  "models",
  "armor"
);
const ARMOR_TEXTURES_ROOT = path.join(
  REPO_ROOT,
  "mods",
  "05-raidpack-content",
  "src",
  "main",
  "resources",
  "assets",
  "raidpack",
  "textures",
  "models",
  "armor"
);

/** Curated showcase catalog of iconic Project Y Stalcraft 2019 armor suits. */
const ARMOR_CATALOG = [
  { id: "bulat",  source: "sc2019_25075", name: "Булат",               suitClass: "Боевой",        profile: "heavy" },
  { id: "altyn",  source: "sc2019_25303", name: "Алтын",               suitClass: "Боевой",        profile: "heavy" },
  { id: "zarya",  source: "sc2019_25033", name: "Заря",                suitClass: "Комбинированный", profile: "stalker" },
  { id: "seva",   source: "sc2019_25050", name: "СЕВА",                suitClass: "Научный",       profile: "stalker" },
  { id: "berill", source: "sc2019_25041", name: "Берилл-5М",           suitClass: "Боевой",        profile: "stalker" },
  { id: "kyrtka", source: "sc2019_25000", name: "Куртка новичка",      suitClass: "Одежда",        profile: "stalker" },
  { id: "gorka",  source: "sc2019_25012", name: "Горка",               suitClass: "Одежда",        profile: "cautious" },
  { id: "legion", source: "sc2019_25078", name: "Легион",              suitClass: "Боевой",        profile: "heavy" },
  { id: "alba_h", source: "sc2019_25354", name: "Альбатрос-Штурмовик", suitClass: "Тяжёлый",       profile: "heavy" },
  { id: "rigel",  source: "sc2019_25356", name: "Ригель",              suitClass: "Комбинированный", profile: "stalker" },
  { id: "zivcas", source: "sc2019_25350", name: "Зивкас",              suitClass: "Комбинированный", profile: "stalker" },
  { id: "ao5",    source: "sc2019_25066", name: "АО-5",                suitClass: "Комбинированный", profile: "stalker" },
  { id: "atlas",  source: "sc2019_25064", name: "Атлас",               suitClass: "Научный",       profile: "stalker" },
];

const MIME_TYPES = {
  ".html": "text/html; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
  ".mjs": "text/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".json": "application/json; charset=utf-8",
  ".svg": "image/svg+xml",
  ".png": "image/png",
  ".obj": "text/plain; charset=utf-8",
  ".md": "text/markdown; charset=utf-8",
};

function safeJoin(root, relPath) {
  const normalized = path.normalize(relPath).replace(/^(\.\.[/\\])+/, "");
  const resolved = path.resolve(root, normalized);
  if (!resolved.startsWith(root)) return null;
  return resolved;
}

async function resolveAvailableArmors() {
  const available = [];
  for (const entry of ARMOR_CATALOG) {
    const objPath = path.join(ARMOR_MODELS_ROOT, entry.source, `${entry.source}.obj`);
    const texPath = path.join(ARMOR_TEXTURES_ROOT, entry.source, "texture.png");
    const [oStat, tStat] = await Promise.all([
      stat(objPath).catch(() => null),
      stat(texPath).catch(() => null),
    ]);
    if (oStat?.isFile() && tStat?.isFile()) {
      available.push({
        ...entry,
        modelUrl: `/api/armor/${entry.source}/model.obj`,
        textureUrl: `/api/armor/${entry.source}/texture.png`,
      });
    }
  }
  return available;
}

const server = http.createServer(async (req, res) => {
  try {
    const reqUrl = new URL(req.url || "/", `http://${HOST}:${PORT}`);
    let pathname = decodeURIComponent(reqUrl.pathname);

    if (pathname === "/api/health") {
      res.writeHead(200, { "Content-Type": "application/json; charset=utf-8" });
      res.end(JSON.stringify({ ok: true, app: "project-y-anim-studio" }));
      return;
    }

    if (pathname === "/api/armors") {
      const list = await resolveAvailableArmors();
      res.writeHead(200, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
      res.end(JSON.stringify(list));
      return;
    }

    const armorMatch = pathname.match(/^\/api\/armor\/(sc2019_\d+)\/(model\.obj|texture\.png)$/);
    if (armorMatch) {
      const [, sourceId, assetName] = armorMatch;
      const targetPath = assetName === "model.obj"
        ? safeJoin(ARMOR_MODELS_ROOT, path.join(sourceId, `${sourceId}.obj`))
        : safeJoin(ARMOR_TEXTURES_ROOT, path.join(sourceId, "texture.png"));
      const info = targetPath ? await stat(targetPath).catch(() => null) : null;
      if (!info || !info.isFile()) {
        res.writeHead(404, { "Content-Type": "text/plain; charset=utf-8" });
        res.end(`Armor asset not found: ${sourceId}/${assetName}`);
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
    } else {
      if (pathname === "/" || pathname === "") pathname = "/index.html";
      filePath = safeJoin(PUBLIC_ROOT, pathname.slice(1));
    }

    if (!filePath) {
      res.writeHead(403, { "Content-Type": "text/plain; charset=utf-8" });
      res.end("Forbidden");
      return;
    }

    const info = await stat(filePath).catch(() => null);
    if (!info || !info.isFile()) {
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
  console.log(`Project Y Animation Studio running at http://${HOST}:${PORT}`);
});
