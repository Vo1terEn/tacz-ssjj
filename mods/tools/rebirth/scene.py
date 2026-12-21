"""Import the supplied 106004 SCE geometry, light UVs and collision into a Forge dimension.

Run with Python 3.12 / NumPy from the project. No Python dependency at game time.
Coordinates are shared with RebirthMap.java. Rasterize the *playable* volumes, not
the original camera/PVS boxes, which also enclose every doorway.
"""
from collections import defaultdict, deque
from pathlib import Path
from struct import pack, unpack_from
import gzip
import hashlib
import json
import math
import shutil

import numpy as np

DEV = Path(__file__).resolve().parents[2]
SOURCE = DEV.parent / '重生之战地图数据'
RES = DEV / 'src/main/resources'
MOON = RES / 'assets/ssjjrpg'
TEX = MOON / 'textures/rebirth/scene'
DATA = RES / 'data/ssjjrpg'
BLOCKS = DATA / 'structures/rebirth'
AUDIT = DEV / 'build/rebirth'
for path in (TEX, BLOCKS, AUDIT, MOON / 'rebirth'):
    path.mkdir(exist_ok=True, parents=True)

# SCE origin in centimetres. Positive source Y points north, Z is up.
def source():
    raw = next(SOURCE.glob('02*/*/model.bsp.raw.bytes')).read_bytes()
    assert raw[:4] == b'SCE;' and len(raw) == 15937667
    sections = [unpack_from('<3i', raw, j) for j in range(16, 124, 12)]
    assert all(a + length == end for (a, _, length), (end, _, _) in zip(sections, sections[1:]))
    def table(idx, stride, dtype):
        start, count, size = sections[idx]
        assert size == count * stride * 4
        return np.frombuffer(raw, dtype, count * stride, start).reshape(count, stride).copy()
    offset, count, _ = sections[2]
    materials = []
    for _ in range(count):
        size, flags, page, group, length = unpack_from('<5i', raw, offset)
        name = raw[offset + 20:offset + 20 + length].decode()
        materials.append((name, page))
        offset += size + 4
    assert offset == sections[3][0]
    vertices = table(3, 13, '<f4')
    triangles = table(4, 4, '<i4')
    objects = table(5, 14, '<i4')
    assert triangles[:, :3].max() < len(vertices) and triangles[:, :3].min() >= 0
    assert (objects[:, 0] == np.cumsum(objects[:, 1]) - objects[:, 1]).all()
    print('SCE', len(vertices), len(triangles), len(objects), 'sha256', hashlib.sha256(raw).hexdigest())
    return vertices, triangles, objects, materials

