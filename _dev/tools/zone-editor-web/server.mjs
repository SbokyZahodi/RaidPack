import http from "node:http";
import crypto from "node:crypto";
import { open, readFile, readdir, rm, stat, writeFile, rename, mkdir } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { gzipSync, gunzipSync, inflateSync } from "node:zlib";
import { parseAnomalyZone } from "./public/anomaly-zones.js";

const PORT = Number(process.env.PROJECT_Y_ZONE_PORT || 8765);
const APP_ROOT = path.dirname(fileURLToPath(import.meta.url));
const PUBLIC_ROOT = path.join(APP_ROOT, "public");
const DEFAULT_WORLD = path.join(APP_ROOT, "..", "..", "run", "saves", "New World");
const SETTINGS_ROOT = process.env.LOCALAPPDATA
  ? path.join(process.env.LOCALAPPDATA, "ProjectY", "ZoneStudio")
  : path.join(APP_ROOT, ".data");
const SETTINGS_PATH = path.join(SETTINGS_ROOT, "settings.json");
const MAX_CHUNKS_PER_REQUEST = 4096;
const MAX_BODY_BYTES = 12 * 1024 * 1024;
const MAX_POLYGON_POINTS = 256;
const OVERVIEW_PX_PER_CHUNK = 2;
const OVERVIEW_SIZE = 32 * OVERVIEW_PX_PER_CHUNK;
const SURFACE_BYTES = 256 * 4 + 256 * 2 + 256;

const chunkCache = new Map();
const regionHeaderCache = new Map();
// Per world+dimension scan state and decoded region overviews.
const overviewScans = new Map();

function overviewScanKey(worldPath, dimensionId) {
  const worldKey = crypto.createHash("sha1").update(path.resolve(worldPath)).digest("hex").slice(0, 12);
  const dimensionKey = dimensionId === "minecraft:the_nether" ? "nether"
    : dimensionId === "minecraft:the_end" ? "end" : "overworld";
  return `${worldKey}/${dimensionKey}`;
}

function overviewCacheDirectory(worldPath, dimensionId) {
  return path.join(SETTINGS_ROOT, "cache", overviewScanKey(worldPath, dimensionId));
}

function cliWorldPath() {
  const index = process.argv.indexOf("--world");
  return index >= 0 && process.argv[index + 1] ? path.resolve(process.argv[index + 1]) : "";
}

async function readSettings() {
  try {
    const value = JSON.parse(await readFile(SETTINGS_PATH, "utf8"));
    return value && typeof value === "object" ? value : {};
  } catch {
    return {};
  }
}

async function rememberWorld(worldPath) {
  const settings = await readSettings();
  await mkdir(SETTINGS_ROOT, { recursive: true });
  const temporary = `${SETTINGS_PATH}.tmp`;
  await writeFile(temporary, `${JSON.stringify({ ...settings, lastWorld: worldPath }, null, 2)}\n`, "utf8");
  await rename(temporary, SETTINGS_PATH);
}

async function mapWithConcurrency(values, limit, worker) {
  const results = new Array(values.length);
  let nextIndex = 0;
  const workers = Array.from({ length: Math.min(limit, values.length) }, async () => {
    while (nextIndex < values.length) {
      const index = nextIndex++;
      results[index] = await worker(values[index], index);
    }
  });
  await Promise.all(workers);
  return results;
}

function dimensionFromPlayer(value) {
  const dimension = String(value || "minecraft:overworld");
  if (dimension === "minecraft:the_nether" || dimension === "-1") return "minecraft:the_nether";
  if (dimension === "minecraft:the_end" || dimension === "1") return "minecraft:the_end";
  return "minecraft:overworld";
}

function playerPositionFromCompound(compound, source, modifiedAt) {
  if (!compound || !Array.isArray(compound.Pos) || compound.Pos.length < 3) return null;
  const [x, y, z] = compound.Pos.map(Number);
  if (![x, y, z].every(Number.isFinite)) return null;
  return {
    x,
    y,
    z,
    yaw: Number.isFinite(Number(compound.Rotation?.[0])) ? Number(compound.Rotation[0]) : 0,
    dimensionId: dimensionFromPlayer(compound.Dimension),
    source,
    modifiedAt,
  };
}

async function readCompressedNbt(filePath) {
  const buffer = await readFile(filePath);
  const decompressed = buffer.length >= 2 && buffer[0] === 0x1f && buffer[1] === 0x8b
    ? gunzipSync(buffer)
    : buffer;
  return readNbt(decompressed);
}

async function lastPlayerPosition(worldPath) {
  const candidates = [];
  const levelPath = path.join(worldPath, "level.dat");
  try {
    const details = await stat(levelPath);
    candidates.push({ path: levelPath, source: "singleplayer", modifiedAt: details.mtimeMs });
  } catch {
    // Worlds copied without level.dat can still contain region files.
  }

  const playerDirectory = path.join(worldPath, "playerdata");
  try {
    const names = (await readdir(playerDirectory)).filter((name) => name.toLowerCase().endsWith(".dat"));
    const playerFiles = await mapWithConcurrency(names, 24, async (name) => {
      const playerPath = path.join(playerDirectory, name);
      const details = await stat(playerPath);
      return { path: playerPath, source: name.slice(0, -4), modifiedAt: details.mtimeMs };
    });
    candidates.push(...playerFiles);
  } catch {
    // Single-player data in level.dat is enough when playerdata is absent.
  }

  candidates.sort((first, second) => second.modifiedAt - first.modifiedAt);
  let levelData = null;
  for (const candidate of candidates) {
    try {
      const nbt = await readCompressedNbt(candidate.path);
      const root = asCompound(nbt.value) || {};
      const data = asCompound(root.Data) || root;
      if (candidate.path === levelPath) levelData = data;
      const player = candidate.path === levelPath ? asCompound(data.Player) : data;
      const position = playerPositionFromCompound(player, candidate.source, candidate.modifiedAt);
      if (position) return position;
    } catch {
      // Try the next recently modified player file.
    }
  }

  if (!levelData) {
    try {
      const nbt = await readCompressedNbt(levelPath);
      const root = asCompound(nbt.value) || {};
      levelData = asCompound(root.Data) || root;
    } catch {
      return null;
    }
  }
  const spawn = [Number(levelData.SpawnX), Number(levelData.SpawnY), Number(levelData.SpawnZ)];
  return spawn.every(Number.isFinite) ? {
    x: spawn[0], y: spawn[1], z: spawn[2],
    dimensionId: "minecraft:overworld",
    source: "world-spawn",
    modifiedAt: 0,
  } : null;
}

