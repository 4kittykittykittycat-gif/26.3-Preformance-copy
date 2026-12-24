"""Packs Mission 03's prison and Mission 04's council (tools/maps/README.md).

pack.py <prison|council> <decoded map folder> <opaque.txt> <out.zip> [<preview.npy>]
One entry a 64 x 64 column tile: its lowest layer, its height, then palette indexes (low bytes, high bytes)."""
import collections, os, pickle, struct, sys, zipfile
import cv2
import numpy as np
import land

which, folder, opaque_list, out = sys.argv[1:5]
preview = sys.argv[5] if len(sys.argv) > 5 else None
TILE = 64
place, size, pal, tiles, _ = pickle.load(open(folder + "/m.pkl", "rb"))
src = np.load(folder + "/m.npy")[:250]
Y, MZ, MX = src.shape
states, ids = ["air"], {"air": 0}


def gid(text):
    if text not in ids:
        ids[text] = len(states)
        states.append(text)
    return ids[text]


def text_of(p):
    name, props = p["Name"].replace("minecraft:", ""), dict(p.get("Properties", {}))
    if name in ("cave_air", "void_air", "light", "structure_void", "tripwire", "barrier") or (which == "council" and name in ("snow", "powder_snow")):
        return "air"
    if name in ("spawner", "trial_spawner", "vault"):
        return "stone"
    if name == "suspicious_gravel":
        return "gravel"
    if name == "snow_block":
        return "stone"
    if name == "lava":
        return "orange_concrete"
    if name in ("redstone_lamp",):
        props = {"lit": "true"}
    if name == "grass_block":
        props["snowy"] = "false"
    return name + ("[" + ",".join(f"{k}={props[k]}" for k in sorted(props)) + "]" if props else "")


lut = np.array([gid(text_of(p)) for p in pal], np.uint16)
src = lut[src]
names = lambda: np.array([s.split("[")[0] for s in states])
B = gid
stone, bricks, water = B("stone"), B("stone_bricks"), B("water[level=0]") if "water[level=0]" in ids else B("water")
opaque_names = set(open(opaque_list).read().split())
spots = {}


def box(x0, x1, y0, y1, z0, z1, block):
    src[y0:y1 + 1, z0:z1 + 1, x0:x1 + 1] = block


