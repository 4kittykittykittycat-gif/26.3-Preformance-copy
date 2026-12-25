# det.py map : the small and part-block things near the cameras, by their own models -> det.bin (run after mats.py, which it adds textures to)
import sys,pickle,json,re,zipfile,struct,math,numpy as np
m=sys.argv[1]; NEAR=72; MOST=int(sys.argv[2]) if len(sys.argv)>2 else 90000
pal,W,D,Y,x0,z0=pickle.load(open(m+'/meta.pkl','rb')); z=zipfile.ZipFile('/tmp/client.jar'); mats=pickle.load(open(m+'/mats.pkl','rb')); ids={k:i for i,k in enumerate(mats)}
have=set(x[len('assets/minecraft/textures/'):-4] for x in z.namelist() if x.startswith('assets/minecraft/textures/block/') and x.endswith('.png'))
mc={}
def model(n):
    n=n.replace('minecraft:','')
    if n in mc: return mc[n]
    try: j=json.loads(z.read('assets/minecraft/models/'+n+'.json'))
    except KeyError: return {'textures':{},'elements':[]}
    p=model(j['parent']) if 'parent' in j else {'textures':{},'elements':[]}
    t=dict(p['textures']); t.update(j.get('textures',{})); mc[n]={'textures':t,'elements':j.get('elements') or p['elements']}; return mc[n]
def res(t,k):
    for _ in range(12):
        if isinstance(k,dict): k=k.get('sprite') or list(k.values())[0]
        if k is None: return None
        if not k.startswith('#'): return k.replace('minecraft:','')
        k=t.get(k[1:])
def ok(when,p):
    if 'OR' in when: return any(ok(w,p) for w in when['OR'])
    if 'AND' in when: return all(ok(w,p) for w in when['AND'])
    return all(p.get(k,'') in str(v).lower().split('|') for k,v in when.items())
def applies(s):
    n,_,q=s.partition('['); p=dict(x.split('=') for x in q.rstrip(']').split(',') if '=' in x)
    try: bs=json.loads(z.read(f'assets/minecraft/blockstates/{n}.json'))
    except KeyError: return []
    if 'variants' in bs:
        for k,v in bs['variants'].items():
            if all(p.get(a.split('=')[0],a.split('=')[1])==a.split('=')[1] for a in k.split(',') if a): return [v[0] if isinstance(v,list) else v]
        return []
    out=[]
    for part in bs['multipart']:
        if 'when' not in part or ok(part['when'],p): a=part['apply']; out.append(a[0] if isinstance(a,list) else a)
    return out
DIR={'down':(0,-1,0),'up':(0,1,0),'north':(0,0,-1),'south':(0,0,1),'west':(-1,0,0),'east':(1,0,0)}
def corners(d,a,b):
    x0,y0,z0_=a; x1,y1,z1=b   # top-left, bottom-left, bottom-right, top-right as seen from outside
    return {'down':[(x0,y0,z1),(x0,y0,z0_),(x1,y0,z0_),(x1,y0,z1)],'up':[(x0,y1,z0_),(x0,y1,z1),(x1,y1,z1),(x1,y1,z0_)],
     'north':[(x1,y1,z0_),(x1,y0,z0_),(x0,y0,z0_),(x0,y1,z0_)],'south':[(x0,y1,z1),(x0,y0,z1),(x1,y0,z1),(x1,y1,z1)],
     'west':[(x0,y1,z0_),(x0,y0,z0_),(x0,y0,z1),(x0,y1,z1)],'east':[(x1,y1,z1),(x1,y0,z1),(x1,y0,z0_),(x1,y1,z0_)]}[d]
def autouv(d,a,b):
    x0,y0,z0_=a; x1,y1,z1=b
    return {'down':(x0,16-z1,x1,16-z0_),'up':(x0,z0_,x1,z1),'north':(16-x1,16-y1,16-x0,16-y0),'south':(x0,16-y1,x1,16-y0),'west':(z0_,16-y1,z1,16-y0),'east':(16-z1,16-y1,16-z0_,16-y0)}[d]
def turn(p,axis,deg,o=(8,8,8)):
    r=math.radians(deg); c,s=math.cos(r),math.sin(r); x,y,zz=(p[i]-o[i] for i in range(3))
    if axis=='x': y,zz=y*c-zz*s,y*s+zz*c
    elif axis=='y': x,zz=x*c+zz*s,-x*s+zz*c
    else: x,y=x*c-y*s,x*s+y*c
    return (x+o[0],y+o[1],zz+o[2])
