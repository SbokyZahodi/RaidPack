import os, json, re, sys

CFG_DIR = os.path.expanduser(r'~\AppData\Local\Temp\opencode\map_adapt\stalker_cfg')

id_map = {}   # int id -> dict(name, collided)
for fn in os.listdir(CFG_DIR):
    if not fn.endswith('.cfg') or fn == 'blocksList.cfg':
        continue
    path = os.path.join(CFG_DIR, fn)
    entry = {}
    with open(path, 'r', encoding='utf-8', errors='replace') as f:
        for line in f:
            line = line.strip()
            if ':' not in line:
                continue
            k, v = line.split(':', 1)
            k = k.strip()
            v = v.strip()
            if k in ('id', 'isCollided', 'collidedRendererDistance'):
                try:
                    entry[k] = int(v)
                except ValueError:
                    try:
                        entry[k] = v.lower() == 'true'
                    except Exception:
                        pass
            else:
                entry[k] = v
    if 'id' in entry and 'name' in entry:
        bid = entry['id']
        id_map[bid] = {
            'name': entry['name'],
            'collided': bool(entry.get('isCollided', False)),
            'cfg': fn,
        }

blocks_list = []
with open(os.path.join(CFG_DIR, 'blocksList.cfg'), 'r', encoding='utf-8', errors='replace') as f:
    for line in f:
        n = line.strip()
        if n:
            blocks_list.append(n)

out = {
    'model_blocks': id_map,
    'blocks_list_order': blocks_list,
}
dst = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'id_map.json')
with open(dst, 'w', encoding='utf-8') as f:
    json.dump(out, f, ensure_ascii=False, indent=1)
print('model blocks:', len(id_map))
ids = sorted(id_map.keys())
print('id ranges:', ids[0], '..', ids[-1])
print(json.dumps({str(i): id_map[i]['name'] for i in ids}, ensure_ascii=False, indent=0))