if which == "prison":
    PX, PZ, W, D, SEA, FLOOR = 512, 512, 1600, 1536, 113, 86
    # The vent over solitary: a cover to dig through, a shaft, and water to land in.
    vx, vz = 396, 292
    ground = 126
    dark, light, cover = B("deepslate_bricks"), B("sea_lantern"), B("cracked_deepslate_bricks")
    box(vx - 2, vx + 2, 17, ground - 1, vz - 2, vz + 2, dark)
    box(vx - 1, vx + 1, 18, ground - 5, vz - 1, vz + 1, 0)
    box(vx - 2, vx + 2, 18, 22, vz - 2, vz + 2, 0)
    box(vx - 1, vx + 1, 17, 17, vz - 1, vz + 1, water)
    box(vx - 1, vx + 1, 16, 16, vz - 1, vz + 1, bricks)
    for y in range(32, ground - 8, 14):
        src[y, vz - 2, vx] = src[y, vz + 2, vx] = src[y, vz, vx - 2] = src[y, vz, vx + 2] = light
    box(vx - 3, vx + 3, ground - 4, ground, vz - 3, vz + 3, B("cut_sandstone"))
    box(vx - 3, vx + 3, ground + 1, ground + 12, vz - 3, vz + 3, 0)
    box(vx - 2, vx + 2, ground, ground, vz - 2, vz + 2, B("polished_deepslate"))
    box(vx, vx, ground - 4, ground, vz, vz, cover)
    for dx, dz in ((-3, -3), (3, -3), (-3, 3), (3, 3)):
        src[ground + 1, vz + dz, vx + dx] = B("sandstone_wall")
        src[ground + 2, vz + dz, vx + dx] = B("lantern")
    spots["vent"] = (vx, ground, vz)
    # The way out: a stair well off the cell block's upper walk, up to a hut on the surface.
    sx, sz, low, top = 350, 240, 46, 116
    box(349, 362, 42, top + 7, 238, 252, bricks)
    box(sx, sx + 10, low + 1, top + 5, sz, sz + 10, 0)
    box(sx + 3, sx + 7, low + 1, top + 5, sz + 3, sz + 7, bricks)
    box(336, 349, low, low, 244, 246, bricks)
    box(340, 349, low + 1, low + 4, 244, 246, 0)
    # Landings three square at the corners, five steps between: west side first, going south to north.
    y, corner = low, 0
    corners = [(sx, sz + 8), (sx, sz), (sx + 8, sz), (sx + 8, sz + 8)]
    ways = [((0, -1), "north"), ((1, 0), "east"), ((0, 1), "south"), ((-1, 0), "west")]
    box(sx, sx + 10, low, low, sz, sz + 10, bricks)
    gates = {4: "gate_a", 9: "gate_b"}
    for flight in range(14):
        cx, cz = corners[flight % 4]
        (dx, dz), facing = ways[flight % 4]
        box(cx, cx + 2, y, y, cz, cz + 2, bricks)
        if flight % 2 == 0:
            src[y + 5, cz + 1, cx + 1] = 0
        # A lamp in the core beside each landing.
        src[y + 3, np.clip(cz + 1, sz + 3, sz + 7), np.clip(cx + 1, sx + 3, sx + 7)] = light
        for step in range(5):
            y += 1
            for w in range(3):
                x = cx + (3 + step if dx > 0 else -1 - step if dx < 0 else w)
                z = cz + (3 + step if dz > 0 else -1 - step if dz < 0 else w)
                src[y - 1, z, x] = bricks
                src[y, z, x] = B(f"stone_brick_stairs[facing={facing},half=bottom,shape=straight,waterlogged=false]")
        if flight in gates:
            # A wall across the stair's foot of the next landing, blown open with TNT.
            nx, nz = corners[(flight + 1) % 4]
            (ex, ez), _ = ways[(flight + 1) % 4]
            gx = (nx + 3 if ex > 0 else nx - 1, nx + 3 if ex > 0 else nx - 1) if ex else (nx, nx + 2)
            gz = (nz + 3 if ez > 0 else nz - 1, nz + 3 if ez > 0 else nz - 1) if ez else (nz, nz + 2)
            spots[gates[flight]] = (gx[0], gx[1], y + 1, y + 3, gz[0], gz[1], nx + 1, y + 1, nz + 1)
    cx, cz = corners[14 % 4]
    box(cx, cx + 2, y, y, cz, cz + 2, bricks)
    assert y == top
    for g in ("gate_a", "gate_b"):
        x0, x1, y0, y1, z0, z1 = spots[g][:6]
        box(x0, x1, y0, y1 + 13, z0, z1, bricks)
    # The hut's own way out, and level ground before it.
    hx, hz = cx, cz
    print("top landing", hx, y, hz)
    spots["top"] = (hx, y, hz)
    # Everything the player can break open: one kind of block, so it's plain what gives.
    weak = B("cracked_stone_bricks")
    for g in ("gate_a", "gate_b"):
        x0, x1, y0, y1, z0, z1 = spots[g][:6]
        box(x0, x1, y0, y1, z0, z1, weak)
    box(349, 349, low + 1, low + 3, 244, 246, weak)
    spots["gate_up"] = (349, 349, low + 1, low + 3, 244, 246, 347, low + 1, 245)
    x, z = hx + 1, hz + 1
    out_x = 361
    box(361, 362, top + 1, top + 4, hz, hz + 2, bricks)
    box(361, 362, top + 1, top + 3, hz, hz + 2, weak)
    spots["gate_out"] = (361, 362, top + 1, top + 3, hz, hz + 2, hx + 1, top + 1, hz + 1)
    for gx in range(363, 371):
        for gz in range(hz - 2, hz + 5):
            src[top + 1:top + 22, gz, gx] = 0
            src[top, gz, gx] = B("sand")
            src[top - 4:top, gz, gx] = B("sandstone")
    box(349, 362, top + 6, top + 6, 238, 252, B("deepslate_tiles"))
    box(348, 363, top + 7, top + 7, 237, 253, 0)
    # The cell's door and the blast doors on the way: the prison's own.
    spots["cell"] = (420, 420, 18, 19, 295, 295, 420, 18, 294)
    spots["gate_1"] = (265, 265, 18, 20, 291, 293, 267, 18, 292)
    spots["gate_2"] = (259, 259, 37, 39, 254, 256, 257, 37, 255)
    spots["gate_3"] = (295, 295, 37, 39, 254, 256, 293, 37, 255)
    # Where underground is kept: the halls the mission goes through. The rest of it is filled in.
    KEEP = [(253, 531, 16, 23, 289, 295), (245, 268, 16, 26, 288, 296), (246, 252, 17, 44, 256, 291), (411, 422, 17, 24, 277, 307), (239, 303, 36, 43, 251, 259),
            (300, 350, 35, 72, 233, 277), (349, 362, 42, top + 8, 238, 252), (vx - 2, vx + 2, 15, ground, vz - 2, vz + 2)]
    # The great doors stand still: their machinery isn't kept, so the blocks before it are plain wall.
    crop_low = 14
