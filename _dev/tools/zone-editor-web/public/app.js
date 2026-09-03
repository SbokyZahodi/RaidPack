const refs = {
  worldPath: document.querySelector("#world-path"),
  loadWorld: document.querySelector("#load-world"),
  worldName: document.querySelector("#world-name"),
  worldMeta: document.querySelector("#world-meta"),
  dimension: document.querySelector("#dimension"),
  toolHint: document.querySelector("#tool-hint"),
  objectCount: document.querySelector("#object-count"),
  objectSearch: document.querySelector("#object-search"),
  objectList: document.querySelector("#object-list"),
  mapViewport: document.querySelector("#map-viewport"),
  canvas: document.querySelector("#map-canvas"),
  mapSubtitle: document.querySelector("#map-subtitle"),
  mapCoordinates: document.querySelector("#map-coordinates"),
  mapStatus: document.querySelector("#map-status"),
  appStatus: document.querySelector("#app-status"),
  inspectorTitle: document.querySelector("#inspector-title"),
  inspectorSubtitle: document.querySelector("#inspector-subtitle"),
  inspectorEmpty: document.querySelector("#inspector-empty"),
  inspectorForm: document.querySelector("#inspector-form"),
  objectId: document.querySelector("#object-id"),
  objectType: document.querySelector("#object-type"),
  objectLabel: document.querySelector("#object-label"),
  objectRadius: document.querySelector("#object-radius"),
  regionShapeGroup: document.querySelector("#region-shape-group"),
  regionShape: document.querySelector("#region-shape"),
  polygonCard: document.querySelector("#polygon-card"),
  polygonPointCount: document.querySelector("#polygon-point-count"),
  polygonPointList: document.querySelector("#polygon-point-list"),
  finishRegion: document.querySelector("#finish-region"),
  undoRegionPoint: document.querySelector("#undo-region-point"),
  clearRegionPoints: document.querySelector("#clear-region-points"),
  firstPositionTitle: document.querySelector("#first-position-title"),
  positionFirstCard: document.querySelector("#position-first-card"),
  minX: document.querySelector("#min-x"),
  minY: document.querySelector("#min-y"),
  minZ: document.querySelector("#min-z"),
  maxX: document.querySelector("#max-x"),
  maxY: document.querySelector("#max-y"),
  maxZ: document.querySelector("#max-z"),
  positionTwoCard: document.querySelector("#position-two-card"),
  deleteObject: document.querySelector("#delete-object"),
  resetObject: document.querySelector("#reset-object"),
  importJson: document.querySelector("#import-json"),
  exportJson: document.querySelector("#export-json"),
  saveZones: document.querySelector("#save-zones"),
  jsonFile: document.querySelector("#json-file"),
  fitMap: document.querySelector("#fit-map"),
  zoomIn: document.querySelector("#zoom-in"),
  zoomOut: document.querySelector("#zoom-out"),
  zoomLabel: document.querySelector("#zoom-label"),
  toggleGrid: document.querySelector("#toggle-grid"),
  mapScaleLabel: document.querySelector("#map-scale-label"),
  mapScaleLine: document.querySelector("#map-scale-line"),
  mapWelcome: document.querySelector("#map-welcome"),
  worldStateText: document.querySelector(".world-state span"),
  playerPosition: document.querySelector("#player-position"),
  focusPlayer: document.querySelector("#focus-player"),
};

const typeColors = {
  safe: "#65c178",
  spawn: "#5d9dff",
  extraction: "#ff9852",
  loot: "#f5c84b",
  anomaly: "#b878f2",
  quest: "#4cd6c0",
  raid: "#f06464",
};

const kindNames = { region: "Область", point: "Точка", marker: "Метка" };
const toolHints = {
  select: "Выбери объект на карте или в списке",
  region: "ЛКМ — вершина контура · клик по первой или Enter — завершить",
  point: "Кликни позицию точки на карте",
  marker: "Кликни позицию метки на карте",
};

const state = {
  worldPath: "",
  info: null,
  playerPosition: null,
  dimension: "minecraft:overworld",
  chunks: new Map(),
  tileCache: new Map(),
  objects: [],
  snapshots: new Map(),
  selectedKey: null,
  tool: "select",
  pickPosition: null,
  dirty: false,
  cameraX: 0,
  cameraZ: 0,
  zoom: 1,
  showGrid: true,
  drag: null,
  lastChunkRequest: "",
  chunkRequestTimer: 0,
  loadGeneration: 0,
  pointerWorld: null,
};

const context = refs.canvas.getContext("2d");

function objectKey(object) {
  return `${object.kind}:${object.id}`;
}

function typeColor(type) {
  return typeColors[String(type || "").toLowerCase()] || "#c4d0d4";
}

function cssToRgb(value) {
  const number = Number.parseInt(value.replace("#", ""), 16);
  return { r: (number >> 16) & 255, g: (number >> 8) & 255, b: number & 255 };
}

function clone(value) {
  return JSON.parse(JSON.stringify(value));
}

function integerOrNull(value) {
  if (value === "" || value === null || value === undefined) return null;
  const number = Number(value);
  return Number.isInteger(number) ? number : null;
}

function point(x = null, y = 64, z = null) {
  return { x, y, z };
}

function normalizeObject(raw) {
  const kind = String(raw?.kind || "").toLowerCase();
  if (!kindNames[kind]) return null;
  const object = {
    kind,
    id: String(raw.id || "").trim().toLowerCase(),
    type: String(raw.type || (kind === "region" ? "safe" : kind === "point" ? "spawn" : "poi"))
      .trim().toLowerCase(),
    label: String(raw.label || "").trim(),
    dimensionId: String(raw.dimensionId || raw.dimension || "minecraft:overworld"),
    _saved: Boolean(raw._saved),
  };
  if (kind === "region") {
    object.min = raw.min ? point(integerOrNull(raw.min.x), integerOrNull(raw.min.y), integerOrNull(raw.min.z)) : point();
    object.max = raw.max ? point(integerOrNull(raw.max.x), integerOrNull(raw.max.y), integerOrNull(raw.max.z)) : point();
    object.shape = raw.shape === "polygon" ? "polygon" : raw.shape === "chunks" ? "chunks" : "box";
    object.points = Array.isArray(raw.points) ? raw.points.map((value) => point(
      integerOrNull(value?.x), integerOrNull(value?.y), integerOrNull(value?.z))).filter(validPoint) : [];
    if (object.shape === "polygon" && object.points.length > 0) updateRegionBounds(object);
    object.chunks = Array.isArray(raw.chunks) ? raw.chunks.map((value) => {
      if (typeof value === "string" && /^-?\d+$/.test(value)) return value;
      return Number.isSafeInteger(value) ? value : null;
    }).filter((value) => value !== null) : [];
  } else {
    const position = raw.position || {};
    object.position = point(integerOrNull(position.x), integerOrNull(position.y), integerOrNull(position.z));
    object.radius = Math.max(0, Math.min(64, integerOrNull(raw.radius) ?? 0));
  }
  return object;
}

function serializeObject(object) {
  const clean = {
    kind: object.kind,
    id: object.id,
    type: object.type,
    label: object.label,
    dimensionId: object.dimensionId,
  };
  if (object.kind === "region") {
    clean.min = clone(object.min);
    clean.max = clone(object.max);
    clean.shape = object.shape || "box";
    clean.chunks = object.chunks || [];
    if (clean.shape === "polygon") clean.points = clone(object.points || []);
  } else {
    clean.position = clone(object.position);
    clean.radius = object.radius || 0;
  }
  return clean;
}

