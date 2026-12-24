"""The far view: each map's ground as coarse coloured columns, drawn beyond the render distance.

far.py <world.npy> <states+low.pkl> <map colours: client.jar> <fine box or -> <seed> <kind> <out>
Layers, coarse last: u16 cell, u16 w, u16 d, i16 x0, i16 z0, then w*d of (i16 top, rgb565 top, rgb565 side)."""
import io, json, pickle, re, struct, sys, zipfile
import numpy as np
from PIL import Image
import land

path, meta, jar, fine, seed, kind, out = sys.argv[1:8]
states, low = pickle.load(open(meta, "rb"))
world = np.load(path, mmap_mode="r")
Y, D, W = world.shape
z = zipfile.ZipFile(jar)
TINT = {"grass": (0.47, 0.66, 0.31), "leaf": (0.36, 0.55, 0.22), "water": (0.22, 0.42, 0.85)}


def model(name):
    try:
        j = json.loads(z.read("assets/minecraft/models/" + name.replace("minecraft:", "") + ".json"))
    except KeyError:
        return {}
    t = model(j["parent"]) if "parent" in j else {}
    t.update(j.get("textures", {}))
    return t


def colour(name):
    try:
        bs = json.loads(z.read(f"assets/minecraft/blockstates/{name}.json"))
        v = list(bs["variants"].values())[0] if "variants" in bs else bs["multipart"][0]["apply"]
        v = v[0] if isinstance(v, list) else v
        t = model(v["model"])
    except (KeyError, IndexError):
        t = {}

    def pick(*keys):
        for k in list(keys) + list(t):
            x = t.get(k)
            for _ in range(9):
                if isinstance(x, dict):
                    x = x.get("sprite") or list(x.values())[0]
                if x is None or not x.startswith("#"):
                    break
                x = t.get(x[1:])
            if x and not x.startswith("#"):
                return x.replace("minecraft:", "")
        return "block/" + name

    def mean(tex):
        try:
            a = np.array(Image.open(io.BytesIO(z.read(f"assets/minecraft/textures/{tex}.png"))).convert("RGBA")).reshape(-1, 4).astype(float)
        except KeyError:
            return np.array([125.0, 125, 125])
        a = a[a[:, 3] > 100]
        return a[:, :3].mean(0) if len(a) else np.array([125.0] * 3)

    top, side = mean(pick("top", "up", "all", "end")), mean(pick("side", "all", "north", "wall", "texture"))
    if name == "grass_block":
        top = top * TINT["grass"]
    if re.search("leaves|vine|short_grass|fern", name) and not re.search("azalea|cherry", name):
        top, side = top * TINT["leaf"] * 1.1, side * TINT["leaf"]
    if name == "water":
        top = side = np.array([63.0, 97, 190])
    return top, side


table = {}
tops, sides = np.zeros((len(states), 3)), np.zeros((len(states), 3))
solid = np.zeros(len(states), bool)
for i, s in enumerate(states):
    n = s.split("[")[0]
    if n not in table:
        table[n] = colour(n)
    tops[i], sides[i] = table[n]
    solid[i] = n != "air" and not re.search("torch|lantern|rod|chain|banner|sign|button|rail|carpet|grass$|flower|bush|pot|lever|_pane|iron_bars|tripwire|tulip|poppy|daisy|cobweb|candle|fern|dandelion|cornflower|allium|orchid|bluet", n)


def pack565(c):
    c = np.clip(c, 0, 255).astype(np.uint16)
    return (c[..., 0] >> 3) << 11 | (c[..., 1] >> 2) << 5 | c[..., 2] >> 3


def cells(cell, x0, z0, x1, z1):
    """Tops by the 80th percentile, colours by the mean, over a box of the map."""
    w, d = (x1 - x0) // cell, (z1 - z0) // cell
    top, a, b = np.zeros((d, w), np.int16), np.zeros((d, w, 3)), np.zeros((d, w, 3))
    for r in range(d):
        strip = np.array(world[:, z0 + r * cell:z0 + (r + 1) * cell, x0:x0 + w * cell])
        on = solid[strip]
        h = Y - 1 - np.argmax(on[::-1], 0)
        h[~on.any(0)] = 0
        ids = np.take_along_axis(strip, h[None], 0)[0]
        lower = np.take_along_axis(strip, np.maximum(h - 3, 0)[None], 0)[0]
        hh = h.reshape(cell, w, cell).transpose(1, 0, 2).reshape(w, -1)
        top[r] = np.percentile(hh, 72, axis=1).round() + low + 1
        a[r] = tops[ids].reshape(cell, w, cell, 3).mean((0, 2))
        b[r] = sides[lower].reshape(cell, w, cell, 3).mean((0, 2)) * 0.8
    return top, a, b


def write(f, cell, x0, z0, top, a, b):
    d, w = top.shape
    f.write(struct.pack(">HHHhh", cell, w, d, x0, z0))
    rec = np.zeros((d, w, 3), ">u2")
    rec[..., 0] = top.astype(np.int16).view(np.uint16)
    rec[..., 1], rec[..., 2] = pack565(a), pack565(b)
    f.write(rec.tobytes())


layers = []
if fine != "-":
    x0, z0, x1, z1 = map(int, fine.split(","))
    fine_cell = 8 if kind == "city" else 4
    layers.append((fine_cell, x0, z0) + cells(fine_cell, x0, z0, x1, z1))
CW, CD = W // 32 * 32, D // 32 * 32
inner = cells(32 if W > 2000 else 16, 0, 0, CW, CD)
layers.append((32 if W > 2000 else 16, 0, 0) + inner)
# A ring of land beyond the map, out to where the haze has it.
C, RING = 64, 1536 if W < 2000 else 1024
sh = ((CD + 2 * RING) // C, (CW + 2 * RING) // C)
big_z, big_x = np.mgrid[0:sh[0], 0:sh[1]] * C - RING + C // 2
ix = np.clip(big_x // layers[-1][0], 0, inner[0].shape[1] - 1)
iz = np.clip(big_z // layers[-1][0], 0, inner[0].shape[0] - 1)
gap = np.hypot(np.maximum(np.maximum(-big_x, big_x - CW), 0), np.maximum(np.maximum(-big_z, big_z - CD), 0))
blend = land.smooth(gap / 500)
s = int(seed)
n1, n2 = land.noise(sh, 9, s), land.noise(sh, 5, s + 1)
base = inner[0][iz, ix].astype(float)
if kind == "prison":
    aim = 128 + 45 * land.smooth((n1 + 0.05) * 3) + 10 * n2
    ca = np.where((n1 > 0.08)[..., None], [168, 92, 48], [214, 202, 152])
elif kind == "council":
    aim = 30 + 150 * np.maximum(0, 1 - np.abs(n1) * 1.6) ** 2 + 18 * n2
    ca = np.where((aim > 95)[..., None], [150, 152, 156], [98, 134, 72]) * 1.0
    ca = np.where((aim > 150)[..., None], [236, 240, 246], ca)
else:
    aim = 46 + 34 * np.maximum(0, n1 + 0.1) + 8 * n2
    ca = np.zeros(sh + (3,)) + [104, 146, 70]
h = base + (aim - base) * blend
ca = inner[1][iz, ix] * (1 - blend[..., None]) + ca * blend[..., None]
layers.append((C, -RING, -RING, np.round(h).astype(np.int16), ca, ca * 0.72))
with open(out, "wb") as f:
    f.write(struct.pack(">B", len(layers)))
    for cell, x0, z0, t, a, b in layers:
        write(f, cell, x0, z0, t, a, b)
        print(kind, cell, t.shape, t.min(), t.max())
