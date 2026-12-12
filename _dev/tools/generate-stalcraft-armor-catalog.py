"""Generate Project Y's 2019 armor registry from the original item catalog.

The existing 25 Project Y IDs stay stable. Additional items get a numeric
source-qualified ID and reuse the balance of the nearest existing suit of the
same original category. This makes the provisional balancing reproducible and
keeps hidden/faction/admin items out of the public trader.
"""
from __future__ import annotations

import argparse
import json
import math
import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
LEGACY = {
    'kyrtka': '25000', 'gorka': '25012', 'bronj': '25007', 'berill': '25041',
    'zarya': '25033', 'bover': '25037', 'bover_balon': '25039',
    'ao1': '25044', 'ao2': '25058', 'ao3': '25059', 'ao4': '25065', 'ao5': '25066',
    'atlas': '25064', 'legion': '25078', 'bulat': '25075', 'seva': '25050',
    'ozk': '25300', 'altyn': '25303', 'tonga': '25307', 'albatros_scout': '25308',
    'zivcas': '25350', 'alba_l': '25351', 'alba_h': '25354', 'alba_m': '25355',
    'rigel': '25356',
}
FEATURES = ('bullet_dmg_factor', 'tear_dmg_factor', 'radiation_protection',
            'thermal_protection', 'biological_protection', 'psycho_protection')
LEGACY_RANK = {
    'kyrtka': 'NOVICE', 'gorka': 'NOVICE',
    'zarya': 'EXPERIENCED', 'bronj': 'EXPERIENCED', 'berill': 'EXPERIENCED',
    'bover': 'EXPERIENCED', 'ao1': 'EXPERIENCED', 'ao2': 'EXPERIENCED',
    'ozk': 'EXPERIENCED', 'seva': 'EXPERIENCED',
    'alba_l': 'VETERAN', 'altyn': 'VETERAN', 'bulat': 'VETERAN', 'ao3': 'VETERAN',
    'ao4': 'VETERAN', 'atlas': 'VETERAN', 'albatros_scout': 'VETERAN',
    'bover_balon': 'VETERAN', 'tonga': 'VETERAN',
    'alba_m': 'MASTER', 'alba_h': 'MASTER', 'legion': 'MASTER', 'ao5': 'MASTER',
    'rigel': 'MASTER', 'zivcas': 'MASTER',
}
CATEGORY = {'Одежда': 'CLOTHING', 'Боевые': 'COMBAT',
            'Комбинированные': 'COMBINED', 'Научные': 'SCIENTIFIC'}
# Source IDs removed from the Project Y catalog by design. They still exist in
# the original assembly but must not be registered, installed or sold again.
EXCLUDED = {'25008', '25043', '25301', '25139', '25140', '25142'}
# Source IDs that stay registered but are never sold or looted, by design:
# shop-clothing and joke names removed from trader catalogs and NPC loot.
NOT_SOLD = {'25141', '25143', '25146', '25148', '25150', '25151', '25200', '25253'}


def number(entry, key):
    try:
        return float(entry.get(key, 0))
    except (TypeError, ValueError):
        return 0.0


def rank(entry):
    description = re.sub(r'§.', '', entry.get('description', ''))
    match = re.search(r'Уровень:\s*([^@\n.]+)', description, re.IGNORECASE)
    name = match.group(1).strip().lower() if match else ''
    return {'новичок': 'NOVICE', 'сталкер': 'EXPERIENCED', 'ветеран': 'VETERAN',
            'мастер': 'MASTER', 'администратор': 'MASTER'}.get(name, 'EXPERIENCED')