function payload() {
  return {
    format: "project-y-zone-studio",
    version: 1,
    worldName: state.worldPath.split(/[\\/]/).filter(Boolean).pop() || "",
    objects: state.objects.map(serializeObject),
  };
}

function setStatus(message, mapMessage = message) {
  refs.appStatus.textContent = message;
  refs.mapStatus.textContent = mapMessage;
}

function showError(error) {
  const message = error?.message || String(error);
  setStatus("Ошибка: " + message, "Ошибка загрузки");
  console.error(error);
}

async function api(url, options) {
  const response = await fetch(url, options);
  const body = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(body.error || `HTTP ${response.status}`);
  return body;
}

async function loadConfig() {
  try {
    const config = await api("/api/config");
    if (config.defaultWorld) {
      refs.worldPath.value = config.defaultWorld;
      await loadWorld();
    }
  } catch (error) {
    showError(error);
  }
}

async function loadWorld() {
  const worldPath = refs.worldPath.value.trim();
  if (!worldPath) {
    setStatus("Укажи путь к папке мира");
    refs.worldPath.focus();
    return;
  }
  refs.loadWorld.disabled = true;
  setStatus("Читаю файлы мира...", "Ищу сохранённую поверхность");
  const loadGeneration = ++state.loadGeneration;
  try {
    const info = await api(`/api/world-info?path=${encodeURIComponent(worldPath)}`);
    state.worldPath = info.worldPath;
    state.info = info;
    state.playerPosition = info.playerPosition || null;
    state.chunks.clear();
    state.tileCache.clear();
    state.lastChunkRequest = "";
    const dimensions = info.dimensions || [];
    const playerDimension = state.playerPosition?.dimensionId;
    if (playerDimension && dimensions.some((value) => value.id === playerDimension)) state.dimension = playerDimension;
    else if (!dimensions.some((value) => value.id === state.dimension)) state.dimension = dimensions[0]?.id || "minecraft:overworld";
    populateDimensions(dimensions);
    refs.worldName.textContent = state.worldPath.split(/[\\/]/).filter(Boolean).pop() || "Мир";
    const totalChunks = dimensions.reduce((sum, value) => sum + value.chunkCount, 0);
    refs.worldMeta.textContent = `${dimensions.length} измерения · ${totalChunks.toLocaleString("ru-RU")} сохранённых участков 16×16`;
    document.body.classList.add("world-loaded");
    refs.worldStateText.textContent = "загружен";
    refs.mapWelcome.hidden = true;
    refs.focusPlayer.disabled = !state.playerPosition;
    if (state.playerPosition) {
      const player = state.playerPosition;
      refs.playerPosition.hidden = false;
      refs.playerPosition.querySelector("span").textContent = `Последняя позиция: X ${Math.floor(player.x)}, Y ${Math.floor(player.y)}, Z ${Math.floor(player.z)}`;
    } else {
      refs.playerPosition.hidden = true;
    }
    refs.dimension.disabled = dimensions.length === 0;
    const zones = await api(`/api/zones?path=${encodeURIComponent(state.worldPath)}`);
    state.objects = (zones.objects || []).map((value) => normalizeObject({ ...value, _saved: true })).filter(Boolean);
    state.snapshots = new Map(state.objects.map((object) => [objectKey(object), clone(object)]));
    state.selectedKey = null;
    state.dirty = false;
    if (state.playerPosition && state.playerPosition.dimensionId === state.dimension) focusOnPlayer(false);
    else fitMap(false);
    updateInspector();
    updateObjectList();
    updateMapSubtitle();
    if (state.playerPosition && state.playerPosition.dimensionId === state.dimension) {
      setStatus("Мир открыт", "Загружаю ближайшие участки вокруг игрока...");
      await loadChunksAroundPlayer(4, loadGeneration);
      if (loadGeneration !== state.loadGeneration) return;
      setStatus("Мир открыт", "Ближайшая область готова · соседние участки догружаются");
      window.setTimeout(async () => {
        if (loadGeneration !== state.loadGeneration) return;
        await loadChunksAroundPlayer(9, loadGeneration);
        if (loadGeneration === state.loadGeneration) {
          setStatus("Мир открыт", `${state.chunks.size.toLocaleString("ru-RU")} участков вокруг игрока показано`);
        }
      }, 0);
    } else {
      requestVisibleChunks();
      setStatus("Мир открыт", "Последняя позиция игрока не найдена · загружаю центр мира");
    }
  } catch (error) {
    showError(error);
  } finally {
    refs.loadWorld.disabled = false;
  }
}

function populateDimensions(dimensions) {
  refs.dimension.replaceChildren();
  const names = {
    "minecraft:overworld": "Верхний мир",
    "minecraft:the_nether": "Незер",
    "minecraft:the_end": "Энд",
  };
  for (const value of dimensions) {
    const option = document.createElement("option");
    option.value = value.id;
    option.textContent = names[value.id] || value.id;
    refs.dimension.append(option);
  }
  refs.dimension.value = state.dimension;
}

function currentDimensionInfo() {
  return state.info?.dimensions?.find((value) => value.id === state.dimension) || null;
}

function mapBounds() {
  const dimension = currentDimensionInfo();
  if (!dimension) return { minX: -256, minZ: -256, maxX: 256, maxZ: 256 };
  return {
    minX: dimension.minChunkX * 16,
    minZ: dimension.minChunkZ * 16,
    maxX: (dimension.maxChunkX + 1) * 16,
    maxZ: (dimension.maxChunkZ + 1) * 16,
  };
}

function fitMap(loadChunks = true) {
  const bounds = mapBounds();
  const width = Math.max(16, bounds.maxX - bounds.minX);
  const height = Math.max(16, bounds.maxZ - bounds.minZ);
  const viewportWidth = Math.max(320, refs.mapViewport.clientWidth - 80);
  const viewportHeight = Math.max(240, refs.mapViewport.clientHeight - 70);
  state.zoom = Math.max(0.06, Math.min(8, Math.min(viewportWidth / width, viewportHeight / height)));
  state.cameraX = (bounds.minX + bounds.maxX) / 2;
  state.cameraZ = (bounds.minZ + bounds.maxZ) / 2;
  renderMap();
  if (loadChunks) requestVisibleChunks();
}

function focusOnPlayer(loadChunks = true) {
  const player = state.playerPosition;
  if (!player || player.dimensionId !== state.dimension) return false;
  state.cameraX = player.x;
  state.cameraZ = player.z;
  state.zoom = 2;
  renderMap();
  if (loadChunks) requestVisibleChunks();
  return true;
}

async function reopenPlayerArea() {
  const player = state.playerPosition;
  if (!player) return;
  if (state.dimension !== player.dimensionId) {
    state.dimension = player.dimensionId;
    refs.dimension.value = state.dimension;
  }
  const generation = ++state.loadGeneration;
  state.chunks.clear();
  state.tileCache.clear();
  state.lastChunkRequest = "";
  focusOnPlayer(false);
  updateMapSubtitle();
  setStatus("Мир открыт", "Загружаю ближайшие участки вокруг игрока...");
  await loadChunksAroundPlayer(4, generation);
  if (generation !== state.loadGeneration) return;
  setStatus("Мир открыт", "Ближайшая область готова · соседние участки догружаются");
  window.setTimeout(async () => {
    if (generation !== state.loadGeneration) return;
    await loadChunksAroundPlayer(9, generation);
    if (generation === state.loadGeneration) {
      setStatus("Мир открыт", `${state.chunks.size.toLocaleString("ru-RU")} участков вокруг игрока показано`);
    }
  }, 0);
}

