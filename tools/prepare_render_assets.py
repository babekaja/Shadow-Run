"""Build Shadow Run's PBR materials from a forest scan and seeded procedural surfaces.

Requires NumPy and FFmpeg. Pass the original shadow asset directory as --source.
The generated GLBs are self-contained and need no build-time tooling.
"""

import argparse
import subprocess
from pathlib import Path

import numpy as np

from character_gltf import Glb


def encode(pixels, codec='mjpeg'):
    pixels = np.ascontiguousarray(pixels.clip(0, 255), dtype=np.uint8)
    height, width = pixels.shape[:2]
    options = ['-pix_fmt', 'yuvj444p', '-q:v', '4'] if codec == 'mjpeg' else []
    return subprocess.run(
        ['ffmpeg', '-v', 'error', '-f', 'rawvideo', '-pixel_format', 'rgb24', '-video_size',
         f'{width}x{height}', '-i', 'pipe:0', '-frames:v', '1', '-c:v', codec, *options,
         '-threads', '1', '-f', 'image2pipe', 'pipe:1'],
        input=pixels.tobytes(), capture_output=True, check=True,
    ).stdout


def noise(rng, size, rows, cols=None):
    """Periodic interpolated value noise."""
    cols = cols or rows
    seeds = rng.random((rows, cols), dtype=np.float32)
    x = np.arange(size, dtype=np.float32) * (cols / size)
    y = np.arange(size, dtype=np.float32) * (rows / size)
    ix, iy = x.astype(int), y.astype(int)
    fx, fy = x - ix, y - iy
    sx, sy = fx**2 * (3 - 2*fx), fy**2 * (3 - 2*fy)
    left = seeds[iy[:, None], ix]
    right = seeds[iy[:, None], (ix + 1) % cols]
    below = seeds[((iy + 1) % rows)[:, None], ix]
    diagonal = seeds[((iy + 1) % rows)[:, None], (ix + 1) % cols]
    return ((left*(1-sx) + right*sx)*(1-sy[:, None]) +
            (below*(1-sx) + diagonal*sx)*sy[:, None]).astype('f4')


def rgb(color, variation):
    return np.asarray(color, dtype='f4') + variation[:, :, None]


def color_mix(a, b, mask):
    mask = mask[:, :, None]
    return a*(1-mask) + b*mask


def forest(rng, size, macro, grain):
    dirt = rgb((68, 57, 39), 23*(macro-.5) + 29*(grain-.5))
    moss = rgb((54, 63, 33), 33*(macro-.5) + 22*(grain-.5))
    color = color_mix(dirt, moss, np.clip(2.3*macro-.65, 0, 1))
    height = .3*grain + .1*macro
    palette = [(131, 99, 53), (111, 78, 42), (151, 111, 63), (94, 70, 42), (74, 78, 43)]
    # Small overlaps, a lifted edge and a central vein give leaf litter its local relief.
    for _ in range(8200):
        cx, cy = rng.integers(size, size=2)
        if rng.random() < .82 * (1-macro[cy, cx]):
            continue
        extent = max(2, int(size*rng.uniform(.002, .015)))
        coords = np.arange(-extent, extent+1, dtype='f4')
        angle = rng.uniform(0, 2*np.pi)
        along = (coords[None, :]*np.cos(angle) + coords[:, None]*np.sin(angle))/extent
        across = (coords[:, None]*np.cos(angle) - coords[None, :]*np.sin(angle))/extent
        width = rng.uniform(.15, .6)
        edge = (1-np.abs(along)) * width - np.abs(across)
        shape = np.clip(edge*14, 0, 1)
        vein = np.maximum(0, 1-np.abs(across)*22)
        ix = (cx + coords.astype(int)) % size
        iy = (cy + coords.astype(int)) % size
        area = np.ix_(iy, ix)
        leaf = rgb(palette[rng.integers(len(palette))], 16*along - 13*vein + 18*(grain[area]-.5))
        color[area] = color_mix(color[area], leaf, shape)
        height[area] += shape*(.19 + .08*along - .035*vein)
    return color, height, .80 - .18*macro


