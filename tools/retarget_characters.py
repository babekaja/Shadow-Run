"""Bake Quaternius in-place clips onto Shadow Run's existing GLB skin bindings."""

import argparse
import json
import math
import re
from dataclasses import dataclass
from pathlib import Path

import numpy as np

from character_gltf import Glb, Rig, normalize, quaternion, rotation_matrix, rotation_part


def token(name):
    return ''.join(c for c in name.lower() if c.isalnum())


CENTRE = {
    'hips': ('hips', 'pelvis', 'hip'), 'spine1': ('spine', 'spine_01', 'waist'),
    'spine2': ('spine1', 'spine_02', 'spine01'), 'spine3': ('spine2', 'spine_03', 'spine02'),
    'neck': ('neck', 'neck_01', 'necktwist01'), 'head': ('head',),
}
LIMBS = {
    'thigh': ('upleg', 'thigh'), 'calf': ('leg', 'calf'), 'foot': ('foot',),
    'toe': ('toebase', 'ball'), 'clavicle': ('shoulder', 'clavicle'),
    'upperarm': ('arm', 'upperarm'), 'forearm': ('forearm', 'lowerarm'), 'hand': ('hand',),
}
CHILDREN = {
    **{side + bone: side + child for side in ('l', 'r') for bone, child in
       [('thigh', 'calf'), ('calf', 'foot'), ('foot', 'toe'), ('upperarm', 'forearm'), ('forearm', 'hand')]},
}


def bone_map(rig):
    names = {name.split(':')[-1].lower(): index for name, index in rig.names.items()}
    rosie = 'hip_39' in names
    ual = 'spine_01' in names
    mapped = {}
    centre = CENTRE if not rosie else {**CENTRE, 'hips': ('hip',), 'spine2': ('spine01',), 'spine3': ('spine02',)}
    for key, alternatives in centre.items():
        for name in alternatives:
            index = next((i for n, i in names.items() if (re.sub(r'_\d+$', '', n) if rosie else n) == name), None)
            if index is not None:
                mapped[key] = index
                break
    for side, word in [('l', 'left'), ('r', 'right')]:
        for role, alternatives in LIMBS.items():
            for name in alternatives:
                candidates = {f'{side}_{name}'} if rosie else {f'{name}_{side}'} if ual else {f'{word}{name}'}
                index = next((i for n, i in names.items() if (re.sub(r'_\d+$', '', n) if rosie else n) in candidates), None)
                if index is not None:
                    mapped[side + role] = index
                    break
    required = {'hips', 'head', *(side + part for side in ('l', 'r') for part in ('thigh', 'calf', 'foot', 'upperarm', 'forearm', 'hand'))}
    if missing := required - mapped.keys():
        raise ValueError(f'Missing anatomical joints: {sorted(missing)}')
    return mapped


def body_frame(rig, mapping):
    p = lambda name: rig.world[mapping[name]][:3, 3]
    right = normalize(p('rthigh') - p('lthigh'))
    forward = normalize(np.cross(p('head') - p('hips'), right))
    up = normalize(np.cross(right, forward))
    return np.column_stack((right, up, -forward))


def leg_length(rig, mapping):
    p = lambda name: rig.world[mapping[name]][:3, 3]
    return sum(np.linalg.norm(p(side + a) - p(side + b)) for side in ('l', 'r')
               for a, b in [('thigh', 'calf'), ('calf', 'foot')]) * .5


def between(start, end):
    start, end = normalize(start), normalize(end)
    axis = np.cross(start, end)
    dot = float(np.clip(np.dot(start, end), -1, 1))
    if dot < -.9999:
        cardinal = np.eye(3)[np.argmin(np.abs(start))]
        return rotation_matrix([*normalize(np.cross(start, cardinal)), 0])
    return rotation_matrix([*axis, 1 + dot])


