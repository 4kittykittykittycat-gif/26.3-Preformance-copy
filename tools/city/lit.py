import gzip,struct,sys,numpy as np,pickle,collections
f=gzip.open(sys.argv[1],'rb').read(); p=0
print('raw MB',len(f)/1e6)
def rd(fmt):
    global p
    s=struct.calcsize(fmt); v=struct.unpack_from(fmt,f,p)[0]; p+=s; return v
def st():
    global p
    n=rd('>H'); s=f[p:p+n].decode('utf-8','replace'); p+=n; return s
def pay(t):
    global p
    if t in(1,2,3,4,5,6): return rd('>'+'bhiqfd'[t-1])
    if t==7:
        n=rd('>i'); v=f[p:p+n]; p+=n; return v
    if t==8: return st()
    if t==9:
        e=rd('>b'); n=rd('>i'); return [pay(e) for _ in range(n)]
    if t==10:
        d={}
        while True:
            e=rd('>b')
            if e==0: return d
            k=st(); d[k]=pay(e)
    if t in(11,12):
        n=rd('>i'); w=4 if t==11 else 8
        v=np.frombuffer(f,'>i4' if t==11 else '>i8',n,p); p+=n*w; return v
rd('>b'); st(); r=pay(10)
print({k:v for k,v in r.items() if k!='Regions'} and r['Metadata'].keys(), r.get('MinecraftDataVersion'))
for n,g in r['Regions'].items():
    s=g['Size'];s=(s['x'],s['y'],s['z']);pal=g['BlockStatePalette'];b=max(2,int(len(pal)-1).bit_length())
    print('\n##',n,g['Position'],s,'palette',len(pal),'tiles',len(g['TileEntities']),'ents',len(g['Entities']))
    ls=g['BlockStates'].astype('<u8'); tot=abs(s[0]*s[1]*s[2])
    cnt=np.zeros(len(pal),np.int64)
    out=np.empty(tot,np.uint16); m=np.uint64((1<<b)-1)
    for a in range(0,tot,1<<22):
        i=np.arange(a,min(tot,a+(1<<22)),dtype=np.uint64)*np.uint64(b); w=(i>>np.uint64(6)).astype(np.int64); o=i&np.uint64(63)
        v=ls[w]>>o; h=o+np.uint64(b)>np.uint64(64); hi=np.minimum(w+1,len(ls)-1)
        v=np.where(h, v|(ls[hi]<<((np.uint64(64)-o)&np.uint64(63))), v)&m
        out[a:a+len(i)]=v
    cnt=np.bincount(out,minlength=len(pal)); names=[q['Name'].replace('minecraft:','') for q in pal]
    c=collections.Counter()
    for x,y in zip(names,cnt): c[x]+=int(y)
    print('nonair',tot-sum(c[k] for k in('air','cave_air','void_air','structure_void')),c.most_common(14))
    print('tiles',collections.Counter(t.get('id') or t.get('Id') for t in g['TileEntities']).most_common(20)); print('ents',collections.Counter(t.get('id') for t in g['Entities']).most_common(20))
    if len(sys.argv)>2: np.save('/tmp/m2_%s.npy'%n.replace(' ','_'),out.reshape(abs(s[1]),abs(s[2]),abs(s[0]))); pickle.dump((g['Position'],s,pal,g['TileEntities'],g['Entities']),open('/tmp/m2_%s.pkl'%n.replace(' ','_'),'wb'))
