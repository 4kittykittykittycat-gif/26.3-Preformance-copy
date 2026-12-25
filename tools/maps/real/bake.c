// faces the scenes' cameras can see, merged; stdin config, raw world in
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>
#include <stdint.h>
int Y,D,W; uint16_t*w; uint8_t*kind,*lit; uint8_t*seen; // kind per state: 0 air-like 1 solid
#define I(x,y,z) (((size_t)(y)*D+(z))*W+(x))
static inline int sol(int x,int y,int z){ if(x<0||z<0||x>=W||z>=D||y<0)return 1; if(y>=Y)return 0; int k=kind[w[I(x,y,z)]]; return k==1||k==2; }
typedef struct{int a,b,c;}T;
#define NEAR 72
int main(int c,char**v){
 W=atoi(v[2]);D=atoi(v[3]);Y=atoi(v[4]); int ns=atoi(v[5]); double maxd=atof(v[6]); int N=atoi(v[7]);
 size_t n=(size_t)W*D*Y; w=malloc(n*2); FILE*f=fopen(v[1],"rb"); fread(w,2,n,f); fclose(f);
 kind=malloc(ns); f=fopen("kind.bin","rb"); fread(kind,1,ns,f); fclose(f);
 lit=calloc(n,1); seen=calloc(n,1);
 // sky light
 size_t cap=1<<26; uint32_t*q=malloc(cap*4); size_t h=0,t=0;
 for(int z=0;z<D;z++)for(int x=0;x<W;x++)for(int y=Y-1;y>=0;y--){ if(kind[w[I(x,y,z)]]==1)break; lit[I(x,y,z)]=15; }
 int dx[6]={1,-1,0,0,0,0},dy[6]={0,0,1,-1,0,0},dz[6]={0,0,0,0,1,-1};
 for(int y=0;y<Y;y++)for(int z=0;z<D;z++)for(int x=0;x<W;x++) if(lit[I(x,y,z)]==15){ int e=0; for(int k=0;k<6;k++){int a=x+dx[k],b=y+dy[k],d=z+dz[k]; if(a<0||d<0||a>=W||d>=D||b<0||b>=Y)continue; size_t i=I(a,b,d); if(!lit[i]&&kind[w[i]]!=1)e=1;} if(e){q[t++%cap]=I(x,y,z);} }
 while(h<t){ size_t i=q[h++%cap]; int l=lit[i]; int x=i%W,z=i/W%D,y=i/W/D; if(l<2)continue; for(int k=0;k<6;k++){int a=x+dx[k],b=y+dy[k],d=z+dz[k]; if(a<0||d<0||a>=W||d>=D||b<0||b>=Y)continue; size_t j=I(a,b,d); if(kind[w[j]]==1||lit[j]>=l-1)continue; lit[j]=l-1; q[t++%cap]=j; } }
 { uint8_t*em=calloc(ns,1); FILE*g=fopen("emit.bin","rb"); if(g){ fread(em,1,ns,g); fclose(g); } h=t=0; for(size_t i=0;i<n;i++) if(em[w[i]]>lit[i]){ lit[i]=em[w[i]]; q[t++%cap]=i; }
 while(h<t){ size_t i=q[h++%cap]; int l=lit[i]; int x=i%W,z=i/W%D,y=i/W/D; if(l<2)continue; for(int k=0;k<6;k++){int a=x+dx[k],b=y+dy[k],d=z+dz[k]; if(a<0||d<0||a>=W||d>=D||b<0||b>=Y)continue; size_t j=I(a,b,d); if(kind[w[j]]==1||lit[j]>=l-1)continue; lit[j]=l-1; q[t++%cap]=j; } } }
 fprintf(stderr,"light done\n");
 // rays
 double cam[4000][3]; int nc=0; f=fopen("cams.txt","r"); while(fscanf(f,"%lf %lf %lf",&cam[nc][0],&cam[nc][1],&cam[nc][2])==3)nc++; fclose(f);
 #pragma omp parallel for schedule(dynamic)
 for(int k=0;k<nc;k++){ double g=2.399963229728653;
  int cx=floor(cam[k][0]),cy=floor(cam[k][1]),cz=floor(cam[k][2]); if(sol(cx,cy,cz)&&cy<Y)continue;
  for(int i=0;i<N;i++){ double u=1-2*(i+.5)/N,r=sqrt(1-u*u),a=g*i+k; if(u>.45)continue; double d[3]={r*cos(a),u,r*sin(a)};
   int p[3]={cx,cy,cz}; int s[3]; double tm[3],td[3]; for(int j=0;j<3;j++){ s[j]=d[j]>0?1:-1; td[j]=fabs(1/d[j]); double e=cam[k][j]-p[j]; tm[j]=(d[j]>0?1-e:e)*td[j]; }
   while(1){ int j=tm[0]<tm[1]?(tm[0]<tm[2]?0:2):(tm[1]<tm[2]?1:2); if(tm[j]>maxd)break; p[j]+=s[j]; tm[j]+=td[j]; if(p[0]<0||p[2]<0||p[0]>=W||p[2]>=D||p[1]<0)break; if(p[1]>=Y){ if(s[1]>0)break; continue;}
    size_t q=I(p[0],p[1],p[2]); int kk=kind[w[q]]; double far_=tm[j]-td[j];
    if(kk==3||(kk==2&&far_<NEAR)){ if(far_<NEAR){
      #pragma omp atomic
      seen[q]|=64; } continue; }
    if(kk){ int face=j==0?(s[0]>0?1:0):j==1?(s[1]>0?3:2):(s[2]>0?5:4); if(face!=2&&(i&1||tm[j]-td[j]>900))break;
      #pragma omp atomic
      seen[q]|=1<<face; break; } } } }
 // spread to touching faces in the plane
 for(int pass=0;pass<6;pass++){ uint8_t*o=malloc(n); memcpy(o,seen,n); for(int y=1;y<Y-1;y++)for(int z=1;z<D-1;z++)for(int x=1;x<W-1;x++){ size_t i=I(x,y,z); if(!(o[i]&63))continue; for(int k=0;k<6;k++) if(o[i]>>k&1 && (pass<3||k==2)) for(int m=0;m<6;m++){ if(m/2==k/2)continue; int a=x+dx[m],b=y+dy[m],d=z+dz[m]; if(sol(a,b,d)&&!sol(a+dx[k],b+dy[k],d+dz[k])) seen[I(a,b,d)]|=1<<k; } } free(o);} 
 f=fopen("seen.bin","wb"); fwrite(seen,1,n,f); fclose(f); f=fopen("lit.bin","wb"); fwrite(lit,1,n,f); fclose(f);
 size_t tot=0; for(size_t i=0;i<n;i++)tot+=__builtin_popcount(seen[i]&63); fprintf(stderr,"%d cams, %zu faces\n",nc,tot);
}
