# prep.py map base x0 z0 x1 z1 : crops a region from its zip into w.bin; kind.bin; states.pkl
import zipfile,struct,sys,re,pickle,numpy as np
m=sys.argv[1]; x0,z0,x1,z1=map(int,sys.argv[2:6]); out=sys.argv[6]
z=zipfile.ZipFile(f'/home/claude/26.3-preformance-copy/app-web/src/main/web/unstable/mission/{m}.zip'); pal=z.read('palette.txt').decode().split('\n')
T=64; Y=0; tiles={}
for n in z.namelist():
    p=n.split('/')
    if len(p)==2 and p[0]=='t':
        tx,tz=map(int,p[1].split('_'))
        if tx*T<x1 and tx*T+T>x0 and tz*T<z1 and tz*T+T>z0: b=z.read(n); f,h=struct.unpack('>HH',b[:4]); tiles[tx,tz]=(f,h,b); Y=max(Y,f+h)
W,D=x1-x0,z1-z0; w=np.zeros((Y,D,W),'<u2')
for (tx,tz),(f,h,b) in tiles.items():
    a=np.frombuffer(b,np.uint8,offset=4); a=a[:h*T*T*2].reshape(2,h,T,T); t=a[0].astype(np.uint16)|a[1].astype(np.uint16)<<8
    ax,az=tx*T-x0,tz*T-z0; sx,sz=max(0,-ax),max(0,-az); ex,ez=min(T,W-ax),min(T,D-az)
    w[f:f+h,az+sz:az+ez,ax+sx:ax+ex]=t[:,sz:ez,sx:ex]
PAD={'city':12,'prison':14,'council':4}[m]; st=[i for i,q in enumerate(pal) if q=='stone'][0]; w=np.concatenate([np.full((PAD,D,W),st,'<u2'),w]); Y+=PAD
w.tofile(out+'/w.bin')
skip="torch|lantern|_rod|chain|banner|sign|button|rail|carpet|flower|_bush|^bush|pot|lever|_pane|iron_bars|tripwire|tulip|poppy|daisy|cobweb|candle|fern|dandelion|cornflower|allium|orchid|bluet|fence|ladder|trapdoor|coral|pickle|bell|short_grass|tall_grass|vine|pointed_dripstone|lectern|brewing|campfire|hopper|sapling|seagrass|kelp$|_door|head|skull|cactus_flower|sugar_cane|lily_pad|snow$|petals|mushroom$|roots$|sprouts|amethyst_cluster|_bud|end_rod|conduit|scaffolding|heavy_core"
k=np.zeros(len(pal),np.uint8)
for i,s in enumerate(pal):
    n=s.split('[')[0]
    k[i]=0 if n in('','air','cave_air','void_air','light','barrier','structure_void') or (re.search(skip,n) and n not in('dried_kelp_block','sea_lantern','redstone_lamp','muddy_mangrove_roots','jack_o_lantern')) else 1
PART='_slab|_stairs|_wall$|_wall\\[|farmland|dirt_path|snow$|composter|cauldron|anvil|grindstone|stonecutter|enchanting_table|daylight|sculk_sensor|chest|_bed|cactus|bamboo$|azalea$'
for i,s in enumerate(pal):
    n=s.split('[')[0]
    if k[i] and re.search('_slab|_stairs|_wall$|farmland|dirt_path|stonecutter|enchanting_table|cactus$|chest$|_bed$|anvil',n) and 'type=double' not in s and not n.endswith('cactus_flower'): k[i]=2
    elif not k[i] and n not in('','air','cave_air','void_air','light','barrier','structure_void'): k[i]=3
EM=dict(glowstone=15,sea_lantern=15,shroomlight=15,lantern=15,soul_lantern=10,torch=14,wall_torch=14,soul_torch=10,soul_wall_torch=10,jack_o_lantern=15,end_rod=14,lava=15,beacon=15,campfire=15,ochre_froglight=15,verdant_froglight=15,pearlescent_froglight=15,copper_lantern=15,fire=15,redstone_lamp=0,crying_obsidian=10,magma_block=3)
e=np.zeros(len(pal),np.uint8)
for i,s in enumerate(pal):
    n=s.split('[')[0]; e[i]=EM.get(n,0)
    if 'lit=true' in s: e[i]=15 if 'candle' not in n else 9
    if 'lit=false' in s: e[i]=0
    if 'copper_lantern' in n: e[i]=15
e.tofile(out+'/emit.bin')
k.tofile(out+'/kind.bin'); pickle.dump((pal,W,D,Y,x0,z0),open(out+'/meta.pkl','wb')); print(m,W,D,Y,len(pal),(k>0).sum(),w[:,D//2,W//2][:40].tolist()[:5])
