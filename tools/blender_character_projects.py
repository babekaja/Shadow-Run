"""Import the baked character GLBs into editable Blender projects in headless mode.

blender -b -t 2 --python tools/blender_character_projects.py -- character-sources path/to/characters/*.glb
"""

import argparse
import sys
from pathlib import Path

import bpy


def main(arguments):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('output', type=Path)
    parser.add_argument('characters', type=Path, nargs='+')
    options = parser.parse_args(arguments)
    options.output.mkdir(parents=True, exist_ok=True)
    for path in options.characters:
        bpy.ops.wm.read_factory_settings(use_empty=True)
        bpy.ops.import_scene.gltf(filepath=str(path.resolve()))
        armatures = [obj for obj in bpy.context.scene.objects if obj.type == 'ARMATURE']
        if not armatures or not any(action.name.startswith('SR_') for action in bpy.data.actions):
            raise RuntimeError(f'No complete animated armature found in {path}')
        bpy.context.scene.render.fps = 30
        for action in bpy.data.actions:
            action.use_fake_user = True
        bpy.ops.file.pack_all()
        output = options.output / f'{path.stem}.blend'
        bpy.ops.wm.save_as_mainfile(filepath=str(output.resolve()), compress=True)


if __name__ == '__main__':
    main(sys.argv[sys.argv.index('--') + 1:] if '--' in sys.argv else sys.argv[1:])
