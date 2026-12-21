"""Bake the 04 room's masked gunman and the 03 warning panel from Wooduan.
The same rig and pose buffers serve all twenty living enemies.
"""
from pathlib import Path
import hashlib
import sys
import UnityPy

cache=Path.home()/'AppData/Local/Wooduan/.asset_extract_work'
sys.path.insert(0,str(cache/'rebirth_boss_work/glb01'))
from export_boss_glb import rigs, parse_anm, npc_animation_basis, MaterialContext, material_glb_class
from actor import AUDIT, Source, TEX, ASSETS
import numpy as np

def original():
    bundles=[]
    for digest in ['a93dc76c769eb13076aa438202837e78','a8429fa18cde81a012d98033eb7363fc','a74feae0b6ba6414eb0f62a830b68cbc']:
        f=cache.parent/'Preload'/digest/'data'
        assert hashlib.md5(f.read_bytes()).hexdigest()==digest
        bundles.append(str(f))
    env=UnityPy.load(*bundles)
    anm=next(o.read().m_Script.encode('utf8','surrogateescape') for o in env.objects
             if o.type.name=='TextAsset' and o.read().m_Name=='leg.anm')
    animation=npc_animation_basis(parse_anm(anm))
    print([c["name"] for c in animation["clips"]])
    obj=next(ptr.deref() for path,ptr in env.container.items()
             if '/player/rpg_10003114/' in path and path.endswith(('.dae','.fbx')))
    context=MaterialContext(env,obj.path_id)
    old=rigs.GLB
    out=AUDIT/'guard.glb'
    try:
        rigs.GLB=material_glb_class(context)
        rigs.convert(env,obj.path_id,animation,out)
    finally:
        rigs.GLB=old
    return Source(out)

def bake():
    import struct
    import shutil
    src=original()
    tex=src.view(src.d['images'][0]['bufferView'])
    (TEX/'actor/guard.png').write_bytes(tex)
    m=src.d['meshes'][0]['primitives'][0]
    a=m['attributes']
    pos=src.read(a['POSITION'])
    norm=src.read(a['NORMAL'])
    uv=src.read(a['TEXCOORD_0'])
    joints=src.read(a['JOINTS_0'])
    weights=src.read(a['WEIGHTS_0'])
    faces=src.read(m['indices']).ravel()
    assert faces.max()<len(pos)<65536 and len(faces)%3==0
    out=bytearray(b'GRD1'+struct.pack('>ii',len(pos),len(faces)))
    out.extend(uv.astype('>f4').tobytes())
    out.extend(faces.astype('>u2').tobytes())
    for clip,skip in [('idle1',5),('run',2),('legs_attack',1),('head',3)]:
        anim=next(a for a in src.d['animations'] if a['name']==clip)
        mats=src.clip(anim,0)[:-1:skip,src.joints]@src.bind
        out.extend(struct.pack('>i',len(mats)))
        for pose in mats:
            transform=np.sum(pose[joints]*weights[:,:,None,None],axis=1)
            xyz=np.einsum('nij,nj->ni',transform[:,:3,:3],pos)+transform[:,:3,3]
            normals=np.einsum('nij,nj->ni',transform[:,:3,:3],norm)
            light=np.clip(.82+.24*normals[:,1]+.10*normals[:,0],.48,1)
            rows=np.column_stack([-xyz[:,2]*10,xyz[:,1]*10,xyz[:,0]*10,light*32512])
            assert np.isfinite(rows).all() and np.abs(rows).max()<32767
            out.extend(rows.round().astype('>i2').tobytes())
    (ASSETS/'rebirth/guard.bin').write_bytes(out)
    print('Guard',len(out),'bytes',len(pos),'vertices')
    # The warning surface is variant 3 of the moving door. Use its own diffuse.
    folder=ASSETS.parents[5]/'重生之战地图数据/03_贴图_PNG/map106004'
    img=next(folder.glob('b_106004_qiang_3__*.png'))
    shutil.copyfile(img,TEX/'scene/b_106004_qiang_3.png')

if __name__=='__main__': bake()
