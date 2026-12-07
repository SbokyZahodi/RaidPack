"""Build named item handling from the user's Audio Expansion archive.

All files retain their recorded speed, pitch and gesture. Sources and provenance
are frozen beside this script. This does not install a JAR into a running game.
"""
from __future__ import annotations
import hashlib
import json
import math
from pathlib import Path
import subprocess
import numpy as np
import soundfile as sf
from scipy.signal import resample_poly

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
ASSETS = ROOT / "mods/01-project-y-core/src/main/resources/assets/examplemod"
RATE = 48000
ARCHIVE = Path.home() / "Downloads/Audio_Expansion.8.7z"
PREFIX = "Audio Expansion/Selections/Backpack - Inventory/gamedata/sounds/interface/items/"
# The first two formed the bit-set pool in the user's scissors report. Do not
# reuse unreviewed repair/cooking sequences as contacts of a closed shown case.
EXCLUDED_PICKUP_SOURCES = {"inv_items_misctools", "inv_items_toolkit", "inv_items_repairkit_1",
                          "inv_items_repairkit_2", "inv_items_upgradekit", "inv_items_furncooking"}


def layers(record):
    if isinstance(record, str):
        return [dict(name=record)]
    return record.get("layers", [record] if "name" in record else [])


def recorded_contact(spec, directory):
    pcm, rate = sf.read(directory / (spec["name"] + ".ogg"), dtype="float64", always_2d=True)
    pcm = pcm.mean(axis=1)
    if rate != RATE:
        gcd = math.gcd(rate, RATE)
        pcm = resample_poly(pcm, RATE//gcd, rate//gcd)
    if not np.isfinite(pcm).all() or len(pcm) == 0:
        raise ValueError(f"Invalid source {spec['name']}")
    if "start" in spec:
        start = round(spec["start"] * RATE)
        end = start + round(spec.get("duration", .3) * RATE)
        if end > len(pcm): raise ValueError(f"Edit exceeds recording: {spec}")
        pcm = pcm[start:end].copy()
    else:
        active = np.flatnonzero(np.abs(pcm) > max(.00015, float(np.max(np.abs(pcm)))*.001))
        if not len(active): raise ValueError(f"Silent source {spec['name']}")
        pcm = pcm[max(0, active[0]-576):min(len(pcm), active[-1]+2881)].copy()
        if "contact" in spec:
            pcm = pcm[:round(spec["contact"]*RATE)].copy()
    if len(pcm) < 100 or len(pcm)/RATE > 2:
        raise ValueError(f"Needs a reviewed edit: {spec}")
    attack, release = min(720,len(pcm)//4), min(1920,len(pcm)//4)
    pcm[:attack] *= np.linspace(0,1,attack)
    pcm[-release:] *= np.linspace(1,0,release)
    rms, peak = np.sqrt(np.mean(pcm*pcm)), np.max(np.abs(pcm))
    if rms < 1e-5: raise ValueError(f"Empty handling contact: {spec}")
    return pcm * min(.045/rms, .50/peak)


def main():
    catalog = json.loads((HERE / "catalog.json").read_text(encoding="utf-8"))
    sources = sorted({layer["name"] for group in catalog.values() for record in group["sources"] for layer in layers(record)})
    if EXCLUDED_PICKUP_SOURCES.intersection(sources):
        raise ValueError("Tool-use/cooking/scissor recordings cannot return to active pickup pools")
    directory = HERE / "sources"
    directory.mkdir(parents=True, exist_ok=True)
    missing = [name for name in sources if not (directory / (name + ".ogg")).exists()]
    if missing:
        subprocess.run([r"C:\Program Files\7-Zip\7z.exe", "e", str(ARCHIVE), "-y", "-o"+str(directory),
                        *[PREFIX + name + ".ogg" for name in missing]], check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    events, output, runtime, edits = {}, [], {}, {}
    rendered = set()
    for key, definition in catalog.items():
        sounds = []
        for i, record in enumerate(definition["sources"], 1):
            name = record if isinstance(record, str) else record.get("asset", record.get("name"))
            if not name: raise ValueError(f"Missing export identity: {key}")
            parts = [(spec, recorded_contact(spec, directory)) for spec in layers(record)]
            length = max(round(spec.get("at",0)*RATE)+len(pcm) for spec,pcm in parts)
            pcm = np.zeros(length)
            for spec, part in parts:
                start = round(spec.get("at",0)*RATE)
                pcm[start:start+len(part)] += part * spec.get("gain",1)
            pcm *= min(.045/np.sqrt(np.mean(pcm*pcm)), .50/np.max(np.abs(pcm)))
            target = ASSETS / "sounds/items/pickup" / (name + ".ogg")
            target.parent.mkdir(parents=True, exist_ok=True)
            if name not in rendered:
                rendered.add(name)
                subprocess.run(["ffmpeg","-v","error","-y","-f","f32le","-ar",str(RATE),"-ac","1","-i","pipe:0",
                                "-c:a","libvorbis","-q:a","5","-map_metadata","-1",str(target)],
                               input=pcm.astype("<f4").tobytes(),check=True,stdout=subprocess.PIPE,stderr=subprocess.PIPE)
                decoded, hz=sf.read(target)
                if hz != RATE or not np.isfinite(decoded).all() or np.max(np.abs(decoded)) >= .8:
                    raise ValueError(f"Invalid export {name}")
                output.append(dict(file=target.relative_to(ROOT).as_posix(),duration=round(len(decoded)/hz,6),
                                   rms=round(float(np.sqrt(np.mean(decoded*decoded))),6),peak=round(float(np.max(np.abs(decoded))),6),
                                   sha256=hashlib.sha256(target.read_bytes()).hexdigest()))
                edits[name] = layers(record)
            sounds.append("examplemod:items/pickup/"+name)
        events["item_pickup_"+key] = dict(sounds=sounds)
        runtime[key] = {k:v for k,v in definition.items() if k != "sources"}
    sound_path = ASSETS / "sounds.json"
    text = sound_path.read_text(encoding="utf-8")
    existing = json.loads(text)
    if not all(existing.get(k) == v for k,v in events.items()):
        if any(k in existing for k in events):
            existing.update(events)
            sound_path.write_text(json.dumps(existing,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
        else:
            end = text.rfind("}")
            body = json.dumps(events,ensure_ascii=False,indent=2)[1:-1].strip("\n")
            sound_path.write_text(text[:end].rstrip()+",\n"+body+"\n}"+text[end+1:],encoding="utf-8")
    (ASSETS / "item_pickup_catalog.json").write_text(json.dumps(runtime,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
    visual_evidence = {}
    for key, definition in catalog.items():
        for texture in definition.get("textures", []):
            namespace, texture_path = texture.split(":", 1)
            matches = list((ROOT/"mods").glob("*/src/main/resources/assets/"+namespace+"/textures/"+texture_path+".png"))
            if len(matches) != 1: raise ValueError(f"Ambiguous/missing visual evidence: {texture}")
            visual_evidence[texture] = dict(file=matches[0].relative_to(ROOT).as_posix(), sha256=hashlib.sha256(matches[0].read_bytes()).hexdigest())
    manifest = dict(credit="Audio Expansion, Aphrodite_child et al.; existing private-project usage, not a new CC0 recording pack.",
                    archive=str(ARCHIVE),groups=len(catalog),sources=[dict(file="sources/"+s+".ogg",archivePath=PREFIX+s+".ogg",
                      sha256=hashlib.sha256((directory/(s+".ogg")).read_bytes()).hexdigest()) for s in sources],
                    files=output,events=events,edits=edits,visualEvidence=visual_evidence,
                    excludedPickupSources=sorted(EXCLUDED_PICKUP_SOURCES))
    (HERE / "manifest.json").write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
    print(f"Built {len(catalog)} pickup groups, {len(output)} handling clips from {len(sources)} recordings")
    print("Durations:", round(min(f["duration"] for f in output),3), "..", round(max(f["duration"] for f in output),3), "s")

if __name__ == "__main__": main()
