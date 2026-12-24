"""Packs Capital City (Merchant-Plains.litematic, decoded by lit.py) into app-web/src/main/web/unstable/mission/city.zip.

One entry a 64 x 64 column tile (t/<x>_<z>): a height, then every block's palette index from y 28 up,
the low bytes and then the high ones. Blocks nobody can see (six opaque neighbours) become stone,
which is what makes the file small. Also: palette.txt, streets.bin (where people can walk) and
be.txt (the banners' patterns and the signs' words)."""
import os, pickle, struct, sys, zipfile
import numpy as np
here = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [here]
import repair, shops
work, solid_list, out = sys.argv[1], sys.argv[2], sys.argv[3]
BASE, TILE = 28, 64
FULL = (2611, 2724)
states, ids = ["air"], {"air": 0}


def gid(entry):
    text = shops.Edit.text(entry)
    if text in ("cave_air", "void_air"):
        text = "air"
    name = text.split("[")[0]
    if name in ("spawner", "structure_void", "suspicious_gravel"):
        text = {"spawner": "stone", "suspicious_gravel": "gravel"}.get(name, "air")
    if name in ("lava",):
        text = "orange_concrete"
    if text not in ids:
        ids[text] = len(states)
        states.append(text)
    return ids[text]


def load(name):
    p, s, pal, tiles, _ = pickle.load(open(f"{work}/m2_{name}.pkl", "rb"))
    a = np.load(f"{work}/m2_{name}.npy", mmap_mode="r")
    x0 = p["x"] + (s[0] + 1 if s[0] < 0 else 0)
    z0 = p["z"] + (s[2] + 1 if s[2] < 0 else 0)
    return a, x0, z0, pal, tiles


opaque_names = set(open(solid_list).read().split())
world = np.zeros((310 - BASE, FULL[1], FULL[0]), np.uint16)
extra = []
for name in ("North", "South", "West", "East", "Unnamed"):
    a, x0, z0, pal, tiles = load(name)
    a = np.array(a)
    if name == "Unnamed":
        shops.build(a, pal)
        for t in tiles:
            kind = t.get("id", "").replace("minecraft:", "")
            x, y, z = t["x"] + x0, t["y"], t["z"] + z0
            if kind == "banner" and t.get("patterns"):
                q = ",".join('{pattern:"%s",color:"%s"}' % (k["pattern"], k["color"]) for k in t["patterns"])
                extra.append((x, y, z, '{id:"minecraft:banner",patterns:[%s]}' % q))
            if kind == "sign":
                words = []
                for m in t.get("front_text", {}).get("messages", []):
                    m = m if isinstance(m, str) else m.get("text", "") if isinstance(m, dict) else ""
                    words.append(m.strip('"'))
                if any(words):
                    q = ",".join('"%s"' % w.replace('"', "") for w in (words + [""] * 4)[:4])
                    extra.append((x, y, z, '{id:"minecraft:sign",front_text:{messages:[%s]}}' % q))
    lut = np.array([gid(e) for e in pal], np.uint16)
    a = lut[a[BASE:]]
    world[:a.shape[0], z0:z0 + a.shape[1], x0:x0 + a.shape[2]] = a
    print(name, a.shape, "at", x0, z0)
    del a


def gid_text(text):
    if text not in ids:
        ids[text] = len(states)
        states.append(text)
    return ids[text]


repair.build(world, states, gid_text, BASE, 800)
opaque = np.array([s.split("[")[0] in opaque_names for s in states])
STONE, BEDROCK = gid({"Name": "minecraft:stone"}), gid({"Name": "minecraft:bedrock"})
opaque = np.append(opaque, [False] * (len(states) - len(opaque)))
# Hidden blocks to stone, one layer at a time.
changed = 0
below = np.ones(FULL[::-1], bool)
here_ = opaque[world[0]]
for y in range(world.shape[0]):
    above = opaque[world[y + 1]] if y + 1 < world.shape[0] else np.zeros_like(here_)
    h = here_
    hid = below & above
    hid[1:] &= h[:-1]; hid[:-1] &= h[1:]; hid[:, 1:] &= h[:, :-1]; hid[:, :-1] &= h[:, 1:]
    hid[0] = hid[-1] = False; hid[:, 0] = hid[:, -1] = False
    row = world[y]
    changed += int((hid & (row != STONE)).sum())
    row[hid] = STONE
    below, here_ = h, above
world[0] = BEDROCK
print("hidden to stone", changed)
used = np.zeros(len(states), np.int64)
for layer in world:
    used += np.bincount(layer.ravel(), minlength=len(states))