function dimensionDirectory(worldPath, dimensionId) {
  if (dimensionId === "minecraft:the_nether") return path.join(worldPath, "DIM-1");
  if (dimensionId === "minecraft:the_end") return path.join(worldPath, "DIM1");
  return worldPath;
}

function dimensionIdFromDirectory(name) {
  if (name === "DIM-1") return "minecraft:the_nether";
  if (name === "DIM1") return "minecraft:the_end";
  return "minecraft:overworld";
}

function parseRegionFileName(name) {
  const match = /^r\.(-?\d+)\.(-?\d+)\.mca$/i.exec(name);
  return match ? { name, regionX: Number(match[1]), regionZ: Number(match[2]) } : null;
}

async function regionFilesFor(worldPath, dimensionId) {
  const regionDirectory = path.join(dimensionDirectory(worldPath, dimensionId), "region");
  let names;
  try {
    names = await readdir(regionDirectory);
  } catch {
    return [];
  }

  return names.map(parseRegionFileName).filter(Boolean).map((region) => ({
    ...region,
    path: path.join(regionDirectory, region.name),
  }));
}

async function readRegionHeader(regionPath) {
  if (regionHeaderCache.has(regionPath)) return regionHeaderCache.get(regionPath);
  const handle = await open(regionPath, "r");
  const buffer = Buffer.alloc(8192);
  const readResult = await handle.read(buffer, 0, buffer.length, 0);
  await handle.close();
  if (readResult.bytesRead < 8192) return [];
  const entries = [];
  for (let index = 0; index < 1024; index++) {
    const location = buffer.readUInt32BE(index * 4);
    const sectorOffset = location >>> 8;
    const sectorCount = location & 0xff;
    if (sectorOffset === 0 || sectorCount === 0) continue;
    entries.push({
      localX: index & 31,
      localZ: index >> 5,
      sectorOffset,
      sectorCount,
    });
  }
  regionHeaderCache.set(regionPath, entries);
  return entries;
}

async function worldInfo(worldPath) {
  const candidates = [
    { directory: worldPath, id: "minecraft:overworld" },
    { directory: path.join(worldPath, "DIM-1"), id: "minecraft:the_nether" },
    { directory: path.join(worldPath, "DIM1"), id: "minecraft:the_end" },
  ];

  const playerPositionPromise = lastPlayerPosition(worldPath);
  const dimensionResults = await Promise.all(candidates.map(async (candidate) => {
    const regions = await regionFilesFor(worldPath, candidate.id);
    if (regions.length === 0) return null;
    let minChunkX = Infinity;
    let minChunkZ = Infinity;
    let maxChunkX = -Infinity;
    let maxChunkZ = -Infinity;
    let chunkCount = 0;

    const entriesByRegion = await mapWithConcurrency(regions, 32, (region) => readRegionHeader(region.path));
    for (let regionIndex = 0; regionIndex < regions.length; regionIndex++) {
      const region = regions[regionIndex];
      const entries = entriesByRegion[regionIndex];
      chunkCount += entries.length;
      for (const entry of entries) {
        const chunkX = region.regionX * 32 + entry.localX;
        const chunkZ = region.regionZ * 32 + entry.localZ;
        minChunkX = Math.min(minChunkX, chunkX);
        minChunkZ = Math.min(minChunkZ, chunkZ);
        maxChunkX = Math.max(maxChunkX, chunkX);
        maxChunkZ = Math.max(maxChunkZ, chunkZ);
      }
    }

    return {
      id: candidate.id,
      regionCount: regions.length,
      chunkCount,
      minChunkX,
      minChunkZ,
      maxChunkX,
      maxChunkZ,
    };
  }));

  return {
    worldPath,
    dimensions: dimensionResults.filter(Boolean),
    playerPosition: await playerPositionPromise,
  };
}

function readNbt(buffer) {
  const reader = new NbtReader(buffer);
  const type = reader.byte();
  if (type !== 10) throw new Error("NBT root is not a compound");
  const name = reader.string();
  return { name, value: reader.payload(type) };
}

class NbtReader {
  constructor(buffer) {
    this.buffer = buffer;
    this.offset = 0;
  }

  byte() {
    return this.buffer.readInt8(this.offset++);
  }

  unsignedByte() {
    return this.buffer.readUInt8(this.offset++);
  }

  short() {
    const value = this.buffer.readInt16BE(this.offset);
    this.offset += 2;
    return value;
  }

  int() {
    const value = this.buffer.readInt32BE(this.offset);
    this.offset += 4;
    return value;
  }

  long() {
    const value = this.buffer.readBigInt64BE(this.offset);
    this.offset += 8;
    return value;
  }

  float() {
    const value = this.buffer.readFloatBE(this.offset);
    this.offset += 4;
    return value;
  }

  double() {
    const value = this.buffer.readDoubleBE(this.offset);
    this.offset += 8;
    return value;
  }

  string() {
    const length = this.buffer.readUInt16BE(this.offset);
    this.offset += 2;
    const value = this.buffer.toString("utf8", this.offset, this.offset + length);
    this.offset += length;
    return value;
  }

