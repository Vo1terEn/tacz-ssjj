"""Read the original 106004 prefab relationships. A texture is selected via
renderer -> material -> m_MainTex PathID, never by visual similarity."""
from pathlib import Path
from collections import defaultdict
import json
import re

DEV = Path(__file__).resolve().parents[2]
SOURCE = DEV.parent / '重生之战地图数据' / '05_Boss数据'
RES = DEV / 'src/main/resources/assets/ssjjrpg'
AUDIT = DEV / 'build/rebirth'

def identity(path):
    return int(path.stem.rsplit('__',1)[1])

def pid(ref):
    return ref.get('m_PathID',0)

def label(file):
    return file.name.rsplit('__',1)[0] if file else ''

class Bank:
    def __init__(self,phase):
        self.phase=phase
        folder=SOURCE/f'rpg_1060040{phase}'
        self.files={}
        self.by_type=defaultdict(dict)
        self.effects={}
        self.group=defaultdict(list)
        self.names={}
        for sub in ['结构数据_JSON','贴图_PNG','独立网格_OBJ']:
            for p in (folder/sub).rglob('*__*.*'):
                self.files[identity(p)]=p
                if p.suffix!='.json':continue
                kind=p.parent.name
                if kind in ('GameObject','Transform','Material','ParticleSystem','ParticleSystemRenderer','MeshRenderer','MeshFilter','MonoBehaviour','SkinnedMeshRenderer'):
                    self.by_type[kind][identity(p)]=data=json.loads(p.read_text('utf8'))
                    if 'm_GameObject' in data:self.group[pid(data['m_GameObject'])].append((kind,data))
                    if kind=='GameObject':self.names[identity(p)]=data['m_Name']
        for i,t in self.by_type['Transform'].items():
            if not pid(t['m_Father']):
                key=self.names[pid(t['m_GameObject'])]
                rows=list(self._walk(i,[]))
                if rows:self.effects[key]=rows

    def _walk(self,index,parents):
        t=self.by_type['Transform'][index]
        obj=pid(t['m_GameObject'])
        chain=parents+[t]
        pairs=self.group[obj]
        d=dict(pairs)
        renderer=d.get('ParticleSystemRenderer') or d.get('MeshRenderer') or d.get('SkinnedMeshRenderer')
        custom=next((ob for kind,ob in pairs if kind=='MonoBehaviour' and 'ParticleNumber' in ob),None)
        if custom:
            renderer=dict(m_Mesh=custom['mesh'],m_Materials=[custom['mater']],m_RenderMode=10+custom['billboardType'],
                          m_Enabled=custom['m_Enabled'])
        if renderer and renderer['m_Enabled']:
            mesh=pid(d.get('MeshFilter',renderer).get('m_Mesh',{}))
            for item in renderer['m_Materials'][:1]:
                mat=pid(item)
                if not mat:continue
                props=self.by_type['Material'].get(mat,{}).get('m_SavedProperties',{})
                textures={key:pid(val['m_Texture']) for key,val in props.get('m_TexEnvs',[]) if pid(val['m_Texture'])}
                tex=textures.get('_MainTex',next(iter(textures.values()),0))
                yield dict(name=self.names[obj],chain=chain,renderer=renderer,ps=d.get('ParticleSystem'),
                           custom=custom,material=mat,props=props,tex=tex,mesh=mesh,textures=textures,
                           active=all(self.by_type['GameObject'][pid(x['m_GameObject'])]['m_IsActive'] for x in chain))
        for child in t['m_Children']:
            if pid(child) in self.by_type['Transform']:yield from self._walk(pid(child),chain)

    def report(self):
        out={}
        for key,items in sorted(self.effects.items()):
            rows=out[key]=[]
            for q in items:
                row=dict(name=q['name'],texture=label(self.files.get(q['tex'])),
                    mesh=label(self.files.get(q['mesh'])),mat=label(self.files.get(q['material'])),
                    mode=q['renderer'].get('m_RenderMode',-1),active=q['active'])
                if q['ps']:
                    ps=q['ps']
                    row.update(duration=round(ps['lengthInSec'],3),loop=ps['looping'],
                        size=round(ps['InitialModule']['startSize']['scalar'],3),
                        life=round(ps['InitialModule']['startLifetime']['scalar'],3))
                elif q['custom']:
                    fx=q['custom']
                    row.update(duration=round(fx['playTime'],3),loop=fx['loop'],
                        size=round(fx['sizeX']['_value'],3),life=round(fx['lifeTime']['_value'],3))
                rows.append(row)
        return out

if __name__=='__main__':
    AUDIT.mkdir(exist_ok=True,parents=True)
    for phase in range(1,4):
        bank=Bank(phase)
        report=bank.report()
        with (AUDIT/f'bindings{phase}.json').open('w',encoding='utf8') as handle:
            json.dump(dict(effects=bank.effects,files={i:str(p.relative_to(SOURCE)) for i,p in bank.files.items()}),handle,ensure_ascii=False)
        (AUDIT/f'prefabs{phase}.json').write_text(json.dumps(report,ensure_ascii=False,indent=1),'utf8')
        for key,items in report.items():
            active=[it for it in items if it['active']]
            if active:
                print(key,len(active),','.join(dict.fromkeys(it['texture'] or '?' for it in active)))
