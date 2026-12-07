"""Export accepted material scenes and item contacts into Project Y resources.

Unlike the audition generator this command intentionally writes runtime OGG,
sound events and item material tags. Source speed/pitch is never changed.
"""
from __future__ import annotations
import sys
sys.dont_write_bytecode = True
import hashlib
import json
from pathlib import Path
import subprocess
import numpy as np
import soundfile as sf
from prepare_scenes import RECIPES, load, fade, source, RATE, ARCHIVE_PREFIX

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[4]
RESOURCES = ROOT / "mods/01-project-y-core/src/main/resources"
ASSETS = RESOURCES / "assets/examplemod"
DURATIONS = (10, 23, 25, 33, 36)

CONTACTS = {
    "paper": [("inv_items_book_1", .08, .34), ("inv_items_book_2", .02, .30)],
    "packaging": [("efp_snack_pickup", .06, .34), ("inv_items_candybox", .01, .30)],
    "cloth": [("inv_items_bag_1", .12, .32), ("inv_items_bag_2", .15, .32)],
    "metal": [("inv_items_metaltools", .08, .34), ("efp_key_pickup", .01, .30)],
    "glass": [("efp_glassbottle_pickup", 0, .34), ("inv_items_bottle_1", 0, .34)],
    "ammo": [("inv_items_ammo_1", 0, .34), ("inv_items_ammo_2", 0, .34)],
    "electronic": [("inv_items_attachelectronic", 0, .34), ("inv_items_smallbattery", 0, .34)],
    "can": [("efp_can_pickup", 0, .34), ("inv_items_can_1", 0, .34)],
    "generic": [("efp_backpack_pickup", .18, .30), ("inv_ruck", .12, .28)],
}

# Explicit material assignments; unlisted modded items can be extended with
# data packs. Optional entries accommodate profiles without every content mod.
TAGS = {
    "paper": ["minecraft:paper", "minecraft:book", "minecraft:writable_book", "minecraft:written_book", "minecraft:map", "minecraft:filled_map",
              *["examplemod:"+x for x in ("facility_pass", "technical_blueprints", "building_plan", "secret_file", "object_y_folder")]],
    "glass": ["minecraft:glass_bottle", "minecraft:potion", "minecraft:splash_potion", "minecraft:lingering_potion", "examplemod:optical_lens_set", "examplemod:army_radio_tube"],
    "can": ["minecraft:cooked_beef", "examplemod:canned_corn", "examplemod:energy_drink", "examplemod:trail_breakfast"],
    "ammo": ["tacz:ammo", "tacz:ammo_box", "examplemod:empty_magazine_box"],
    "electronic": ["examplemod:"+x for x in ("battery_pack", "pocket_dosimeter", "encrypted_flash_drive", "flight_recorder_module", "prototype_night_optics", "dead_laptop", "hard_drive", "field_radio", "field_binoculars", "audio_cassette", "wristwatch")],
    "metal": ["tacz:modern_kinetic_gun", "tacz:attachment", *["examplemod:"+x for x in ("copper_wire", "spark_plug", "precision_screwdriver_set", "silver_cigarette_case", "personal_dog_tag", "gold_chain", "field_compass", "tagged_keys", "army_canteen", "synthetic", "sealed_research_container")]],
    "cloth": ["examplemod:sewing_kit", "examplemod:bandage", "examplemod:tourniquet", "minecraft:leather"],
    "packaging": ["examplemod:"+x for x in ("electrical_tape", "cigarettes", "brass_door_handle", "water_purification_tablets", "solid_fuel", "chocolate", "protein_bar", "medkit", "army_medkit", "sci_medkit", "caffeine_tablets", "bystrin", "med_cocktail", "empty_syringe", "wedding_ring_box")],
    "generic": [],
}


def export(pcm: np.ndarray, relative: str, target_rms: float) -> dict:
    pcm = pcm.mean(axis=1)
    rms, peak = float(np.sqrt(np.mean(pcm*pcm))), float(np.max(np.abs(pcm)))
    if rms < 1e-7: raise ValueError(f"Silent runtime edit: {relative}")
    pcm *= min(target_rms/rms, .55/peak)
    path = ASSETS / "sounds/search/foley" / (relative + ".ogg")
    path.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(RATE), "-ac", "1", "-i", "pipe:0",
                    "-c:a", "libvorbis", "-q:a", "5", "-map_metadata", "-1", str(path)],
                   input=pcm.astype("<f4").tobytes(), check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    decoded, rate = sf.read(path)
    if not np.isfinite(decoded).all() or np.max(np.abs(decoded)) >= .8: raise ValueError(f"Invalid peak: {path}")
    return dict(file=path.relative_to(ROOT).as_posix(), duration=round(len(decoded)/rate, 6),
                rms=round(float(np.sqrt(np.mean(decoded*decoded))), 6), peak=round(float(np.max(np.abs(decoded))), 6),
                sha256=hashlib.sha256(path.read_bytes()).hexdigest())


