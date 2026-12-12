import sys
sys.stdout.reconfigure(encoding="utf-8")
sys.dont_write_bytecode = True
sys.path.insert(0, "_dev/tools/map-adapt")
from build_granit_surroundings import GranitSurroundingsPlan, WORLD, STONE_ROAD_PTS
from dress_agroprom import WorldView
from dress_granit_marsh_corridor import polyline_dist
from nbtlib import get
view = WorldView(WORLD)
plan = GranitSurroundingsPlan(view)
try:
    print("WORLD", WORLD)
    def top_info(x,z):
        s = plan.ground_surface(x,z)
        if not s:
            return "none"
        y, orig = s
        if orig == "framedblocks:framed_collapsible_block":
            be = plan.view.entities.get((x,y,z),{})
            camo = str(get(get(get(be,"camo",{}),"state",{}),"Name"))
            return f"y={y} frame camo={camo}"
        return f"y={y} {orig}"
    for (x,z) in [(-5473,2226),(-5446,2342),(-5420,2390),(-5412,2438)]:
        print("ROAD", x, z, top_info(x,z), "ds=", round(polyline_dist(x+0.5,z+0.5,STONE_ROAD_PTS)[0],1))
    for (x,z) in [(-5460,2228),(-5465,2225),(-5470,2272)]:
        print("AREA", x, z, top_info(x,z), "ds=", round(polyline_dist(x+0.5,z+0.5,STONE_ROAD_PTS)[0],1))
    print("ROLLBACK_VERIFY_DONE")
finally:
    plan.jar.close()
