"""Convert the three supplied rigged GLBs into small, pre-sampled skin palettes.

No external renderer or animation library is required at run time. The original
time base is 30 Hz. Room 3 retains the model's own local limb lengths and shoulder
turrets, since the source animation was authored for a different rig.
"""
from pathlib import Path
from io import BytesIO
from struct import pack, unpack_from
import hashlib
import json
import shutil
import xml.etree.ElementTree as ET

import numpy as np
from PIL import Image

DEV = Path(__file__).resolve().parents[2]
BOSS = DEV.parent / '重生之战地图数据/05_Boss数据'
ASSETS = DEV / 'src/main/resources/assets/ssjjrpg'
DATA = DEV / 'src/main/resources/data/ssjjrpg/rebirth'
TEX = ASSETS / 'textures/rebirth'
AUDIT = DEV / 'build/rebirth'
for path in (TEX/'actor',TEX/'fx',TEX/'hud',DATA,AUDIT,ASSETS/'rebirth'):
    path.mkdir(exist_ok=True,parents=True)

class Source:
    def __init__(self, f):
        raw = f.read_bytes()
        size = unpack_from('<I',raw,12)[0]
        self.d = json.loads(raw[20:20+size])
        self.raw = raw[28+size:]
        self.nodes = self.d['nodes']
        self.names = [node['name'] for node in self.nodes]
        self.parents = [-1]*len(self.nodes)
        for i,node in enumerate(self.nodes):
            for child in node.get('children',[]):
                assert child>i
                self.parents[child]=i
            assert np.allclose(node.get('scale',[1]*3),1,atol=.001)
        self.joints = self.d['skins'][0]['joints']
        inv = self.read(self.d['skins'][0]['inverseBindMatrices'])
        self.bind = inv.reshape(-1,4,4).transpose(0,2,1)
    def view(self,index):
        info = self.d['bufferViews'][index]
        start = info.get('byteOffset',0)
        assert 'byteStride' not in info
        return self.raw[start:start+info['byteLength']]
    def read(self,index):
        a = self.d['accessors'][index]
        assert a.get('byteOffset',0)==0
        arr = np.frombuffer(self.view(a['bufferView']),{5123:'<u2',5125:'<u4',5126:'<f4'}[a['componentType']])
        return arr.reshape((a['count'],-1))
    def clip(self, animation, phase):
        tracks = {}
        for c in animation['channels']:
            sampler = animation['samplers'][c['sampler']]
            times = self.read(sampler['input']).ravel()
            assert np.allclose(times*30,np.arange(len(times)),atol=.001)
            target = c['target']
            tracks[target['node'],target['path']] = self.read(sampler['output'])
        frames = len(times)
        transforms = np.zeros((frames,len(self.nodes),4,4),dtype=np.float64)
        transforms[:,:,3,3] = 1
        for i,node in enumerate(self.nodes):
            name = node['name']
            keep_mount = phase==3 and not name.startswith('Bip01')
            def keys(key,bind):
                if (i,key) in tracks and not keep_mount:
                    return tracks[i,key].astype(float)
                return np.broadcast_to(node.get(key,bind),(frames,len(bind))).astype(float)
            quat = keys('rotation',[0,0,0,1])
            quat /= np.linalg.norm(quat,axis=1,keepdims=True)
            x,y,z,w = quat.T
            mat = transforms[:,i]
            mat[:,:3,:3] = np.array([
                [1-2*(y*y+z*z), 2*(x*y-z*w), 2*(x*z+y*w)],
                [2*(x*y+z*w),1-2*(x*x+z*z),2*(y*z-x*w)],
                [2*(x*z-y*w),2*(y*z+x*w),1-2*(x*x+y*y)]
            ]).transpose(2,0,1)
            pos = keys('translation',[0,0,0])
            if phase==3 and name!='Bip01':
                pos[:] = node.get('translation',[0,0,0])
            if name=='Bip01':
                if phase==3: pos[:,1] += 9.0
                if phase==2:
                    # This is a hovering form. Keep its up/down animation but
                    # compress the altitude to leave headroom in the second room.
                    pos[:,1] -= np.clip((pos[:,1]-135)*.57,0,115)
            mat[:,:3,3] = pos
            if self.parents[i]>=0: mat[:] = transforms[:,self.parents[i]] @ mat
        return transforms

