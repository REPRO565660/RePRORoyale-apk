"""Чтение CC0-данных MakeHuman (пакет ara3d-data) и сборка сеток в Blender."""
import gzip, json, struct, numpy as np
import os
from pathlib import Path
A = Path(os.environ.get("ART_DATA", Path(__file__).resolve().parent / "data/package/assets"))
DT = {"Uint32Array": "<u4", "Uint16Array": "<u2", "Uint8Array": "u1", "Float32Array": "<f4"}

def pack(name):
    b = gzip.decompress((A / name).read_bytes())
    n = struct.unpack("<I", b[4:8])[0]
    h = json.loads(b[8:8 + n]); o = 8 + n
    arr = {a["name"]: np.frombuffer(b, DT[a["type"]], a["length"], o + a["offset"]) for a in h["arrays"]}
    return h["meta"], arr

BM, BA = pack("base.pack")
TM, TA = pack("targets.pack")

def target(name):
    s, n, q = TM["targets"][name]
    sl = slice(s, s + n)
    f = lambda k: (np.cumsum((TA[k + "hi"][sl].astype(np.int64) << 8) | TA[k + "lo"][sl]) & 65535).astype(np.uint16).astype(np.int16) * q
    return np.cumsum(TA["idx"][sl].astype(np.int64)), np.stack([f("x"), f("y"), f("z")], 1)

def body(mix):
    v = BA["positions"].reshape(-1, 3).astype(np.float64).copy()
    for name, w in mix.items():
        i, d = target(name); v[i] += d * w
    return v

def proxy(name, base):
    m, a = pack(name)
    n = m["vertexCount"]
    r = a["refs"].reshape(n, 3); w = a["weights"].reshape(n, 3); o = a["offsets"].reshape(n, 3)
    s = np.array([abs(base[p, k] - base[q, k]) / d for k, (p, q, d) in enumerate(m["scale"])])
    v = (base[r] * w[..., None]).sum(1) + o * s
    fv, fu = a["faceVerts"].reshape(-1, 4), a["faceUVs"].reshape(-1, 4)
    sizes = a["faceSizes"]
    return dict(v=v, faces=[tuple(f[:k]) for f, k in zip(fv, sizes)], fuv=[tuple(f[:k]) for f, k in zip(fu, sizes)],
                uv=a["uvs"].reshape(-1, 2), refs=r, w=w, delete=a["deleteVerts"], meta=m)