else:
    PX, PZ, W, D, SEA, FLOOR = 192, 208, 1024, 960, -1, -12
    KEEP = []
    crop_low = 0

names_now = names()
wet = np.isin(names_now, ["water"])
soft = np.array([n.endswith(("leaves", "_log", "_wood", "planks", "sapling", "slab", "stairs", "fence", "wall", "carpet", "wool", "glass", "pane")) or n in (
    "air", "cactus", "dead_bush", "short_grass", "tall_grass", "fern", "bush", "firefly_bush", "short_dry_grass", "tall_dry_grass", "vine", "sugar_cane", "lantern", "iron_bars", "leaf_litter") for n in names_now])
hard = ~soft[src]
gh = Y - 1 - np.argmax(hard[::-1], 0)
gh[~hard.any(0)] = -1
surface = np.take_along_axis(src, np.maximum(gh, 0)[None], 0)[0]
sname = names_now[surface]
if which == "prison":
    # 0 sand, 1 mesa, 2 grass, 3 water
    kind = np.zeros(gh.shape, np.uint8)
    kind[np.char.find(sname.astype(str), "terracotta") >= 0] = 1
    kind[sname == "red_sand"] = 1
    kind[np.isin(sname, ["grass_block", "podzol", "coarse_dirt"])] = 2
    kind[sname == "water"] = 3
    shape = (D, W)
    ridge = lambda s, c: 1 - np.abs(land.noise((D, W), c, s))

    def target(k, shape):
        if k == 0:
            return 120 + 10 * land.noise(shape, 130, 5) + 3 * land.noise(shape, 34, 6)
        if k == 1:
            n = land.noise(shape, 150, 7)
            return 132 + 34 * land.smooth((n + 0.12) * 2.6) + 14 * land.smooth((n - 0.12) * 4) + 3 * land.noise(shape, 30, 8)
        if k == 2:
            return 126 + 13 * land.noise(shape, 120, 9)
        return 102 + 5 * land.noise(shape, 80, 10)
else:
    # 0 meadow, 1 mountain, 2 shore and sea
    kind = np.zeros(gh.shape, np.uint8)
    kind[gh >= 34] = 1
    kind[(gh < 1) | (sname == "sand")] = 2
    shape = (D, W)

    def target(k, shape):
        if k == 0:
            return 12 + 12 * land.noise(shape, 120, 5)
        if k == 1:
            return 50 + 75 * (1 - np.abs(land.noise(shape, 190, 7))) ** 2.2 + 12 * land.noise(shape, 40, 8)
        return -5 + 5 * land.noise(shape, 90, 9)