  payload(type) {
    switch (type) {
      case 1: return this.byte();
      case 2: return this.short();
      case 3: return this.int();
      case 4: return this.long();
      case 5: return this.float();
      case 6: return this.double();
      case 7: {
        const length = this.int();
        const value = this.buffer.subarray(this.offset, this.offset + length);
        this.offset += length;
        return value;
      }
      case 8: return this.string();
      case 9: {
        const itemType = this.byte();
        const length = this.int();
        const value = [];
        for (let index = 0; index < length; index++) value.push(this.payload(itemType));
        return value;
      }
      case 10: {
        const value = {};
        while (true) {
          const itemType = this.unsignedByte();
          if (itemType === 0) break;
          const name = this.string();
          value[name] = this.payload(itemType);
        }
        return value;
      }
      case 11: {
        const length = this.int();
        const value = [];
        for (let index = 0; index < length; index++) value.push(this.int());
        return value;
      }
      case 12: {
        const length = this.int();
        const value = [];
        for (let index = 0; index < length; index++) value.push(this.long());
        return value;
      }
      default: throw new Error(`Unsupported NBT tag ${type}`);
    }
  }
}

function decompressChunk(buffer, entry) {
  const start = entry.sectorOffset * 4096;
  if (start + 5 > buffer.length) throw new Error("Chunk offset outside region file");
  const length = buffer.readUInt32BE(start);
  const compression = buffer.readUInt8(start + 4);
  const compressed = buffer.subarray(start + 5, start + 4 + length);
  if (compression === 1) return gunzipSync(compressed);
  if (compression === 2) return inflateSync(compressed);
  if (compression === 3) return compressed;
  throw new Error(`Unsupported chunk compression ${compression}`);
}

function asCompound(value) {
  return value && typeof value === "object" && !Buffer.isBuffer(value) && !Array.isArray(value) ? value : null;
}

function blockName(paletteEntry) {
  const compound = asCompound(paletteEntry);
  return typeof compound?.Name === "string" ? compound.Name : "minecraft:air";
}

function isTransparentBlock(name) {
  const block = name.toLowerCase();
  return block.endsWith(":air") || block.endsWith(":cave_air") || block.endsWith(":void_air")
    || block.includes("structure_void") || block.includes("light");
}

function colorForBlock(name) {
  const block = name.toLowerCase().split(":").pop();
  if (block.includes("water")) return 0x3977ad;
  if (block.includes("lava")) return 0xdf6a2e;
  if (block.includes("snow")) return 0xe7eeec;
  if (block.includes("packed_ice")) return 0x79acc4;
  if (block.includes("ice")) return 0xa4d5df;
  if (block.includes("red_sand")) return 0xb97943;
  if (block.includes("sand") || block.includes("sandstone")) return 0xd1bd78;
  if (block.includes("gravel")) return 0x85847e;
  if (block.includes("clay")) return 0x8b8e91;
  if (block.includes("mud")) return 0x514d43;
  if (block.includes("moss")) return 0x638f44;
  if (block.includes("grass_block")) return 0x6d9d4b;
  if (block.includes("grass") || block.includes("fern")) return 0x609448;
  if (block.includes("birch_leaves")) return 0x6f9e56;
  if (block.includes("spruce_leaves")) return 0x41694e;
  if (block.includes("leaves") || block.includes("vine")) return 0x4d8148;
  if (block.includes("podzol")) return 0x68503a;
  if (block.includes("mycelium")) return 0x76656f;
  if (block.includes("dirt") || block.includes("farmland")) return 0x79583e;
  if (block.includes("deepslate") || block.includes("blackstone")) return 0x3f4448;
  if (block.includes("diorite")) return 0xa2a29e;
  if (block.includes("granite")) return 0x8a6555;
  if (block.includes("andesite")) return 0x777c79;
  if (block.includes("stone") || block.includes("cobble")) return 0x858a87;
  if (block.includes("netherrack") || block.includes("nylium") || block.includes("nether")) return 0x8d4b47;
  if (block.includes("end_stone")) return 0xc3ba78;
  if (block.includes("dark_oak")) return 0x4d3828;
  if (block.includes("birch")) return 0xb49d69;
  if (block.includes("log") || block.includes("wood") || block.includes("planks")) return 0x88643e;
  if (block.includes("glass")) return 0x82b8c0;
  if (block.includes("ore") || block.includes("block_of_iron") || block.includes("block_of_gold")) return 0xb99b5f;
  if (block.includes("concrete") || block.includes("terracotta") || block.includes("brick")) return 0x9d6555;
  if (block.includes("flower") || block.includes("mushroom")) return 0xb26f9a;
  return 0x707a79;
}

function paletteIndex(data, blockIndex, bits) {
  if (data.length === 0) return 0;
  // Since Minecraft 1.16 palette values never straddle two longs. Each long
  // contains floor(64 / bits) complete entries and leaves the remaining bits
  // unused. Reading it as one continuous bit stream creates horizontal bands.
  const valuesPerLong = Math.floor(64 / bits);
  const longIndex = Math.floor(blockIndex / valuesPerLong);
  const shift = (blockIndex % valuesPerLong) * bits;
  if (longIndex >= data.length) return 0;
  const mask = (1n << BigInt(bits)) - 1n;
  const value = BigInt.asUintN(64, data[longIndex]) >> BigInt(shift);
  return Number(value & mask);
}

