"""Read-only validation and repetition report for prop history and a proposed palette."""
import argparse
from collections import defaultdict
from datetime import date
import json
from pathlib import Path

from build_zcraft_atlas import ROOT, catalogue


def load(path):
    return json.loads(path.read_text(encoding='utf-8-sig'))


def validate_id(value, known):
    if value not in known:
        raise ValueError(f'Unknown exact ID: {value}')


def validate_history(data, known):
    if data['format'] != 1 or data['count_unit'] != 'block_anchor':
        raise ValueError('Unsupported journal format/count unit')
    seen = set()
    for site in data['sites']:
        if site['id'] in seen:
            raise ValueError('Duplicate site: ' + site['id'])
        seen.add(site['id'])
        if site['status'] not in {'documented', 'applied', 'accepted', 'retired'}:
            raise ValueError('Invalid site status')
        date.fromisoformat(site['checked_on'])
        source = (ROOT / site['evidence']).resolve()
        if not source.is_relative_to(ROOT) or not source.is_file():
            raise ValueError('Missing/local evidence required: ' + site['evidence'])
        if site['status'] == 'accepted' and not site.get('acceptance_evidence'):
            raise ValueError('Accepted site requires explicit acceptance evidence')
        props = set()
        for prop in site['props']:
            validate_id(prop['id'], known)
            if prop['id'] in props:
                raise ValueError('Duplicate prop in site: ' + prop['id'])
            props.add(prop['id'])
            count = prop['count']
            if count is not None and (type(count) is not int or count < 1):
                raise ValueError('Count must be positive integer or null')
            if site['status'] in {'applied', 'accepted'} and count is None:
                raise ValueError('Verified snapshots require exact anchor counts')
            if not prop['role'].strip():
                raise ValueError('Prop role required')
    return data['sites']


def validate_palette(data, known, sites):
    if data['format'] != 1 or data['status'] not in {'example_only', 'planned'}:
        raise ValueError('Palette must be example_only or planned')
    if not data['character'].strip() or not data['selections']:
        raise ValueError('Character and selections required')
    site_ids = {s['id'] for s in sites}
    if set(data['compare_sites']) - site_ids:
        raise ValueError('Unknown comparison sites')
    seen = set()
    for item in data['selections']:
        validate_id(item['id'], known)
        key = (item['area'], item['role'], item['id'])
        if key in seen:
            raise ValueError('Duplicate selection; consolidate anchor count')
        seen.add(key)
        if type(item['count']) is not int or item['count'] < 1:
            raise ValueError('Planned count must be a positive integer')
        if not all(item[k].strip() for k in ('area', 'role', 'reason')):
            raise ValueError('Area, role and reason required')
        if item['count'] > 1 and not item['repeat_reason'].strip():
            raise ValueError('Explain repeated placements: ' + item['id'])
        for candidate in item['alternatives']:
            validate_id(candidate, known)
            if candidate == item['id']:
                raise ValueError('Selected ID is not an alternative')
    return data


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--history', type=Path, default=ROOT / '_dev/docs/workflow/prop-usage.json')
    parser.add_argument('--palette', type=Path)
    args = parser.parse_args()
    known = catalogue(ROOT / '_dev/docs/workflow/zcraft-catalog.md')
    history = load(args.history)
    sites = validate_history(history, known)
    palette = validate_palette(load(args.palette), known, sites) if args.palette else None
    selected = set(palette['compare_sites']) if palette else {s['id'] for s in sites}
    usage = defaultdict(list)
    for site in sites:
        if site['status'] == 'retired' or site['id'] not in selected:
            continue
        for prop in site['props']:
            usage[prop['id']].append(dict(site=site['id'], status=site['status'], count=prop['count']))
    # Never treat unknown historical quantities as zero or add them to known counts.
    report = dict(coverage=history['coverage'], count_unit='block_anchor',
                  compared_sites=sorted(selected),
                  note='Null counts are unknown; documented snapshots are not a live-world survey.')
    if palette:
        report['palette_status'] = palette['status']
        report['selections'] = [dict(id=i['id'], area=i['area'], role=i['role'],
                                     planned_count=i['count'], history=usage[i['id']],
                                     repeat_reason=i['repeat_reason']) for i in palette['selections']]
        report['history_gaps'] = palette['history_gaps']
    else:
        report['usage'] = dict(sorted(usage.items(), key=lambda pair: (-len(pair[1]), pair[0])))
    print(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