def stone(rng, size, macro, grain, blocks=True):
    x, y = np.meshgrid(np.arange(size, dtype='f4')/size, np.arange(size, dtype='f4')/size)
    if blocks:
        y = y*5 + .18*(macro-.5)
        x = x*7 + (np.floor(y) % 2)*.5 + .2*(macro-.5)
        edge = np.minimum(abs((x % 1)-.5), .5)
        edge = np.maximum(edge, abs((y % 1)-.5))
        body = np.clip((.489-edge)*17, 0, 1)
    else:
        body = np.clip((noise(rng, size, 55)-.28)*3.3, 0, 1)
    detail = 50*(macro-.5) + 38*(grain-.5)
    surface = rgb((103, 104, 89) if blocks else (94, 89, 77), detail)
    moss = rgb((66, 76, 45), detail)
    surface = color_mix(surface, moss, np.clip(3*macro-1.6, 0, .85))
    color = color_mix(rgb((51, 50, 43), detail*.4), surface, body)
    return color, .5*body + .22*grain, .72 + .2*(1-body)


def asphalt(rng, size, macro, grain, marked):
    aggregate = noise(rng, size, 280)
    height = .25*aggregate + .28*grain
    color = rgb((60, 64, 63), 23*(macro-.5) + 35*(aggregate-.5) + 21*(grain-.5))
    roughness = .83 - .27 * np.clip((macro-.36)*2.8, 0, 1)
    if marked:
        u = np.arange(size, dtype='f4')[None, :]/size
        v = np.arange(size, dtype='f4')[:, None]/size
        dashed = ((v*4 + .2) % 1) < .42
        wear = np.clip((grain + .4*macro - .24)*2.8, 0, 1)
        lane = (np.minimum(abs(u-1/3), abs(u-2/3)) < .006) & dashed
        edge = (np.minimum(u, 1-u) < .016) & (np.minimum(u, 1-u) > .006)
        color = color_mix(color, rgb((208, 201, 169), 16*(grain-.5)), lane*wear*.86)
        color = color_mix(color, rgb((178, 141, 73), 15*(grain-.5)), edge*wear*.83)
    return color, height, roughness


def bark(rng, size, macro, grain):
    furrows = noise(rng, size, 11, 124)
    cracks = np.clip((furrows - .30)*3.3, 0, 1)
    color = rgb((77, 60, 45), 40*(cracks-.5) + 34*(macro-.5) + 31*(grain-.5))
    return color, .48*cracks + .23*grain, .83 + .13*(1-cracks)


def make_surfaces(scan_path):
    surfaces = {}
    for name, seed, size, function in [
        ('forest', 28, 2048, forest), ('road', 55, 2048, lambda *a: asphalt(*a, marked=True)),
        ('city', 61, 1024, lambda *a: asphalt(*a, marked=False)),
        ('stone', 14, 1024, stone), ('gravel', 14, 1024, lambda *a: stone(*a, blocks=False)),
        ('bark', 39, 1024, bark),
    ]:
        rng = np.random.default_rng(seed)
        macro = .66*noise(rng, size, 6) + .34*noise(rng, size, 27)
        grain = .60*noise(rng, size, 156) + .40*rng.random((size, size), dtype=np.float32)
        color, height, roughness = function(rng, size, macro, grain)
        if name == 'forest':
            scan = subprocess.run(
                ['ffmpeg', '-v', 'error', '-i', str(scan_path), '-vf', f'scale={size}:{size}',
                 '-frames:v', '1', '-pix_fmt', 'rgb24', '-threads', '1', '-f', 'rawvideo', 'pipe:1'],
                capture_output=True, check=True,
            ).stdout
            scan = np.frombuffer(scan, dtype=np.uint8).reshape(size, size, 3).astype('f4')
            color = .28*color + .72*scan*np.array([.87, .88, .77], dtype='f4')
            height = .75*height + .25*(scan.mean(axis=2)/255)
        surfaces[name] = color, height, roughness
    return surfaces