def similarity(entry, reference):
    error = sum(((number(entry, key) - number(reference, key)) / 100.0) ** 2
                for key in FEATURES)
    # Original durability spans two orders of magnitude; compare on a log scale.
    error += 0.1 * (math.log1p(max(0, number(entry, 'durability')))
                    - math.log1p(max(0, number(reference, 'durability')))) ** 2
    if rank(entry) != rank(reference):
        error += 0.2
    return error


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path, help='Original assets/stalker directory')
    parser.add_argument('output', type=Path, help='Directory for generated catalog and translations')
    args = parser.parse_args()
    catalog = json.loads(subprocess.check_output(
        ['node', str(ROOT / '_dev/tools/extract-stalcraft-armor.cjs'), str(args.source)], encoding='utf8'))
    by_id = {entry['item_id']: entry for entry in catalog}
    if len(by_id) != len(catalog) or any(id not in by_id for id in LEGACY.values()):
        raise ValueError('Duplicate source ID or missing legacy mapping')
    additions = []
    for entry in catalog:
        source_id = entry['item_id']
        if source_id in LEGACY.values() or source_id in EXCLUDED or not entry['materials']:
            continue
        item_rank = rank(entry)
        candidates = [(id, by_id[original]) for id, original in LEGACY.items()
                      if LEGACY_RANK[id] == item_rank
                      and by_id[original].get('pda_category') == entry.get('pda_category')]
        if not candidates:
            candidates = [(id, by_id[original]) for id, original in LEGACY.items()
                          if LEGACY_RANK[id] == item_rank]
        base_id, _ = min(candidates, key=lambda pair: similarity(entry, pair[1]))
        sold = (entry.get('hide_in_pda', '').lower() != 'true' and not entry['source'].startswith('admins/')
                and source_id not in NOT_SOLD)
        additions.append({'id': source_id, 'name': entry['name'], 'base': base_id,
                          'rank': item_rank, 'category': CATEGORY.get(entry.get('pda_category')),
                          'breathing': ('CLOSED_CIRCUIT' if 'balon' in entry['model'] else
                                        'FILTER' if '_gas' in entry['model'] else None),
                          'sold': sold})

    def quoted(value):
        return json.dumps(value, ensure_ascii=False)
    lines = [
        'package com.raidpack.armor;\n\n',
        'import com.raidpack.pda.RatingProgression.Rank;\n',
        'import java.util.List;\nimport java.util.Map;\n\n',
        '/** Generated by _dev/tools/generate-stalcraft-armor-catalog.py. */\n',
        'public final class Stalcraft2019ArmorData {\n',
        '    public record Addition(String sourceId, String name, String baseId, Rank rank,\n',
        '                           ArmorProfile.SuitClass suitClass, ArmorProfile.Breathing breathing, boolean sold) {\n',
        '        public String id() { return "sc2019_" + sourceId; }\n',
        '    }\n',
        '    private static final Map<String, String> LEGACY_SOURCE = Map.ofEntries(\n',
        ',\n'.join(f'            Map.entry({quoted(id)}, {quoted(source)})' for id, source in LEGACY.items()),
        '\n    );\n',
        '    public static final List<Addition> ADDITIONS = List.of(\n',
        ',\n'.join(f'            new Addition({quoted(x["id"])}, {quoted(x["name"])}, '
                    f'{quoted(x["base"])}, Rank.{x["rank"]}, '
                    f'{"ArmorProfile.SuitClass." + x["category"] if x["category"] else "null"}, '
                    f'{"ArmorProfile.Breathing." + x["breathing"] if x["breathing"] else "null"}, '
                    f'{str(x["sold"]).lower()})'
                    for x in additions),
        '\n    );\n',
        '    private Stalcraft2019ArmorData() {}\n',
        '    public static String modelId(String id) {\n',
        '        String source = LEGACY_SOURCE.get(id);\n',
        '        return source == null ? id : "sc2019_" + source;\n',
        '    }\n',
        '}\n',
    ]
    args.output.mkdir(parents=True, exist_ok=True)
    (args.output / 'Stalcraft2019ArmorData.java').write_text(''.join(lines), encoding='utf8', newline='\n')
    translations = {f'item.raidpack.legacy_armor_sc2019_{x["id"]}': x['name'] for x in additions}
    (args.output / 'ru_ru.json').write_text(json.dumps(translations, ensure_ascii=False, indent=2) + '\n', encoding='utf8')
    (args.output / 'en_us.json').write_text(json.dumps(translations, ensure_ascii=False, indent=2) + '\n', encoding='utf8')
    (args.output / 'mapping.json').write_text(json.dumps({'legacy': LEGACY, 'additions': additions},
                                                        ensure_ascii=False, indent=2) + '\n', encoding='utf8')
    print(f'Existing IDs: {len(LEGACY)}; additional items: {len(additions)}; '
          f'source records without materials: {len(catalog) - len(LEGACY) - len(additions)}')


if __name__ == '__main__':
    main()
