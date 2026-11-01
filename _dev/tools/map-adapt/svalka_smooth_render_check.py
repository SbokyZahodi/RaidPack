"""Record and verify BlueMap mesh changes at the first Svalka smooth tile."""
import argparse
import gzip
import hashlib
import json
import struct
from pathlib import Path


def inspect(root):
    relative = Path("tiles/0/x-1/2/3/z5/8.prbm.gz")
    grid = json.loads((root / "settings.json").read_text(encoding="utf-8"))["hires"]
    origin_x = -123 * grid["tileSize"][0] + grid["translate"][0]
    origin_z = 58 * grid["tileSize"][1] + grid["translate"][1]
    raw = (root / relative).read_bytes()
    buffer = gzip.decompress(raw)
    flags = buffer[1]
    assert buffer[0] == 1 and not flags & 32
    count = int.from_bytes(buffer[2:5], "little")
    offset = 8
    widths = {1:4, 3:1, 4:2, 6:4, 7:1, 8:2, 10:4}
    vertices = set()
    for _ in range(flags & 31):
        end = buffer.index(0, offset)
        name = buffer[offset:end].decode()
        tag = buffer[end+1]
        width, cardinality = widths[tag & 15], ((tag >> 4) & 3)+1
        offset = (end+5)//4*4
        if name == "position":
            assert tag & 15 == 1 and cardinality == 3
            for i in range(count):
                x, y, z = struct.unpack_from("<fff", buffer, offset+i*12)
                vertices.add((x*grid["scale"][0]+origin_x, y,
                              z*grid["scale"][1]+origin_z))
        offset += count*width*cardinality
    return {"tile": relative.as_posix(), "sha256": hashlib.sha256(raw).hexdigest(),
            "vertices": count, "fractional_y": sum(y != round(y) for x,y,z in vertices)}, vertices


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--before", action="store_true")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1] / "bluemap/.local/web/maps/smooth_agroprom"
    stats, vertices = inspect(root)
    report_path = args.out / "bluemap-verification.json"
    if args.before:
        report = {"position": {"x": -3934, "z": 1872}, "before": stats}
    else:
        report = json.loads(report_path.read_text())
        expected = set()
        for path in (args.out / "journals").glob("*-batch-*.json.gz"):
            for (x,y,z), heights in json.loads(gzip.decompress(path.read_bytes()))["surface"]:
                if -3930 <= x < -3922 and 1876 <= z < 1884:
                    for (dx,dz), height in zip(((0,0),(0,1),(1,1),(1,0)), heights):
                        if height % 16:
                            expected.add((x+dx,height/16,z+dz))
        assert expected, "Missing expected fractional core vertices"
        matched = expected & vertices
        assert matched == expected, ("BlueMap mesh missing smooth core vertices", len(matched), len(expected))
        assert stats["sha256"] != report["before"]["sha256"], "Tile was not updated"
        report.update(after=stats, expected_core_vertices=len(expected), matched_core_vertices=len(matched),
                      approximate_lighting=True, game_tested=False)
    report_path.write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(json.dumps(report))
