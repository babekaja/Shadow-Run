"""GLB I/O and pose evaluation for the offline character tools."""

import json
import struct
from pathlib import Path

import numpy as np


COMPONENTS = {5120: 'i1', 5121: 'u1', 5122: '<i2', 5123: '<u2', 5125: '<u4', 5126: '<f4'}
WIDTHS = {'SCALAR': 1, 'VEC2': 2, 'VEC3': 3, 'VEC4': 4, 'MAT4': 16}


class Glb:
    def __init__(self, spec, binary):
        self.spec = spec
        self.binary = bytearray(binary)

    @classmethod
    def read(cls, path):
        contents = Path(path).read_bytes()
        magic, version, size, json_size, tag = struct.unpack_from('<4sIII4s', contents)
        if (magic, version, size, tag) != (b'glTF', 2, len(contents), b'JSON'):
            raise ValueError(f'Invalid GLB header in {path}')
        end = 20 + json_size
        spec = json.loads(contents[20:end])
        if len(contents) == end:
            return cls(spec, b'')
        binary_size, binary_tag = struct.unpack_from('<I4s', contents, end)
        if binary_tag != b'BIN\0' or end + 8 + binary_size != len(contents):
            raise ValueError(f'Invalid GLB buffer in {path}')
        return cls(spec, contents[end + 8:])

    def values(self, index):
        accessor = self.spec['accessors'][index]
        dtype = np.dtype(COMPONENTS[accessor['componentType']])
        rows = accessor['count']
        width = WIDTHS[accessor['type']]

        def read_view(index, offset, rows, width, dtype):
            view = self.spec['bufferViews'][index]
            stride = view.get('byteStride', width * dtype.itemsize)
            return np.ndarray((rows, width), dtype=dtype, buffer=self.binary,
                              offset=view.get('byteOffset', 0) + offset,
                              strides=(stride, dtype.itemsize))

        if 'bufferView' in accessor:
            values = read_view(accessor['bufferView'], accessor.get('byteOffset', 0), rows, width, dtype).copy()
        else:
            values = np.zeros((rows, width), dtype=dtype)
        if 'sparse' in accessor:
            sparse = accessor['sparse']
            indices = sparse['indices']
            replacement = sparse['values']
            index_dtype = np.dtype(COMPONENTS[indices['componentType']])
            locations = read_view(indices['bufferView'], indices.get('byteOffset', 0), sparse['count'], 1, index_dtype)
            values[locations[:, 0]] = read_view(replacement['bufferView'], replacement.get('byteOffset', 0),
                                                sparse['count'], width, dtype)
        if accessor.get('normalized'):
            limit = np.iinfo(dtype).max
            return np.maximum(values.astype(np.float64) / limit, -1)
        return values

    def append(self, values, kind):
        data = np.asarray(values, dtype='<f4').reshape(-1, WIDTHS[kind])
        self.binary.extend(b'\0' * (-len(self.binary) % 4))
        views = self.spec.setdefault('bufferViews', [])
        views.append({'buffer': 0, 'byteOffset': len(self.binary), 'byteLength': data.nbytes})
        self.binary.extend(data.tobytes())
        accessor = {'bufferView': len(views) - 1, 'componentType': 5126, 'count': len(data), 'type': kind}
        if kind == 'SCALAR':
            accessor.update(min=[float(data.min())], max=[float(data.max())])
        accessors = self.spec.setdefault('accessors', [])
        accessors.append(accessor)
        return len(accessors) - 1

    def write(self, path):
        self.spec['buffers'][0]['byteLength'] = len(self.binary)
        meta = json.dumps(self.spec, separators=(',', ':'), ensure_ascii=False, allow_nan=False).encode()
        meta += b' ' * (-len(meta) % 4)
        binary = self.binary + b'\0' * (-len(self.binary) % 4)
        header = struct.pack('<4sIII4s', b'glTF', 2, 28 + len(meta) + len(binary), len(meta), b'JSON')
        Path(path).write_bytes(header + meta + struct.pack('<I4s', len(binary), b'BIN\0') + binary)


def normalize(value):
    return value / max(float(np.linalg.norm(value)), 1e-12)


def rotation_matrix(quaternion):
    x, y, z, w = normalize(np.asarray(quaternion))
    return np.array([
        [1 - 2 * (y*y + z*z), 2 * (x*y - z*w), 2 * (x*z + y*w)],
        [2 * (x*y + z*w), 1 - 2 * (x*x + z*z), 2 * (y*z - x*w)],
        [2 * (x*z - y*w), 2 * (y*z + x*w), 1 - 2 * (x*x + y*y)],
    ])


def rotation_part(matrix):
    u, _, vt = np.linalg.svd(matrix[:3, :3])
    u[:, 2] *= np.linalg.det(u @ vt)
    return u @ vt


def quaternion(matrix):
    m = matrix[:3, :3]
    scores = [1 + m[0, 0] - m[1, 1] - m[2, 2], 1 - m[0, 0] + m[1, 1] - m[2, 2],
              1 - m[0, 0] - m[1, 1] + m[2, 2], 1 + np.trace(m)]
    index = int(np.argmax(scores))
    result = np.zeros(4)
    result[index] = np.sqrt(max(0, scores[index])) / 2
    x, y, z, w = range(4)
    if index == w:
        result[[x, y, z]] = [m[2, 1] - m[1, 2], m[0, 2] - m[2, 0], m[1, 0] - m[0, 1]]
    elif index == x:
        result[[y, z, w]] = [m[1, 0] + m[0, 1], m[2, 0] + m[0, 2], m[2, 1] - m[1, 2]]
    elif index == y:
        result[[x, z, w]] = [m[1, 0] + m[0, 1], m[2, 1] + m[1, 2], m[0, 2] - m[2, 0]]
    else:
        result[[x, y, w]] = [m[2, 0] + m[0, 2], m[2, 1] + m[1, 2], m[1, 0] - m[0, 1]]
    other = np.arange(4) != index
    result[other] /= 4 * result[index]
    return normalize(result)


def transform(translation, rotation, scale):
    matrix = np.eye(4)
    matrix[:3, :3] = rotation_matrix(rotation) * scale
    matrix[:3, 3] = translation
    return matrix


class Rig:
    def __init__(self, model):
        self.nodes = model.spec.get('nodes', [])
        self.parent = {child: i for i, node in enumerate(self.nodes) for child in node.get('children', [])}
        self.local = [np.asarray(n['matrix']).reshape(4, 4, order='F') if 'matrix' in n else
                      transform(n.get('translation', (0, 0, 0)), n.get('rotation', (0, 0, 0, 1)),
                                n.get('scale', (1, 1, 1))) for n in self.nodes]
        self.order = []
        visited = set()

        def visit(i):
            if i in visited:
                return
            if i in self.parent:
                visit(self.parent[i])
            visited.add(i)
            self.order.append(i)

        for i in range(len(self.nodes)):
            visit(i)
        self.world = self.world_matrices(self.local)
        self.names = {node['name']: i for i, node in enumerate(self.nodes) if 'name' in node}

    def world_matrices(self, local):
        world = [None] * len(local)
        for i in self.order:
            world[i] = world[self.parent[i]] @ local[i] if i in self.parent else local[i]
        return world
