"""Mends Capital City before it's packed: the south wall (the map was cut off there), and the bombed parks.

Everything here is the city's own blocks, copied: the wall is the north one mirrored, its gate falling on the south
road; the parks east of the palace are their twins across the avenue; the block north of them is its neighbour's."""
import re
import numpy as np

TOWERS = ((213, 244), (488, 519))
SWAP = {"north": "south", "south": "north"}


def mirrored(text):
    """A block state as seen in a mirror that swaps north and south."""
    if "[" not in text:
        return text
    name, props = text[:-1].split("[")
    out = {}
    for pair in props.split(","):
        k, v = pair.split("=")
        k = SWAP.get(k, k)
        if k in ("facing",) or v in SWAP:
            v = SWAP.get(v, v)
        if k == "shape":
            v = {"inner_left": "inner_right", "inner_right": "inner_left", "outer_left": "outer_right", "outer_right": "outer_left"}.get(v, v)
            v = re.sub("north|south", lambda m: SWAP[m.group()], v)
            v = {"west_south": "south_west", "east_south": "south_east", "west_north": "north_west", "east_north": "north_east"}.get(v, v)
        if k == "hinge":
            v = {"left": "right", "right": "left"}[v]
        if k == "rotation":
            v = str((8 - int(v)) % 16)
        out[k] = v
    return name + "[" + ",".join("%s=%s" % p for p in sorted(out.items())) + "]"


def build(world, states, gid_text, base, c):
    """world[y - base, z, x] of palette ids; the city's corner is at (c, c)."""
    flip = np.array([gid_text(mirrored(s)) for s in list(states)], np.uint16)
    ids = {s: i for i, s in enumerate(states)}
    air, stone, cobble = 0, ids["stone"], ids["cobblestone"]
    # The parks: mirrored across the avenue (z' = 1218 - z).
    for z in range(338, 489):
        world[38 - base:100 - base, c + z, c + 638:c + 808] = flip[world[38 - base:100 - base, c + 1218 - z, c + 638:c + 808]]
    # The bombed blocks north of them: the neighbours' to the west.
    world[34 - base:100 - base, c + 176:c + 302, c + 566:c + 752] = world[34 - base:100 - base, c + 176:c + 302, c + 178:c + 364]
    # The south wall: the north one mirrored, from its inner face (z 10) out; corners with their towers.
    deep, top = 30 - base, 90 - base
    size = 1011
    for k in range(0, 11):
        row = flip[world[deep:top, c + 10 - k, c:c + size]]
        world[deep:top, c + 1124 + k, c:c + size] = row
    for x0, x1 in ((0, 20), (974, size)):
        for k in range(1, 12):
            here = world[41 - base:top, c + 1124 - k, c + x0:c + x1]
            north = flip[world[41 - base:top, c + 10 + k, c + x0:c + x1]]
            here[:] = np.where(here == air, north, here)
    # The road goes on through the gate and out to the plains.
    for z in range(1135, 1150):
        for x in range(553, 568):
            world[41 - base:49 - base, c + z, c + x] = air
            world[40 - base, c + z, c + x] = cobble
            world[34 - base:40 - base, c + z, c + x] = stone
    # The station's end towers were cut open there too: a plain back wall closes each, with bands and blind windows.
    face, band, dark = ids["smooth_sandstone"], ids["cut_sandstone"], ids.get("light_gray_concrete", ids["stone"])
    for x0, x1 in TOWERS:
        middle = (x0 + x1) // 2
        for y in range(53, 130):
            cut = np.nonzero(world[y - base, c + 1123, c + x0:c + x1 + 1])[0]
            if len(cut) < 6:
                continue
            for x in range(x0 + cut[0], x0 + cut[-1] + 1):
                window = abs(abs(x - middle) - 5) <= 1 and y % 14 in range(3, 10)
                world[y - base, c + 1124, c + x] = band if y % 7 == 0 else dark if window else face
