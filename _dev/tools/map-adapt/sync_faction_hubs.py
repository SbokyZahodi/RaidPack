"""Generate the runtime faction-base catalog from the three surveyed site catalogs."""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
TARGET = ROOT / 'mods/01-project-y-core/src/main/resources/project_y_faction_hubs.json'


def main():
    # The mercenary X-18 base was rolled back on 2026-11-02 and has no active
    # hub catalog. Keep mercenary_hub_catalog.json as an inactive future plan.
    hubs = [json.loads((Path(__file__).parent / (site + '_hub_catalog.json')).read_text(encoding='utf8'))
            for site in ('stalker', 'scientist')]
    assert [hub['faction'] for hub in hubs] == [0, 1]
    ids = set()
    for hub in hubs:
        assert hub['stations'] and hub['arrival'] and hub['bounds']
        for station in hub['stations']:
            assert station['id'] not in ids and len(station['id']) <= 28
            ids.add(station['id'])
    text = json.dumps(hubs, ensure_ascii=False, indent=2) + '\n'
    if not TARGET.exists() or TARGET.read_text(encoding='utf8') != text:
        TARGET.write_text(text, encoding='utf8')
    print('Faction hub catalog:', len(hubs), 'bases,', len(ids), 'NPC stations')


if __name__ == '__main__':
    main()
