"""Optional rebuild of the shared RPG HUD using the user's local Wooduan cache.
Run with Python 3.10 + UnityPy. This script is never invoked by dev/build.py.
"""
from pathlib import Path
import hashlib
import json
import UnityPy

DEV = Path(__file__).resolve().parents[2]
TEX = DEV / 'src/main/resources/assets/ssjjrpg/textures/rebirth/hud'
TEX.mkdir(exist_ok=True,parents=True)
CACHE = Path.home() / 'AppData/Local/Wooduan/Preload'
bundle = CACHE / '65fa8b432d4b9d0dd3e0d15277a4e85b/data'
assert hashlib.md5(bundle.read_bytes()).hexdigest()==bundle.parent.name
env = UnityPy.load(str(bundle))
needed = ['bosshpbg_red','bosshpbg_green','bosshpbg_grey','bosshp_red','bosshp_orange',
          'bosshp_violet','bosshp_master','bosshpshadow','bossshieldbg','bossshieldimage',
          'boss_lock','bossrebirthlvl_0','bossrebirthlvl_1','bossrebirthlvl_2']
report = {}
for label in needed:
    name = f'assets/res/assets/ui/gameguires/rpgmodel/bothp/{label}.png'
    src = next(obj for path,obj in env.container.items() if path==name and obj.type.name=='Texture2D')
    im = src.read().image
    im.save(TEX / f'{label}.png')
    report[name] = {'object':src.path_id, 'size':list(im.size)}
for label in ('bossbattleback','bossbattlerollup','bossbattlerolldown','bossbattle'):
    name = f'assets/res/assets/ui/gameguires/rpgmodel/bosswarning/{label}.png'
    src = next(obj for path,obj in env.container.items() if path==name and obj.type.name=='Texture2D')
    im = src.read().image
    im.save(TEX / f'{label}.png')
    report[name] = {'object':src.path_id, 'size':list(im.size)}
out = DEV/'build/rebirth'
out.mkdir(exist_ok=True,parents=True)
(out / 'hud.json').write_text(json.dumps(report, indent=2),'utf8')
print('Source RPG HUD',len(report),'images')
