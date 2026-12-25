import re,math,sys,pickle
m,out=sys.argv[1:3]; pal,W,D,Y,x0,z0=pickle.load(open(out+'/meta.pkl','rb'))
src=open('/home/claude/26.3-preformance-copy/client/src/main/java/incari/client/mission/Cinema.java').read()
base={'city':16,'prison':0,'council':48}[m]; C=[]
def add(x,y,z): C.append((x-x0,y-base,z-z0))
num=r'\(([-\d.]+), ([-\d.]+), ([-\d.]+)\)'
def shots(fn,f,n=9):
    for g in re.finditer(r'new Shot\([^\n]*?\b'+fn+num+r', '+fn+num,src):
        v=[float(x) for x in g.groups()]
        for i in range(n): t=i/(n-1); add(*f(*[v[k]+(v[k+3]-v[k])*t for k in range(3)]))
if m=='city':
    shots('city',lambda x,y,z:(800+x,y,800+z),14)
    for x in range(480,900,28):
        for h in(44.7,52): add(800+x,h,1832); 
elif m=='prison': shots('jail',lambda x,y,z:(512+x,y,512+z),14)
else:
    f=lambda x,y,z:(192+x,64+y,208+z); shots('snow',f); shots('mid',lambda x,y,z:f(420+x,7+y,286+z),4)
    for r,n in((0,1),(20,5),(45,9),(75,14),(98,16)):
        for i in range(n):
            a=i*2*math.pi/n
            for h in(1.7,20): add(*f(420+r*math.cos(a),7+h,286+r*math.sin(a)))
    for p in((420,81,286),(520,70,320),(600,60,330),(480,70,300)): add(*f(*p))
C=[c for c in C if 0<=c[0]<W and 0<=c[2]<D]
open(out+'/cams.txt','w').write('\n'.join('%f %f %f'%c for c in C)); print(m,len(C))
