#!/usr/bin/env python3
"""AI 3D's depth model (docs/AI-3D.md): checks one against the official weights, and makes the half precision one we ship.

    pip install numpy ai-edge-litert==2.3.0
    python tools/ai3d-model.py compare dav2s_224x126_fp32.tflite model.safetensors
    python tools/ai3d-model.py half dav2s_224x126_fp32.tflite app/src/ai3d/assets/ai3d/dav2s_224x126_fp16.tflite

model.safetensors is huggingface.co/depth-anything/Depth-Anything-V2-Small-hf (Apache 2.0).
"""
import hashlib
import itertools
import json
import struct
import sys

import numpy as np
from ai_edge_litert import schema_py_generated as schema

# The file `half` makes from the fork's model; a release takes this one only.
HALF_SHA256 = "4ac66ef67f48098cac87592ce8bb9accc89f7d3b45925e97bf5442a8932e8032"


def read(path):
    with open(path, "rb") as f:
        return f.read()


def weights(path):
    """The model's constants of 32 numbers or more, as (name, array)."""
    m = schema.ModelT.InitFromObj(schema.Model.GetRootAsModel(read(path), 0))
    out = []
    for t in m.subgraphs[0].tensors:
        data = m.buffers[t.buffer].data
        if t.type == schema.TensorType.FLOAT32 and data is not None and len(data) >= 128:
            out.append((t.name.decode(), np.frombuffer(np.asarray(data, np.uint8).tobytes(), "<f4").reshape(t.shape)))
    return out


def official(path):
    raw = read(path)
    n = struct.unpack("<Q", raw[:8])[0]
    out = {}
    for name, v in json.loads(raw[8:8 + n]).items():
        if name == "__metadata__":
            continue
        a, b = v["data_offsets"]
        out[name] = np.frombuffer(raw[8 + n + a:8 + n + b], {"F32": "<f4", "F16": "<f2"}[v["dtype"]]).reshape(v["shape"])
    return out


def cubic(size_in, size_out, scale):
    """PyTorch's bicubic resize along one side, as a matrix."""
    a, m = -0.75, np.zeros((size_out, size_in))
    for i in range(size_out):
        c = (i + 0.5) / scale - 0.5
        for j in range(int(np.floor(c)) - 1, int(np.floor(c)) + 3):
            d = abs(c - j)
            w = (a + 2) * d**3 - (a + 3) * d * d + 1 if d <= 1 else a * d**3 - 5 * a * d * d + 8 * a * d - 4 * a
            m[i, min(max(j, 0), size_in - 1)] += w
    return m


def compare(model, safetensors):
    theirs = official(safetensors)
    ours = weights(model)
    print("model SHA-256   ", hashlib.sha256(read(model)).hexdigest())
    print("official SHA-256", hashlib.sha256(read(safetensors)).hexdigest())
    used = set()

    def find(x):
        for name, o in theirs.items():
            if o.size == x.size:
                for p in itertools.permutations(range(o.ndim)):
                    if np.array_equal(o.transpose(p).ravel(), x.ravel()):
                        used.add(name)
                        return True
        return False

    left = []
    for name, x in ours:
        # A layer's query, key and value weights are joined into one block in the converted model.
        parts = np.split(x, 3, 1) if x.ndim == 2 and x.shape[1] == 3 * x.shape[0] else [x]
        if not all([find(p) for p in parts]):
            left.append((name, x))
    print(f"{len(ours)} blocks of weights, {len(ours) - len(left)} identical to the official ones")
    for name, x in left:
        near = [(float(np.abs(np.sort(o.ravel()) - np.sort(x.ravel())).max()), k) for k, o in theirs.items() if o.size == x.size]
        print("  differs:", name, x.shape, "from", float(x.min()), "to", float(x.max()), "nearest official", min(near) if near else None)
        position = next((o for k, o in theirs.items() if k.endswith("position_embeddings")), None)
        if x.shape == (1, 145, 384) and position is not None:
            # The place of each patch, resized from the official 37 x 37 to this model's 9 x 16.
            p, grid = position[0].astype("f8"), position[0][1:].reshape(37, 37, 384).astype("f8")
            y = np.einsum("ai,bj,ijc->abc", cubic(37, 9, 9 / 37), cubic(37, 16, 16 / 37), grid).reshape(144, 384)
            print("    against the official positions resized: first", float(np.abs(p[0] - x[0][0]).max()), "rest", float(np.abs(y - x[0][1:]).max()), "typical size", float(np.abs(y).mean()))
    print("official weights not found in the model:", [(k, list(o.shape)) for k, o in theirs.items() if k not in used])


def half(source, target):
    """The same model with its large weights kept as 16 bit numbers; LiteRT turns them back to 32 bit as it loads them."""
    import flatbuffers

    m = schema.ModelT.InitFromObj(schema.Model.GetRootAsModel(read(source), 0))
    g = m.subgraphs[0]
    code = schema.OperatorCodeT()
    code.builtinCode = code.deprecatedBuiltinCode = schema.BuiltinOperator.DEQUANTIZE
    code.version = 3
    m.operatorCodes.append(code)
    first = []
    for i, t in enumerate(list(g.tensors)):
        b = m.buffers[t.buffer]
        if t.type != schema.TensorType.FLOAT32 or b.data is None or len(b.data) < 8192:
            continue
        small = np.frombuffer(np.asarray(b.data, np.uint8).tobytes(), "<f4").astype("<f2")
        if not np.isfinite(small).all():
            sys.exit(f"{t.name}: too large for 16 bits")
        data = schema.BufferT()
        data.data = np.frombuffer(small.tobytes(), np.uint8)
        m.buffers.append(data)
        s = schema.TensorT()
        s.shape, s.type, s.buffer, s.name = t.shape, schema.TensorType.FLOAT16, len(m.buffers) - 1, t.name.decode() + "_f16"
        g.tensors.append(s)
        b.data, t.buffer = None, 0
        op = schema.OperatorT()
        op.opcodeIndex = len(m.operatorCodes) - 1
        op.inputs, op.outputs = np.array([len(g.tensors) - 1], np.int32), np.array([i], np.int32)
        first.append(op)
    g.operators = first + g.operators
    f = flatbuffers.Builder(1 << 26)
    f.Finish(m.Pack(f), b"TFL3")
    out = bytes(f.Output())
    with open(target, "wb") as o:
        o.write(out)
    sha = hashlib.sha256(out).hexdigest()
    print(f"{len(first)} blocks halved, {len(out)} bytes, SHA-256 {sha}")
    if sha != HALF_SHA256:
        sys.exit(f"Not the file a release takes ({HALF_SHA256}).")


if len(sys.argv) == 4 and sys.argv[1] in ("compare", "half"):
    {"compare": compare, "half": half}[sys.argv[1]](*sys.argv[2:])
else:
    sys.exit(__doc__)