def sample(times, values, clock, interpolation, rotation):
    upper = int(np.searchsorted(times, clock, side='right'))
    if upper == 0 or upper >= len(times):
        index = 0 if upper == 0 else len(times) - 1
        return values[3 * index + 1] if interpolation == 'CUBICSPLINE' else values[index]
    lower = upper - 1
    length = float(times[upper] - times[lower])
    alpha = (clock - times[lower]) / length
    if interpolation == 'STEP':
        return values[lower]
    if interpolation == 'CUBICSPLINE':
        a, b = values[3 * lower + 1], values[3 * upper + 1]
        out_tangent = values[3 * lower + 2] * length
        in_tangent = values[3 * upper] * length
        square, cube = alpha**2, alpha**3
        result = (2*cube - 3*square + 1)*a + (cube - 2*square + alpha)*out_tangent
        result += (-2*cube + 3*square)*b + (cube - square)*in_tangent
        return normalize(result) if rotation else result
    a, b = values[lower], values[upper]
    if rotation:
        dot = float(np.dot(a, b))
        if dot < 0:
            b, dot = -b, -dot
        if dot < .9995:
            angle = math.acos(dot)
            return (math.sin((1-alpha)*angle)*a + math.sin(alpha*angle)*b) / math.sin(angle)
        return normalize(a*(1-alpha) + b*alpha)
    return a*(1-alpha) + b*alpha


@dataclass(frozen=True)
class Clip:
    candidates: str
    interval: tuple = (0., 1.)
    locomotion: bool = False
    ground: bool = False


CLIPS = {
    'IDLE': Clip('Idle_Loop Idle Unarmed_Idle_Loop run', ground=True),
    'WALK': Clip('Walk_Forward_Loop Walk_Loop Walk_Forward Walk UAL_Sprint run', locomotion=True, ground=True),
    'ACCELERATE': Clip('Jog_Start Run_Start Sprint_Start Jog_Fwd_Loop UAL_Sprint run', (0., .52), ground=True),
    'DECELERATE': Clip('Jog_Stop Run_Stop Sprint_Stop Walk_Forward_Loop Walk_Loop UAL_Sprint run', (.60, 1.), ground=True),
    'RUN': Clip('Jog_Fwd_Loop Jog_Forward_Loop Run_Forward_Loop Jog_Loop Run_Loop run', locomotion=True, ground=True),
    'SPRINT': Clip('Sprint_Loop Sprint_Forward_Loop UAL_Sprint run', locomotion=True, ground=True),
    'UPHILL': Clip('Jog_Fwd_Loop Run_Forward_Loop UAL_Sprint run', locomotion=True, ground=True),
    'DOWNHILL': Clip('Jog_Fwd_Loop Run_Forward_Loop UAL_Sprint run', locomotion=True, ground=True),
    'DODGE_LEFT': Clip('Dodge_Left Dodge_L Jog_Left_Loop Walk_Left_Loop Jog_Fwd_Loop UAL_Sprint run', (.05, .58), ground=True),
    'DODGE_RIGHT': Clip('Dodge_Right Dodge_R Jog_Right_Loop Walk_Right_Loop Jog_Fwd_Loop UAL_Sprint run', (.05, .58), ground=True),
    'JUMP_START': Clip('Jump_Start Jump_Loop UAL_Jump jump', (0., .22)),
    'JUMP_AIR': Clip('Jump_Loop Jump_In_Air UAL_Jump jump', (.20, .84)),
    'JUMP_LONG': Clip('Vault_Low Vault Fence_Jump Jump_Long NinjaJump_Idle_Loop Jump_Loop UAL_Jump jump', (.12, .86)),
    'JUMP_LAND': Clip('Jump_Land Jump_End Land Jump_Loop UAL_Jump jump', (.76, 1.)),
    'SLIDE_START': Clip('Slide_Start Slide_Loop UAL_Slide slide', (0., .2), ground=True),
    'SLIDE_LOOP': Clip('Slide_Loop UAL_Slide slide', (.2, .78), ground=True),
    'SLIDE_EXIT': Clip('Slide_Exit Slide_End Slide_Stop Slide_Loop UAL_Slide slide', (.72, 1.), ground=True),
    'STUMBLE': Clip('Hit_Chest Hit_Front Hit_Reaction Hit_Knockback UAL_Jump jump', (0., .55)),
    'RECOVERY': Clip('LayToIdle Knockback_Rec Recover Hit_Chest UAL_Jump jump', (.55, 1.)),
    'FALLING': Clip('Fall_Loop Fall Falling_Loop NinjaJump_Idle_Loop Jump_Loop UAL_Jump jump', (.2, .85)),
    'DEATH': Clip('Death_Forward Death_Front Death01 Death_Back UAL_Slide slide'),
    'VICTORY': Clip('Victory Cheer Yes Dance_Loop Dance idle run', (0., .6), ground=True),
    'MONSTER_RUN': Clip('Zombie_Run_Loop Zombie_Jog_Forward Zombie_Walk_Fwd_Loop Sprint_Loop UAL_Sprint run', locomotion=True, ground=True),
    'MONSTER_SPRINT': Clip('Sprint_Loop Sprint_Forward_Loop UAL_Sprint run', locomotion=True, ground=True),
    'MONSTER_JUMP': Clip('Jump_Loop UAL_Jump jump'),
    'MONSTER_CROUCH': Clip('Crouch_Fwd_Loop Crouch_Walk_Forward_Loop Slide_Loop UAL_Slide slide', ground=True),
    'MONSTER_REACH': Clip('Zombie_Scratch Zombie_Attack Melee_Attack UAL_Sprint run', (.05, .7)),
    'MONSTER_ROAR': Clip('Zombie_Idle_Loop Zombie_Idle Taunt UAL_Sprint run', (0., .68)),
    'MONSTER_CAPTURE': Clip('Zombie_Scratch Zombie_Attack Melee_Attack UAL_Jump jump'),
}


