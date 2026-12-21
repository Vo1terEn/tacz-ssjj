"""Compile the supplied attachment, mesh, material and colour/size curves.

Run prefabs.py first. Unity ParticleSystems and the separate Wooduan
ParticleNumber format are both used in 106004. No random texture matching.
The runtime draws a bounded, deterministic sample of each emitter.
"""
from prefabs import AUDIT, SOURCE, RES
from hashlib import sha256
from tracks import animate
from struct import pack
import json
import math
import numpy as np

N=33
T=np.linspace(0.,1.,N)
TEX=RES/'textures/rebirth/fx'
CLIPS={
    1:'4tiaopi_jiguangzheng 4tiaopi_tuidong 2jiguangjian_jianshen 2jiguangjian_daoguang 5cuihuidaji_daopo 5cuihuidaji_xuli',
    2:'boss37_04_guangquan skill1_tou changjing_jiguang changjing_xuli pugong_dandao pugong_dandaobaozha skill1_juneng skill1_shexian skill1_qiu skill1_huohua skill4_hudun skill4_hd_shouji skill4_hd_posui skill4_dandao',
    3:'zhuzi_blue zhuzi_green zhuzi_red zhuzi_purple dishu_green dishu_red dishu_purple boss_texing_dishu_blue qipao qipaobaozha bazi bazi_baozha zhan_jiguangjian zhan_pizhan_jian zhan_pizhan skill1_huoyan skill1_nengliangzhu skill2_nengliangqiu skill2_nengliangdan skill2_nengliangdanbaozha skill2_nengliangqiu_yaohuang skill2_nengliangqiubaozha skill2_nengliangzhu skill2_nengliangzhuxiaosan skill3_dandao skill3_dandaobaozha skill4_dimian skill4_dandao skill4_baodian skill4_zadi'
}
def vector(d):
    return np.array(list(d.values()),dtype=float)

def transform(t):
    x,y,z,w=vector(t['m_LocalRotation'])
    m=np.eye(4)
    m[:3,:3]=np.array([
        [1-2*(y*y+z*z),2*(x*y-z*w),2*(x*z+y*w)],
        [2*(x*y+z*w),1-2*(x*x+z*z),2*(y*z-x*w)],
        [2*(x*z-y*w),2*(y*z+x*w),1-2*(x*x+y*y)]])*vector(t['m_LocalScale'])
    m[:3,3]=vector(t['m_LocalPosition'])
    return m

def rgb(value):
    return np.array([(value>>16)&255,(value>>8)&255,value&255])/255

def unity(d):
    if d['minMaxState']==3:return (d['scalar']+d['minScalar'])/2
    return d['scalar']

def curve(d):
    keys=d['maxCurve']['m_Curve']
    if not keys or d['minMaxState']==0:return np.full(N,unity(d))
    return np.interp(T,[q["time"] for q in keys],[q["value"] for q in keys])*d['scalar']

def wd(v):
    if v['oneDType']==2:return (v['_min']+v['_max'])/2
    if v['oneDType']==1 and v['_anchors']:return v['_anchors'][0]['_value']*v['_maxCurveAnchorValue']
    return v['_value']

def geometry(path):
    if not path or path.suffix!='.obj':return np.empty((0,5))
    verts,uv,faces=[],[],[]
    for line in path.read_text('utf8').splitlines():
        q=line.split()
        if not q:continue
        if q[0]=='v':verts.append([-float(q[1]),float(q[2]),float(q[3])])
        if q[0]=='vt':uv.append([float(q[1]),1-float(q[2])])
        if q[0]=='f':
            assert len(q)==4
            faces.extend([[int(i)-1 for i in v.split('/')[:2]] for v in q[1:]])
    if not faces or not uv:return np.empty((0,5))
    ids=np.array(faces)
    return np.hstack((np.array(verts)[ids[:,0]],np.array(uv)[ids[:,1]]))

def u16(s):
    data=s.encode('ascii')
    return pack('>H',len(data))+data