def quads(s):
    n=s.split('[')[0]; out=[]
    for ap in applies(s):
        md=model(ap['model']); rx,ry=ap.get('x',0),ap.get('y',0)
        for e in md['elements']:
            for d,f in e['faces'].items():
                tex=res(md['textures'],f['texture'])
                if tex not in have: continue
                uv=f.get('uv') or autouv(d,e['from'],e['to']); r=f.get('rotation',0)//90
                c=corners(d,e['from'],e['to']); t=[(uv[0],uv[1]),(uv[0],uv[3]),(uv[2],uv[3]),(uv[2],uv[1])]; t=t[r:]+t[:r] if r else t
                rot=e.get('rotation')
                if rot and 'axis' in rot:
                    k=1/math.cos(math.radians(rot['angle'])) if rot.get('rescale') else 1; o=rot['origin']
                    def sc(p): return tuple(p[i] if 'xyz'[i]==rot['axis'] else (p[i]-o[i])*k+o[i] for i in range(3))
                    c=[sc(turn(p,rot['axis'],rot['angle'],o)) for p in c]
                c=[turn(turn(p,'x',-rx),'y',-ry) for p in c]
                nrm=tuple(round(v) for v in turn(turn(DIR[d],'x',-rx,(0,0,0)),'y',-ry,(0,0,0)))
                cull=f.get('cullface'); cn=tuple(round(v) for v in turn(turn(DIR[cull],'x',-rx,(0,0,0)),'y',-ry,(0,0,0))) if cull in DIR else None
                shade=1.0 if e.get('shade_direction_override')=='up' or e.get('shade') is False else {(0,1,0):1,(0,-1,0):.5}.get(nrm,.6 if nrm[0] else .8)
                tint=0
                if 'tintindex' in f: tint=3 if 'water' in n else 1 if re.search('grass|fern|sugar_cane|stem|petals|clover|bush',n) else 2
                key=(tex,tint)
                if key not in ids: ids[key]=len(mats); mats.append(key)
                out.append((ids[key],shade,cn,c,t))
    return out
w=np.memmap(m+'/w.bin','<u2','r',shape=(Y,D,W)); s=np.memmap(m+'/seen.bin',np.uint8,'r+',shape=(Y,D,W)); lit=np.memmap(m+'/lit.bin',np.uint8,'r',shape=(Y,D,W)); kind=np.fromfile(m+'/kind.bin',np.uint8)
cams=np.loadtxt(m+'/cams.txt',ndmin=2); ys,zs,xs=np.nonzero(np.asarray(s)&64); print(m,len(ys),'small things seen')
P=np.stack([xs,ys,zs],1)+.5; best=np.full(len(P),1e9)
for c in cams: best=np.minimum(best,((P-c)**2).sum(1))
order=np.argsort(best); done=0; Q={}; groups={}; total=0
off=[(1,0,0),(-1,0,0),(0,1,0),(0,-1,0),(0,0,1),(0,0,-1)]
for i in order:
    if total>=MOST: break
    done+=1
    x,y,zz=int(xs[i]),int(ys[i]),int(zs[i]); st=int(w[y,zz,x])
    if st not in Q: Q[st]=quads(pal[st])
    L=int(lit[y,zz,x])
    for a,b,c in off:
        if 0<=x+a<W and 0<=y+b<Y and 0<=zz+c<D: L=max(L,int(lit[y+b,zz+c,x+a])-1)
    l=max(3,L)/15; l=.05+.95*l/(4-3*l)
    g=groups.setdefault((zz>>4,x>>4,y>>4),[])
    for mat,shade,cn,c,t in Q[st]:
        if cn:
            a,b,e=x+cn[0],y+cn[1],zz+cn[2]
            if 0<=a<W and 0<=b<Y and 0<=e<D and kind[w[b,e,a]]==1 and not re.search('leaves|glass',pal[int(w[b,e,a])]): continue
        r=struct.pack('>HB',mat,max(0,min(255,round(shade*l*255))))
        for p in c: r+=struct.pack('>HHH',*[max(0,round((v+o)*32)+1024) for v,o in zip(p,((x&15)*16,(y&15)*16,(zz&15)*16))])
        for u in t: r+=struct.pack('BB',*[max(0,min(128,round(v*8))) for v in u])
        g.append(r); total+=1
# what there was no room for goes back to being whole blocks, or nothing if it's small
left=order[done:]; s[ys[left],zs[left],xs[left]]&=63; part=left[kind[np.asarray(w)[ys[left],zs[left],xs[left]]]==2]; s[ys[part],zs[part],xs[part]]|=0x37; print(m,len(part),'part blocks left whole')
with open(m+'/det.bin','wb') as f:
    for (gz,gx,gy),g in sorted(groups.items()):
        g=g[:65535]; f.write(struct.pack('>BBBH',gx,gz,gy,len(g))+b''.join(g))
pickle.dump(mats,open(m+'/mats.pkl','wb')); print(m,total,'quads,',len(mats),'textures; without a model:',sorted({pal[k].split('[')[0] for k in Q if not Q[k]})[:20])