height, zone, far = land.extend(np.where(gh < 0, -4, gh), kind, 4, (PX, PZ), shape, target, 40)
LIFT = 64 if which == "council" else 0   # layers of ground below the map's own y 0
TOP = 212 if which == "prison" else 250
low_y = FLOOR
layers = TOP - low_y
world = np.zeros((layers, D, W), np.uint16)
print("world", world.shape, "outside heights", height[far > 0].min(), height[far > 0].max())
rng = np.random.default_rng(3)
dice = rng.random((D, W))
outside = far > 0
top_of = np.select([zone == 0, zone == 1, zone == 2], [0, 1, 2], 3) if which == "prison" else zone
BANDS = [B(b + "terracotta") for b in ("", "orange_", "orange_", "", "brown_", "", "yellow_", "", "white_", "", "orange_", "red_", "", "light_gray_", "", "brown_")]
sand, sandstone, grass, dirt, gravel = B("sand"), B("sandstone"), B("grass_block[snowy=false]"), B("dirt"), B("gravel")
andesite = B("andesite")
hh = height
rough = land.noise((D, W), 18, 77)
steep = np.maximum(np.abs(np.gradient(hh.astype(np.float32), axis=0)), np.abs(np.gradient(hh.astype(np.float32), axis=1)))
for i in range(layers):
    y = low_y + i
    layer = world[i]
    solid = outside & (y <= hh)
    depth = hh - y
    b = np.full((D, W), stone, np.uint16)
    if which == "prison":
        s, m, g, w = zone == 0, zone == 1, zone == 2, zone == 3
        b[s & (depth < 3)] = sand
        b[s & (depth >= 3) & (depth < 7)] = sandstone
        b[m & (depth < 26)] = BANDS[y % len(BANDS)]
        b[m & (depth < 1) & (steep < 1.2) & (hh < 140)] = B("red_sand")
        b[g & (depth < 4)] = dirt
        b[g & (depth < 1)] = grass
        b[(w | (hh < SEA - 1)) & (depth < 3)] = sand
    else:
        s, m, w = zone == 0, zone == 1, zone == 2
        green = (steep < 1.35) & (hh > SEA) & ~((hh > 95) & (rough > -0.1))
        b[green & (depth < 4)] = dirt
        b[green & (depth < 1)] = grass
        b[~green & (rough > 0.25)] = andesite
        b[(hh <= SEA + 1) & (depth < 3)] = sand
    layer[solid] = b[solid]
    layer[outside & (y > hh) & (y <= SEA)] = water


def put(x, y, z, block, over=False):
    if 0 <= x < W and 0 <= z < D and outside[z, x] and 0 <= y - low_y < layers and (over or world[y - low_y, z, x] == 0):
        world[y - low_y, z, x] = block


oak, leaf = B("oak_log[axis=y]"), B("oak_leaves[distance=1,persistent=true,waterlogged=false]")
spruce, needle = B("spruce_log[axis=y]"), B("spruce_leaves[distance=1,persistent=true,waterlogged=false]")
cactus, bush, tuft = B("cactus[age=0]"), B("dead_bush"), B("short_grass")
ys, xs = np.nonzero(outside & (hh > SEA))
trees = 0
for z, x in zip(ys, xs):
    d, y, k = dice[z, x], hh[z, x], zone[z, x]
    ground = world[y - low_y, z, x]
    if ground == sand and d < 0.004:
        for j in range(1, 2 + int(d * 1000) % 3):
            put(x, y + j, z, cactus)
    elif ground in (sand, B("red_sand")) and d > 0.99:
        put(x, y + 1, z, bush)
    elif ground == grass:
        if d < 0.045 and x % 3 == 0 and z % 3 == 1:
            trees += 1
            pine = which == "council" or d < 0.02
            tall = 7 + int(d * 1e6) % 4 if pine else 5 + int(d * 1e6) % 2
            for j in range(1, tall + 1):
                put(x, y + j, z, spruce if pine else oak, True)
            if pine:
                for j in range(3, tall + 3):
                    r = 0 if j > tall else [2, 1, 3, 1, 2, 1, 2, 1, 1, 1][(tall - j)] if tall - j < 10 else 2
                    for a in range(-r, r + 1):
                        for c in range(-r, r + 1):
                            if abs(a) + abs(c) <= r + (r > 1):
                                put(x + a, y + j, z + c, needle)
            else:
                for j in range(tall - 2, tall + 2):
                    r = 2 if j < tall else 1
                    for a in range(-r, r + 1):
                        for c in range(-r, r + 1):
                            if abs(a) + abs(c) < 2 * r or j < tall:
                                put(x + a, y + j, z + c, leaf)
        elif d > 0.93:
            put(x, y + 1, z, tuft)
