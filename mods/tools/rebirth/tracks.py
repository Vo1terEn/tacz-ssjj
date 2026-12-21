"""Decode the supplied Unity AnimationClip bindings used by animated FX meshes."""
from functools import lru_cache
from zlib import crc32
import json
import numpy as np
from prefabs import SOURCE

# Animation clips observed in the original prefab Animator hierarchies.
DURATION={
    'A1_liu':3.,
    'A3_huimeijuneng_nengliangzhu':5.,
    'A3_huimeijuneng_nengliangzhu_xiaosan':1.,
    'A3_huimeijuneng_nengliangqiu_yaohuang':2.,
    'A3_zhan_jiguangjian':1.7,
    'A3_zhan_pizhan':5.36666679,
}

def streamed(data,times):
    packed=np.array(data['data'],dtype='<u4')
    floats=packed.view('<f4')
    keys=[[] for _ in range(data['curveCount'])]
    i=0
    while i<len(packed):
        t=float(floats[i]); n=int(packed[i+1]); i+=2
        for _ in range(n):
            slot=int(packed[i])
            if -1<t<10000:keys[slot].append((t,*map(float,floats[i+1:i+5])))
            i+=5
    result=[]
    for frames in keys:
        assert frames
        values=[]
        for t in times:
            idx=max(0,np.searchsorted([p[0] for p in frames],t,side='right')-1)
            key,a,b,c,d=frames[idx]
            dt=0 if idx==len(frames)-1 else max(0,t-key)
            value=((a*dt+b)*dt+c)*dt+d
            values.append(value if np.isfinite(value) else d)
        result.append(np.array(values))
    return result

@lru_cache(None)
def tracks(name,frames):
    src=next(SOURCE.glob(f'rpg*/结构数据_JSON/*/AnimationClip/{name}__*.json'))
    data=json.loads(src.read_text('utf8'))
    t=np.linspace(0,DURATION[name],frames)
    clip=data['m_MuscleClip']['m_Clip']['data']
    assert clip['m_DenseClip']['m_CurveCount']==0
    samples=streamed(clip['m_StreamedClip'],t)
    samples.extend(np.full(frames,c) for c in clip['m_ConstantClip']['data'])
    out={}
    idx=0
    for b in data['m_ClipBindingConstant']['genericBindings']:
        attr=b['attribute']
        n={1:3,2:4,3:3,4:3}[attr] if b['typeID']==4 else 1
        out[b['path'],attr]=np.array(samples[idx:idx+n]).T
        idx+=n
    assert idx==len(samples)
    return out

def animate(q,files,size,colour,uv,delta,life):
    if q['custom'] or q['ps']:return life,None
    names=[files[str(x['m_GameObject']['m_PathID'])].stem.rsplit('__',1)[0] for x in q['chain']]
    for i,name in enumerate(names):
        if name not in DURATION:continue
        tr=tracks(name,len(size))
        for j in range(i+1,len(names)):
            path=crc32('/'.join(names[i+1:j+1]).encode())
            # Translation is inherited by child meshes. Position keys replace
            # the corresponding static local position, in source centimetres.
            if (path,1) in tr:
                local=list(q['chain'][j]['m_LocalPosition'].values())
                delta+=(tr[path,1]-local)*.01
            if (path,3) in tr:
                local=np.array(list(q['chain'][j]['m_LocalScale'].values()))
                size*=tr[path,3]/np.where(local==0,1,local)
            if j!=len(names)-1:continue
            for prop,dest in [('_MainTex_ST',uv),('_TintColor',colour),('_Color',colour)]:
                code=crc32(prop.encode()) & 0xfffffff
                if prop=='_TintColor':code+=0x40000000
                if prop=='_Color':code+=0x40000000
                for k in range(4):
                    arr=tr.get((path,code+(k<<28)))
                    if arr is not None:dest[:,k]=arr[:,0]*(2 if prop=='_TintColor' else 1)
        return DURATION[name],name
    return life,None
