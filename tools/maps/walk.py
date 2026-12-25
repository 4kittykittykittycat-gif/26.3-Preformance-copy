import pickle,mmap,struct,sys
from collections import deque
d='/home/claude/ch1/realbake/prison/'; pal,W,D,Y,x0,z0=pickle.load(open(d+'meta.pkl','rb'))
f=open(d+'w.bin','rb'); m=mmap.mmap(f.fileno(),0,access=mmap.ACCESS_READ)
P=[p.replace('minecraft:','') for p in pal]; N=[p.split('[')[0] for p in P]
def cid(x,y,z): return struct.unpack_from('<H',m,((((y*D)+z+512-z0)*W)+x+512-x0)*2)[0]
def cls(n,p):
    if n in('air','cave_air','void_air','light'): return 0
    if any(k in n for k in('torch','sign','carpet','button','lever','vine','grass','flower','rail','pressure','banner','web','fern','bush','candle','tripwire','lichen','redstone_wire','snow')) and not n in('grass_block','snow_block'): return 0
    if 'chain' in n or 'lantern' in n: return 2
    if 'slab' in n: return 3 if 'bottom' in p else 2 if 'double' in p else 4 # 4 top slab
    if 'stairs' in n: return 3 if 'half=bottom' in p else 4
    if 'fence' in n or 'wall' in n and 'wall_' not in n or 'gate' in n: return 5 if not('open=true' in p) else 0
    if 'trapdoor' in n: return 0 if 'open=true' in p else 3 if 'half=bottom' in p else 4
    if '_door' in n: return 2 if 'iron' in n else 0
    return 2
C=[cls(n,p) for n,p in zip(N,P)]
GATES=[(420,420,18,19,295,295),(265,265,18,20,291,293),(259,259,37,39,254,256),(295,295,37,39,254,256),(349,349,47,49,244,246),(353,353,72,74,240,242),(358,360,97,99,243,243),(361,362,117,119,240,242)]
if len(sys.argv)>1: exec(open(sys.argv[1]).read())
opened=set(); shut=set()
def cells(g): a,b,c,d_,e,f_=g; return {(x,y,z) for x in range(a,b+1) for y in range(c,d_+1) for z in range(e,f_+1)}
OV={}
def c(x,y,z):
    if (x,y,z) in OV and (x,y,z) in opened: return OV[x,y,z]
    if (x,y,z) in opened: return 0
    if (x,y,z) in shut: return 2
    if not(-208<=x<892 and 0<=y<Y): return 2
    return C[cid(x,y,z)]
def free(x,y,z): return c(x,y,z) in(0,)
def stand(x,y,z):
    # feet height: in cell y with floor at y (full below) or y+.5 (half in this cell)
    k=c(x,y,z)
    if k==3 and free(x,y+1,z) and c(x,y+2,z) in(0,4): return 2*y+1
    if k==0 and c(x,y-1,z) in(2,4,5) and c(x,y+1,z) in(0,): return 2*y+(1 if c(x,y-1,z)==5 else 0)
    return None
def bfs(s,limit=400000):
    q=deque([s]); seen={s:None}
    while q and len(seen)<limit:
        x,y,z=q.popleft(); h=stand(x,y,z)
        for dx,dz in((1,0),(-1,0),(0,1),(0,-1)):
            for dy in(1,0,-1,-2,-3):
                n=(x+dx,y+dy,z+dz)
                if n in seen: continue
                k=stand(*n)
                if k is None or k-h>2: continue
                if dy<0 and any(not free(x+dx,yy,z+dz) for yy in range(y+dy+1,y+2) if not(yy==y+dy+0)): continue
                import math
                if k>h and any(c(x,yy,z) not in(0,) and not(c(x,yy,z)==4 and 0) for yy in range(math.ceil(h/2+.01)+0 if c(x,y,z)==3 else y, math.floor(k/2+1.79)+1) if yy>y): continue
                if k<h and any(c(n[0],yy,n[2])!=0 for yy in range(n[1]+1,math.floor(h/2+1.79)+1)): continue
                seen[n]=(x,y,z); q.append(n)
    return seen
T=[(420,18,294),(267,18,292),(257,37,255),(293,37,255),(347,47,245),(351,72,241),(359,97,241),(359,117,241)]
pts=T+[(364,117,241)]
if __name__=='__main__':
    shut=set().union(*[cells(g) for g in GATES])
    shut0=set(shut)
    OV.update(globals().get('GOV',{}))
    for i,g in enumerate(GATES):
        opened|=cells(g); shut-=cells(g)
        a=bfs(T[i]); nxt=pts[i+1]
        print(i,'stand',stand(*T[i]),'seen',len(a),'next',nxt,'reached',nxt in a)
        if nxt not in a:
            best=min(a,key=lambda p:abs(p[0]-nxt[0])+abs(p[1]-nxt[1])+abs(p[2]-nxt[2])); print('  closest',best)