function canvasPoint(event) {
  const rect = refs.canvas.getBoundingClientRect();
  return { x: event.clientX - rect.left, y: event.clientY - rect.top };
}

function screenToWorld(screen) {
  const width = refs.canvas.clientWidth;
  const height = refs.canvas.clientHeight;
  const x = Math.floor(state.cameraX + (screen.x - width / 2) / state.zoom);
  const z = Math.floor(state.cameraZ + (screen.y - height / 2) / state.zoom);
  return {
    x,
    y: surfaceHeightAt(x, z),
    z,
  };
}

function surfaceHeightAt(worldX, worldZ) {
  const chunkX = Math.floor(worldX / 16);
  const chunkZ = Math.floor(worldZ / 16);
  const chunk = state.chunks.get(`${chunkX}:${chunkZ}`);
  if (!chunk?.heights) return null;
  const localX = ((worldX % 16) + 16) % 16;
  const localZ = ((worldZ % 16) + 16) % 16;
  const height = Number(chunk.heights[localZ * 16 + localX]);
  return Number.isFinite(height) && height !== 0 ? height : null;
}

function worldToScreen(worldX, worldZ) {
  return {
    x: refs.canvas.clientWidth / 2 + (worldX - state.cameraX) * state.zoom,
    y: refs.canvas.clientHeight / 2 + (worldZ - state.cameraZ) * state.zoom,
  };
}

async function fetchChunkBounds(bounds, generation = state.loadGeneration) {
  if (!state.worldPath || !currentDimensionInfo()) return false;
  const requestKey = `${state.dimension}:${bounds.minChunkX}:${bounds.maxChunkX}:${bounds.minChunkZ}:${bounds.maxChunkZ}`;
  if (requestKey === state.lastChunkRequest) return true;
  state.lastChunkRequest = requestKey;
  try {
    const query = new URLSearchParams({
      path: state.worldPath,
      dimension: state.dimension,
      minChunkX: String(bounds.minChunkX), maxChunkX: String(bounds.maxChunkX),
      minChunkZ: String(bounds.minChunkZ), maxChunkZ: String(bounds.maxChunkZ),
    });
    const result = await api(`/api/chunks?${query}`);
    if (generation !== state.loadGeneration) return false;
    for (const chunk of result.chunks || []) state.chunks.set(`${chunk.x}:${chunk.z}`, chunk);
    updateMapSubtitle();
    renderMap();
    return true;
  } catch (error) {
    state.lastChunkRequest = "";
    showError(error);
    return false;
  }
}

async function loadChunksAroundPlayer(radius, generation = state.loadGeneration) {
  const player = state.playerPosition;
  if (!player || player.dimensionId !== state.dimension) return false;
  const centerChunkX = Math.floor(player.x / 16);
  const centerChunkZ = Math.floor(player.z / 16);
  return fetchChunkBounds({
    minChunkX: centerChunkX - radius,
    maxChunkX: centerChunkX + radius,
    minChunkZ: centerChunkZ - radius,
    maxChunkZ: centerChunkZ + radius,
  }, generation);
}

function requestVisibleChunks() {
  if (!state.worldPath || !currentDimensionInfo()) return;
  window.clearTimeout(state.chunkRequestTimer);
  state.chunkRequestTimer = window.setTimeout(async () => {
    const width = refs.canvas.clientWidth;
    const height = refs.canvas.clientHeight;
    const minChunkX = Math.floor((state.cameraX - width / (2 * state.zoom)) / 16) - 1;
    const maxChunkX = Math.floor((state.cameraX + width / (2 * state.zoom)) / 16) + 1;
    const minChunkZ = Math.floor((state.cameraZ - height / (2 * state.zoom)) / 16) - 1;
    const maxChunkZ = Math.floor((state.cameraZ + height / (2 * state.zoom)) / 16) + 1;
    const requested = (maxChunkX - minChunkX + 1) * (maxChunkZ - minChunkZ + 1);
    let bounds = { minChunkX, maxChunkX, minChunkZ, maxChunkZ };
    if (requested > 625) {
      const centerChunkX = Math.floor(state.cameraX / 16);
      const centerChunkZ = Math.floor(state.cameraZ / 16);
      bounds = {
        minChunkX: centerChunkX - 12,
        maxChunkX: centerChunkX + 12,
        minChunkZ: centerChunkZ - 12,
        maxChunkZ: centerChunkZ + 12,
      };
    }
    const loaded = await fetchChunkBounds(bounds);
    if (loaded) setStatus("Мир открыт", `${state.chunks.size.toLocaleString("ru-RU")} участков поверхности показано`);
  }, 120);
}

function updateMapSubtitle() {
  const dimension = currentDimensionInfo();
  if (!dimension) {
    refs.mapSubtitle.textContent = "Нет region-файлов";
    return;
  }
  refs.mapSubtitle.textContent = `${dimension.chunkCount.toLocaleString("ru-RU")} сохранённых участков · показано ${state.chunks.size.toLocaleString("ru-RU")} · 1 участок = 16×16 блоков`;
}

function clamp(value, min, max) {
  return Math.max(min, Math.min(max, value));
}

function buildChunkTile(chunk) {
  const tile = document.createElement("canvas");
  tile.width = 16;
  tile.height = 16;
  const tileContext = tile.getContext("2d");
  const image = tileContext.createImageData(16, 16);
  for (let index = 0; index < 256; index++) {
    const color = Number(chunk.pixels?.[index] || 0x20282d);
    const x = index % 16;
    const z = Math.floor(index / 16);
    const height = Number(chunk.heights?.[index] || 0);
    const westHeight = Number(chunk.heights?.[z * 16 + Math.max(0, x - 1)] || height);
    const northHeight = Number(chunk.heights?.[Math.max(0, z - 1) * 16 + x] || height);
    const waterDepth = Number(chunk.waterDepths?.[index] || 0);
    const slopeLight = clamp((height - westHeight) * .035 + (height - northHeight) * .045, -.28, .28);
    const elevationLight = clamp((height - 64) * .0014, -.08, .11);
    const depthLight = waterDepth ? -Math.min(.24, waterDepth * .012) : 0;
    const contour = !waterDepth && height > 0 && (height % 10 === 0) ? -.07 : 0;
    const shade = clamp(.98 + slopeLight + elevationLight + depthLight + contour, .58, 1.28);
    const offset = index * 4;
    image.data[offset] = clamp(Math.round(((color >> 16) & 255) * shade), 0, 255);
    image.data[offset + 1] = clamp(Math.round(((color >> 8) & 255) * shade), 0, 255);
    image.data[offset + 2] = clamp(Math.round((color & 255) * shade), 0, 255);
    image.data[offset + 3] = 255;
  }
  tileContext.putImageData(image, 0, 0);
  return tile;
}

function renderMap() {
  const width = refs.canvas.clientWidth;
  const height = refs.canvas.clientHeight;
  if (!width || !height) return;
  const dpr = window.devicePixelRatio || 1;
  if (refs.canvas.width !== Math.floor(width * dpr) || refs.canvas.height !== Math.floor(height * dpr)) {
    refs.canvas.width = Math.floor(width * dpr);
    refs.canvas.height = Math.floor(height * dpr);
  }
  context.setTransform(dpr, 0, 0, dpr, 0, 0);
  context.clearRect(0, 0, width, height);
  context.fillStyle = "#0b1419";
  context.fillRect(0, 0, width, height);

  for (const chunk of state.chunks.values()) {
    const topLeft = worldToScreen(chunk.x * 16, chunk.z * 16);
    const size = 16 * state.zoom;
    if (topLeft.x + size < 0 || topLeft.y + size < 0 || topLeft.x > width || topLeft.y > height) continue;
    const key = `${chunk.x}:${chunk.z}`;
    let tile = state.tileCache.get(key);
    if (!tile) {
      tile = buildChunkTile(chunk);
      state.tileCache.set(key, tile);
    }
    context.imageSmoothingEnabled = false;
    context.drawImage(tile, topLeft.x, topLeft.y, size + .5, size + .5);
  }
  if (state.showGrid) drawGrid(width, height);
  drawPlayerPosition();
  drawZones();
  drawDraft();
  updateMapScale();
}