used = used > 0
remap = np.cumsum(used) - 1
states = [s for s, u in zip(states, used) if u]
remap = remap.astype(np.uint16)
for y in range(world.shape[0]):
    world[y] = remap[world[y]]
print("states", len(states))

# Where people walk: a point every 6 blocks on the city's paving, joined where the way is flat and clear.
names = [s.split("[")[0] for s in states]
pave = np.array([n in ("cobblestone", "stone_bricks", "stripped_birch_wood", "polished_andesite", "light_gray_concrete", "stone",
                       "andesite", "smooth_stone", "gravel", "dirt_path", "stripped_birch_log", "birch_planks", "smooth_sandstone",
                       "cut_sandstone", "sandstone") for n in names])
airy = np.array([n in ("air",) for n in names])
C = 800
city = world[:, C:C + 1140, C:C + 1011]
y0 = 40 - BASE
ok = pave[city[y0]] & airy[city[y0 + 1]] & airy[city[y0 + 2]] & airy[city[y0 + 3]]
roof = (~airy[city[y0 + 4:y0 + 40]]).any(0)
ok &= ~roof
wide = ok.copy()
for dz in (-1, 0, 1):
    for dx in (-1, 0, 1):
        wide &= np.roll(np.roll(ok, dz, 0), dx, 1)
nodes, index = [], {}
for z in range(3, 1121, 6):
    for x in range(3, 1008, 6):
        best = None
        for dz in range(-2, 3):
            for dx in range(-2, 3):
                if wide[z + dz, x + dx] and (best is None or abs(dx) + abs(dz) < best[0]):
                    best = (abs(dx) + abs(dz), x + dx, z + dz)
        if best:
            index[(x, z)] = len(nodes)
            nodes.append((best[1], best[2]))


def clear(a, b):
    n = max(abs(a[0] - b[0]), abs(a[1] - b[1])) * 2
    return all(wide[int(round(a[1] + (b[1] - a[1]) * i / n)), int(round(a[0] + (b[0] - a[0]) * i / n))] for i in range(n + 1))


links = [[] for _ in nodes]
for (x, z), i in index.items():
    for dx, dz in ((6, 0), (0, 6), (6, 6), (-6, 6)):
        j = index.get((x + dx, z + dz))
        if j is not None and clear(nodes[i], nodes[j]):
            links[i].append(j); links[j].append(i)
# The biggest connected part only, so nobody is stuck on an island.
seen, big = set(), []
for s in range(len(nodes)):
    if s in seen:
        continue
    part, todo = [], [s]
    seen.add(s)
    while todo:
        n = todo.pop(); part.append(n)
        for m in links[n]:
            if m not in seen:
                seen.add(m); todo.append(m)
    if len(part) > len(big):
        big = part
big.sort(); new = {n: i for i, n in enumerate(big)}
streets = bytearray(struct.pack(">H", len(big)))
for n in big:
    streets += struct.pack(">HHB", nodes[n][0], nodes[n][1], len(links[n]))
    for m in links[n]:
        streets += struct.pack(">H", new[m])
print("street points", len(big), "of", len(nodes), "links", sum(len(links[n]) for n in big) // 2)
np.save(work + "/m2_streets.npy", np.array([nodes[n] for n in big]))

with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
    def put(name, data):
        info = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0)); info.compress_type = zipfile.ZIP_DEFLATED
        z.writestr(info, data, compresslevel=9)
    put("palette.txt", "\n".join(states))
    put("streets.bin", bytes(streets))
    put("be.txt", "\n".join("%d %d %d %s" % e for e in extra))
    for tz in range(0, FULL[1], TILE):
        for tx in range(0, FULL[0], TILE):
            t = np.zeros((world.shape[0], TILE, TILE), np.uint16)
            part = world[:, tz:tz + TILE, tx:tx + TILE]
            t[:, :part.shape[1], :part.shape[2]] = part
            rows = np.nonzero(t.reshape(t.shape[0], -1).any(1))[0]
            h = int(rows[-1]) + 1
            t = t[:h]
            put(f"t/{tx // TILE}_{tz // TILE}", struct.pack(">HH", 0, h) + (t & 255).astype(np.uint8).tobytes() + (t >> 8).astype(np.uint8).tobytes())
np.save(work + "/city_world.npy", world); pickle.dump(states, open(work + "/city_states.pkl", "wb"))
print("size MB", os.path.getsize(out) / 1e6, "extras", len(extra))
