export const anomalyTypes = [
  ["electra", "Электра"], ["kissel", "Кисель"], ["carousel", "Карусель"],
  ["trampoline", "Батут"], ["steam", "Пар"], ["funnel", "Воронка"],
  ["lighter", "Жарка"], ["blackhole", "Чёрная дыра"],
];
const ids = new Set(anomalyTypes.map(([id]) => id));
const aliases = { zharka: "lighter", fire: "lighter", "жарка": "lighter" };

// The type token travels unchanged through JSON, saved regions and packets.
// Suffixes `_dense` and `_t<1-4>` may appear in any order, as on the server.
export function parseAnomalyZone(value) {
  const token = String(value ?? "").trim().toLowerCase();
  if (!token.startsWith("anomaly_zone_")) return null;
  let body = token.slice("anomaly_zone_".length);
  let dense = false;
  let tier = null;
  for (;;) {
    if (body.endsWith("_dense")) {
      body = body.slice(0, -"_dense".length);
      dense = true;
      continue;
    }
    const match = /_t([1-4])$/.exec(body);
    if (match) {
      tier = Number(match[1]);
      body = body.slice(0, match.index);
      continue;
    }
    break;
  }
  const parts = body.split("_").map(id => aliases[id] ?? id);
  if (parts.some(id => !ids.has(id))) return null;
  return { types: [...new Set(parts)], dense, tier };
}

export function anomalyZoneType(types, dense = false, tier = null) {
  const selected = [...new Set(types)];
  if (!selected.length || selected.some(id => !ids.has(id))) throw new Error("Выберите хотя бы одну аномалию");
  if (tier !== null && !(Number.isInteger(tier) && tier >= 1 && tier <= 4)) throw new Error("Тир зоны: 1–4");
  return `anomaly_zone_${selected.join("_")}${dense ? "_dense" : ""}${tier ? `_t${tier}` : ""}`;
}