function surfaceForChunk(nbt) {
  const root = asCompound(nbt.value) || {};
  const level = asCompound(root.Level) || root;
  const sections = (Array.isArray(level.sections) ? level.sections
    : Array.isArray(level.Sections) ? level.Sections : [])
    .slice()
    .sort((first, second) => Number(second?.Y ?? second?.y ?? 0) - Number(first?.Y ?? first?.y ?? 0));
  const surface = Array.from({ length: 256 }, () => ({
    y: -Infinity,
    solidY: -Infinity,
    waterY: -Infinity,
    color: 0x20282d,
    water: false,
  }));
  let unresolved = 256;

  for (const section of sections) {
    const compound = asCompound(section);
    if (!compound) continue;
    const sectionY = Number(compound.Y ?? compound.y ?? 0);
    const states = asCompound(compound.block_states) || asCompound(compound.BlockStates);
    if (!states) continue;
    const palette = Array.isArray(states.palette) ? states.palette
      : Array.isArray(states.Palette) ? states.Palette : [];
    if (palette.length === 0) continue;
    const data = Array.isArray(states.data) ? states.data : Array.isArray(states.Data) ? states.Data : [];
    const bits = Math.max(4, Math.ceil(Math.log2(Math.max(1, palette.length))));
    for (let localY = 15; localY >= 0; localY--) {
      for (let localZ = 0; localZ < 16; localZ++) {
        for (let localX = 0; localX < 16; localX++) {
          const pixel = localZ * 16 + localX;
          if (surface[pixel].solidY !== -Infinity) continue;
          const index = (localY << 8) | (localZ << 4) | localX;
          const paletteEntry = palette[paletteIndex(data, index, bits)] || palette[0];
          const name = blockName(paletteEntry);
          if (isTransparentBlock(name)) continue;
          const worldY = sectionY * 16 + localY;
          if (name.toLowerCase().includes("water")) {
            if (surface[pixel].waterY === -Infinity) surface[pixel].waterY = worldY;
            continue;
          }
          surface[pixel].solidY = worldY;
          surface[pixel].y = surface[pixel].waterY !== -Infinity ? surface[pixel].waterY : worldY;
          surface[pixel].water = surface[pixel].waterY !== -Infinity;
          surface[pixel].color = surface[pixel].water ? colorForBlock("minecraft:water") : colorForBlock(name);
          unresolved--;
        }
      }
    }
    if (unresolved === 0) break;
  }

  for (const value of surface) {
    if (value.solidY === -Infinity && value.waterY !== -Infinity) {
      value.y = value.waterY;
      value.solidY = value.waterY;
      value.water = true;
      value.color = colorForBlock("minecraft:water");
    }
  }

  return {
    pixels: surface.map((value) => value.color),
    heights: surface.map((value) => Number.isFinite(value.y) ? value.y : 0),
    waterDepths: surface.map((value) => value.water
      ? Math.max(1, Math.min(63, value.waterY - value.solidY))
      : 0),
  };
}

const maxCachedChunks = 60000;

async function readChunk(region, entry, buffer, cache = true) {
  const key = `${region.path}:${entry.localX}:${entry.localZ}`;
  if (chunkCache.has(key)) return chunkCache.get(key);
  const nbt = readNbt(decompressChunk(buffer, entry));
  const chunkX = region.regionX * 32 + entry.localX;
  const chunkZ = region.regionZ * 32 + entry.localZ;
  const surface = surfaceForChunk(nbt);
  const result = { x: chunkX, z: chunkZ, ...surface };
  if (cache) {
    chunkCache.set(key, result);
    // LRU: drop the oldest entries when the cache grows past the cap.
    while (chunkCache.size > maxCachedChunks) {
      const oldest = chunkCache.keys().next().value;
      chunkCache.delete(oldest);
    }
  }
  return result;
}

const regionEntryMaps = new WeakMap();

function entryMapFor(entries) {
  let map = regionEntryMaps.get(entries);
  if (!map) {
    map = new Map(entries.map((entry) => [`${entry.localX}:${entry.localZ}`, entry]));
    regionEntryMaps.set(entries, map);
  }
  return map;
}

async function loadChunkSurfaces(worldPath, dimensionId, chunkList) {
  if (chunkList.length === 0) return [];
  const regions = await regionFilesFor(worldPath, dimensionId);
  const regionMap = new Map(regions.map((region) => [`${region.regionX}:${region.regionZ}`, region]));
  const entriesCache = new Map();
  const bufferCache = new Map();
  const result = [];
  for (const { x: chunkX, z: chunkZ } of chunkList) {
    const region = regionMap.get(`${Math.floor(chunkX / 32)}:${Math.floor(chunkZ / 32)}`);
    if (!region) continue;
    const localX = ((chunkX % 32) + 32) % 32;
    const localZ = ((chunkZ % 32) + 32) % 32;
    try {
      let entries = entriesCache.get(region.path);
      if (!entries) {
        entries = entryMapFor(await readRegionHeader(region.path));
        entriesCache.set(region.path, entries);
      }
      const entry = entries.get(`${localX}:${localZ}`);
      if (!entry) continue;
      let buffer = bufferCache.get(region.path);
      if (!buffer) {
        buffer = await readFile(region.path);
        bufferCache.set(region.path, buffer);
      }
      result.push(await readChunk(region, entry, buffer));
    } catch (error) {
      console.warn(`Skipping malformed chunk ${chunkX},${chunkZ}: ${error.message}`);
    }
  }
  return result;
}

// --- Surface packing -------------------------------------------------------
// Packed layout per chunk: 256x uint32 LE color, 256x int16 LE height,
// 256x uint8 water depth. Used both on the wire (base64) and in disk caches.

function packSurface(surface) {
  const buffer = Buffer.alloc(SURFACE_BYTES);
  for (let index = 0; index < 256; index++) {
    buffer.writeUInt32LE(surface.pixels[index] >>> 0, index * 4);
    buffer.writeInt16LE(surface.heights[index] | 0, 1024 + index * 2);
    buffer.writeUInt8(surface.waterDepths[index] & 255, 1536 + index);
  }
  return buffer;
}

function unpackSurface(buffer, chunkX, chunkZ) {
  const pixels = new Uint32Array(256);
  const heights = new Int16Array(256);
  const waterDepths = new Uint8Array(256);
  for (let index = 0; index < 256; index++) {
    pixels[index] = buffer.readUInt32LE(index * 4);
    heights[index] = buffer.readInt16LE(1024 + index * 2);
    waterDepths[index] = buffer.readUInt8(1536 + index);
  }
  return { x: chunkX, z: chunkZ, pixels, heights, waterDepths };
}

