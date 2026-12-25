import sys,pickle,json,re,zipfile,struct,zlib,numpy as np
m=sys.argv[1]; pal,W,D,Y,x0,z0=pickle.load(open(m+'/meta.pkl','rb')); z=zipfile.ZipFile('/tmp/client.jar')
def model(n):
    try: j=json.loads(z.read('assets/minecraft/models/'+n.replace('minecraft:','')+'.json'))
    except KeyError: return {}
    t=model(j['parent']) if 'parent' in j else {}; t.update(j.get('textures',{})); return t
have=set(x[len('assets/minecraft/textures/'):-4] for x in z.namelist() if x.startswith('assets/minecraft/textures/block/') and x.endswith('.png'))
def tex(name,props):
    if name=='water': return ['block/water_still']*3
    if name=='lava': return ['block/lava_still']*3
    try:
        bs=json.loads(z.read(f'assets/minecraft/blockstates/{name}.json'))
        if 'variants' in bs:
            v=None
            for k,x in bs['variants'].items():
                if all(p in props for p in k.split(',') if p): v=x; break
            v=v or list(bs['variants'].values())[0]
        else: v=bs['multipart'][0]['apply']
        v=v[0] if isinstance(v,list) else v; t=model(v['model']); lying=v.get('x',0) in(90,270)
    except (KeyError,IndexError): t={}; lying=False
    def pick(*keys):
        for k in list(keys)+[q for q in t if q!='particle']+['particle']:
            x=t.get(k)
            for _ in range(9):
                if isinstance(x,dict): x=x.get('sprite') or list(x.values())[0]
                if x is None or not x.startswith('#'): break
                x=t.get(x[1:])
            if x and not x.startswith('#'):
                x=x.replace('minecraft:','')
                if x in have: return x
        return 'block/stone'
    top,side,bot=pick('up','top','end','all'),pick('north','side','wall','all','texture'),pick('down','bottom','end','all')
    if lying: top=bot=side
    return [top,side,bot]
mats={}; ids=np.zeros((len(pal),3),'<u2'); cache={}
for i,s in enumerate(pal):
    n,_,p=s.partition('['); 
    if not n: continue
    if s not in cache: cache[s]=tex(n,p.rstrip(']').split(','))
    t=cache[s]
    for k in range(3):
        tint=3 if n=='water' else 1 if n=='grass_block' and k==0 else 2 if re.search('leaves',n) and not re.search('azalea|cherry|pale',n) else 0
        ids[i,k]=mats.setdefault((t[k],tint),len(mats))
ids.tofile(m+'/mat.bin'); pickle.dump(list(mats),open(m+'/mats.pkl','wb')); print(m,len(mats),'textures')