def export_model(v, t, materials):
    png = {p.name.split('__')[0]: p for p in SOURCE.glob('03*/*/*.png')}
    for i in range(6):
        for kind in ('lightmap', 'skybox'):
            name = kind + str(i)
            shutil.copyfile(png[name], TEX / (name + '.png'))
    # Keep independent diffuse UVs and the exact six light atlases. The last
    # SCE material groups are collision / trigger / visibility data.
    # The user retained the right-hand blue terminal at the spawn exit.
    # SCE object 1253 also contains the wall behind the left cabinet. Leave
    # that wall intact: only its eight inset terminal triangles are removed.
    panel=v[t[:,:3],:3][:,:,[0,2,1]]*[.01,.01,-.01]+[0,34.5,0]
    left=(t[:,3]==13) & (panel>=[-61.71,63.89,-108.52]).all((1,2)) & (panel<=[-60.78,65.15,-108.13]).all((1,2))
    assert np.array_equal(np.flatnonzero(left),np.arange(22545,22553))
    t=t[~left]
    # The left screen also cast a blue patch on the SCE light atlas. Fold
    # the neutral top half of this wall's light UV across its midline. Keep
    # the wall's original positions and diffuse UVs and both atlases intact.
    a,b,c,material=t[22541]
    assert tuple(t[22542])==(b,a,32002,4) and (a,b,c,material)==(32003,31999,32004,4)
    d=t[22542,2]
    panel=v[[a,b,c,d]].copy()
    mid_right,mid_left=(panel[[0,3]]+panel[[2,1]])*.5
    panel[[1,2],5:7]=panel[[3,0],5:7]
    ia,ib,ic,id_,ie,iff=range(len(v),len(v)+6)
    v=np.vstack((v,panel,mid_right,mid_left))
    wall=np.array([[ia,iff,ie,4],[iff,ia,id_,4],[ie,ib,ic,4],[ib,ie,iff,4]],dtype=t.dtype)
    t=np.vstack((t[:22541],wall,t[22543:]))
    out = bytearray(b'SCE2')
    out.extend(pack('>i', 31))
    total = 0
    for k, (name, page) in enumerate(materials[1:32], 1):
        assert name.startswith('05_106004_') and 0 <= page <= 5
        num = int(name.rsplit('_', 1)[1])
        shutil.copyfile(png[name], TEX / f'm{num}.png')
        faces = t[t[:, 3] == k, :3]
        # Produce exactly POSITION_COLOR_TEX_LIGHTMAP (28 bytes/vertex).
        # A single bulk copy replaces per-corner Java decoding on first entry.
        points=v[faces[:,::-1].ravel(),:7]
        assert np.isfinite(points).all()
        dtype=np.dtype([("xyz","<f4",3),("rgba","u1",4),("uv","<f4",2),("lm","<i2",2)])
        block=np.empty(len(points),dtype=dtype)
        assert block.dtype.itemsize==28
        block["xyz"]=points[:,(0,2,1)]*[.01,.01,-.01]+[0,34.5,0]
        block["rgba"]=255
        block["uv"]=points[:,3:5]
        block["lm"]=np.floor(points[:,5:7]*32767+.5)
        out.extend(pack('>BBi',num,page,len(points)))
        out.extend(block.tobytes())
        total += len(faces)
    (MOON / 'rebirth/scene.bin').write_bytes(out)
    print('Textured triangles', total)
    return total

# Minimal standard Minecraft structure NBT writer, no SNBT string parsing or
# external world saves. The whole structure is cut at chunk borders so nothing
# writes neighbours or loads a second chunk during generation.
def string(s):
    data = s.encode('utf8')
    return pack('>H', len(data)) + data

def tag(kind, key, value):
    return bytes([kind]) + string(key) + value

def seq(kind, name, rows):
    return tag(9, name, pack('>Bi', kind, len(rows)) + b''.join(rows))

def point(key, xyz):
    return tag(9, key, pack('>Bi3i', 3, 3, *xyz))

def write_chunk(cx, cz, rows):
    palette, blocks, states = [], [], {}
    for (x, y, z), block in sorted(rows, key=lambda i: i[0][1]):
        if block not in states:
            states[block] = len(palette)
            key = block if isinstance(block, str) else 'ssjjrpg:rebirth_panel'
            desc = tag(8, 'Name', string(key))
            if isinstance(block, int):
                desc += tag(10, 'Properties', tag(8, 'height', string(str(block))) + b'\0')
            palette.append(desc + b'\0')
        blocks.append(point('pos', (x & 15, y - 60, z & 15)) + tag(3, 'state', pack('>i', states[block])) + b'\0')
    payload = (b'\x0a\0\0' + tag(3, 'DataVersion', pack('>i', 3465)) + point('size', (16, 21, 16)) +
               seq(10, 'palette', palette) + seq(10, 'blocks', blocks) + seq(10, 'entities', []) + b'\0')
    name = f'{cx}_{cz}.nbt'
    (BLOCKS / name).write_bytes(gzip.compress(payload, compresslevel=9, mtime=0))
    return name

# Inside faces of SCE player clips 1923, 1938..1959, 1989..2001 and
# 2021..2027. Keep the nominal centimetre measurements in the layout resource.
AREAS = json.loads((DATA / 'rebirth/geometry.json').read_text("utf8"))["areas"]
def grid(value):
    return math.floor(value*16+.5)/16

GATES = [(-42, -41, -42, -39, 4), (-3, -2, 39, 45, 4)]
NAV = [
    (-66,-116), (-66,-103), (-66,-63), (-66,-41), (-42,-41),
    (-32,-41), (-32,-11), (-53,-11), (-53,6), (-28,6),
    (-28,19), (-28,42), (-4,42), (48,42), (83,42),
]

def extent(box):
    a,b,c,d = box[:4]
    for x in range(a,b):
        for z in range(c,d):
            yield x,z

