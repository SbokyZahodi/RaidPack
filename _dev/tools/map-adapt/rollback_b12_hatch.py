"""Откат переделки входа Б-12 (люк) к состоянию до правки 27 окт 18:25.

Возвращает region r.-11.5.mca из снимка b12-hatch-20261027T082523Z,
предварительно сохранив текущее состояние в отдельный бэкап.
Игра должна быть закрыта; session.lock блокируется эксклюзивно.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import shutil
import sys
import tempfile
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

from dress_agroprom import WorldView  # noqa: E402
from rework_military_bunker import BACKUPS, INSTANCE, world_hashes  # noqa: E402

WORLD = INSTANCE / 'saves' / 'projecty-world'
BACKUP = BACKUPS / 'b12-hatch-20261027T082523Z'
REGION = 'r.-11.5.mca'
EXPECTED_SHA = '34d475d448c1143d9b289e3abeb5320129767d1c525f51df3fff751728d4964b'


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open('rb') as f:
        for chunk in iter(lambda: f.read(1 << 20), b''):
            h.update(chunk)
    return h.hexdigest()


def probe() -> dict:
    view = WorldView(WORLD)
    cells = {
        'shaft_top': (-5538, 81, 2806),
        'lid_frame': (-5538, 81, 2802),
        'stairs_mid': (-5538, 72, 2800),
        'floor': (-5538, 64, 2800),
        'padsurface': (-5538, 79, 2812),
    }
    out = {}
    for key, pos in cells.items():
        block = view.block(pos)
        name = block.get('Name') if block else None
        out[key] = str(name[-1]) if name else None
    return out


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument('--apply', action='store_true')
    args = parser.parse_args()

    source = BACKUP / 'region' / REGION
    if not source.exists():
        raise SystemExit(f'нет снимка: {source}')
    src_sha = sha256(source)
    if src_sha != EXPECTED_SHA:
        raise SystemExit(f'снимок не тот: {src_sha}')

    target = WORLD / 'region' / REGION
    current_sha = sha256(target)
    print(json.dumps(dict(world=str(WORLD), target=str(target), current_sha=current_sha,
                          restore_sha=src_sha, probe_before=probe()), ensure_ascii=False, indent=1))
    if not args.apply:
        print('dry-run; для записи добавь --apply')
        return 0

    lock_path = WORLD / 'session.lock'
    with lock_path.open('r+b') as lock:
        import msvcrt
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            before = world_hashes(WORLD)
            stamp = time.strftime('%Y%m%dT%H%M%SZ', time.gmtime())
            backup_dir = BACKUPS / f'b12-hatch-rollback-{stamp}'
            (backup_dir / 'region').mkdir(parents=True, exist_ok=False)
            shutil.copy2(target, backup_dir / 'region' / REGION)
            (backup_dir / 'report.json').write_text(json.dumps(dict(
                action='rollback_b12_hatch', source=str(source), source_sha=src_sha,
                replaced_sha=current_sha, created_at=stamp), ensure_ascii=False, indent=1),
                encoding='utf-8')

            staging = Path(tempfile.mkdtemp(prefix='b12-rollback-')) / REGION
            shutil.copy2(source, staging)
            if sha256(staging) != src_sha:
                raise SystemExit('копия повреждена')
            os.replace(staging, target)
            staging.parent.rmdir()

            after_sha = sha256(target)
            after = world_hashes(WORLD)
            changed = sorted(k for k, v in after.items() if before.get(k) != v)
            print(json.dumps(dict(restored_sha=after_sha, changed_files=changed,
                                  probe_after=probe(), backup=str(backup_dir)),
                             ensure_ascii=False, indent=1))
            if after_sha != EXPECTED_SHA or changed != [f'region/{REGION}']:
                raise SystemExit('проверка не сошлась')
        finally:
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