function serializeChunkSurface(surface) {
  const packed = packSurface(surface);
  return {
    x: surface.x,
    z: surface.z,
    pixels: packed.subarray(0, 1024).toString("base64"),
    heights: packed.subarray(1024, 1536).toString("base64"),
    waterDepths: packed.subarray(1536, 1792).toString("base64"),
  };
}

// --- Region scan + overview tiles ------------------------------------------

function regionOverviewPath(cacheDirectory, region, mtimeMs) {
  return path.join(cacheDirectory, `${region.name}.${Math.round(mtimeMs)}.ovr`);
}

function regionSurfacesPath(cacheDirectory, region, mtimeMs) {
  return path.join(cacheDirectory, `${region.name}.${Math.round(mtimeMs)}.srf.gz`);
}

async function removeStaleCacheFiles(cacheDirectory, region, mtimeMs) {
  let names;
  try {
    names = await readdir(cacheDirectory);
  } catch {
    return;
  }
  const prefix = `${region.name}.`;
  for (const name of names) {
    if (!name.startsWith(prefix)) continue;
    if (name === `${region.name}.${Math.round(mtimeMs)}.ovr`) continue;
    if (name === `${region.name}.${Math.round(mtimeMs)}.srf.gz`) continue;
    try {
      await rm(path.join(cacheDirectory, name));
    } catch {
      // Best-effort cleanup.
    }
  }
}

function buildOverviewFromRecords(records) {
  const pixels = Buffer.alloc(OVERVIEW_SIZE * OVERVIEW_SIZE * 4);
  for (const record of records) {
    const baseX = record.localX * OVERVIEW_PX_PER_CHUNK;
    const baseZ = record.localZ * OVERVIEW_PX_PER_CHUNK;
    for (let tileZ = 0; tileZ < OVERVIEW_PX_PER_CHUNK; tileZ++) {
      for (let tileX = 0; tileX < OVERVIEW_PX_PER_CHUNK; tileX++) {
        let red = 0;
        let green = 0;
        let blue = 0;
        const sampleStride = 16 / OVERVIEW_PX_PER_CHUNK;
        for (let z = 0; z < sampleStride; z++) {
          for (let x = 0; x < sampleStride; x++) {
            const index = (tileZ * sampleStride + z) * 16 + tileX * sampleStride + x;
            const color = record.surface.pixels[index] >>> 0;
            red += (color >> 16) & 255;
            green += (color >> 8) & 255;
            blue += color & 255;
          }
        }
        const sampleCount = sampleStride * sampleStride;
        const offset = ((baseZ + tileZ) * OVERVIEW_SIZE + baseX + tileX) * 4;
        pixels[offset] = Math.round(red / sampleCount);
        pixels[offset + 1] = Math.round(green / sampleCount);
        pixels[offset + 2] = Math.round(blue / sampleCount);
        pixels[offset + 3] = 255;
      }
    }
  }
  return pixels;
}

async function scanRegion(worldPath, dimensionId, region, cacheDirectory) {
  const details = await stat(region.path);
  const mtimeMs = details.mtimeMs;
  const overviewFile = regionOverviewPath(cacheDirectory, region, mtimeMs);
  const surfacesFile = regionSurfacesPath(cacheDirectory, region, mtimeMs);
  let pixels = null;
  let records = null;

  try {
    pixels = await readFile(overviewFile);
    if (pixels.length !== OVERVIEW_SIZE * OVERVIEW_SIZE * 4) pixels = null;
  } catch {
    // Recompute below.
  }
  try {
    const compressed = await readFile(surfacesFile);
    records = decodeSurfacesCache(gunzipSync(compressed), region);
  } catch {
    records = null;
  }

  if (!records) {
    const buffer = await readFile(region.path);
    const entries = await readRegionHeader(region.path);
    records = [];
    for (const entry of entries) {
      try {
        // cache=false: the scan touches every chunk in the world, keeping all
        // surfaces in memory would blow up on large maps; disk cache covers reuse.
        const surface = await readChunk(region, entry, buffer, false);
        records.push({
          localX: entry.localX,
          localZ: entry.localZ,
          surface,
        });
      } catch (error) {
        console.warn(`Skipping malformed chunk in ${region.name}: ${error.message}`);
      }
    }
    try {
      await writeFile(surfacesFile, gzipSync(encodeSurfacesCache(records)));
    } catch {
      // Disk cache is best-effort.
    }
  }

  if (!pixels) {
    pixels = buildOverviewFromRecords(records);
    try {
      await writeFile(overviewFile, pixels);
    } catch {
      // Disk cache is best-effort.
    }
  }
  await removeStaleCacheFiles(cacheDirectory, region, mtimeMs);
  return { x: region.regionX, z: region.regionZ, mtimeMs, pixels, recordCount: records.length };
}

function encodeSurfacesCache(records) {
  const buffer = Buffer.alloc(4 + records.length * (2 + SURFACE_BYTES));
  buffer.writeUInt32LE(records.length, 0);
  let offset = 4;
  for (const record of records) {
    buffer.writeUInt8(record.localX, offset);
    buffer.writeUInt8(record.localZ, offset + 1);
    packSurface(record.surface).copy(buffer, offset + 2);
    offset += 2 + SURFACE_BYTES;
  }
  return buffer;
}

function decodeSurfacesCache(buffer, region) {
  if (buffer.length < 4) return null;
  const count = buffer.readUInt32LE(0);
  if (buffer.length < 4 + count * (2 + SURFACE_BYTES)) return null;
  const records = [];
  let offset = 4;
  for (let index = 0; index < count; index++) {
    const localX = buffer.readUInt8(offset);
    const localZ = buffer.readUInt8(offset + 1);
    const chunkX = region.regionX * 32 + localX;
    const chunkZ = region.regionZ * 32 + localZ;
    const surface = unpackSurface(buffer.subarray(offset + 2, offset + 2 + SURFACE_BYTES), chunkX, chunkZ);
    records.push({ localX, localZ, surface });
    offset += 2 + SURFACE_BYTES;
  }
  return records;
}