class MotionLibrary:
    def __init__(self, path):
        self.path = path
        self.model = Glb.read(path)
        self.rig = Rig(self.model)
        self.bones = bone_map(self.rig)
        self.frame = body_frame(self.rig, self.bones)
        self.length = leg_length(self.rig, self.bones)
        self.clips = {token(a['name']): a for a in self.model.spec.get('animations', []) if a.get('name')}
        self.rotations = [rotation_part(matrix) for matrix in self.rig.world]
        self.scale = [np.linalg.norm(matrix[:3, :3], axis=0) for matrix in self.rig.local]

    def frames(self, animation, interval, fps):
        tracks = []
        for channel in animation['channels']:
            target = channel['target']
            if target['path'] not in {'rotation', 'translation', 'scale'}:
                continue
            sampler = animation['samplers'][channel['sampler']]
            times = self.model.values(sampler['input'])[:, 0]
            data = self.model.values(sampler['output'])
            tracks.append((target['node'], target['path'], times, data, sampler.get('interpolation', 'LINEAR')))
        duration = max(float(track[2][-1]) for track in tracks)
        start, end = np.asarray(interval) * duration
        count = max(3, round((end - start) * fps) + 1)
        for t in np.linspace(start, end, count):
            local = [m.copy() for m in self.rig.local]
            for index, prop, times, values, interpolation in tracks:
                value = sample(times, values, t, interpolation, prop == 'rotation')
                if prop == 'translation':
                    local[index][:3, 3] = value
                elif prop == 'rotation':
                    local[index][:3, :3] = rotation_matrix(value) * self.scale[index]
                else:
                    local[index][:3, :3] = rotation_part(local[index]) * value
            yield t - start, self.rig.world_matrices(local)


