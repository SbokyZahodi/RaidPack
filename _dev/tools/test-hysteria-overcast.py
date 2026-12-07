"""Non-game checks for derivative preservation and safe profile selection/restore."""

import importlib.util
import json
import math
from pathlib import Path
import subprocess
import re
import tempfile
from zipfile import ZipFile


TOOLS = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("overcast", TOOLS / "build-hysteria-overcast.py")
overcast = importlib.util.module_from_spec(spec)
spec.loader.exec_module(overcast)


def main():
    result = subprocess.run(["powershell.exe", "-NoProfile", "-File", str(TOOLS / "read-instance-path.ps1")],
                            capture_output=True, text=True, check=True)
    instance = Path(result.stdout.strip())
    source = instance / "minecraft/shaderpacks/Hysteria-Shaders-Universal-v1.2.1.zip"
    # Pin the exact effective options of the approved profile. The live Hysteria
    # .txt can pick up options that this 1.2.1 source no longer defines.
    source_options = overcast.ASSETS / "options.properties"
    source_bytes, option_bytes = source.read_bytes(), source_options.read_bytes()
    entries, _ = overcast.build(source, source_options)
    with ZipFile(source) as archive:
        for name in archive.namelist():
            if name not in (overcast.SETTINGS, overcast.FOG, overcast.LIGHT, overcast.CLOUDS, overcast.SKY,
                            overcast.SPACE, overcast.SKY_TEXTURED, overcast.TEMPORAL,
                            overcast.CLOUD_TEMPORAL, overcast.SHADER_PROPERTIES, overcast.DIFFUSE):
                assert archive.read(name) == entries[name], f"Unrelated source changed: {name}"
    pack = overcast.DEV / "modpack/overrides/shaderpacks" / overcast.PACK_NAME
    with ZipFile(pack) as archive:
        assert set(archive.namelist()) == set(entries)
        assert all(archive.read(name) == data for name, data in entries.items()), "Built artifact is stale"
    print("Derivative check: every unrelated source entry, including compatibility fixes, preserved")

    # Regression: real raster programs, inverse projection and the independently
    # maintained native-grass renderer must agree, including pixel aspect ratio.
    raster_offsets = []
    for name, data in entries.items():
        if name.startswith('shaders/program/gbuffer/') and name.endswith('.glsl'):
            raster_offsets.extend(float(value) for value in re.findall(
                r'clip_pos\.xy \+= taa_offset \* clip_pos\.w \* ([0-9.]+);', data.decode('utf-8')))
    inverse_offsets = [float(value) for value in re.findall(
        r'vec2 jitter_offset = taa_offset \* ([0-9.]+);', entries[overcast.SPACE].decode('utf-8'))]
    grass = (overcast.DEV.parent / 'mods/05-project-y-content/src/main/java/com/example/examplemod/compat/oculus/HysteriaGrassPipeline.java').read_text()
    native_offset = float(re.search(r'jitter\.x \* \(binding\.taau \? 1 : ([.0-9]+)f\)', grass)[1])
    assert len(raster_offsets) >= 8 and len(inverse_offsets) == 2
    assert all(value == native_offset for value in raster_offsets + inverse_offsets)
    assert 'vec2(jitter_x / viewWidth, jitter_y / viewHeight)' in entries[overcast.SHADER_PROPERTIES].decode('utf-8')
    for width, height in ((1280, 720), (1920, 1080), (3440, 1440)):
        for frame in range(128):
            jitter = [(1.3247179572 * frame + .5) % 1 * 2 - 1,
                      (1.7548776662 * frame + .5) % 1 * 2 - 1]
            for axis, size in enumerate((width, height)):
                ndc = (.125, -.375)[axis]
                rasterized = ndc + native_offset * jitter[axis] / size
                reconstructed = rasterized - inverse_offsets[axis] * jitter[axis] / size
                assert math.isclose(reconstructed, ndc, abs_tol=1e-12)
    print('Jitter contract passed: world/sky/native grass agree; 128 frames at three viewport aspect ratios')

    with tempfile.TemporaryDirectory(prefix="projecty-overcast-install-") as folder:
        root = Path(folder)
        assert root.resolve().parent == Path(tempfile.gettempdir()).resolve()
        (root / "mmc-pack.json").write_text(json.dumps({"components": [{"uid": "net.minecraft", "version": "1.20.1"}]}))
        mc = root / "minecraft"
        (mc / "mods").mkdir(parents=True)
        (mc / "mods/oculus-mc1.20.1-1.8.0.jar").touch()
        (mc / "shaderpacks").mkdir()
        base = mc / "shaderpacks" / source.name
        base.write_bytes(source_bytes)
        Path(str(base) + ".txt").write_bytes(option_bytes)
        (mc / "config").mkdir()
        config = mc / "config/oculus.properties"
        config.write_text(f"# User settings\nshaderPack={source.name}\nenableShaders=false\ncolorSpace=SRGB\nmaxShadowRenderDistance=8\n")
        backup = mc / "project-y-overcast-v8-selection-backup.json"
        destination = mc / "shaderpacks" / overcast.PACK_NAME

        def install(action, fails=False):
            completed = subprocess.run(["powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File",
                                        str(TOOLS / "install-hysteria-overcast.ps1"), "-InstancePath", str(root), action],
                                       capture_output=True, text=True)
            assert (completed.returncode != 0) == fails, completed.stdout + completed.stderr

        install("-Enable")
        assert destination.read_bytes() == pack.read_bytes()
        assert overcast.properties(config.read_text())["shaderPack"] == overcast.PACK_NAME
        first_backup = backup.read_bytes()
        install("-Enable")
        assert backup.read_bytes() == first_backup, "Re-enable overwrote previous selection"
        config.write_text(config.read_text().replace("colorSpace=SRGB", "colorSpace=LINEAR"))
        install("-Restore")
        options = overcast.properties(config.read_text())
        assert options.get("shaderPack") == source.name and options.get("enableShaders") == "false", (
            config.read_text(), backup.read_text())
        assert options["colorSpace"] == "LINEAR" and options["maxShadowRenderDistance"] == "8"

        config.write_text(config.read_text().replace(source.name, "Other-user-choice.zip"))
        before = config.read_bytes()
        install("-Restore", fails=True)
        assert config.read_bytes() == before, "Restore changed the user's newer choice"
        install("-Enable")
        install("-Restore")
        assert overcast.properties(config.read_text())["shaderPack"] == "Other-user-choice.zip"

        destination.write_bytes(b"Unrecognized user-owned file")
        before = config.read_bytes(), backup.read_bytes(), destination.read_bytes()
        install("-Enable", fails=True)
        assert before == (config.read_bytes(), backup.read_bytes(), destination.read_bytes())
        assert base.read_bytes() == source_bytes and Path(str(base) + ".txt").read_bytes() == option_bytes
        assert not list(mc.rglob("*.tmp")), "Installer left temporary files"
    assert source.read_bytes() == source_bytes and source_options.read_bytes() == option_bytes
    print("Installer passed: enable, idempotent enable, restore, preserve unrelated/newer settings, refuse unknown files")
    print("Original live Hysteria and its options unchanged; temporary test instance removed; no game started")


if __name__ == "__main__":
    main()