function startOverviewScan(worldPath, dimensionId) {
  const key = overviewScanKey(worldPath, dimensionId);
  const existing = overviewScans.get(key);
  if (existing) return existing;
  const status = {
    scanning: true,
    regionsDone: 0,
    regionsTotal: 0,
    error: null,
    regions: new Map(),
  };
  overviewScans.set(key, status);
  (async () => {
    const regions = await regionFilesFor(worldPath, dimensionId);
    status.regionsTotal = regions.length;
    const cacheDirectory = overviewCacheDirectory(worldPath, dimensionId);
    await mkdir(cacheDirectory, { recursive: true });
    for (const region of regions) {
      try {
        const overview = await scanRegion(worldPath, dimensionId, region, cacheDirectory);
        delete overview.recordCount;
        status.regions.set(`${overview.x}:${overview.z}`, overview);
      } catch (error) {
        console.warn(`Overview scan skipped ${region.name}: ${error.message}`);
      }
      status.regionsDone++;
      // Yield to keep the HTTP server responsive during long scans.
      await new Promise((resolve) => setImmediate(resolve));
    }
    status.scanning = false;
  })().catch((error) => {
    status.scanning = false;
    status.error = error.message;
    console.error(`Overview scan failed: ${error.message}`);
  });
  return status;
}

async function regionOverviewTile(worldPath, dimensionId, regionX, regionZ) {
  const status = startOverviewScan(worldPath, dimensionId);
  const region = status.regions.get(`${regionX}:${regionZ}`);
  if (!region) return null;
  return region;
}

function sidecarPath(worldPath) {
  return path.join(worldPath, "raidpack_zones.json");
}

// Older worlds still carry the legacy sidecar; reading it keeps them editable
// until the first save writes the new file.
async function sidecarReadPath(worldPath) {
  const current = sidecarPath(worldPath);
  try {
    await stat(current);
    return current;
  } catch {
    return path.join(worldPath, "project_y_zones.json");
  }
}

async function readSavedData(worldPath, fileName) {
  try {
    const compressed = await readFile(path.join(worldPath, "data", fileName));
    let payload = compressed;
    try {
      payload = gunzipSync(compressed);
    } catch {
      // SavedData is normally gzip-compressed, but accepting raw NBT is useful for diagnostics.
    }
    return readNbt(payload).value;
  } catch {
    return null;
  }
}

function nbtPoint(value, prefix = "") {
  const pointValue = asCompound(value);
  if (!pointValue) return null;
  const x = Number(pointValue[`${prefix}x`] ?? pointValue.x);
  const y = Number(pointValue[`${prefix}y`] ?? pointValue.y);
  const z = Number(pointValue[`${prefix}z`] ?? pointValue.z);
  return [x, y, z].every(Number.isInteger) ? { x, y, z } : null;
}

function legacyObjectsFromSavedData(regionData, annotationData) {
  const objects = [];
  const regionRoot = asCompound(regionData?.data) || asCompound(regionData) || {};
  for (const value of Array.isArray(regionRoot.regions) ? regionRoot.regions : []) {
    const region = asCompound(value);
    const min = nbtPoint(region?.min);
    const max = nbtPoint(region?.max);
    if (!region || !min || !max) continue;
    const polygon = Array.isArray(region.polygon)
      ? region.polygon.map((pointValue) => nbtPoint(pointValue)).filter(Boolean)
      : [];
    const isPolygon = region.shape === "polygon" && polygon.length >= 3;
    objects.push({
      kind: "region",
      id: String(region.id || ""),
      type: String(region.type || "safe"),
      dimensionId: String(region.dimension || "minecraft:overworld"),
      min,
      max,
      shape: isPolygon ? "polygon" : region.shape === "chunks" ? "chunks" : "box",
      points: isPolygon ? polygon : [],
      chunks: Array.isArray(region.chunks) ? region.chunks.map((value) => String(value)) : [],
    });
  }
  const annotationRoot = asCompound(annotationData?.data) || asCompound(annotationData) || {};
  for (const value of Array.isArray(annotationRoot.points) ? annotationRoot.points : []) {
    const pointValue = asCompound(value);
    const position = pointValue ? nbtPoint({ x: pointValue.x, y: pointValue.y, z: pointValue.z }) : null;
    if (!pointValue || !position) continue;
    objects.push({ kind: "point", id: String(pointValue.id || ""), type: String(pointValue.type || "spawn"),
      dimensionId: String(pointValue.dimension || "minecraft:overworld"), position, radius: Number(pointValue.radius || 0) });
  }
  for (const value of Array.isArray(annotationRoot.markers) ? annotationRoot.markers : []) {
    const marker = asCompound(value);
    const position = marker ? nbtPoint({ x: marker.x, y: marker.y, z: marker.z }) : null;
    if (!marker || !position) continue;
    objects.push({ kind: "marker", id: String(marker.id || ""), type: String(marker.type || "poi"),
      label: String(marker.label || marker.id || ""), dimensionId: String(marker.dimension || "minecraft:overworld"), position });
  }
  return objects;
}

async function readZones(worldPath) {
  try {
    const text = await readFile(await sidecarReadPath(worldPath), "utf8");
    const value = JSON.parse(text);
    return value && Array.isArray(value.objects) ? value : { version: 1, objects: [] };
  } catch {
    const objects = legacyObjectsFromSavedData(
      await readSavedData(worldPath, "project_y_regions.dat"),
      await readSavedData(worldPath, "project_y_zone_annotations.dat"));
    return { format: "raidpack-zone-studio", version: 1, objects, source: "mod-saveddata" };
  }
}

function validPoint(point) {
  return point && Number.isInteger(point.x) && Number.isInteger(point.y) && Number.isInteger(point.z);
}