function drawGrid(width, height) {
  const worldLeft = state.cameraX - width / (2 * state.zoom);
  const worldTop = state.cameraZ - height / (2 * state.zoom);
  const gridStep = 16 * state.zoom < 7 ? 128 : 16 * state.zoom < 13 ? 64 : 16 * state.zoom < 25 ? 32 : 16;
  const worldStep = gridStep;
  context.lineWidth = 1;
  for (let x = Math.floor(worldLeft / worldStep) * worldStep; x < worldLeft + width / state.zoom + worldStep; x += worldStep) {
    const screen = worldToScreen(x, 0).x;
    const major = Math.abs(x % 256) < .001;
    context.strokeStyle = major ? "rgba(235, 241, 239, .28)" : "rgba(225, 234, 232, .13)";
    context.beginPath(); context.moveTo(Math.round(screen) + .5, 0); context.lineTo(Math.round(screen) + .5, height); context.stroke();
  }
  for (let z = Math.floor(worldTop / worldStep) * worldStep; z < worldTop + height / state.zoom + worldStep; z += worldStep) {
    const screen = worldToScreen(0, z).y;
    const major = Math.abs(z % 256) < .001;
    context.strokeStyle = major ? "rgba(235, 241, 239, .28)" : "rgba(225, 234, 232, .13)";
    context.beginPath(); context.moveTo(0, Math.round(screen) + .5); context.lineTo(width, Math.round(screen) + .5); context.stroke();
  }
  const origin = worldToScreen(0, 0);
  context.strokeStyle = "rgba(255, 179, 71, .5)";
  context.beginPath(); context.moveTo(origin.x, 0); context.lineTo(origin.x, height); context.moveTo(0, origin.y); context.lineTo(width, origin.y); context.stroke();

  if (gridStep >= 64) {
    context.font = "10px Inter, Segoe UI, sans-serif";
    context.fillStyle = "rgba(238, 243, 241, .72)";
    context.textBaseline = "top";
    for (let x = Math.floor(worldLeft / 256) * 256; x < worldLeft + width / state.zoom + 256; x += 256) {
      const screenX = worldToScreen(x, 0).x;
      if (screenX > 8 && screenX < width - 48) context.fillText(`X ${x}`, screenX + 4, 8);
    }
    for (let z = Math.floor(worldTop / 256) * 256; z < worldTop + height / state.zoom + 256; z += 256) {
      const screenY = worldToScreen(0, z).y;
      if (screenY > 24 && screenY < height - 18) context.fillText(`Z ${z}`, 8, screenY + 4);
    }
  }
}

function updateMapScale() {
  const targetWorldSize = 105 / state.zoom;
  const steps = [8, 16, 32, 64, 128, 256, 512, 1024, 2048, 4096, 8192];
  const blocks = steps.reduce((best, value) => Math.abs(value - targetWorldSize) < Math.abs(best - targetWorldSize) ? value : best, steps[0]);
  refs.mapScaleLabel.textContent = `${blocks.toLocaleString("ru-RU")} блоков`;
  refs.mapScaleLine.style.width = `${Math.max(35, blocks * state.zoom)}px`;
  refs.zoomLabel.textContent = state.zoom >= 1 ? `${Math.round(state.zoom * 100)}%` : `1:${Math.max(1, Math.round(1 / state.zoom))}`;
}

function drawPlayerPosition() {
  const player = state.playerPosition;
  if (!player || player.dimensionId !== state.dimension) return;
  const position = worldToScreen(player.x, player.z);
  const width = refs.canvas.clientWidth;
  const height = refs.canvas.clientHeight;
  if (position.x < -30 || position.y < -30 || position.x > width + 30 || position.y > height + 30) return;
  context.save();
  context.translate(position.x, position.y);
  context.rotate((Number(player.yaw || 0) * Math.PI) / 180);
  context.shadowColor = "rgba(0, 0, 0, .75)";
  context.shadowBlur = 7;
  context.fillStyle = "#f4f7f5";
  context.strokeStyle = "#276ca8";
  context.lineWidth = 2;
  context.beginPath();
  context.moveTo(0, 10);
  context.lineTo(7, -7);
  context.lineTo(0, -4);
  context.lineTo(-7, -7);
  context.closePath();
  context.fill();
  context.stroke();
  context.restore();
  drawLabel("Последняя позиция", position.x + 11, position.y - 14, "#8fc2ff");
}

function drawPolygonPath(points, close = true) {
  if (!points.length) return false;
  context.beginPath();
  points.forEach((value, index) => {
    const screen = worldToScreen(value.x + .5, value.z + .5);
    if (index === 0) context.moveTo(screen.x, screen.y);
    else context.lineTo(screen.x, screen.y);
  });
  if (close && points.length > 2) context.closePath();
  return true;
}

function drawPolygonVertices(points, color) {
  context.save();
  context.fillStyle = color;
  for (const value of points) {
    const screen = worldToScreen(value.x + .5, value.z + .5);
    context.beginPath();
    context.arc(screen.x, screen.y, 3.5, 0, Math.PI * 2);
    context.fill();
  }
  context.restore();
}

function drawZones() {
  for (const object of state.objects) {
    if (object.dimensionId !== state.dimension) continue;
    const selected = objectKey(object) === state.selectedKey;
    const color = typeColor(object.type);
    const rgb = cssToRgb(color);
    context.fillStyle = `rgba(${rgb.r}, ${rgb.g}, ${rgb.b}, ${selected ? .28 : .15})`;
    context.strokeStyle = selected ? "#f1f2ed" : color;
    context.lineWidth = selected ? 2 : 1;
    if (object.kind === "region") {
      if (!validPoint(object.min) || !validPoint(object.max)) continue;
      const minX = Math.min(object.min.x, object.max.x);
      const maxX = Math.max(object.min.x, object.max.x) + 1;
      const minZ = Math.min(object.min.z, object.max.z);
      const maxZ = Math.max(object.min.z, object.max.z) + 1;
      const first = worldToScreen(minX, minZ);
      const second = worldToScreen(maxX, maxZ);
      if (object.shape === "polygon") {
        if (!validPolygon(object.points)) continue;
        drawPolygonPath(object.points);
        context.fill();
        context.stroke();
        drawPolygonVertices(object.points, selected ? "#f1f2ed" : color);
      } else if (object.shape === "chunks" && object.chunks.length) {
        context.save();
        for (const value of object.chunks) {
          const chunk = decodeChunkKey(value);
          if (!chunk) continue;
          const chunkFirst = worldToScreen(chunk.x * 16, chunk.z * 16);
          context.fillRect(chunkFirst.x, chunkFirst.y, 16 * state.zoom + .5, 16 * state.zoom + .5);
        }
        context.restore();
        context.strokeRect(first.x, first.y, second.x - first.x, second.y - first.y);
      } else {
        context.fillRect(first.x, first.y, second.x - first.x, second.y - first.y);
        context.strokeRect(first.x, first.y, second.x - first.x, second.y - first.y);
      }
      drawLabel(object.id, first.x + 5, first.y + 5, color);
    } else if (validPoint(object.position)) {
      const position = worldToScreen(object.position.x + .5, object.position.z + .5);
      const radius = object.kind === "point" && object.radius > 0 ? object.radius * state.zoom : 0;
      if (radius > 0) {
        context.beginPath(); context.arc(position.x, position.y, radius, 0, Math.PI * 2); context.stroke();
      }
      context.fillStyle = selected ? "#f1f2ed" : color;
      context.beginPath();
      if (object.kind === "marker") {
        context.moveTo(position.x, position.y - 7); context.lineTo(position.x + 7, position.y);
        context.lineTo(position.x, position.y + 7); context.lineTo(position.x - 7, position.y); context.closePath();
      } else {
        context.arc(position.x, position.y, selected ? 6 : 4, 0, Math.PI * 2);
      }
      context.fill();
      drawLabel(object.label || object.id, position.x + 9, position.y - 7, color);
    }
  }
}

