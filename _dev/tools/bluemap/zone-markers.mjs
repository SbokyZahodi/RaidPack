const styles = {
  raid: ['Граница рейда', [255, 185, 70], false],
  safe: ['Безопасные зоны', [90, 205, 145], false],
  extraction: ['Выходы', [80, 190, 240], false],
  spawn: ['Точки входа', [220, 215, 190], false],
  poi: ['Точки интереса', [235, 180, 95], false],
  anomaly: ['Аномальные зоны', [190, 115, 225], false],
  other: ['Другие объекты', [180, 180, 180], true],
};
export const managedMarkerGroups = Object.keys(styles);

export function buildZoneMarkerSets(objects) {
  const markerSets = {};
  for (const object of objects) {
    const group = object.type.startsWith('anomaly') ? 'anomaly' : (styles[object.type] ? object.type : 'other');
    const [label, rgb, hidden] = styles[group];
    const set = markerSets[group] ??= { label, toggleable: true, 'default-hidden': hidden, markers: {} };
    const detail = `${object.type} · ${object.id}`;
    const marker = { label: object.label || (object.id === 'raid_boundary' ? 'Агропром: граница рейда' : object.id), detail };
    if (object.kind === 'region') {
      const points = object.shape === 'polygon' ? object.points.map(({ x, z }) => ({ x, z })) : [
        { x: object.min.x, z: object.min.z }, { x: object.max.x + 1, z: object.min.z },
        { x: object.max.x + 1, z: object.max.z + 1 }, { x: object.min.x, z: object.max.z + 1 },
      ];
      Object.assign(marker, {
        type: 'shape', shape: points, 'shape-y': 96,
        position: { x: (object.min.x + object.max.x) / 2, y: 96, z: (object.min.z + object.max.z) / 2 },
        'depth-test': false, 'line-width': group === 'raid' ? 3 : 2,
        'line-color': { r: rgb[0], g: rgb[1], b: rgb[2], a: 0.85 },
        'fill-color': { r: rgb[0], g: rgb[1], b: rgb[2], a: group === 'raid' ? 0.015 : 0.1 },
      });
    } else {
      Object.assign(marker, { type: 'poi', position: object.position });
    }
    set.markers[object.id] = marker;
  }
  return markerSets;
}
