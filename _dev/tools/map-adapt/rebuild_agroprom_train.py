"""Refine the Agroprom train in projecty-world. Dry-run unless --apply."""
import argparse, gzip, hashlib, json, os, shutil, struct, tempfile, time
from collections import Counter
from datetime import datetime
from pathlib import Path
from dress_agroprom import WorldView, state, stage_plan, digest
from nbtlib import get
from smooth_terrain import framed_be

WORLD = Path(os.environ["APPDATA"]) / "PrismLauncher/instances/Project Y - TaCZ/minecraft/saves/projecty-world"
BACKUPS = Path.home() / "Documents/Project Y Backups"
BACKUP_SUFFIX = "before-agroprom-train"

class Train:
    def __init__(self, view):
        self.view, self.edits, self.bes = view, {}, {}
        self.parts = Counter()
    def shape(self, pos, expected, material, depths, part):
        old = get(self.view.block(pos), "Name")
        if old != "minecraft:" + expected or pos in self.view.entities:
            raise ValueError(("Unexpected source or block entity", pos, old, expected))
        if not all(0 < d <= 16 for d in depths): raise ValueError((pos, depths))
        self.edits[pos] = state("framedblocks:framed_collapsible_block", face="up", waterlogged="false", solid="true", rot_split_line="false")
        be = framed_be(*pos, "minecraft:" + material)
        be.update(id=(8, "framedblocks:framed_collapsible_block"), face=(3, 1), offsets=(3, sum((16-d) << (5*i) for i,d in enumerate(depths))))
        self.bes[pos] = be
        self.parts[part] += 1
    def build(self):
        # Existing twin locomotive sections: bevel long hood shoulders, retaining colour.
        for lo, hi, color in [(-5116,-5107,"light_blue_wool"),(-5098,-5089,"lime_wool")]:
            for x in range(lo, hi+1):
                for z, depths in [(2318,(6,16,16,6)),(2320,(16,6,6,16))]:
                    old=get(self.view.block((x,74,z)),"Name").split(":")[-1]
                    if old not in ({color, "gray_wool"}): raise ValueError((x,z,old))
                    self.shape((x,74,z),old,old,depths,"hood shoulders")
        # Cab roof slabs become a shallow continuous metal crown.
        for lo,hi in [(-5119,-5117),(-5101,-5099)]:
            for x in range(lo,hi+1):
                for z,depths in [(2318,(5,12,12,5)),(2319,(12,12,12,12)),(2320,(12,5,5,12))]:
                    self.shape((x,75,z),"smooth_stone_slab","smooth_stone",depths,"cab roof")
        # A sloping windscreen across the outward ends of the two cab noses.
        for x, material in [(-5120,"light_blue_wool"),(-5102,"lime_wool")]:
            for z in range(2318,2321):
                self.shape((x,74,z),material,"gray_stained_glass",(4,4,16,16),"cab windscreen")
        # Rounded metal roof on each of the two coaches; shared edges match exactly.
        for lo,hi in [(-5085,-5070),(-5068,-5053)]:
            for x in range(lo,hi+1):
                for z,depths in [(2318,(5,13,13,5)),(2319,(13,13,13,13)),(2320,(13,5,5,13))]:
                    self.shape((x,76,z),"petrified_oak_slab","light_gray_terracotta",depths,"coach roofs")
        return self

def run(apply=False):
    import msvcrt
    with (WORLD / "session.lock").open("r+b") as lock:
        msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
        try:
            plan=Train(WorldView(WORLD)).build()
            BACKUPS.mkdir(parents=True,exist_ok=True)
            with tempfile.TemporaryDirectory(prefix="train-stage-",dir=BACKUPS) as temp:
                temp=Path(temp)
                paths,chunks=stage_plan(plan,temp)
                # MCA timestamps must change so BlueMap can detect updated chunks.
                for path in paths:
                    target=temp/Path(path).name
                    raw=bytearray(target.read_bytes())
                    rx,rz=map(int,Path(path).name.split(".")[1:3])
                    for cx,cz in chunks:
                        if cx//32 == rx and cz//32 == rz:
                            struct.pack_into(">I",raw,4096+4*((cz & 31)*32+(cx & 31)),int(time.time()))
                    target.write_bytes(raw)
                summary={"world":str(WORLD),"bounds":[min(p[i] for p in plan.edits) for i in range(3)]+[max(p[i] for p in plan.edits) for i in range(3)],"cells":len(plan.edits),"block_entities":len(plan.bes),"chunks":len(chunks),"regions":len(paths),"parts":dict(plan.parts),"applied":False}
                if not apply:
                    print("DRY_RUN_VERIFIED",json.dumps(summary)); return
                backup=BACKUPS/(datetime.now().strftime("%Y%m%d-%H%M%S")+"-"+BACKUP_SUFFIX)
                backup.mkdir()
                originals={}
                for path in sorted(paths):
                    source=Path(path); originals[path]=digest(source)
                    if originals[path] != hashlib.sha256(plan.view.regions[source]).hexdigest(): raise RuntimeError("Source changed")
                    target=backup/"region"/source.name; target.parent.mkdir(exist_ok=True)
                    shutil.copy2(source,target)
                    if digest(target)!=originals[path]: raise RuntimeError("Backup mismatch")
                journal=[dict(pos=p,before=plan.view.block(p),after=b,before_entity=plan.view.entities.get(p),after_entity=plan.bes.get(p)) for p,b in sorted(plan.edits.items())]
                (backup/"block-journal.json.gz").write_bytes(gzip.compress(json.dumps(journal).encode()))
                staged={path:digest(temp/Path(path).name) for path in paths}
                summary.update(backup=str(backup),original_sha256=originals)
                (backup/"report.json").write_text(json.dumps(summary,indent=2),encoding="utf-8")
                try:
                    for path in paths:
                        if digest(Path(path))!=originals[path]: raise RuntimeError("World changed during staging")
                    for path in sorted(paths): os.replace(temp/Path(path).name,path)
                    if not all(digest(Path(p))==sha for p,sha in staged.items()): raise RuntimeError("Final hash mismatch")
                    # Read actual world and verify every planned block and entity.
                    check=WorldView(WORLD)
                    for p,b in plan.edits.items():
                        if check.block(p)!=b or check.entities.get(p)!=plan.bes.get(p): raise RuntimeError(("Readback mismatch",p))
                    summary.update(applied=True,final_sha256=staged)
                    (backup/"report.json").write_text(json.dumps(summary,indent=2),encoding="utf-8")
                except BaseException:
                    for path in paths:
                        shutil.copy2(backup/"region"/Path(path).name,path)
                        if digest(Path(path))!=originals[path]: raise RuntimeError("Rollback mismatch")
                    raise
                print("APPLIED_AND_VERIFIED",json.dumps(summary))
        finally:
            lock.seek(0); msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)
if __name__ == "__main__":
    parser=argparse.ArgumentParser(); parser.add_argument("--apply",action="store_true")
    run(parser.parse_args().apply)