def text(value):
    assert value.isascii()
    return pack('>H',len(value))+value.encode('ascii')

def bake(phase,folder):
    glb = next(folder.glob('可编辑模型_GLB/*'+('mapped_animations' if phase==3 else 'model')+'.glb'))
    src = Source(glb)
    d = src.d
    primitives = d['meshes'][0]['primitives']
    at = primitives[0]['attributes']
    pos = src.read(at['POSITION'])
    norm = src.read(at['NORMAL'])
    uv = src.read(at['TEXCOORD_0'])
    weights = src.read(at['WEIGHTS_0'])
    ids = src.read(at['JOINTS_0'])
    assert np.max(np.abs(np.sum(weights,axis=1)-1)) < .001
    assert ids.max()<len(src.joints)
    out = bytearray(b'RIG1')
    out.extend(pack('>ii',len(pos),len(src.joints)))
    vertex = np.concatenate([pos,norm,uv,weights],1).astype('>f4')
    out.extend(vertex.tobytes())
    out.extend(ids.astype('u1').tobytes())
    out.extend(pack('>i',len(primitives)))
    for i,mesh in enumerate(primitives):
        assert mesh['attributes']==at
        tex = d['materials'][mesh['material']]['pbrMetallicRoughness']['baseColorTexture']['index']
        original = src.view(d['images'][d['textures'][tex]['source']]['bufferView'])
        assert Image.open(BytesIO(original)).width >= 256
        (TEX / f'actor/p{phase}_{i}.png').write_bytes(original)
        faces = src.read(mesh['indices']).flatten()
        assert faces.max()<len(pos) and len(faces)%3==0
        out.extend(pack('>i',len(faces))+faces.astype('>u2').tobytes())
    portraits = sorted(folder.glob('Boss*/**/*.png'))
    portrait = max(portraits,key=lambda x:Image.open(x).height)
    shutil.copyfile(portrait,TEX/f'hud/p{phase}.png')
    # Sample every attachment needed by the effect renderer in model space.
    anchors = [
        'Bip01_Head','Bip01_L_Hand','Bip01_R_Hand','Bip01_L_Foot','Bip01_R_Foot',
        'guadian_1','guadian_2','player_particle_effect3','player_particle_effect4','Bip01_Spine1',
        'player_particle_effect5','guadian_3','guadian_4','player_particle_effect1','player_particle_effect2'
    ]
    used = {1:(5,6,7,8,10),2:(5,13,14),3:(5,6,11,12)}[phase]
    assert all(anchors[idx] in src.names for idx in used)
    indices = [src.names.index(name) if name in src.names else src.names.index('Bip01_Spine1') for name in anchors]
    # Weapon directions are part of the rig, not a constant world-space
    # offset. Store two unit axes for each socket, as points 100 cm away.
    axes=[(7,2),(7,1),(8,2),(8,1),(11,0),(11,1)]
    anchors.extend('axis_%i_%i'%pair for pair in axes)
    out.extend(pack('>i',len(anchors)))
    for name in anchors: out.extend(text(name))
    # Transform source hit-box corners and collapse to a per-frame hull for
    # Minecraft / TaCZ. Include limbs, leave effects and blade tips out.
    boxes = []
    for node in ET.parse(next(folder.rglob('hitbox*.xml'))).getroot().findall('hitbox'):
        name = node.findtext('name')
        if name not in src.names:continue
        size = np.array([float(a.text) for a in node.find('size')])
        origin = np.array([float(a.text) for a in node.find('pos')])
        signs = np.asarray(list(__import__('itertools').product((-.5,.5),repeat=3)))
        points = np.ones((8,4));points[:,:3] = origin + size*signs
        points[:,0] *= -1
        boxes.append((src.names.index(name),points))
    report = dict(phase=phase,source=glb.name,sha256=hashlib.sha256(glb.read_bytes()).hexdigest(),
                  vertices=len(pos),triangles=sum(len(src.read(m['indices']))//3 for m in primitives),
                  bones=len(src.joints),hitboxes=len(boxes),clips={})
    out.extend(pack('>i',len(d['animations'])))
    hull = bytearray(b'HIT1'+pack('>i',len(d['animations'])))
    emitters = bytearray(b'TIP1'+pack('>i',len(d['animations'])))
    for anim in d['animations']:
        name = anim['name']
        mats = src.clip(anim,phase)
        frames = len(mats)
        skin = (mats[:,src.joints] @ src.bind)[:,:,:3,:]
        points = mats[:,indices][:,:,:3,3].copy()
        endpoints = np.stack([points[:,joint]+100*mats[:,indices[joint],:3,axis]
                              for joint,axis in axes],axis=1)
        points=np.concatenate([points,endpoints],axis=1)
        # Put the front of the model on Minecraft's +Z axis at yaw zero.
        def face(a):
            arr=a.copy()
            arr[...,0,:]=-a[...,2,:]
            arr[...,2,:]=a[...,0,:]
            return arr
        skin = face(skin)
        points = face(points[...,None])[...,0]
        # Correct foot drift on the retargeted leg chains, not intentional lifts.
        if phase==3 and name in ('idle1','run','walk','skill_loop'):
            foot = points[:,3:5,1].min(1)
            correction = np.clip(13-foot,-20,20)
            skin[:,:,1,3] += correction[:,None]
            points[:,:,1] += correction[:,None]
            mats[:,:,1,3] += correction[:,None]
        assert np.all(np.isfinite(skin)) and np.max(np.abs(skin))<1500
        out.extend(text(name)+pack('>i',frames))
        out.extend(skin.astype('>f4').tobytes())
        out.extend(points.astype('>f4').tobytes())
        hit = np.concatenate([mats[:,i] @ local.T for i,local in boxes],axis=2)
        ymax = hit[:,1].max(1)
        ymin = hit[:,1].min(1)
        radius = np.abs(hit[:,(0,2)]).max((1,2))
        emitters.extend(text(name)+pack('>i',frames))
        emitters.extend((points[:,[5,6,11],:]*.01).astype('>f4').tobytes())
        hull.extend(text(name)+pack('>i',frames))
        hull.extend(np.stack((radius,ymin,ymax),axis=1).astype('>f4').tobytes())
        report['clips'][name] = dict(frames=frames,head=points[len(points)//2,0].round(1).tolist(),
                                     feet=points[len(points)//2,3].round(1).tolist())
    assert len(report['clips']) == [19,22,11][phase-1]
    (ASSETS / f'rebirth/p{phase}.bin').write_bytes(out)
    (DATA / f'hit{phase}.bin').write_bytes(hull)
    (DATA / f'tips{phase}.bin').write_bytes(emitters)
    print(phase,report['vertices'],len(out),report['clips']['idle1'])
    return report

def effects():
    # Static door overlay only. Every animated layer is imported through
    # the actual material bindings in prefabs.py / particles.py.
    out={}
    for i,key,name in [(1,'2','soft'), (2,'A2_rotNeg90','ray')]:
        path=next((BOSS/f'rpg_1060040{i}').glob('贴图*/**/'+key+'__*.png'))
        shutil.copyfile(path,TEX/f'fx/{name}.png')
        out[name]=path.name
    # The block atlas refers to this same portrait via a 16-aligned
    # Minecraft unstitch region, preserving the player's mipmap setting.
    assert Image.open(TEX/'hud/p1.png').size==(120,145)
    return out

if __name__=='__main__':
    info = [bake(n,p) for n,p in enumerate(sorted(BOSS.glob('rpg_*')),1)]
    audit = dict(actors=info,effects=effects())
    (AUDIT/'actors.json').write_text(json.dumps(audit,ensure_ascii=False,indent=2),'utf8')
