"""Build the menu's self-contained GLB files from the extracted Shadow Run pack."""
from functools import cache
from pathlib import Path
from urllib.parse import unquote
import json
import mimetypes
import shutil
import struct
import subprocess

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "art" / "shadow-run-menu-sources"
MENU = ROOT / "androidApp" / "src" / "main" / "assets" / "shadow" / "menu"

VILLAGE = {
    "village-window": "Wall_UnevenBrick_Window_Wide_Round",
    "village-roof": "Roof_RoundTiles_4x4",
    "village-stones": "Floor_UnevenBrick",
    "village-wagon": "Prop_Wagon",
    "village-lantern": "Lantern_Wall",
    "village-barrel": "Barrel_Apples",
    "forest-fern": "Fern_1",
    "forest-flowers": "Flower_4_Group",
}

DUNGEON = {
    "dungeon-arch": "wall_arched",
    "dungeon-wall": "wall_broken",
    "dungeon-column": "pillar_decorated",
    "dungeon-floor": "floor_tile_large",
    "dungeon-torch": "torch_lit",
}

PARTICLES = {
    "ember": ("star_05", [1.0, 0.47, 0.09, 0.95]),
    "torch-flame": ("flame_05", [1.0, 0.39, 0.065, 0.9]),
    "torch-glow": ("light_01", [1.0, 0.25, 0.04, 0.43]),
    "smoke": ("smoke_07", [0.55, 0.63, 0.72, 0.29]),
    "arcane-seal": ("magic_03", [0.2, 0.8, 1.0, 0.67]),
    "arcane-mote": ("star_05", [0.2, 0.79, 1.0, 0.95]),
}


def pack_glb(model, binary):
    model["buffers"][0]["byteLength"] = len(binary)
    binary = binary + b"\0" * (-len(binary) % 4)
    description = json.dumps(model, separators=(",", ":")).encode()
    description += b" " * (-len(description) % 4)
    return (
        struct.pack("<4sII", b"glTF", 2, 28 + len(description) + len(binary))
        + struct.pack("<I4s", len(description), b"JSON") + description
        + struct.pack("<I4s", len(binary), b"BIN\0") + binary
    )


def append_view(model, binary, data):
    binary.extend(b"\0" * (-len(binary) % 4))
    offset = len(binary)
    binary.extend(data)
    model["bufferViews"].append({"buffer": 0, "byteOffset": offset, "byteLength": len(data)})
    return len(model["bufferViews"]) - 1


@cache
def compact_texture(path):
    return subprocess.run(
        ["ffmpeg", "-v", "error", "-i", str(path), "-vf", "scale=min(512\\,iw):-1",
         "-c:v", "png", "-frames:v", "1", "-f", "image2pipe", "pipe:1"],
        capture_output=True,
        check=True,
    ).stdout


def convert_gltf(source):
    model = json.loads(source.read_text())
    buffer_uri = unquote(model["buffers"][0].pop("uri"))
    binary = bytearray((source.parent / buffer_uri).read_bytes())
    for image in model.get("images", []):
        path = source.parent / unquote(image.pop("uri"))
        if path.suffix.lower() == ".png":
            data = compact_texture(path)
        else:
            data = path.read_bytes()
        image["bufferView"] = append_view(model, binary, data)
        image["mimeType"] = mimetypes.guess_type(path.name)[0]
    return pack_glb(model, binary)


def make_particle(texture, tint):
    # Upright quad facing the preview camera. The original particle image supplies its alpha.
    positions = struct.pack("<12f", -.5, -.5, 0, .5, -.5, 0, .5, .5, 0, -.5, .5, 0)
    tex_coords = struct.pack("<8f", 0, 1, 1, 1, 1, 0, 0, 0)
    normals = struct.pack("<12f", *([0, 0, 1] * 4))
    indices = struct.pack("<6H", 0, 1, 2, 0, 2, 3)
    model = {
        "asset": {"version": "2.0"},
        "extensionsUsed": ["KHR_materials_unlit"],
        "scene": 0,
        "scenes": [{"nodes": [0]}],
        "nodes": [{"mesh": 0}],
        "meshes": [{"primitives": [{
            "attributes": {"POSITION": 0, "TEXCOORD_0": 1, "NORMAL": 2},
            "indices": 3, "material": 0,
        }]}],
        "materials": [{
            "alphaMode": "BLEND", "doubleSided": True, "extensions": {"KHR_materials_unlit": {}},
            "pbrMetallicRoughness": {"baseColorTexture": {"index": 0}, "baseColorFactor": tint},
        }],
        "textures": [{"source": 0}],
        "images": [{"mimeType": "image/png", "bufferView": 4}],
        "buffers": [{}],
        "bufferViews": [],
        "accessors": [
            {"bufferView": 0, "componentType": 5126, "count": 4, "type": "VEC3",
             "min": [-.5, -.5, 0], "max": [.5, .5, 0]},
            {"bufferView": 1, "componentType": 5126, "count": 4, "type": "VEC2"},
            {"bufferView": 2, "componentType": 5126, "count": 4, "type": "VEC3"},
            {"bufferView": 3, "componentType": 5123, "count": 6, "type": "SCALAR"},
        ],
    }
    binary = bytearray()
    for data in (positions, tex_coords, normals, indices, texture.read_bytes()):
        append_view(model, binary, data)
    return pack_glb(model, binary)


def main():
    scenery = SOURCE / "03-Decors"
    effects = SOURCE / "02-Effets"
    MENU.mkdir(parents=True, exist_ok=True)
    for destination, name in VILLAGE.items():
        source = next(scenery.rglob(f"{name}.gltf"))
        (MENU / f"{destination}.glb").write_bytes(convert_gltf(source))
    for destination, name in DUNGEON.items():
        source = next(scenery.rglob(f"{name}.gltf.glb"))
        shutil.copyfile(source, MENU / f"{destination}.glb")
    for destination, (sprite, tint) in PARTICLES.items():
        source = next(effects.rglob(f"{sprite}.png"))
        (MENU / f"{destination}.glb").write_bytes(make_particle(source, tint))


if __name__ == "__main__":
    main()