def encode(bank,key,q,idx):
    tex=bank.get(str(q['tex']))
    if tex is None or tex.suffix!='.png' or not q['active']:return None
    p,c=q['ps'],q['custom']
    mode=q['renderer'].get('m_RenderMode',-1)
    mat=q['props']
    floats=dict(mat['m_Floats'])
    cols=rows=count=1
    delay=0
    life=1
    loop=True
    offset=np.zeros(3)
    velocity=np.zeros(3)
    xform=np.eye(4)
    # The root is placed by the event. Apply all child transforms in order.
    for t in q['chain'][1:]:xform=xform@transform(t)
    mesh=geometry(bank.get(str(q['mesh'])))
    size=np.ones((N,3))
    colour=np.ones((N,4))
    angle=np.zeros(N)
    opacity=1.
    if c:
        life=wd(c['lifeTime'])
        delay=max(0,wd(c['startTime']))
        loop=bool(c['loop'])
        colour[:,:3]=rgb(c['color']['_value'])
        colour[:,3]=wd(c['alpha'])
        if c['hasGradientColorEffector']:
            if c['_alphas']:
                colour[:,3]*=np.interp(T*255,c['_alphaRatios'],c['_alphas'])
            if c['_colors'] and not c['JustAlpha']:
                colors=np.asarray([rgb(x) for x in c['_colors']])
                for j in range(3):colour[:,j]*=np.interp(T*255,c['_colorRatios'],colors[:,j])
        if c['hasAlphaEffector'] and c['_alphalst']:
            colour[:,3]*=np.interp(T,c['_alphakeyFrameLifeTime'],c['_alphalst'])
        for j,k in enumerate('XYZ'):
            size[:,j]*=wd(c['sizeX' if c['uniformScale_'] else 'size'+k])
            if c['hasSizeEffector'] and c['_size'+k]:
                size[:,j]*=np.interp(T,c['_keyFrameLifeTime'],c['_size'+k])
        angle[:]=np.deg2rad(wd(c['rot'])+wd(c['rotvelocity'])*life*T)
        if c['hasSpriteSheetEffector']:
            cols=max(1,c['columns'])
            rows=max(1,c['rows'])
        count=max(1,min(3 if len(mesh) else 6,c['ParticleNumber']))
        if not c['isShow'] or c['ParticleNumber']==0 or not size.max():return None
    elif p:
        a=p['InitialModule']
        delay=unity(p['startDelay'])
        life=unity(a['startLifetime'])
        loop=bool(p['looping'])
        em=p['EmissionModule']
        rate=unity(em['rateOverTime'])
        burst=max([unity(b['countCurve']) for b in em['m_Bursts']] or [0])
        count=max(1,min(2 if len(mesh) else 5,round(max(rate*life,burst))))
        colour[:]=vector(a['startColor']['maxColor'])
        g=p['ColorModule']
        if g['enabled']:
            grad=g['gradient']['maxGradient']
            for j,k in enumerate("rgba"):
                times='c' if j!=3 else 'a'
                n=grad['m_NumColorKeys' if j!=3 else 'm_NumAlphaKeys']
                if n:colour[:,j]*=np.interp(T*65535,[grad[f'{times}time{i}'] for i in range(n)],
                                        [grad[f'key{i}'][k] for i in range(n)])
        sm=p['SizeModule']
        for j,k in enumerate(('startSize','startSizeY','startSizeZ')):
            size[:,j]*=unity(a[k] if a.get('size3D') else a['startSize'])
            if sm['enabled']:size[:,j]*=curve(sm[('curve','y','z')[j] if sm['separateAxes'] else 'curve'])
        angle[:]=unity(a['startRotation'])
        if p['RotationModule']['enabled']:angle+=np.cumsum(curve(p['RotationModule']['curve']))*life/(N-1)
        uv=p['UVModule']
        if uv['enabled']:cols,rows=uv['tilesX'],uv['tilesY']
        sh=p['ShapeModule']
        if sh['enabled']:
            offset=vector(sh['m_Position'])
            velocity[2]=unity(a['startSpeed'])
    elif not len(mesh):return None
    colors=dict(mat['m_Colors'])
    if '_TintColor' in colors:colour*=vector(colors['_TintColor'])*2
    if '_Color' in colors:colour*=vector(colors['_Color'])
    if life<=0 or not colour[:,3].max():return None
    # Limit overlapping samples and keep bright sprites readable in SDR.
    if count>1:opacity=1/math.sqrt(count)
    colour[:,3]*=opacity
    matrix=xform[:3,:3]
    position=(xform[:3,3]+matrix@offset)*.01
    velocity=matrix@velocity*.01
    # Plane local X is longitudinal for the Wooduan lineLink format.
    # Per-metre length is defined by particleEffectConfig unitLengthScale.
    line=key in ('changjing_jiguang','skill1_shexian')
    if key=='skill2_nengliangdan' and q['name'] in ('huohua','huohua01'):
        # Built-in quad 10210. Both local Y axes point down the tail (-X),
        # while their local X axes are perpendicular (-Z and +Y). Bake the
        # transforms as two planes so both follow the turning bullet in 3D.
        assert q['mesh']==10210 and mode==14 and not len(mesh)
        axes=matrix/np.linalg.norm(matrix,axis=0)
        assert np.allclose(axes[:,1],[-1,0,0],atol=1e-5) and np.allclose(angle,0)
        quad=np.array([[-.5,.5,0,0,0],[.5,.5,0,1,0],[.5,-.5,0,1,1],[-.5,-.5,0,0,1]])
        mesh=quad[[0,1,2,0,2,3]].copy()
        size=size@np.abs(np.rint(axes)).T
    if len(mesh):
        mesh[:,:3]=mesh[:,:3]@matrix.T*.01
        if line:
            dx=np.ptp(mesh[:,0])
            if dx>1:
                # Normalise independently of the authored end-cap overhang.
                mesh[:,0]/=dx
                if mesh[:,0].mean()<0:mesh[:,0]*=-1
                size[:,0]=1
                position[0]=0
        mode=4
    else:
        size*=np.linalg.norm(matrix,axis=0)*.01
        if line:position[0]/=10
        if mode in (14,2):mode=2
        elif mode in (11,1):mode=1
        else:mode=0
    flags=int(loop)+2*int(floats.get('_BlendDst',1)==10 or '_Cutoff' in floats)
    data=tex.read_bytes()
    name='p_'+sha256(data).hexdigest()[:16]
    (TEX/(name+'.png')).write_bytes(data)
    uv=np.tile(np.asarray([1.,1.,0.,0.]),(N,1))
    delta=np.zeros((N,3))
    life,animation=animate(q,bank,size,colour,uv,delta,life)
    if animation and animation.endswith(('nengliangzhu','xiaosan')):flags &= ~1
    keys=np.hstack([size,colour,angle[:,None],uv,delta]).astype('>f4')
    assert np.isfinite(keys).all() and np.isfinite(mesh).all()
    record=u16(name)+pack('>5B8fi',mode,flags,count,cols,rows,delay,life,*position,*velocity,len(mesh))
    record+=keys.tobytes()+mesh.astype('>f4').tobytes()
    extent=np.zeros(3) if not len(mesh) else np.ptp(mesh[:,:3],axis=0)*size.max(0)
    info=dict(file=name,clip=animation,source=tex.name,child=q['name'],path=idx,mesh=q['mesh'],material=q['material'],
              texture=q['tex'],mode=mode,samples=count,seconds=round(life,3),delay=round(delay,3),
              position=position.round(3).tolist(),span=(extent if len(mesh) else size.max(0)).round(3).tolist())
    return record,info

def build():
    records=[]
    index={}
    for phase,clips in CLIPS.items():
        src=json.loads((AUDIT/f'bindings{phase}.json').read_text('utf8'))
        bank={k:SOURCE/v for k,v in src['files'].items()}
        for key in clips.split():
            parts=[]
            name=str(phase)+'/'+key
            index[name]=[]
            for i,q in enumerate(src['effects'][key]):
                row=encode(bank,key,q,i)
                if row:
                    parts.append(row[0])
                    index[name].append(row[1])
            assert parts,key
            records.append(u16(name)+pack('>i',len(parts))+b''.join(parts))
    raw=b'FX02'+pack('>ii',N,len(records))+b''.join(records)
    (RES/'rebirth/particles.bin').write_bytes(raw)
    (AUDIT/'particles.json').write_text(json.dumps(index,ensure_ascii=False,indent=1),'utf8')
    print(len(records),'prefabs',sum(map(len,index.values())),'layers',len(raw),'bytes')

if __name__=='__main__': build()