print("trees", trees)

# Underground: only what's open to the sky near the surface, and the halls kept, stays open.
if which == "prison":
    kept = np.zeros(src.shape, bool)
    opaque = np.array([n in opaque_names for n in names()])
    closed = opaque[src]
    # Columns of sky, then a little way in from them (doorways, porches, the ravine).
    seen = np.logical_and.accumulate(~closed[::-1], 0)[::-1]
    grow = seen.copy()
    room = ~closed
    near_top = np.arange(Y)[:, None, None] >= (cv2.erode(gh.astype(np.float32), np.ones((9, 9))) - 14)[None]
    for _ in range(26):
        g = grow.copy()
        g[1:] |= grow[:-1]; g[:-1] |= grow[1:]; g[:, 1:] |= grow[:, :-1]; g[:, :-1] |= grow[:, 1:]; g[:, :, 1:] |= grow[:, :, :-1]; g[:, :, :-1] |= grow[:, :, 1:]
        g &= room
        g &= near_top | seen
        if (g == grow).all():
            break
        grow = g
    for x0, x1, y0, y1, z0, z1 in KEEP:
        kept[y0:y1 + 1, z0:z1 + 1, x0:x1 + 1] = True
    # In the halls: only the rooms themselves, reached from where the player stands (the doors' machinery stays shut).
    rooms = np.zeros(src.shape, bool)
    todo = [(18, 292, 400), (18, 300, 416), (18, 283, 416), (18, 292, 256), (37, 255, 249), (37, 255, 280), (40, 255, 320), (47, 249, 351), (top + 2, hz + 1, hx + 1), (30, vz, vx)]
    metal = np.isin(names(), ["sticky_piston", "piston_head", "piston", "redstone_wire", "hopper", "comparator", "repeater", "redstone_torch", "redstone_wall_torch", "observer", "dropper", "redstone_block", "smooth_stone"])
    walk = room & kept & ~metal[src]
    for seed in todo:
        if not walk[seed]:
            print("seed closed", seed, states[src[seed]])
            continue
        rooms[seed] = True
        todo_here = collections.deque([seed])
        while todo_here:
            a, b, c = todo_here.popleft()
            for da, db, dc in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                q = (a + da, b + db, c + dc)
                if 0 <= q[0] < Y and 0 <= q[1] < MZ and 0 <= q[2] < MX and walk[q] and not rooms[q]:
                    rooms[q] = True
                    todo_here.append(q)
    open_ = grow | rooms
    fill = room & ~open_
    below = np.arange(Y)[:, None, None] <= gh[None]
    print("filled underground", int((fill & below).sum()))
    src[fill & below] = stone
    # Machinery blocks showing in a wall become plain bricks.
    for x0, x1, y0, y1, z0, z1 in KEEP[:-2]:
        part = src[y0:y1 + 1, z0:z1 + 1, x0:x1 + 1]
        part[np.isin(names(), ["sticky_piston", "piston_head", "dropper", "hopper", "redstone_wire", "repeater", "comparator", "observer"])[part]] = bricks
    # The great doors, whole: three square, in the prison's own smooth stone.
    for g in ("gate_1", "gate_2", "gate_3"):
        x0, x1, y0, y1, z0, z1 = spots[g][:6]
        box(x0, x1, y0, y1, z0, z1, B("smooth_stone"))
    src[:crop_low] = 0
    src[crop_low][:] = B("bedrock")