function drawDraft() {
  const object = getSelectedObject();
  if (!object || object.kind !== "region" || object._regionStage === 2
    || (object._saved && state.tool !== "region")) return;
  if (object.shape === "polygon" && object.points?.length) {
    const preview = object.points.slice();
    if (state.tool === "region" && state.pointerWorld) preview.push(state.pointerWorld);
    context.save();
    context.fillStyle = "rgba(255, 179, 71, .12)";
    context.strokeStyle = "#ffb347";
    context.lineWidth = 2;
    context.setLineDash([6, 4]);
    drawPolygonPath(preview, false);
    context.stroke();
    if (preview.length >= 3) {
      drawPolygonPath(preview);
      context.fill();
    }
    context.setLineDash([]);
    context.restore();
    drawPolygonVertices(object.points, "#ffb347");
    return;
  }
  if (validPoint(object.min) && validPoint(object.max)) {
    const first = worldToScreen(Math.min(object.min.x, object.max.x), Math.min(object.min.z, object.max.z));
    const second = worldToScreen(Math.max(object.min.x, object.max.x) + 1, Math.max(object.min.z, object.max.z) + 1);
    context.fillStyle = "rgba(255, 179, 71, .12)";
    context.strokeStyle = "#ffb347";
    context.setLineDash([6, 4]);
    context.fillRect(first.x, first.y, second.x - first.x, second.y - first.y);
    context.strokeRect(first.x, first.y, second.x - first.x, second.y - first.y);
    context.setLineDash([]);
  }
}

function drawLabel(label, x, y, color) {
  if (!label) return;
  context.font = "11px Inter, Segoe UI, sans-serif";
  const width = context.measureText(label).width + 10;
  context.fillStyle = "rgba(9, 15, 19, .82)";
  context.fillRect(x, y - 2, Math.min(width, 180), 17);
  context.fillStyle = color;
  context.fillText(label.slice(0, 24), x + 5, y + 10);
}

