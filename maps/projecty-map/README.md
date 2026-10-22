# projecty-map

Version 0.1.0 publishes the existing protected `projecty-world` character template
from `minecraft/projecty/projecty-world`, prepared on 2026-10-19.
The editable world in `minecraft/saves/projecty-world` is not the release source.

Minecraft: 1.20.1. Forge: 47.4.10.
Release title: `projecty-map`. Tag: `map-projecty-map-v0.1.0`.

The archive contains terrain, POI, static entities, Custom NPC definitions,
server configuration, map data, zones and the raid-life configuration.
Player progress directories, Custom NPC player progress, backup files and
session locks are excluded. The protected source is not modified.
The source template's 982 payload files were verified against its SHA-256 manifest
before export; the manifest hash is recorded in `manifest.json`.

Download all `projecty-map-v0.1.0.7z.*` parts and `SHA256SUMS.txt` from the
GitHub Release. Verify every part, then open `.7z.001` with 7-Zip.
Extract `projecty-world` to a separate location; do not overwrite an existing
world or protected template. Use the project's compatible modpack.
The release records the current committed code revision; local uncommitted
mod development is not included and compatibility requires in-game verification.

This directory stores this immutable release's zones. The editable world's
canonical zones remain in `maps/stalwar-1.20.1/zones/project_y_zones.json`.
No existing character worlds or local base templates are updated by publication.