function validPolygon(points) {
  if (!Array.isArray(points) || points.length < 3 || !points.every(validPoint)) return false;
  const unique = new Set(points.map((value) => `${value.x}:${value.z}`));
  if (unique.size < 3) return false;
  let area = 0;
  for (let index = 0; index < points.length; index++) {
    const current = points[index];
    const next = points[(index + 1) % points.length];
    area += current.x * next.z - next.x * current.z;
  }
  return Math.abs(area) > 0.5;
}

function boundsForPoints(points) {
  return {
    min: {
      x: Math.min(...points.map((value) => value.x)),
      y: Math.min(...points.map((value) => value.y)),
      z: Math.min(...points.map((value) => value.z)),
    },
    max: {
      x: Math.max(...points.map((value) => value.x)),
      y: Math.max(...points.map((value) => value.y)),
      z: Math.max(...points.map((value) => value.z)),
    },
  };
}

function sanitizeObject(object) {
  if (!object || typeof object !== "object") throw new Error("Invalid zone object");
  const id = String(object.id || "").trim().toLowerCase();
  const type = String(object.type || "").trim().toLowerCase();
  const kind = String(object.kind || "").trim().toLowerCase();
  const dimensionId = String(object.dimensionId || object.dimension || "minecraft:overworld");
  if (!/^[a-z0-9_-]{1,32}$/.test(id) || !/^[a-z0-9_-]{1,128}$/.test(type)) {
    throw new Error("Zone ID: 1-32, type: 1-128 lowercase latin characters, numbers, _ or -");
  }
  if (type.startsWith("anomaly_zone_") && !parseAnomalyZone(type)) throw new Error("Unknown anomaly in zone profile");
  if (!["region", "point", "marker"].includes(kind)) throw new Error("Unknown zone object kind");
  if (!["minecraft:overworld", "minecraft:the_nether", "minecraft:the_end"].includes(dimensionId)) {
    throw new Error("Unsupported dimension");
  }
  const clean = {
    kind,
    id,
    type,
    label: String(object.label || "").trim().slice(0, 96),
    dimensionId,
  };
  if (kind === "region") {
    clean.shape = object.shape === "polygon" ? "polygon" : object.shape === "chunks" ? "chunks" : "box";
    if (clean.shape === "polygon") {
      const points = Array.isArray(object.points) ? object.points : [];
      if (points.length > MAX_POLYGON_POINTS || !validPolygon(points)) {
        throw new Error(`Region ${id} has an invalid polygon`);
      }
      clean.points = points.map((value) => ({ x: value.x, y: value.y, z: value.z }));
      const bounds = boundsForPoints(clean.points);
      const minY = validPoint(object.min) ? Math.min(object.min.y, object.max?.y ?? object.min.y) : bounds.min.y;
      const maxY = validPoint(object.max) ? Math.max(object.min?.y ?? object.max.y, object.max.y) : bounds.max.y;
      clean.min = { x: bounds.min.x, y: minY, z: bounds.min.z };
      clean.max = { x: bounds.max.x, y: maxY, z: bounds.max.z };
    } else {
      if (!validPoint(object.min) || !validPoint(object.max)) throw new Error(`Region ${id} has invalid bounds`);
      clean.min = { x: object.min.x, y: object.min.y, z: object.min.z };
      clean.max = { x: object.max.x, y: object.max.y, z: object.max.z };
    }
    clean.chunks = Array.isArray(object.chunks) ? object.chunks.slice(0, 65536).map((value) => {
      if (typeof value === "string" && /^-?\d+$/.test(value)) return value;
      return Number.isSafeInteger(value) ? value : null;
    }).filter((value) => value !== null) : [];
    if (clean.shape === "chunks" && clean.chunks.length === 0) {
      throw new Error(`Region ${id} has no chunks`);
    }
  } else {
    if (!validPoint(object.position)) throw new Error(`${kind} ${id} has invalid position`);
    clean.position = { x: object.position.x, y: object.position.y, z: object.position.z };
    clean.radius = Math.max(0, Math.min(64, Number.isInteger(object.radius) ? object.radius : 0));
  }
  return clean;
}

async function saveZones(worldPath, body) {
  const objects = Array.isArray(body?.objects) ? body.objects.map(sanitizeObject) : [];
  const value = {
    format: "raidpack-zone-studio",
    version: 1,
    worldName: path.basename(worldPath),
    updatedAt: new Date().toISOString(),
    objects,
  };
  const destination = sidecarPath(worldPath);
  const temporary = `${destination}.tmp`;
  await writeFile(temporary, `${JSON.stringify(value, null, 2)}\n`, "utf8");
  try {
    await rename(destination, `${destination}.bak`);
  } catch {
    // The first save has no backup yet.
  }
  await rename(temporary, destination);
  return value;
}

async function existingDirectory(value) {
  if (!value) throw new Error("World path is empty");
  const resolved = path.resolve(value);
  const details = await stat(resolved);
  if (!details.isDirectory()) throw new Error("World path is not a directory");
  return resolved;
}

function json(response, status, value) {
  const body = JSON.stringify(value);
  response.writeHead(status, {
    "Content-Type": "application/json; charset=utf-8",
    "Content-Length": Buffer.byteLength(body),
    "Cache-Control": "no-store",
  });
  response.end(body);
}

async function requestBody(request) {
  const parts = [];
  let size = 0;
  for await (const part of request) {
    size += part.length;
    if (size > MAX_BODY_BYTES) throw new Error("Request body is too large");
    parts.push(part);
  }
  return JSON.parse(Buffer.concat(parts).toString("utf8") || "{}");
}