class CharacterBaker:
    def __init__(self, model):
        self.model = model
        self.rig = Rig(model)
        self.bones = bone_map(self.rig)
        self.frame = body_frame(self.rig, self.bones)
        self.length = leg_length(self.rig, self.bones)
        self.rotations = [rotation_part(matrix) for matrix in self.rig.world]
        self.roles = {index: role for role, index in self.bones.items()}
        self.joints = sorted({j for skin in model.spec['skins'] for j in skin['joints']})

    def retarget(self, source, animated, ground, lean):
        alignment = self.frame @ source.frame.T
        local = [matrix.copy() for matrix in self.rig.local]
        world = [None] * len(local)
        hip = self.bones['hips']
        source_hip = source.bones['hips']
        hip_delta = (animated[source_hip][:3, 3] - source.rig.world[source_hip][:3, 3]) @ source.frame[:, 1]
        vertical = hip_delta * self.length / source.length if ground else 0.
        for index in self.rig.order:
            parent = world[self.rig.parent[index]] if index in self.rig.parent else np.eye(4)
            role = self.roles.get(index)
            if role in source.bones:
                joint = source.bones[role]
                source_rotation = rotation_part(animated[joint])
                delta = alignment @ source_rotation @ source.rotations[joint].T @ alignment.T
                desired = delta @ self.rotations[index]
                child = CHILDREN.get(role)
                if child in source.bones and child in self.bones:
                    target_vector = self.rig.world[self.bones[child]][:3, 3] - self.rig.world[index][:3, 3]
                    source_vector = animated[source.bones[child]][:3, 3] - animated[joint][:3, 3]
                    # Align the actual segment direction as well as transferring its twist.
                    desired = between(delta @ target_vector, alignment @ source_vector) @ desired
                if role in {'spine1', 'spine2', 'spine3'} and lean is not None:
                    axis, angle = lean
                    tilt = rotation_matrix([*(axis * np.sin(angle / 2)), np.cos(angle / 2)])
                    desired = tilt @ desired
                local[index][:3, :3] = (rotation_part(parent).T @ desired) * np.linalg.norm(self.rig.local[index][:3, :3], axis=0)
            if index == hip:
                world_offset = self.frame[:, 1] * np.clip(vertical, -.48*self.length, .20*self.length)
                local[index][:3, 3] += np.linalg.solve(parent[:3, :3], world_offset)
            world[index] = parent @ local[index]
        if ground:
            feet = [self.bones['lfoot'], self.bones['rfoot']]
            axis = self.frame[:, 1]
            rest = min(matrix[:3, 3] @ axis for matrix in (self.rig.world[j] for j in feet))
            lowest = min(world[j][:3, 3] @ axis for j in feet)
            correction = np.clip(rest - lowest, -.28*self.length, .13*self.length)
            parent = world[self.rig.parent[hip]] if hip in self.rig.parent else np.eye(4)
            local[hip][:3, 3] += np.linalg.solve(parent[:3, :3], axis * correction)
        return local

    def bake(self, name, spec, source, animation, fps):
        channels = {index: [] for index in self.joints}
        hip_positions = []
        times = []
        use_whole = {'Idle_Loop', 'Jump_Start', 'Jump_Land', 'Slide_Start', 'Slide_Loop', 'Slide_Exit', 'Yes'}
        interval = (0., 1.) if animation['name'] in use_whole else spec.interval
        sampled = list(source.frames(animation, interval, fps))
        for clock, pose in sampled:
            phase = clock / max(.01, sampled[-1][0])
            lean = self.lean(name, phase)
            local = self.retarget(source, pose, spec.ground, lean)
            for joint in self.joints:
                track = channels[joint]
                value = quaternion(rotation_part(local[joint]))
                if track and np.dot(track[-1], value) < 0:
                    value = -value
                track.append(value)
            hip_positions.append(local[self.bones['hips']][:3, 3])
            times.append(clock)
        time_index = self.model.append(times, 'SCALAR')
        clip = {'name': f'SR_{name}', 'channels': [], 'samplers': [],
                'extras': {'sourceClip': animation['name'], 'sourceLibrary': source.path.name,
                           'inPlace': True, 'frameRate': fps, 'locomotion': spec.locomotion}}

        def add(index, prop, values, kind):
            output = self.model.append(values, kind)
            clip['channels'].append({'sampler': len(clip['samplers']), 'target': {'node': index, 'path': prop}})
            clip['samplers'].append({'input': time_index, 'output': output, 'interpolation': 'LINEAR'})

        for index, values in channels.items():
            add(index, 'rotation', values, 'VEC4')
        add(self.bones['hips'], 'translation', hip_positions, 'VEC3')
        return clip

    def lean(self, name, phase):
        if name in {'DODGE_LEFT', 'DODGE_RIGHT'}:
            sign = 1 if name == 'DODGE_LEFT' else -1
            return self.frame[:, 2], sign * np.deg2rad(15) * np.sin(np.pi * phase)
        if name in {'UPHILL', 'DOWNHILL', 'MONSTER_SPRINT'}:
            degrees = {'UPHILL': 10, 'DOWNHILL': -7, 'MONSTER_SPRINT': 16}[name]
            return self.frame[:, 0], np.deg2rad(-degrees)
        return None

    def keep_original_run(self, original):
        hip = self.bones['hips']
        times = self.model.values(original['samplers'][0]['input'])[:, 0]
        end = max(float(self.model.values(s['input'])[-1, 0]) for s in original['samplers'])
        time_index = self.model.append([times[0], end], 'SCALAR')
        location = self.rig.local[hip][:3, 3]
        output = self.model.append([location, location], 'VEC3')
        return {**original, 'name': 'SR_RUN', 'channels': [*original['channels'],
            {'sampler': len(original['samplers']), 'target': {'node': hip, 'path': 'translation'}}],
            'samplers': [*original['samplers'], {'input': time_index, 'output': output, 'interpolation': 'LINEAR'}]}


