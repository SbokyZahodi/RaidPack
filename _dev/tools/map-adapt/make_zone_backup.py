"""Full verified snapshot of the working world; run before raid-wide operations."""
import shutil
import smooth_surface as s
from pathlib import Path

WORLD = Path(r'C:\Users\sboky\AppData\Roaming\PrismLauncher\instances\Project Y - TaCZ\minecraft\saves\STALCRAFT Zone')
BACKUPS = Path(r'C:\Users\sboky\Documents\Project Y Backups')
LABEL = 'STALCRAFT Zone-20260917-103000-before-full-zone-smooth'
backup = BACKUPS/LABEL

if backup.exists():
    raise SystemExit('backup exists')
shutil.copytree(WORLD, backup, ignore=shutil.ignore_patterns('session.lock'))
files = [p for p in WORLD.rglob('*') if p.is_file() and p.name != 'session.lock']
bad = [str(p) for p in files if s.digest(p) != s.digest(backup/p.relative_to(WORLD))]
assert not bad, bad
print('VERIFIED_BACKUP', backup, len(files), flush=True)