def rasterize(v, t, g):
    # Intersect vertical rays with the actual collision tops. This preserves the
    # original gradient on the ascent and the bevels around the four generators.
    objects = np.repeat(np.arange(len(g)), g[:,1])
    tri = v[t[:, :3], :3].astype('f8') * [.01,-.01,.01] + [0,0,34.5]
    n = np.cross(tri[:,1]-tri[:,0],tri[:,2]-tri[:,0])
    eligible = (t[:,3]==34) & (n[:,2] > .00001) & (objects >= 1923)
    result = defaultdict(list)
    for j in np.flatnonzero(eligible):
        q = tri[j]
        lo = np.ceil(q[:,:2].min(0)-.5).astype(int)
        hi = np.floor(q[:,:2].max(0)-.5).astype(int)
        if (hi < lo).any(): continue
        xx,zz = np.mgrid[lo[0]:hi[0]+1,lo[1]:hi[1]+1].reshape(2,-1)
        d = np.stack([xx+.5-q[0,0],zz+.5-q[0,1]])
        uv = np.linalg.inv((q[1:,:2]-q[:1,:2]).T) @ d
        ok = (uv.min(0) >= -1e-6) & (uv.sum(0) <= 1+1e-6)
        yy = q[0,2]+(q[1:,2]-q[0,2])@uv
        for x,z,y in zip(xx[ok],zz[ok],yy[ok]):
            result[int(x),int(z)].append((int(objects[j]),float(y)))
    return result

