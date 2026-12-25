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
 FILE*o=fopen("quads.bin","wb"); size_t quads=0,groups=0;
 for(int gz=0;gz<D;gz+=16)for(int gx=0;gx<W;gx+=16)for(int gy=0;gy<Y;gy+=16){ uint8_t buf[16*16*16*6*7]; int nb=0;
  for(int k=0;k<6;k++) for(int p=0;p<16;p++){ int32_t g[16][16];
   for(int b=0;b<16;b++)for(int a=0;a<16;a++){ int x=gx+(k<2?p:a),y=gy+(k<2?b:k<4?p:b),z=gz+(k<2?a:k<4?b:p); g[b][a]=-1; if(x>=W||y>=Y||z>=D)continue; size_t i=((size_t)y*D+z)*W+x; if(!(s[i]>>k&1))continue;
     int X=x+dx[k],YY=y+dy[k],Z=z+dz[k]; int L=(X<0||Z<0||X>=W||Z>=D||YY>=Y||YY<0)?15:l[((size_t)YY*D+Z)*W+X]; L=L>=14?15:L>=11?12:L>=8?9:L>=5?6:3; int m=mat[w[i]*3+(k==2?0:k==3?2:1)]; g[b][a]=m<<4|L; }
   for(int b=0;b<16;b++)for(int a=0;a<16;a++){ int m=g[b][a]; if(m<0)continue; int e=1; while(a+e<16&&g[b][a+e]==m)e++; int h=1; for(;b+h<16;h++){ int ok=1; for(int q=0;q<e;q++)if(g[b+h][a+q]!=m){ok=0;break;} if(!ok)break; } for(int r=0;r<h;r++)for(int q=0;q<e;q++)g[b+r][a+q]=-1;
     buf[nb++]=k<<4|p; buf[nb++]=b<<4|a; buf[nb++]=(h-1)<<4|(e-1); buf[nb++]=m>>12; buf[nb++]=m>>4; buf[nb++]=m&15; quads++; } }
  if(nb){ uint8_t hd[5]={gx/16,gz/16,gy/16,(nb/6)>>8,(nb/6)&255}; fwrite(hd,1,5,o); fwrite(buf,1,nb,o); groups++; } }
 fclose(o); printf("%zu quads in %zu groups\n",quads,groups); }