def texture(model, pixels):
    data = encode(pixels)
    spec = model.spec
    spec.setdefault('images', [])
    spec.setdefault('textures', [])
    if 'samplers' not in spec:
        spec['samplers'] = []
    sampler = {'minFilter': 9987, 'magFilter': 9729, 'wrapS': 10497, 'wrapT': 10497}
    if sampler not in spec['samplers']:
        spec['samplers'].append(sampler)
    if len(model.binary) % 4:
        model.binary.extend(b'\0' * (-len(model.binary) % 4))
    view = len(spec['bufferViews'])
    spec['bufferViews'].append({'buffer': 0, 'byteOffset': len(model.binary), 'byteLength': len(data)})
    model.binary.extend(data)
    spec['images'].append({'bufferView': view, 'mimeType': 'image/jpeg'})
    spec['textures'].append({'sampler': spec['samplers'].index(sampler), 'source': len(spec['images'])-1})
    return {'index': len(spec['textures'])-1}


def material(model, index, surface, resolution, normal_strength=.8):
    color, height, roughness = surface
    step = len(height)//resolution
    color, height, roughness = color[::step, ::step], height[::step, ::step], roughness[::step, ::step]
    dx = (np.roll(height, 1, axis=1) - np.roll(height, -1, axis=1))*1.7
    dy = (np.roll(height, -1, axis=0) - np.roll(height, 1, axis=0))*1.7
    normals = np.stack((dx, dy, np.ones_like(dx)), axis=-1)
    normals /= np.linalg.norm(normals, axis=-1, keepdims=True)
    normal_map = texture(model, (normals*.5 + .5)*255)
    normal_map['scale'] = normal_strength
    packed = np.stack((np.clip(.65 + .32*height, 0, 1), roughness, np.zeros_like(height)), axis=-1)
    orm = texture(model, packed[::2, ::2]*255)
    name = model.spec['materials'][index].get('name', 'Ground')
    model.spec['materials'][index] = {
        'name': name,
        'pbrMetallicRoughness': {
            'baseColorTexture': texture(model, color),
            'metallicRoughnessTexture': orm, 'metallicFactor': 0, 'roughnessFactor': 1,
        },
        'normalTexture': normal_map, 'occlusionTexture': {**orm, 'strength': .55},
    }


def project(model, primitive, mode):
    attrs = primitive['attributes']
    points = model.values(attrs['POSITION'])
    x, y, z = points.T
    if mode == 'road':
        uv = np.column_stack((x/6 + .5, z/10))
    elif mode == 'ground':
        uv = np.column_stack((x/3, z/2.5))
    elif mode == 'bark':
        uv = np.column_stack((np.arctan2(z, x)/np.pi + .5, -y*.6))
        attrs.pop('COLOR_0', None)
    else:
        normals = np.abs(model.values(attrs['NORMAL']))
        side = normals.argmax(axis=1)
        u = np.where(side == 0, z, x)
        v = np.where(side == 1, z, -y)
        uv = np.column_stack((u, v))/1.65
    attrs['TEXCOORD_0'] = model.append(uv, 'VEC2')
    attrs.pop('TANGENT', None)  # gltfio rebuilds tangents from the new mapping.