function validPoint(value) {
  return value && Number.isInteger(value.x) && Number.isInteger(value.y) && Number.isInteger(value.z);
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

function pointInPolygon(world, points) {
  if (!validPolygon(points)) return false;
  const x = world.x + .5;
  const z = world.z + .5;
  let inside = false;
  for (let index = 0, previous = points.length - 1; index < points.length; previous = index++) {
    const current = points[index];
    const prior = points[previous];
    const currentX = current.x + .5;
    const currentZ = current.z + .5;
    const priorX = prior.x + .5;
    const priorZ = prior.z + .5;
    const cross = (x - priorX) * (currentZ - priorZ) - (z - priorZ) * (currentX - priorX);
    if (Math.abs(cross) < .000001
      && x >= Math.min(priorX, currentX) && x <= Math.max(priorX, currentX)
      && z >= Math.min(priorZ, currentZ) && z <= Math.max(priorZ, currentZ)) return true;
    const intersects = (currentZ > z) !== (priorZ > z)
      && x < (priorX - currentX) * (z - currentZ) / (priorZ - currentZ) + currentX;
    if (intersects) inside = !inside;
  }
  return inside;
}

function regionBounds(points) {
  if (!points.length) return null;
  return {
    min: point(
      Math.min(...points.map((value) => value.x)),
      Math.min(...points.map((value) => value.y)),
      Math.min(...points.map((value) => value.z))),
    max: point(
      Math.max(...points.map((value) => value.x)),
      Math.max(...points.map((value) => value.y)),
      Math.max(...points.map((value) => value.z))),
  };
}

function updateRegionBounds(object) {
  if (object?.kind !== "region" || object.shape !== "polygon" || !object.points?.length) return;
  const bounds = regionBounds(object.points);
  if (bounds) {
    object.min = bounds.min;
    object.max = bounds.max;
  }
}

function polygonCorners(object) {
  if (!validPoint(object?.min) || !validPoint(object?.max)) return [];
  const minX = Math.min(object.min.x, object.max.x);
  const maxX = Math.max(object.min.x, object.max.x);
  const minZ = Math.min(object.min.z, object.max.z);
  const maxZ = Math.max(object.min.z, object.max.z);
  const y = object.min.y;
  return [
    point(minX, y, minZ), point(maxX, y, minZ),
    point(maxX, y, maxZ), point(minX, y, maxZ),
  ];
}

function decodeChunkKey(value) {
  try {
    const packed = BigInt(String(value));
    return {
      x: Number(BigInt.asIntN(32, packed)),
      z: Number(BigInt.asIntN(32, packed >> 32n)),
    };
  } catch {
    return null;
  }
}

function updateObjectList() {
  const filter = refs.objectSearch.value.trim().toLowerCase();
  const objects = state.objects
    .filter((object) => {
      const text = `${object.id} ${object.type} ${object.label}`.toLowerCase();
      return !filter || text.includes(filter);
    })
    .sort((a, b) => objectKey(a).localeCompare(objectKey(b)));
  refs.objectCount.textContent = String(state.objects.length);
  refs.objectList.replaceChildren();
  if (objects.length === 0) {
    const empty = document.createElement("div");
    empty.className = "empty-list";
    empty.textContent = state.objects.length ? "Нет объектов по фильтру" : "Объектов пока нет";
    refs.objectList.append(empty);
    return;
  }
  for (const object of objects) {
    const row = document.createElement("div");
    row.className = "object-row" + (objectKey(object) === state.selectedKey ? " selected" : "");
    row.addEventListener("click", () => selectObject(objectKey(object)));
    const dot = document.createElement("span");
    dot.className = "object-dot";
    dot.style.background = typeColor(object.type);
    const main = document.createElement("div");
    main.className = "object-main";
    const label = document.createElement("div");
    label.className = "object-label";
    label.textContent = object.label || object.id;
    const id = document.createElement("div");
    id.className = "object-id";
    id.textContent = object.label ? object.id : `${object.id} · ${object.type}`;
    main.append(label, id);
    const kind = document.createElement("span");
    kind.className = "object-kind";
    kind.textContent = kindNames[object.kind];
    row.append(dot, main, kind);
    refs.objectList.append(row);
  }
}

function getSelectedObject() {
  return state.objects.find((object) => objectKey(object) === state.selectedKey) || null;
}

function updatePolygonPointList(object) {
  const points = object?.shape === "polygon" ? object.points || [] : [];
  refs.polygonPointCount.textContent = `Вершин: ${points.length} · ${points.length >= 3 ? "контур можно завершить" : "нужно минимум 3"}`;
  refs.polygonPointList.replaceChildren();
  points.forEach((value, index) => {
    const row = document.createElement("div");
    row.className = "polygon-point-row";
    row.textContent = `${index + 1}. X ${value.x} · Y ${value.y} · Z ${value.z}`;
    refs.polygonPointList.append(row);
  });
  refs.finishRegion.disabled = points.length < 3;
  refs.undoRegionPoint.disabled = points.length === 0;
  refs.clearRegionPoints.disabled = points.length === 0;
}

function selectObject(key) {
  state.selectedKey = key;
  state.pickPosition = null;
  state.tool = "select";
  const object = getSelectedObject();
  if (object) {
    if (object.kind === "region" && validPoint(object.min)) {
      state.cameraX = object.min.x;
      state.cameraZ = object.min.z;
    } else if (validPoint(object.position)) {
      state.cameraX = object.position.x;
      state.cameraZ = object.position.z;
    }
  }
  updateToolState();
  updateInspector();
  updateObjectList();
  renderMap();
}

function createObject(kind) {
  const prefix = kind === "region" ? "zone" : kind;
  let suffix = 1;
  while (state.objects.some((object) => object.id === `${prefix}_${suffix}`)) suffix++;
  const object = normalizeObject({
    kind,
    id: `${prefix}_${suffix}`,
    type: kind === "region" ? "safe" : kind === "point" ? "spawn" : "poi",
    label: kind === "marker" ? "Новая метка" : "",
    dimensionId: state.dimension,
    shape: kind === "region" ? "polygon" : undefined,
    points: kind === "region" ? [] : undefined,
    _saved: false,
  });
  object._regionStage = 0;
  state.objects.push(object);
  state.selectedKey = objectKey(object);
  state.tool = kind;
  state.pickPosition = null;
  state.dirty = true;
  updateToolState();
  updateInspector();
  updateObjectList();
  setStatus(`${kindNames[kind]} создана как черновик`, toolHints[kind]);
  renderMap();
}

function activateTool(tool) {
  let convertedRegion = false;
  if (tool === "select") {
    state.tool = "select";
  } else {
    const selected = getSelectedObject();
    if (!selected || selected.kind !== tool) createObject(tool);
    else {
      state.tool = tool;
      if (tool === "region") {
        if (selected.shape !== "polygon") {
          selected.shape = "polygon";
          selected.points = polygonCorners(selected);
          updateRegionBounds(selected);
          convertedRegion = true;
        }
        selected._regionStage = selected.points.length >= 3 ? 1 : 0;
      }
    }
  }
  state.pickPosition = null;
  if (convertedRegion) {
    state.dirty = true;
    state.pointerWorld = null;
  }
  updateToolState();
  updateInspector();
  renderMap();
}

function updateToolState() {
  document.querySelectorAll("[data-tool]").forEach((button) => {
    button.classList.toggle("active", button.dataset.tool === state.tool);
  });
  refs.toolHint.textContent = state.pickPosition ? `Укажи ${state.pickPosition === "first" ? "позицию 1" : "позицию 2"} на карте` : toolHints[state.tool];
}

function updateInspector() {
  const object = getSelectedObject();
  const hasObject = Boolean(object);
  refs.inspectorEmpty.hidden = hasObject;
  refs.inspectorForm.hidden = !hasObject;
  if (!object) {
    refs.inspectorTitle.textContent = "Ничего не выбрано";
    refs.inspectorSubtitle.textContent = "Выбери объект на карте";
    refs.regionShapeGroup.hidden = true;
    refs.polygonCard.hidden = true;
    refs.positionFirstCard.hidden = false;
    refs.positionTwoCard.hidden = true;
    return;
  }
  refs.inspectorTitle.textContent = `${kindNames[object.kind]} · ${object.id}`;
  refs.inspectorSubtitle.textContent = object._saved ? "Сохранён в данных этого мира" : "Есть несохранённые изменения";
  refs.objectId.value = object.id;
  refs.objectId.disabled = object._saved;
  refs.objectType.value = object.type;
  refs.objectLabel.value = object.label;
  refs.objectRadius.value = object.radius || 0;
  refs.objectRadius.closest(".form-group").hidden = object.kind === "region";
  refs.regionShapeGroup.hidden = object.kind !== "region";
  if (object.kind === "region") {
    refs.regionShape.value = object.shape;
    refs.polygonCard.hidden = object.shape !== "polygon";
    refs.positionFirstCard.hidden = object.shape === "polygon";
    refs.positionTwoCard.hidden = object.shape === "polygon";
    refs.firstPositionTitle.textContent = object.shape === "polygon" ? "ГРАНИЦЫ КОНТУРА" : "ПЕРВЫЙ УГОЛ / ПОЗИЦИЯ";
    updatePolygonPointList(object);
  } else {
    refs.polygonCard.hidden = true;
    refs.positionFirstCard.hidden = false;
    refs.positionTwoCard.hidden = true;
  }
  refs.minX.value = object.min?.x ?? object.position?.x ?? "";
  refs.minY.value = object.min?.y ?? object.position?.y ?? "";
  refs.minZ.value = object.min?.z ?? object.position?.z ?? "";
  refs.maxX.value = object.max?.x ?? object.position?.x ?? "";
  refs.maxY.value = object.max?.y ?? object.position?.y ?? "";
  refs.maxZ.value = object.max?.z ?? object.position?.z ?? "";
  refs.deleteObject.disabled = false;
}

function updateRegionShape(value) {
  const object = getSelectedObject();
  if (!object || object.kind !== "region") return;
  const shape = value === "polygon" ? "polygon" : value === "chunks" ? "chunks" : "box";
  if (object.shape === shape) return;
  if (shape === "polygon" && object.points.length < 3) object.points = polygonCorners(object);
  object.shape = shape;
  if (shape === "polygon") updateRegionBounds(object);
  object._regionStage = shape === "polygon" && object.points.length >= 3 ? 2 : 0;
  state.tool = shape === "polygon" && object.points.length < 3 ? "region" : "select";
  state.pointerWorld = null;
  state.dirty = true;
  updateToolState();
  updateInspector();
  renderMap();
}

function updateSelectedFromField(field, value) {
  const object = getSelectedObject();
  if (!object) return;
  if (field === "id") {
    object.id = value.trim().toLowerCase();
    state.selectedKey = objectKey(object);
  } else if (field === "type") object.type = value.trim().toLowerCase();
  else if (field === "label") object.label = value;
  else if (field === "radius") object.radius = Math.max(0, Math.min(64, integerOrNull(value) ?? 0));
  else if (field === "minX") object.min.x = integerOrNull(value);
  else if (field === "minY") object.min.y = integerOrNull(value);
  else if (field === "minZ") object.min.z = integerOrNull(value);
  else if (field === "maxX") object.max.x = integerOrNull(value);
  else if (field === "maxY") object.max.y = integerOrNull(value);
  else if (field === "maxZ") object.max.z = integerOrNull(value);
  state.dirty = true;
  updateObjectList();
  refs.inspectorTitle.textContent = `${kindNames[object.kind]} · ${object.id}`;
  renderMap();
}

function applyPosition(object, target, world) {
  const surfaceY = Number.isInteger(world.y) ? world.y : null;
  if (object.kind === "region") {
    object[target] = point(world.x, surfaceY ?? object[target]?.y ?? 64, world.z);
  } else {
    object.position = point(world.x, surfaceY ?? object.position?.y ?? 64, world.z);
  }
  state.dirty = true;
}

function regionPointDistanceSquared(first, second) {
  if (!first || !second) return Number.POSITIVE_INFINITY;
  const dx = first.x - second.x;
  const dz = first.z - second.z;
  return dx * dx + dz * dz;
}

function appendRegionPoint(object, world) {
  const last = object.points.at(-1);
  const y = Number.isInteger(world.y) ? world.y : last?.y ?? 64;
  const next = point(world.x, y, world.z);
  if (last && last.x === next.x && last.z === next.z) return false;
  object.points.push(next);
  object.shape = "polygon";
  updateRegionBounds(object);
  object._regionStage = 1;
  state.dirty = true;
  return true;
}

function finishRegion(object = getSelectedObject()) {
  if (!object || object.kind !== "region" || object.shape !== "polygon") return false;
  if (!validPolygon(object.points)) {
    setStatus("Нужно минимум 3 разные вершины", "Добавь ещё точки контура");
    return false;
  }
  updateRegionBounds(object);
  object._regionStage = 2;
  state.tool = "select";
  state.pointerWorld = null;
  updateToolState();
  updateInspector();
  updateObjectList();
  renderMap();
  setStatus("Контур готов", "Проверь поля справа и нажми «Сохранить»");
  return true;
}

function undoRegionPoint() {
  const object = getSelectedObject();
  if (!object || object.kind !== "region" || object.shape !== "polygon" || !object.points.length) return;
  object.points.pop();
  object._regionStage = object.points.length >= 3 ? 1 : 0;
  updateRegionBounds(object);
  state.tool = "region";
  state.pointerWorld = null;
  state.dirty = true;
  updateToolState();
  updateInspector();
  renderMap();
}

function clearRegionPoints() {
  const object = getSelectedObject();
  if (!object || object.kind !== "region" || object.shape !== "polygon") return;
  object.points = [];
  object.min = point();
  object.max = point();
  object._regionStage = 0;
  state.tool = "region";
  state.pointerWorld = null;
  state.dirty = true;
  updateToolState();
  updateInspector();
  renderMap();
  setStatus("Контур очищен", toolHints.region);
}

function handleMapClick(event) {
  if (event.button !== 0) return;
  const world = screenToWorld(canvasPoint(event));
  let object = getSelectedObject();
  if (state.pickPosition && object) {
    applyPosition(object, state.pickPosition === "first" ? "min" : "max", world);
    state.pickPosition = null;
    updateToolState(); updateInspector(); renderMap();
    setStatus("Позиция указана", `${world.x}, ${world.z}`);
    return;
  }
  if (state.tool === "select") {
    const hit = hitTest(world);
    if (hit) selectObject(objectKey(hit));
    else {
      state.selectedKey = null;
      updateInspector(); updateObjectList(); renderMap();
    }
    return;
  }
  if (!object || object.kind !== state.tool) {
    createObject(state.tool);
    object = getSelectedObject();
  }
  if (state.tool === "region") {
    if (object.shape !== "polygon") {
      object.shape = "polygon";
      object.points = polygonCorners(object);
    }
    if (object.points.length >= 3 && regionPointDistanceSquared(object.points[0], world) <= 64) {
      finishRegion(object);
    } else if (appendRegionPoint(object, world)) {
      const count = object.points.length;
      setStatus(`Вершина ${count} задана`, count >= 3
        ? "Кликни по первой вершине или нажми Enter, чтобы замкнуть контур"
        : "Добавь ещё минимум две вершины");
      updateInspector(); updateObjectList(); renderMap();
      return;
    } else {
      setStatus("Эта вершина уже добавлена", "Выбери другую точку контура");
    }
  } else {
    applyPosition(object, "position", world);
    state.tool = "select";
    updateToolState();
    setStatus(`${kindNames[object.kind]} поставлена`, "Проверь поля справа и нажми «Сохранить»");
  }
  updateInspector(); updateObjectList(); renderMap();
}

function hitTest(world) {
  for (let index = state.objects.length - 1; index >= 0; index--) {
    const object = state.objects[index];
    if (object.dimensionId !== state.dimension) continue;
    if (object.kind === "region" && validPoint(object.min) && validPoint(object.max)) {
      const minX = Math.min(object.min.x, object.max.x);
      const maxX = Math.max(object.min.x, object.max.x);
      const minZ = Math.min(object.min.z, object.max.z);
      const maxZ = Math.max(object.min.z, object.max.z);
      if (world.x >= minX && world.x <= maxX && world.z >= minZ && world.z <= maxZ
        && (object.shape !== "polygon" || pointInPolygon(world, object.points))) return object;
    } else if (validPoint(object.position)) {
      const radius = object.kind === "point" ? Math.max(5, object.radius || 0) : 8;
      const dx = object.position.x - world.x;
      const dz = object.position.z - world.z;
      if (dx * dx + dz * dz <= radius * radius) return object;
    }
  }
  return null;
}

function deleteSelected() {
  const object = getSelectedObject();
  if (!object) return;
  state.objects = state.objects.filter((value) => value !== object);
  state.snapshots.delete(objectKey(object));
  state.selectedKey = null;
  state.dirty = true;
  updateInspector(); updateObjectList(); renderMap();
  setStatus(`${kindNames[object.kind]} удалена из проекта`);
}

function resetSelected() {
  const object = getSelectedObject();
  if (!object) return;
  const snapshot = state.snapshots.get(objectKey(object));
  if (!snapshot) {
    state.objects = state.objects.filter((value) => value !== object);
    state.selectedKey = null;
  } else {
    const replacement = clone(snapshot);
    const index = state.objects.indexOf(object);
    state.objects[index] = replacement;
    state.selectedKey = objectKey(replacement);
  }
  state.dirty = false;
  updateInspector(); updateObjectList(); renderMap();
  setStatus("Изменения сброшены");
}

async function saveZones() {
  if (!state.worldPath) {
    setStatus("Сначала открой мир");
    return;
  }
  const seen = new Set();
  for (const object of state.objects) {
    const key = objectKey(object);
    if (!/^[a-z0-9_-]{1,32}$/.test(object.id) || !/^[a-z0-9_-]{1,32}$/.test(object.type)) {
      selectObject(key); setStatus("Проверь ID и тип: только a-z, 0-9, _ и -"); return;
    }
    if (seen.has(key)) { selectObject(key); setStatus(`Дублируется ID: ${object.id}`); return; }
    seen.add(key);
    if (object.kind === "region" && (!validPoint(object.min) || !validPoint(object.max))) {
      selectObject(key); setStatus("У области должны быть заданы две позиции"); return;
    }
    if (object.kind === "region" && object.shape === "polygon" && !validPolygon(object.points)) {
      selectObject(key); setStatus("У контура должно быть минимум 3 вершины"); return;
    }
    if (object.kind !== "region" && !validPoint(object.position)) {
      selectObject(key); setStatus("У объекта должна быть задана позиция"); return;
    }
  }
  refs.saveZones.disabled = true;
  try {
    const result = await api("/api/zones", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ worldPath: state.worldPath, objects: state.objects.map(serializeObject) }),
    });
    state.objects = (result.objects || []).map((object) => normalizeObject({ ...object, _saved: true })).filter(Boolean);
    state.snapshots = new Map(state.objects.map((object) => [objectKey(object), clone(object)]));
    state.selectedKey = state.objects[0] ? objectKey(state.objects[0]) : null;
    state.dirty = false;
    updateInspector(); updateObjectList(); renderMap();
    setStatus("Сохранено", "Объекты карты записаны в файл мира");
  } catch (error) {
    showError(error);
  } finally {
    refs.saveZones.disabled = false;
  }
}