async function route(request, response) {
  const url = new URL(request.url, `http://${request.headers.host || "127.0.0.1"}`);
  if (url.pathname === "/api/config" && request.method === "GET") {
    const settings = await readSettings();
    const candidates = [cliWorldPath(), settings.lastWorld, DEFAULT_WORLD].filter(Boolean);
    let defaultWorld = "";
    for (const candidate of candidates) {
      try {
        const details = await stat(candidate);
        if (details.isDirectory()) {
          defaultWorld = path.resolve(candidate);
          break;
        }
      } catch {
        // Ignore worlds that were moved or deleted.
      }
    }
    return json(response, 200, {
      port: PORT,
      defaultWorld,
    });
  }
  if (url.pathname === "/api/world-info" && request.method === "GET") {
    const worldPath = await existingDirectory(url.searchParams.get("path"));
    const info = await worldInfo(worldPath);
    await rememberWorld(worldPath);
    return json(response, 200, info);
  }
  if (url.pathname === "/api/chunks" && (request.method === "GET" || request.method === "POST")) {
    const body = request.method === "POST" ? await requestBody(request) : null;
    const worldPath = await existingDirectory(request.method === "POST"
      ? body.worldPath || url.searchParams.get("path")
      : url.searchParams.get("path"));
    const dimension = url.searchParams.get("dimension") || "minecraft:overworld";
    let chunkList;
    if (request.method === "POST") {
      const requested = Array.isArray(body.chunks) ? body.chunks : [];
      if (requested.length > MAX_CHUNKS_PER_REQUEST) {
        throw new Error(`Too many chunks requested (${requested.length})`);
      }
      chunkList = requested.map((value) => {
        const pair = Array.isArray(value) ? value : [value?.x, value?.z];
        return { x: Number(pair[0]), z: Number(pair[1]) };
      }).filter((value) => Number.isFinite(value.x) && Number.isFinite(value.z));
    } else {
      const minChunkX = Number(url.searchParams.get("minChunkX"));
      const maxChunkX = Number(url.searchParams.get("maxChunkX"));
      const minChunkZ = Number(url.searchParams.get("minChunkZ"));
      const maxChunkZ = Number(url.searchParams.get("maxChunkZ"));
      if (![minChunkX, maxChunkX, minChunkZ, maxChunkZ].every(Number.isFinite)) {
        throw new Error("Invalid chunk bounds");
      }
      chunkList = [];
      for (let chunkZ = Math.floor(minChunkZ); chunkZ <= Math.floor(maxChunkZ); chunkZ++) {
        for (let chunkX = Math.floor(minChunkX); chunkX <= Math.floor(maxChunkX); chunkX++) {
          chunkList.push({ x: chunkX, z: chunkZ });
        }
      }
      if (chunkList.length > MAX_CHUNKS_PER_REQUEST) {
        throw new Error(`Too many chunks requested (${chunkList.length})`);
      }
    }
    const chunks = (await loadChunkSurfaces(worldPath, dimension, chunkList)).map(serializeChunkSurface);
    return json(response, 200, { chunks });
  }
  if (url.pathname === "/api/overview" && request.method === "GET") {
    const worldPath = await existingDirectory(url.searchParams.get("path"));
    const dimensionId = url.searchParams.get("dimension") || "minecraft:overworld";
    const status = startOverviewScan(worldPath, dimensionId);
    return json(response, 200, {
      scanning: status.scanning,
      regionsDone: status.regionsDone,
      regionsTotal: status.regionsTotal,
      error: status.error,
      regions: [...status.regions.values()].map((region) => ({
        x: region.x,
        z: region.z,
        mtimeMs: region.mtimeMs,
      })),
    });
  }
  if (url.pathname === "/api/overview-tile" && request.method === "GET") {
    const worldPath = await existingDirectory(url.searchParams.get("path"));
    const dimensionId = url.searchParams.get("dimension") || "minecraft:overworld";
    const regionX = Number(url.searchParams.get("regionX"));
    const regionZ = Number(url.searchParams.get("regionZ"));
    if (![regionX, regionZ].every(Number.isInteger)) throw new Error("Invalid region coordinates");
    const region = await regionOverviewTile(worldPath, dimensionId, regionX, regionZ);
    if (!region) return json(response, 404, { error: "Region overview is not ready" });
    return json(response, 200, {
      x: region.x,
      z: region.z,
      mtimeMs: region.mtimeMs,
      size: OVERVIEW_SIZE,
      pixels: region.pixels.toString("base64"),
    });
  }
  if (url.pathname === "/api/zones" && request.method === "GET") {
    const worldPath = await existingDirectory(url.searchParams.get("path"));
    return json(response, 200, await readZones(worldPath));
  }
  if (url.pathname === "/api/zones" && request.method === "POST") {
    const body = await requestBody(request);
    const worldPath = await existingDirectory(body.worldPath);
    return json(response, 200, await saveZones(worldPath, body));
  }
  if (url.pathname.startsWith("/api/")) return json(response, 404, { error: "API route not found" });

  const requested = url.pathname === "/" ? "/index.html" : url.pathname;
  const filePath = path.resolve(PUBLIC_ROOT, `.${requested}`);
  if (!filePath.startsWith(`${PUBLIC_ROOT}${path.sep}`)) return json(response, 403, { error: "Forbidden" });
  try {
    const body = await readFile(filePath);
    const extension = path.extname(filePath).toLowerCase();
    const contentType = {
      ".html": "text/html; charset=utf-8",
      ".css": "text/css; charset=utf-8",
      ".js": "text/javascript; charset=utf-8",
      ".json": "application/json; charset=utf-8",
      ".svg": "image/svg+xml",
    }[extension] || "application/octet-stream";
    response.writeHead(200, {
      "Content-Type": contentType,
      "Content-Length": body.length,
      // The tool is under active development; never let the browser pin a stale client.
      "Cache-Control": "no-store",
    });
    response.end(body);
  } catch {
    json(response, 404, { error: "File not found" });
  }
}

const server = http.createServer((request, response) => {
  route(request, response).catch((error) => {
    console.error(error);
    json(response, 400, { error: error.message || "Request failed" });
  });
});

server.listen(PORT, "127.0.0.1", () => {
  console.log(`RaidPack Zone Studio: http://127.0.0.1:${PORT}`);
  console.log("Select a Minecraft world folder in the browser or pass --world <path>.");
});