def add_rocks(surfaces, out):
    model = Glb({'asset': {'version': '2.0'}, 'scene': 0, 'scenes': [{'nodes': [0]}],
                 'nodes': [{'mesh': 0}], 'meshes': [], 'materials': [{}, {
                     'name': 'Fern', 'doubleSided': True,
                     'pbrMetallicRoughness': {'baseColorFactor': [.08, .16, .047, 1], 'metallicFactor': 0,
                                              'roughnessFactor': .82}}],
                 'buffers': [{}], 'bufferViews': []}, b'')
    rock_mesh, plant_mesh = [], []
    rng = np.random.default_rng(930)
    for _ in range(17):
        center = np.array([rng.uniform(-1.2, 1.2), -.02, rng.uniform(-.85, .85)])
        radius = rng.uniform(.06, .39)
        rings = []
        for level, width in [(-.05, .86), (.40, 1), (.94, .45)]:
            ring = []
            for corner in range(8):
                angle = corner*np.pi/4
                ring.append(center + radius*np.array([np.sin(angle)*width*rng.uniform(.8, 1.2),
                    level*rng.uniform(.86, 1.15), np.cos(angle)*width*rng.uniform(.8, 1.15)]))
            rings.append(ring)
        for lower, upper in zip(rings, rings[1:]):
            for i in range(8):
                j = (i + 1) % 8
                rock_mesh.extend((lower[i], lower[j], upper[i], lower[j], upper[j], upper[i]))
        top = np.mean(rings[-1], axis=0)
        for i in range(8):
            rock_mesh.extend((top, rings[-1][i], rings[-1][(i+1) % 8]))
    for _ in range(7):
        origin = np.array([rng.uniform(-1.05, 1.05), .03, rng.uniform(-.7, .7)])
        for frond in range(5):
            angle = frond*2*np.pi/5 + rng.uniform(-.3, .3)
            direction = np.array([np.cos(angle), 0, np.sin(angle)])
            sideways = np.array([-direction[2], 0, direction[0]])
            length = rng.uniform(.24, .58)
            def stem(t):
                return origin + length*(direction*t + [0, np.sin(t*1.9)*.64, 0])
            for t in np.linspace(.22, .92, 8):
                width = length*.25*np.sin(t*np.pi)**.78
                for sign in (-1, 1):
                    plant_mesh.extend((stem(t-.06), stem(t+.05),
                                       stem(t+.14) + sideways*width*sign))
    for index, points in enumerate((rock_mesh, plant_mesh)):
        vertices = np.asarray(points, dtype='f4').reshape(-1, 3)
        triangles = vertices.reshape(-1, 3, 3)
        normals = np.cross(triangles[:, 1]-triangles[:, 0], triangles[:, 2]-triangles[:, 0])
        normals /= np.linalg.norm(normals, axis=1, keepdims=True)
        position = model.append(vertices, 'VEC3')
        model.spec['accessors'][position].update(min=vertices.min(0).tolist(), max=vertices.max(0).tolist())
        primitive = {'material': index, 'attributes': {'POSITION': position,
            'NORMAL': model.append(np.repeat(normals, 3, axis=0), 'VEC3')}}
        if index == 0:
            project(model, primitive, 'stone')
        if not model.spec['meshes']:
            model.spec['meshes'].append({'primitives': []})
        model.spec['meshes'][0]['primitives'].append(primitive)
    material(model, 0, surfaces['gravel'], 512)
    model.write(out/'tracks/scatter-rocks.glb')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    source, out = args.source, args.output
    for folder in ('tracks', 'menu'):
        (out/folder).mkdir(parents=True, exist_ok=True)
    scan = Path(__file__).resolve().parents[1]/'art/render-sources/forest-floor-albedo.jpg'
    surfaces = make_surfaces(scan)

    def apply(original, destination, changes):
        model = Glb.read(source/original)
        for index, surface, projection, resolution in changes:
            for mesh in model.spec['meshes']:
                for primitive in mesh['primitives']:
                    if primitive.get('material') == index:
                        project(model, primitive, projection)
            material(model, index, surfaces[surface], resolution)
        model.write(out/destination)

    for name, surface in [('ground', 'forest'), ('ground-city', 'city'), ('ground-rail', 'gravel')]:
        apply('tracks/ground.glb', f'tracks/{name}.glb', [(7, surface, 'ground', 1024 if surface == 'forest' else 512)])
    for kind in ('straight', 'ramp', 'gap', 'tunnel'):
        road = f'tracks/runner-track-{kind}.glb'
        curb = 3 if kind == 'tunnel' else 2
        changes = [(0, 'road', 'road', 2048 if kind == 'straight' else 1024),
                   (1, 'stone', 'stone', 512), (curb, 'stone', 'stone', 512)]
        if kind == 'tunnel':
            changes.append((2, 'stone', 'stone', 512))
        apply(road, road, changes)
    for name in ('tracks/runner-start-arch.glb', 'tracks/pillar.glb', 'tracks/ruin.glb', 'menu/character-podium.glb'):
        apply(name, name, [(0, 'stone', 'stone', 512)])
    for name in ('tracks/tree_a.glb', 'tracks/tree_b.glb', 'menu/forest-pine.glb'):
        apply(name, name, [(0, 'bark', 'bark', 512)])
    add_rocks(surfaces, out)


if __name__ == '__main__':
    main()