function exportZones() {
  const blob = new Blob([`${JSON.stringify(payload(), null, 2)}\n`], { type: "application/json" });
  const link = document.createElement("a");
  link.href = URL.createObjectURL(blob);
  link.download = "project_y_zones.json";
  link.click();
  URL.revokeObjectURL(link.href);
  setStatus("JSON экспортирован");
}

async function importZones(file) {
  if (!file) return;
  try {
    const value = JSON.parse(await file.text());
    const imported = (value.objects || value.zones || []).map((object) => normalizeObject({ ...object, _saved: false })).filter(Boolean);
    state.objects = imported;
    state.snapshots.clear();
    state.selectedKey = imported[0] ? objectKey(imported[0]) : null;
    state.dirty = true;
    updateInspector(); updateObjectList(); renderMap();
    setStatus(`Импортировано объектов: ${imported.length}`);
  } catch (error) {
    showError(error);
  } finally {
    refs.jsonFile.value = "";
  }
}

function changeZoom(amount, anchor) {
  const point = anchor || { x: refs.canvas.clientWidth / 2, y: refs.canvas.clientHeight / 2 };
  const before = screenToWorld(point);
  state.zoom = Math.max(.06, Math.min(8, state.zoom * amount));
  const width = refs.canvas.clientWidth;
  const height = refs.canvas.clientHeight;
  state.cameraX = before.x - (point.x - width / 2) / state.zoom;
  state.cameraZ = before.z - (point.y - height / 2) / state.zoom;
  renderMap(); requestVisibleChunks();
}

