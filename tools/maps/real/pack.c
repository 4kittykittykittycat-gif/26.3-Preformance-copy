// merges the seen faces into quads, sixteen blocks a side: pack w h.. ; writes quads.bin
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
int main(int c,char**v){ int W=atoi(v[1]),D=atoi(v[2]),Y=atoi(v[3]),ns=atoi(v[4]); size_t n=(size_t)W*D*Y;
 uint16_t*w=malloc(n*2); uint8_t*s=malloc(n),*l=malloc(n); uint16_t*mat=malloc(ns*3*2); FILE*f;
 #define R(p,b,z) f=fopen(p,"rb"); if(fread(b,1,z,f)!=(size_t)(z))return 1; fclose(f);
 R("w.bin",w,n*2) R("seen.bin",s,n) R("lit.bin",l,n) R("mat.bin",mat,ns*6)
 int dx[6]={1,-1,0,0,0,0},dy[6]={0,0,1,-1,0,0},dz[6]={0,0,0,0,1,-1};
 
 double cam[4000][3]; int nc=0; f=fopen("cams.txt","r"); while(fscanf(f,"%lf %lf %lf",&cam[nc][0],&cam[nc][1],&cam[nc][2])==3)nc++; fclose(f);
 uint8_t*kind=malloc(ns); R("kind.bin",kind,ns)
 #define SO(x,y,z) ((x)<0||(z)<0||(x)>=W||(z)>=D||(y)>=Y||(y)<0?0:kind[w[((size_t)(y)*D+(z))*W+(x)]]==1)
 FILE*dt=fopen("det.bin","rb"); size_t dn=0; uint8_t*db=0; if(dt){ fseek(dt,0,2); dn=ftell(dt); rewind(dt); db=malloc(dn); if(fread(db,1,dn,dt)!=dn)return 1; fclose(dt);} size_t da=0;
 FILE*o=fopen("quads.bin","wb"); size_t quads=0,groups=0,det=0;
 for(int gz=0;gz<D;gz+=16)for(int gx=0;gx<W;gx+=16)for(int gy=0;gy<Y;gy+=16){ static uint8_t buf[16*16*16*6*8]; int nb=0; int ao=0; for(int c=0;c<nc&&!ao;c++){ double a=gx+8-cam[c][0],b=gy+8-cam[c][1],d=gz+8-cam[c][2]; ao=a*a+b*b+d*d<96*96; }
  for(int k=0;k<6;k++) for(int p=0;p<16;p++){ int32_t g[16][16]; uint8_t h8[16][16];
   for(int b=0;b<16;b++)for(int a=0;a<16;a++){ int x=gx+(k<2?p:a),y=gy+(k<2?b:k<4?p:b),z=gz+(k<2?a:k<4?b:p); g[b][a]=-1; if(x>=W||y>=Y||z>=D)continue; size_t i=((size_t)y*D+z)*W+x; if(!(s[i]>>k&1)||s[i]&64)continue;
     int X=x+dx[k],YY=y+dy[k],Z=z+dz[k]; int L=(X<0||Z<0||X>=W||Z>=D||YY>=Y||YY<0)?15:l[((size_t)YY*D+Z)*W+X]; L=L>=14?15:L>=11?12:L>=8?9:L>=5?6:3; int m=mat[w[i]*3+(k==2?0:k==3?2:1)]; int A=0; if(ao){ int u[3]={0,0,0},v2[3]={0,0,0}; if(k<2){u[2]=1;v2[1]=1;}else if(k<4){u[0]=1;v2[2]=1;}else{u[0]=1;v2[1]=1;}
      for(int c=0;c<4;c++){ int su=c&1?1:-1,sv=c&2?1:-1; int e1=SO(X+su*u[0],YY+su*u[1],Z+su*u[2]),e2=SO(X+sv*v2[0],YY+sv*v2[1],Z+sv*v2[2]),e3=SO(X+su*u[0]+sv*v2[0],YY+su*u[1]+sv*v2[1],Z+su*u[2]+sv*v2[2]); if(e1&&e2)e3=1; A|=(e1+e2+e3)<<(c*2); } }
     g[b][a]=m<<4|L; h8[b][a]=A; }
   for(int b=0;b<16;b++)for(int a=0;a<16;a++){ int m=g[b][a]; if(m<0)continue; int e=1; int A=h8[b][a]; int cx=((A&3)==(A>>2&3))&&((A>>4&3)==(A>>6&3)), cz=((A&3)==(A>>4&3))&&((A>>2&3)==(A>>6&3)); if(cx)while(a+e<16&&g[b][a+e]==m&&h8[b][a+e]==A)e++; int h=1; for(;b+h<16&&cz;h++){ int ok=1; for(int q=0;q<e;q++)if(g[b+h][a+q]!=m||h8[b+h][a+q]!=A){ok=0;break;} if(!ok)break; } for(int r=0;r<h;r++)for(int q=0;q<e;q++)g[b+r][a+q]=-1;
     buf[nb++]=k<<4|p; buf[nb++]=b<<4|a; buf[nb++]=(h-1)<<4|(e-1); buf[nb++]=m>>12; buf[nb++]=m>>4; buf[nb++]=m&15; buf[nb++]=A; quads++; } }
  int dq=0; size_t from=0; if(da<dn&&db[da]==gx/16&&db[da+1]==gz/16&&db[da+2]==gy/16){ dq=db[da+3]<<8|db[da+4]; from=da+5; da=from+(size_t)dq*35; }
  if(nb||dq){ uint8_t hd[7]={gx/16,gz/16,gy/16,(nb/7)>>8,(nb/7)&255,dq>>8,dq&255}; fwrite(hd,1,7,o); fwrite(buf,1,nb,o); if(dq)fwrite(db+from,35,dq,o); groups++; det+=dq; } }
 fclose(o); if(da!=dn)printf("LEFT OVER %zu of %zu\n",da,dn); printf("%zu quads and %zu small ones in %zu groups\n",quads,det,groups); }
