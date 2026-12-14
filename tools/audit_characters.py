"""Measure the hierarchy, animation channels, and skinning of Shadow Run GLBs."""

import argparse
import json
from collections import Counter
from pathlib import Path

import numpy as np

from character_gltf import Glb, Rig


def audit(path):
    glb = Glb.read(path)
    spec = glb.spec
    rig = Rig(glb)
    report = {'file': path.name, 'bytes': path.stat().st_size, 'nodes': len(rig.nodes),
              'meshes': [], 'skins': [], 'animations': [], 'warnings': []}
    warnings = report['warnings']
    for mesh in spec.get('meshes', []):
        info = {'name': mesh.get('name'), 'primitives': []}
        for primitive in mesh['primitives']:
            attributes = primitive['attributes']
            position = glb.values(attributes['POSITION'])
            count = spec['accessors'][primitive['indices']]['count'] if 'indices' in primitive else len(position)
            summary = {'vertices': len(position), 'indices': count, 'mode': primitive.get('mode', 4),
                       'bounds': [position.min(axis=0).tolist(), position.max(axis=0).tolist()]}
            weight_sets = [name for name in attributes if name.startswith('WEIGHTS_')]
            if weight_sets:
                weights = np.concatenate([glb.values(attributes[name]) for name in sorted(weight_sets)], axis=1)
                sums = weights.sum(axis=1)
                summary.update(unweighted=int(np.count_nonzero(sums < 1e-7)),
                               bad_weight_sums=int(np.count_nonzero(abs(sums - 1) > .006)),
                               peak_influences=int(np.count_nonzero(weights > 1e-7, axis=1).max()))
                if summary['unweighted'] or summary['bad_weight_sums']:
                    warnings.append(f"Weights on {mesh.get('name')}: {summary['unweighted']} unweighted vertices, "
                                    f"{summary['bad_weight_sums']} sums outside tolerance")
            info['primitives'].append(summary)
        report['meshes'].append(info)
    for index, skin in enumerate(spec.get('skins', [])):
        matrices = glb.values(skin['inverseBindMatrices']) if 'inverseBindMatrices' in skin else None
        joints = []
        skin_users = [i for i, node in enumerate(rig.nodes) if node.get('skin') == index]
        mesh_space = np.linalg.inv(rig.world[skin_users[0]]) if skin_users else np.eye(4)
        for offset, node in enumerate(skin['joints']):
            local = rig.local[node]
            bind = matrices[offset].reshape(4, 4, order='F') if matrices is not None else np.eye(4)
            if abs(np.linalg.det(bind[:3, :3])) < 1e-12:
                warnings.append(f'Singular inverse bind matrix at joint {node}')
            name = rig.nodes[node].get('name', str(node))
            joints.append({'name': name, 'parent': rig.nodes[rig.parent[node]].get('name', str(rig.parent[node]))
                           if node in rig.parent else None, 'local': local.tolist(),
                           'world': rig.world[node].tolist(), 'inverseBind': bind.tolist(),
                           'bindResidual': float(np.linalg.norm(mesh_space @ rig.world[node] @ bind - np.eye(4)))})
        report['skins'].append(joints)
    for animation in spec.get('animations', []):
        kind = Counter()
        duration = 0.
        channels = []
        name = animation.get('name', '')
        for channel in animation['channels']:
            sampler = animation['samplers'][channel['sampler']]
            times = glb.values(sampler['input'])[:, 0]
            data = glb.values(sampler['output'])
            target = channel['target']
            channel_type = target['path']
            kind[channel_type] += 1
            duration = max(duration, float(times[-1]))
            interpolation = sampler.get('interpolation', 'LINEAR')
            channel_report = {'node': rig.nodes[target['node']].get('name', target['node']),
                              'path': channel_type, 'keyframes': len(times), 'interpolation': interpolation}
            if np.any(np.diff(times) <= 0) or not np.all(np.isfinite(data)):
                warnings.append(f'{name}: invalid time or value for {channel_report["node"]}')
            if channel_type == 'rotation':
                keys = data[1::3] if interpolation == 'CUBICSPLINE' else data
                norms = np.linalg.norm(keys, axis=1)
                channel_report['maxQuaternionError'] = float(np.max(np.abs(norms - 1)))
                if len(keys) > 1:
                    dots = np.abs(np.einsum('ij,ij->i', keys[1:], keys[:-1]))
                    channel_report['maxFrameDegrees'] = float(np.rad2deg(2 * np.arccos(np.clip(dots, 0, 1))).max())
            channels.append(channel_report)
        report['animations'].append({'name': name, 'seconds': duration, 'paths': dict(kind), 'channels': channels})
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('files', nargs='+', type=Path)
    parser.add_argument('--output', required=True, type=Path)
    args = parser.parse_args()
    reports = [audit(file) for file in args.files]
    args.output.write_text(json.dumps(reports, ensure_ascii=False, indent=2) + '\n')
    for report in reports:
        if report['skins'] or report['warnings']:
            print(report['file'], [len(skin) for skin in report['skins']],
                  len(report['animations']), '; '.join(report['warnings']) or 'skin weights within tolerance')


if __name__ == '__main__':
    main()