function bindEvents() {
  refs.loadWorld.addEventListener("click", loadWorld);
  refs.worldPath.addEventListener("keydown", (event) => { if (event.key === "Enter") loadWorld(); });
  refs.dimension.addEventListener("change", () => {
    state.dimension = refs.dimension.value;
    state.loadGeneration++;
    state.chunks.clear(); state.tileCache.clear(); state.lastChunkRequest = "";
    if (state.playerPosition?.dimensionId === state.dimension) reopenPlayerArea();
    else fitMap();
    updateMapSubtitle();
  });
  refs.objectSearch.addEventListener("input", updateObjectList);
  document.querySelectorAll("[data-tool]").forEach((button) => button.addEventListener("click", () => activateTool(button.dataset.tool)));
  document.querySelectorAll("[data-empty-tool]").forEach((button) => button.addEventListener("click", () => createObject(button.dataset.emptyTool)));
  document.querySelectorAll("[data-pick]").forEach((button) => button.addEventListener("click", () => {
    const object = getSelectedObject();
    if (!object) return;
    state.pickPosition = button.dataset.pick;
    updateToolState(); setStatus("Укажи позицию на карте");
  }));
  refs.regionShape.addEventListener("change", (event) => updateRegionShape(event.target.value));
  refs.finishRegion.addEventListener("click", () => finishRegion());
  refs.undoRegionPoint.addEventListener("click", undoRegionPoint);
  refs.clearRegionPoints.addEventListener("click", clearRegionPoints);
  refs.objectId.addEventListener("input", (event) => updateSelectedFromField("id", event.target.value));
  refs.objectType.addEventListener("input", (event) => updateSelectedFromField("type", event.target.value));
  refs.objectLabel.addEventListener("input", (event) => updateSelectedFromField("label", event.target.value));
  refs.objectRadius.addEventListener("input", (event) => updateSelectedFromField("radius", event.target.value));
  [[refs.minX, "minX"], [refs.minY, "minY"], [refs.minZ, "minZ"], [refs.maxX, "maxX"], [refs.maxY, "maxY"], [refs.maxZ, "maxZ"]]
    .forEach(([input, field]) => input.addEventListener("input", (event) => updateSelectedFromField(field, event.target.value)));
  refs.deleteObject.addEventListener("click", deleteSelected);
  refs.resetObject.addEventListener("click", resetSelected);
  refs.saveZones.addEventListener("click", saveZones);
  refs.exportJson.addEventListener("click", exportZones);
  refs.importJson.addEventListener("click", () => refs.jsonFile.click());
  refs.jsonFile.addEventListener("change", (event) => importZones(event.target.files[0]));
  refs.fitMap.addEventListener("click", () => fitMap());
  refs.focusPlayer.addEventListener("click", reopenPlayerArea);
  refs.zoomIn.addEventListener("click", () => changeZoom(1.35));
  refs.zoomOut.addEventListener("click", () => changeZoom(.74));
  refs.toggleGrid.addEventListener("click", () => {
    state.showGrid = !state.showGrid;
    refs.toggleGrid.classList.toggle("active", state.showGrid);
    refs.toggleGrid.setAttribute("aria-pressed", String(state.showGrid));
    renderMap();
  });

  refs.canvas.addEventListener("mousedown", (event) => {
    if (event.button === 1) {
      state.drag = { x: event.clientX, y: event.clientY, cameraX: state.cameraX, cameraZ: state.cameraZ };
      refs.canvas.style.cursor = "grabbing";
      event.preventDefault();
    }
  });
  window.addEventListener("mousemove", (event) => {
    if (state.drag) {
      state.cameraX = state.drag.cameraX - (event.clientX - state.drag.x) / state.zoom;
      state.cameraZ = state.drag.cameraZ - (event.clientY - state.drag.y) / state.zoom;
      renderMap(); requestVisibleChunks();
    }
    if (event.target === refs.canvas) {
      const world = screenToWorld(canvasPoint(event));
      state.pointerWorld = world;
      const chunkX = Math.floor(world.x / 16);
      const chunkZ = Math.floor(world.z / 16);
      const y = Number.isInteger(world.y) ? world.y : "—";
      refs.mapCoordinates.textContent = `X ${world.x}  ·  Y ${y}  ·  Z ${world.z}   |   участок ${chunkX}, ${chunkZ}`;
      renderMap();
    }
  });
  refs.canvas.addEventListener("mouseleave", () => {
    state.pointerWorld = null;
    if (!state.drag) refs.mapCoordinates.textContent = "Наведи на карту, чтобы увидеть координаты";
    renderMap();
  });
  window.addEventListener("mouseup", () => { state.drag = null; refs.canvas.style.cursor = "crosshair"; });
  refs.canvas.addEventListener("click", handleMapClick);
  refs.canvas.addEventListener("contextmenu", (event) => {
    event.preventDefault();
    state.pickPosition = null;
    state.pointerWorld = null;
    if (state.tool !== "select") state.tool = "select";
    updateToolState(); renderMap(); setStatus("Текущий инструмент отменён");
  });
  refs.canvas.addEventListener("wheel", (event) => {
    event.preventDefault();
    changeZoom(event.deltaY < 0 ? 1.18 : .85, canvasPoint(event));
  }, { passive: false });
  window.addEventListener("keydown", (event) => {
    if (event.target.matches("input, select")) return;
    if (event.key === "1") activateTool("select");
    if (event.key === "2") activateTool("region");
    if (event.key === "3") activateTool("point");
    if (event.key === "4") activateTool("marker");
    if (event.key === "Delete") deleteSelected();
    if (event.key.toLowerCase() === "s" && (event.ctrlKey || event.metaKey)) { event.preventDefault(); saveZones(); }
    if (event.key === "Enter" && state.tool === "region") { event.preventDefault(); finishRegion(); }
    if (event.key === "Escape") {
      state.tool = "select";
      state.pickPosition = null;
      state.pointerWorld = null;
      updateToolState(); renderMap();
    }
  });
  new ResizeObserver(() => { renderMap(); requestVisibleChunks(); }).observe(refs.mapViewport);
}

bindEvents();
updateToolState();
updateInspector();
updateObjectList();
loadConfig();
