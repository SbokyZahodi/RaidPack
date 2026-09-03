import http from "node:http";
import { open, readFile, readdir, stat, writeFile, rename, mkdir } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { gunzipSync, inflateSync } from "node:zlib";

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

const chunkCache = new Map();
const regionHeaderCache = new Map();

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

async function readChunk(region, entry, buffer) {
  const key = `${region.path}:${entry.localX}:${entry.localZ}`;
  if (chunkCache.has(key)) return chunkCache.get(key);
  const nbt = readNbt(decompressChunk(buffer, entry));
  const chunkX = region.regionX * 32 + entry.localX;
  const chunkZ = region.regionZ * 32 + entry.localZ;
  const surface = surfaceForChunk(nbt);
  const result = { x: chunkX, z: chunkZ, ...surface };
  chunkCache.set(key, result);
  return result;
}

async function chunksInBounds(worldPath, dimensionId, bounds) {
  const minChunkX = Math.floor(Number(bounds.minChunkX));
  const maxChunkX = Math.floor(Number(bounds.maxChunkX));
  const minChunkZ = Math.floor(Number(bounds.minChunkZ));
  const maxChunkZ = Math.floor(Number(bounds.maxChunkZ));
  if (![minChunkX, maxChunkX, minChunkZ, maxChunkZ].every(Number.isFinite)
    || maxChunkX < minChunkX || maxChunkZ < minChunkZ) {
    throw new Error("Invalid chunk bounds");
  }
  const requested = (maxChunkX - minChunkX + 1) * (maxChunkZ - minChunkZ + 1);
  if (requested > MAX_CHUNKS_PER_REQUEST) throw new Error(`Too many chunks requested (${requested})`);

  const regions = await regionFilesFor(worldPath, dimensionId);
  const regionMap = new Map(regions.map((region) => [`${region.regionX}:${region.regionZ}`, region]));
  const entriesCache = new Map();
  const bufferCache = new Map();
  const result = [];
  for (let chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
    for (let chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
      const region = regionMap.get(`${Math.floor(chunkX / 32)}:${Math.floor(chunkZ / 32)}`);
      if (!region) continue;
      const localX = ((chunkX % 32) + 32) % 32;
      const localZ = ((chunkZ % 32) + 32) % 32;
      const entries = entriesCache.has(region.path)
        ? entriesCache.get(region.path)
        : await readRegionHeader(region.path);
      entriesCache.set(region.path, entries);
      const entry = entries.find((value) => value.localX === localX && value.localZ === localZ);
      if (!entry) continue;
      try {
        const buffer = bufferCache.has(region.path)
          ? bufferCache.get(region.path)
          : await readFile(region.path);
        bufferCache.set(region.path, buffer);
        result.push(await readChunk(region, entry, buffer));
      } catch (error) {
        console.warn(`Skipping malformed chunk ${chunkX},${chunkZ}: ${error.message}`);
      }
    }
  }
  return result;
}

function sidecarPath(worldPath) {
  return path.join(worldPath, "project_y_zones.json");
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
    const text = await readFile(sidecarPath(worldPath), "utf8");
    const value = JSON.parse(text);
    return value && Array.isArray(value.objects) ? value : { version: 1, objects: [] };
  } catch {
    const objects = legacyObjectsFromSavedData(
      await readSavedData(worldPath, "project_y_regions.dat"),
      await readSavedData(worldPath, "project_y_zone_annotations.dat"));
    return { format: "project-y-zone-studio", version: 1, objects, source: "mod-saveddata" };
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
  if (!/^[a-z0-9_-]{1,32}$/.test(id) || !/^[a-z0-9_-]{1,32}$/.test(type)) {
    throw new Error("Zone ID and type must contain 1-32 lowercase latin characters, numbers, _ or -");
  }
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
    format: "project-y-zone-studio",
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
  if (url.pathname === "/api/chunks" && request.method === "GET") {
    const worldPath = await existingDirectory(url.searchParams.get("path"));
    const chunks = await chunksInBounds(worldPath, url.searchParams.get("dimension") || "minecraft:overworld", {
      minChunkX: url.searchParams.get("minChunkX"),
      maxChunkX: url.searchParams.get("maxChunkX"),
      minChunkZ: url.searchParams.get("minChunkZ"),
      maxChunkZ: url.searchParams.get("maxChunkZ"),
    });
    return json(response, 200, { chunks });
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
    response.writeHead(200, { "Content-Type": contentType, "Content-Length": body.length });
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
  console.log(`Project Y Zone Studio: http://127.0.0.1:${PORT}`);
  console.log("Select a Minecraft world folder in the browser or pass --world <path>.");
});
