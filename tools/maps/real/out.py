import sys,pickle,struct,zlib
m=sys.argv[1]; pal,W,D,Y,x0,z0=pickle.load(open(m+'/meta.pkl','rb')); mats=pickle.load(open(m+'/mats.pkl','rb'))
b=struct.pack('>HHHH',x0,z0,{'city':16,'prison':0,'council':48}[m],len(mats))
for n,t in mats: e=n.encode(); b+=bytes([t,len(e)])+e
b+=struct.pack('>HH',W,D)+open(m+'/quads.bin','rb').read()
c=zlib.compress(b,9); p='/home/claude/26.3-preformance-copy/app-web/src/main/web/unstable/mission/'+m+'.real'; open(p,'wb').write(c); print(m,len(b),len(c))