else:
    # Water where the map was cut out of the sea, ground under the thin edges.
    pass
part_low = max(0, low_y)
a0 = part_low - low_y
if which == "prison":
    # The prison goes deeper than the ground round it: its own tiles start lower.
    deep = np.zeros((TOP - crop_low, MZ, MX), np.uint16)
    deep[:] = src[crop_low:TOP]
    full = np.zeros((TOP - crop_low, D, W), np.uint16)
    full[low_y - crop_low:] = world
    full[:, PZ:PZ + MZ, PX:PX + MX] = deep
    world, low_y = full, crop_low
else:
    inside = world[:, PZ:PZ + MZ, PX:PX + MX]
    inside[0 - low_y:TOP - low_y] = src[0:TOP]
    # The sea, and the sea floor, under every column the cut left hollow.
    hollow = ~(src[:3] != 0).any(0)
    for y in range(low_y, 0):
        row = inside[y - low_y]
        row[:] = np.where(hollow, np.where(y <= -5, sand if y > -8 else stone, water), stone)
    for y in range(0, 1):
        row = inside[y - low_y]
del src
opaque = np.array([s.split("[")[0] in opaque_names for s in states])
layers = world.shape[0]
changed = 0
under = np.ones((D, W), bool)
here = opaque[world[0]]
for i in range(layers):
    above = opaque[world[i + 1]] if i + 1 < layers else np.zeros((D, W), bool)
    hid = under & above
    hid[1:] &= here[:-1]; hid[:-1] &= here[1:]; hid[:, 1:] &= here[:, :-1]; hid[:, :-1] &= here[:, 1:]
    row = world[i]
    changed += int((hid & (row != stone)).sum())
    row[hid & here] = stone
    under, here = here, above
print("hidden to stone", changed)
used = np.zeros(len(states), np.int64)
for row in world:
    used += np.bincount(row.ravel(), minlength=len(states))
used = used > 0
used[0] = True
remap = (np.cumsum(used) - 1).astype(np.uint16)
states = [s for s, u in zip(states, used) if u]
for i in range(layers):
    world[i] = remap[world[i]]
print("states", len(states))
# The far view's own copy of the ground (tools/maps/far.py).
if preview:
    np.save(preview, world)
    pickle.dump((states, low_y), open(preview + ".pkl", "wb"))
extra = []
for t in tiles:
    if t.get("id", "").endswith("banner") and t.get("patterns"):
        q = ",".join('{pattern:"%s",color:"%s"}' % (k["pattern"], k["color"]) for k in t["patterns"])
        if which == "council" or t["y"] > 100:
            extra.append((t["x"] + PX, t["y"], t["z"] + PZ, '{id:"minecraft:banner",patterns:[%s]}' % q))
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
    def put_file(name, data):
        info = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0)); info.compress_type = zipfile.ZIP_DEFLATED
        z.writestr(info, data, compresslevel=9)
    put_file("palette.txt", "\n".join(states))
    put_file("be.txt", "\n".join("%d %d %d %s" % e for e in extra))
    for tz in range(0, D, TILE):
        for tx in range(0, W, TILE):
            t = world[:, tz:tz + TILE, tx:tx + TILE]
            rows = np.nonzero(t.reshape(layers, -1).any(1))[0]
            first, last = int(rows[0]), int(rows[-1])
            t = t[first:last + 1]
            put_file(f"t/{tx // TILE}_{tz // TILE}", struct.pack(">HH", first, t.shape[0]) + (t & 255).astype(np.uint8).tobytes() + (t >> 8).astype(np.uint8).tobytes())
print("size MB", os.path.getsize(out) / 1e6, "extras", len(extra), "lowest layer", low_y)
for k, v in spots.items():
    print(k, v)
