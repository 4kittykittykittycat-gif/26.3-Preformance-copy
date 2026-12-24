"""Ground beyond a map's edge: heights and surfaces carried out from the edge and blended into noise."""
import cv2
import numpy as np


def noise(shape, cell, seed, octaves=4):
    rng, out, amp, total = np.random.default_rng(seed), np.zeros(shape, np.float32), 1.0, 0.0
    for _ in range(octaves):
        grid = rng.random((max(2, int(shape[0] / cell) + 4), max(2, int(shape[1] / cell) + 4)), np.float32)
        big = cv2.resize(grid, (int(grid.shape[1] * cell) + 1, int(grid.shape[0] * cell) + 1), interpolation=cv2.INTER_CUBIC)
        out += amp * (big[:shape[0], :shape[1]] - 0.5) * 2
        total += amp
        amp *= 0.5
        cell = max(2, cell / 2)
    return out / total


def smooth(x):
    x = np.clip(x, 0, 1)
    return x * x * (3 - 2 * x)


def extend(height, kind, kinds, box, shape, target, seed, reach=110):
    """height, kind: the map's own ground (Z, X); box: (x0, z0) of the map in the world; target(k) -> heights."""
    Z, X = shape
    x0, z0 = box
    mz, mx = height.shape
    zz, xx = np.mgrid[0:Z, 0:X].astype(np.float32)
    dx = np.maximum(np.maximum(x0 - xx, xx - (x0 + mx - 1)), 0)
    dz = np.maximum(np.maximum(z0 - zz, zz - (z0 + mz - 1)), 0)
    far = np.hypot(dx, dz)
    wander = np.minimum(far * 0.6, 60)
    cx = np.clip(xx - x0 + noise(shape, 90, seed + 1) * wander, 0, mx - 1).astype(np.int32)
    cz = np.clip(zz - z0 + noise(shape, 90, seed + 2) * wander, 0, mz - 1).astype(np.int32)
    ex = np.clip(xx - x0, 0, mx - 1).astype(np.int32)
    ez = np.clip(zz - z0, 0, mz - 1).astype(np.int32)
    soft = cv2.GaussianBlur(height.astype(np.float32), (0, 0), 9)
    raw, eased = height[ez, ex].astype(np.float32), soft[cz, cx]
    near = raw + (eased - raw) * smooth(far / 14)
    ground = kind[cz, cx]
    weights = [cv2.GaussianBlur((ground == k).astype(np.float32), (0, 0), 14) for k in range(kinds)]
    total = sum(weights) + 1e-6
    aim = sum(w * target(k, shape) for k, w in enumerate(weights)) / total
    h = near + (aim - near) * smooth(far / reach)
    kind_out = np.argmax(np.stack(weights), 0).astype(np.uint8)
    kind_out[far < 4] = kind[ez, ex][far < 4]
    return np.round(h).astype(np.int32), kind_out, far