def structure(v,t,g):
    tops = rasterize(v,t,g)
    floor, space = {}, {}
    borders=set()
    for name,(_,x0,x1,z0,z1,ceiling) in AREAS.items():
        x0,x1,z0,z1=map(grid,(x0,x1,z0,z1))
        box=(math.floor(x0),math.ceil(x1),math.floor(z0),math.ceil(z1))
        for x,z in extent(box):
            if x<x0 or x+1>x1 or z<z0 or z+1>z1:
                borders.add((x,z))
            heights=tops.get((x,z),[])
            deck=64.0
            if name=="start":
                deck=max([y for k,y in heights if 1923<=k<=1924] or [63.696])
            if name in ("ramp","entry3"):
                deck=64+max(0,min(1,(x+2.20)/47.14))*4.5
            if name=="room3":
                deck=max([68.5]+[y for k,y in heights if 1923<=k<=1937 or 2046<=k<=2049 or 2104<=k<=2107])
            floor[x,z]=max(floor.get((x,z),0),grid(deck))
            top=math.floor(deck+5) if name=="ramp" else ceiling
            space[x,z]=min(space.get((x,z),81),top)
    # Corner and seam tiles are filled from the complement of all adjoining
    # rectangular volumes. Emit an edge only for a genuinely partial footprint.
    def footprint(x,z):
        mask=np.zeros((16,16),dtype='?')
        for _,x0,x1,z0,z1,_ in AREAS.values():
            if x>=x1 or x+1<=x0 or z>=z1 or z+1<=z0: continue
            i,j,k,l=[max(0,min(16,math.floor(d*16+.5))) for d in (x0-x,x1-x,z0-z,z1-z)]
            mask[i:j,k:l]=True
        return mask
    masks={p:footprint(*p) for p in borders}
    borders={p for p,mask in masks.items() if not mask.all()}
    blocked={p for p in borders if not masks[p][3:13,3:13].all()}
    for x,z in list(floor):
        for k,y in tops.get((x,z),[]):
            if 1976<=k<=1987 or 1948<=k<=1951 or 2042<=k<=2045:
                floor[x,z] = min(78,max(floor[x,z],round(y*16)/16))
    # Feed the same solid columns to the actor's corner visibility graph.
    # These twelve columns of the first room form rectangular footprints.
    with (DATA/'rebirth/columns.bin').open('wb') as nav:
        for object_id in range(1976,1988):
            cells=[p for p,rows in tops.items() if any(i==object_id and y>65 for i,y in rows)]
            x0,z0=np.min(cells,axis=0)
            x1,z1=np.max(cells,axis=0)+1
            assert len(cells)==(x1-x0)*(z1-z0)
            nav.write(pack('>4i',x0,z0,x1,z1))
    # The auxiliary towers are present in the reference overhead map too.
    for x0 in (24,120):
        for z0 in (-18,77):
            for pos in extent((x0,x0+24,z0,z0+25)):
                if pos not in floor:
                    floor[pos]=68.8125
                    space[pos]=79
    # Side-deck cover is part of the target challenge. 2078/79 enclose a
    # shorter console. Use the visible top rather than its oversized clip.
    for j in (828,833,*range(2082,2098)):
        mesh=v[t[g[j,0]:g[j,0]+g[j,1],:3].flatten(),:3]*[.01,-.01,.01]+[0,0,34.5]
        lo,hi=mesh.min(0),mesh.max(0)
        for x in range(round(lo[0]),round(hi[0])):
            for z in range(round(lo[1]),round(hi[1])):
                if (x,z) in floor:
                    floor[x,z]=max(floor[x,z],round(hi[2]*16)/16)
    voxels = {}
    for (x,z),y in floor.items():
        # Solid Minecraft substructure, with the final collision surface quantized
        # at 1/16 block. The detailed skin is drawn from the SCE triangles.
        voxels[x,61,z] = 'minecraft:polished_deepslate' if (x+z)%8 else 'minecraft:deepslate_tiles'
        for h in range(62,math.ceil(y)):
            voxels[x,h,z] = min(16,round(16*(y-h)))
        if (x,z) in borders:
            for h in range(math.ceil(y),space[x,z]):
                voxels[x,h,z]='ssjjrpg:rebirth_trim'
        voxels[x,space[x,z],z] = 16
        for dx,dz in ((1,0),(-1,0),(0,-1),(0,1)):
            nx,nz=x+dx,z+dz
            if (nx,nz) not in floor:
                for h in range(61,space[x,z]+1):
                    voxels[nx,h,nz]=16
    # Static collision placeholders for the five actuated platforms. Their
    # shapes follow one synced height, without thousands of block updates.
    for x,z in [(-27.30,42.35),(-14.34,29.39),(-14.34,55.30),(-40.25,55.30),(-40.25,29.39)]:
        for px in range(math.floor(x-3.855),math.ceil(x+3.855)):
            for pz in range(math.floor(z-3.855),math.ceil(z+3.855)):
                for h in range(64,68):
                    assert (px,h,pz) not in voxels
                    voxels[px,h,pz]='ssjjrpg:rebirth_lift'
    # Real full-collision translucent gate blocks, operable independently.
    for gate in GATES:
        for x,z in extent(gate):
            for h in range(64,64+gate[-1]):
                voxels[x,h,z]='ssjjrpg:rebirth_gate'
    region = defaultdict(list)
    for pos,block in voxels.items():
        assert 60 <= pos[1] < 81
        region[pos[0]//16,pos[2]//16].append((pos,block))
    names={write_chunk(cx,cz,blocks) for (cx,cz),blocks in sorted(region.items())}
    assert {p.name for p in BLOCKS.glob('*.nbt')} == names, 'Stale structure tiles'
    paths = []
    for gates in range(3):
        reached={NAV[0]}; q=deque([NAV[0]])
        def passable(x,z):
            return ((x,z) in floor and (x,z) not in blocked and floor[x,z]+1.8<=space[x,z] and
                    (voxels.get((x,64,z))!='ssjjrpg:rebirth_gate' or gates >= (1 if x==-42 else 2)))
        while q:
            x,z=q.popleft()
            for dx,dz in ((1,0),(-1,0),(0,-1),(0,1)):
                near=x+dx,z+dz
                if near not in reached and passable(*near) and abs(floor[near]-floor[x,z])<=.6:
                    reached.add(near);q.append(near)
        opened=[p in reached for p in (NAV[3],NAV[11],NAV[14])]
        assert opened == [True,gates>=1,gates>=2], (gates,opened)
        paths.append({'unlocked':gates,'rooms':opened,'walkable':len(reached)})
    return {'edge_columns':len(borders),'tiles':len(names),'blocks':len(voxels),'gate_blocks':sum(v=='ssjjrpg:rebirth_gate' for v in voxels.values()),'reachability':paths}

if __name__ == '__main__':
    verts, faces, objects, materials = source()
    report = dict(map=106004, vertices=len(verts), triangles=len(faces),
                  textured=export_model(verts, faces, materials), **structure(verts,faces,objects))
    print(report)
    (AUDIT/'structure.json').write_text(json.dumps(report,indent=2),'utf8')
