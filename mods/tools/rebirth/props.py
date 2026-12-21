"""Import room 02's lift from the two original Wooduan 106004 scene objects."""
from pathlib import Path
from struct import pack
import hashlib
import numpy as np
import UnityPy
from UnityPy.helpers.MeshHelper import MeshHandler

DEV = Path(__file__).resolve().parents[2]
ASSETS = DEV / 'src/main/resources/assets/ssjjrpg'
CACHE = Path.home() / 'AppData/Local/Wooduan/Preload'

def import_part(name, digest, label):
    bundle=CACHE/digest/'data'
    assert hashlib.md5(bundle.read_bytes()).hexdigest()==digest
    env=UnityPy.load(str(bundle))
    obj=next(o.read() for o in env.objects if o.type.name=='Mesh' and o.read().m_Name==label)
    tex=next(o.read() for o in env.objects if o.type.name=='Texture2D' and o.read().m_Name==name)
    tex.image.save(ASSETS/f'textures/rebirth/scene/{name}.png')
    h=MeshHandler(obj)
    h.process()
    xyz=np.asarray(h.m_Vertices)*[.01,.01,-.01]
    assert xyz[:,1].min()>-.001 and 1.8<xyz[:,1].max()<2
    uv=np.asarray(h.m_UV0)*[1,-1]+[0,1]
    face=np.asarray(h.get_triangles()[0]).flatten()
    normals=np.asarray(h.m_Normals)
    # The lift uses a directional term in place of the static building light atlas.
    light=np.clip(.75+normals[:,1:2]*.17+normals[:,0:1]*.09,.48,1.1)
    rows=np.hstack((xyz,uv,light))[face]
    assert np.isfinite(rows).all()
    out=b'PRP1'+pack('>i',len(rows))+rows.astype('>f4').tobytes()
    (ASSETS/f'rebirth/{name}.bin').write_bytes(out)
    print(name, len(rows)//3, 'triangles',tex.image.size,xyz.min(0),xyz.max(0))

if __name__=='__main__':
    import_part('b_106004_taizi_1','e031564afbb804b37dd79db76e0ab21f','uv2_lightmap')
    import_part('b_106004_taizi_2','8d1c7ae742a8d569c942b3aa034db2ec','')
