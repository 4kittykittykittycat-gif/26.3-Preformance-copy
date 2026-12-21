"""Prison-Record.schem (Sponge v2, 1.20.1) to the mission map: blocks.gz, palette.json and banners.json,
then run encode.py for client/.../mission/MissionMapData.java. Needs nbtlib and numpy (pip)."""
import gzip, json, pathlib
import nbtlib
import numpy as np

here = pathlib.Path(__file__).parent
schem = nbtlib.load(here / "Prison-Record.schem")
W, H, L = int(schem["Width"]), int(schem["Height"]), int(schem["Length"])
assert (W, H, L) == (500, 72, 500) and [int(v) for v in schem["Offset"]] == [-250, -14, -250]
names = {int(v): str(k) for k, v in schem["Palette"].items()}
# Names that changed after 1.20.1 (the schematic's data version).
RENAME = {"minecraft:grass": "minecraft:short_grass"}
palette = [RENAME.get(names[i], names[i]) for i in range(len(names))]
data = bytes(np.array(schem["BlockData"], dtype=np.int8).view(np.uint8))
blocks = np.empty(W * H * L, dtype=np.uint8)
i = j = 0
while i < len(data):  # varints, x fastest, then z, then y: the order MissionMap reads
    value = shift = 0
    while True:
        b = data[i]
        i += 1
        value |= (b & 127) << shift
        shift += 7
        if b < 128:
            break
    blocks[j] = value
    j += 1
assert j == W * H * L
(here / "blocks.gz").write_bytes(gzip.compress(blocks.tobytes(), 9))
(here / "palette.json").write_text(json.dumps(palette))
banners = []
for e in schem["BlockEntities"]:
    if str(e["Id"]) == "minecraft:banner":
        x, y, z = [int(v) for v in e["Pos"]]
        banners.append({"x": x - 250, "y": y - 14, "z": z - 250,
                        "block": palette[blocks[(y * L + z) * W + x]],
                        "patterns": [[str(p["Pattern"]), int(p["Color"])] for p in e.get("Patterns", [])]})
(here / "banners.json").write_text(json.dumps(banners))
print(f"{len(palette)} block states, {len(banners)} banners")
