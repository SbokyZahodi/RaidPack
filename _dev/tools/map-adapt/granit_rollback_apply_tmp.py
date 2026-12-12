import sys
sys.stdout.reconfigure(encoding="utf-8")
sys.dont_write_bytecode = True
sys.path.insert(0, "_dev/tools/map-adapt")
import hashlib
from pathlib import Path
from build_granit_surroundings import WORLD
src = Path.home() / "Documents" / ("Project Y Backups" + chr(92) + "granit-road-restore-20261209T053216Z" + chr(92) + "region" + chr(92) + "r.-11.4.mca")
dst = WORLD / "region" / "r.-11.4.mca"
assert src.is_file(), src
assert dst.is_file(), dst
expected = "a1ba6682241e3b335b37570811d98970873cae34aad91b25626ad15e089c806d"
data = src.read_bytes()
h_src = hashlib.sha256(data).hexdigest()
print("SRC_SHA=" + h_src + " EXPECTED_MATCH=" + str(h_src == expected))
dst.write_bytes(data)
h_dst = hashlib.sha256(dst.read_bytes()).hexdigest()
print("DST_SHA=" + h_dst + " MATCH=" + str(h_dst == expected))
print("ROLLBACK_APPLIED" if h_dst == expected else "ROLLBACK_FAILED")