def main() -> None:
    recipes = {r["id"]: r["takes"] for r in RECIPES}
    # Hard containers retain the approved case materials, but ordinary metal
    # cases omit the loose tools of the TOOL category. Wooden boxes use their
    # own container recording rather than a metallic case with a lower pitch.
    recipes["tools"] = recipes.pop("case")
    recipes["metal"] = [
        [(0,"inv_items_containerm",0,.48,.7),(.55,"inv_close",.06,.55,.55),(1.12,"inv_items_containerm",.08,.40,.5)],
        [(0,"inv_close",.02,.55,.6),(.55,"inv_items_containerm",0,.50,.7),(1.13,"inv_ruck",0,.42,.35)],
        [(0,"inv_items_containerm",.04,.44,.65),(.54,"inv_close",.15,.52,.55),(1.12,"inv_items_containerm",.05,.42,.5)],
    ]
    recipes["wood"] = [
        [(0,"inv_items_containerw",0,.55,.75),(.52,"inv_items_bag_1",.10,.55,.35),(1.12,"inv_items_containerw",.10,.40,.55)],
        [(0,"inv_items_containerw",.04,.52,.7),(.55,"inv_ruck",0,.43,.4),(1.1,"inv_items_containerw",0,.50,.6)],
        [(0,"inv_items_containerw",0,.50,.65),(.50,"inv_items_bag_2",.10,.55,.35),(1.1,"inv_items_containerw",.08,.44,.6)],
    ]
    entries, outputs, used = {}, [], set()
    for profile, takes in recipes.items():
        for ticks in DURATIONS:
            files = []
            for index, events in enumerate(takes, 1):
                duration = ticks/20
                out = np.zeros((round(duration*RATE),2))
                # Empty containers get only the opening/contact gesture,
                # never a compressed pass through nonexistent contents.
                for at, name, start, length, gain in (events[:1] if ticks == 10 else events):
                    used.add(name)
                    at *= duration/1.65  # Change gaps, never playback rate.
                    position = round(at*RATE)
                    if position >= len(out)-round(.04*RATE): continue
                    pcm = load(source(name))[round(start*RATE):round((start+length)*RATE)]
                    rms, peak = np.sqrt(np.mean(pcm*pcm)), np.max(np.abs(pcm))
                    pcm = fade(pcm * min(.075/max(rms,1e-9), .48/max(peak,1e-9)))
                    count = min(len(pcm),len(out)-position)
                    out[position:position+count] += pcm[:count]*gain
                out = fade(out,.004,min(.065,duration/5))
                rel = f"{profile}/{ticks}_{index}"
                outputs.append(export(out,rel,.030))
                files.append("examplemod:search/foley/"+rel)
            entries[f"loot_foley_search_{profile}_{ticks}"] = {"sounds":files}
    for material, clips in CONTACTS.items():
        files=[]
        for index,(name,start,duration) in enumerate(clips,1):
            used.add(name)
            pcm=load(source(name))[round(start*RATE):round((start+duration)*RATE)]
            rel=f"items/{material}_{index}"
            # Preserve the contact body while smoothing the recorded cut so
            # Vorbis pre-echo cannot leave a step at the playback boundary.
            outputs.append(export(fade(pcm,.015,.040),rel,.045))
            files.append("examplemod:search/foley/"+rel)
        entries["loot_foley_item_"+material]={"sounds":files}
    sounds_path=ASSETS/"sounds.json"
    text=sounds_path.read_text(encoding="utf-8")
    existing=json.loads(text)
    if not all(existing.get(key) == value for key,value in entries.items()):
      if any(key in existing for key in entries):
        existing.update(entries)
        sounds_path.write_text(json.dumps(existing,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
      else:
        # Preserve unrelated sound declarations and their existing formatting.
        end=text.rfind("}")
        body=json.dumps(entries,ensure_ascii=False,indent=2)[1:-1].strip("\n")
        sounds_path.write_text(text[:end].rstrip()+",\n"+body+"\n}"+text[end+1:],encoding="utf-8")
    for material,ids in TAGS.items():
        path=RESOURCES/f"data/examplemod/tags/items/loot_sound/{material}.json"
        path.parent.mkdir(parents=True,exist_ok=True)
        path.write_text(json.dumps(dict(replace=False,values=[dict(id=i,required=False) for i in ids]),indent=2)+"\n",encoding="utf-8")
    sources=[dict(file="scene-sources/"+name+".ogg",sha256=hashlib.sha256(source(name).read_bytes()).hexdigest(),
                  archivePath=ARCHIVE_PREFIX+("items/" if name.startswith(("efp_","inv_items_")) else "")+name+".ogg") for name in sorted(used)]
    (HERE/"runtime-manifest.json").write_text(json.dumps(dict(events=entries,files=outputs,sources=sources,
                credit="Audio Expansion, Aphrodite_child et al.; private project, see _dev/assets-source/README.md.",
                note="Derived from the accepted v2 material scenes. Native pitch; timing edits, mono downmix and level matching only."),ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
    print(f"Exported {len(outputs)} runtime clips, {len(entries)} events, {len(TAGS)} item tags")

if __name__ == "__main__": main()