def preserve_source_blocks(model):
    spec = model.spec
    metadata = spec['asset'].setdefault('extras', {})
    previous = metadata.get('shadowRunBake')
    if previous:
        model.binary = model.binary[:previous['binary']]
        for key in ('animations', 'accessors', 'bufferViews'):
            del spec[key][previous[key]:]
    metadata['shadowRunBake'] = {
        'binary': len(model.binary), **{key: len(spec.get(key, [])) for key in ('animations', 'accessors', 'bufferViews')},
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--library', type=Path, action='append', default=[])
    parser.add_argument('--embedded-fallback', type=Path)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--report', type=Path, required=True)
    parser.add_argument('--fps', type=int, default=30, choices=(20, 24, 30))
    parser.add_argument('characters', type=Path, nargs='+')
    args = parser.parse_args()
    inputs = args.library + ([args.embedded_fallback] if args.embedded_fallback else [])
    if not inputs:
        parser.error('provide one or more --library assets')
    libraries = [MotionLibrary(path) for path in inputs]
    args.output.mkdir(parents=True, exist_ok=True)
    results = {}
    for path in args.characters:
        model = Glb.read(path)
        preserve_source_blocks(model)
        baker = CharacterBaker(model)
        clips = model.spec.setdefault('animations', [])
        if any(clip.get('name', '').startswith('SR_') for clip in clips):
            raise ValueError(f'Use the original asset as input to avoid baking twice: {path.name}')
        decisions = {}
        for name, spec in CLIPS.items():
            if path.stem.lower() == 'rosie' and name == 'RUN':
                # Preserve the original, fuller Rosie locomotion track.
                original = next((clip for clip in clips if clip.get('name') == 'Armature'), None)
                if original is not None:
                    clips.append(baker.keep_original_run(original))
                    decisions[name] = 'Armature (original Rosie)'
                    continue
            if name.startswith('MONSTER_') and path.stem.lower() not in {'nightmare', 'wolfman', 'zombie'}:
                continue
            pair = next(((library, library.clips[token(candidate)]) for candidate in spec.candidates.split()
                         for library in libraries if token(candidate) in library.clips), None)
            if pair is None:
                raise ValueError(f'No clip for {name}')
            source, raw = pair
            baked = baker.bake(name, spec, source, raw, args.fps)
            clips.append(baked)
            decisions[name] = f"{source.path.name} · {raw['name']}"
        model.write(args.output / path.name)
        results[path.name] = decisions
        print(path.name, len(decisions), 'clips', flush=True)
    args.report.write_text(json.dumps(results, indent=2, ensure_ascii=False) + '\n')


if __name__ == '__main__':
    main()
