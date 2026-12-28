// which pieces of the council's true land can be seen from its yard, and which way their faces look: rays from
// everywhere a player's eye may be, by the part of the yard it's in. run in council/ ; writes vis.bin
// (per zone, a byte per piece: a bit per way, 64 for what isn't whole blocks), pieces as in quads.bin
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>
#include <stdint.h>
enum{W=1024,D=960,Y=262,GX=W/16,GZ=D/16,GY=(Y+15)/16,CELL=48,ZX=5,ZZ=5};
static uint8_t see[ZX*ZZ][GX*GZ*GY]; static uint8_t*k;
int inside(double x,double z,double m){ double dz=z-494; return x>516+m&&(x<604?fabs(dz)<111-m:(x-604)*(x-604)+dz*dz<(114-m)*(114-m)); }
int main(int c,char**v){ int ns=atoi(v[1]),N=atoi(v[2]); size_t n=(size_t)W*D*Y; uint16_t*w=malloc(n*2); FILE*f=fopen("w.bin","rb"); if(fread(w,2,n,f)!=n)return 1; fclose(f);
 uint8_t*kind=malloc(ns); f=fopen("kind.bin","rb"); if(fread(kind,1,ns,f)!=(size_t)ns)return 1; fclose(f); k=malloc(n); for(size_t i=0;i<n;i++)k[i]=kind[w[i]]; free(w);
 static double cam[20000][3]; int nc=0; for(double x=518;x<720;x+=5)for(double z=383;z<606;z+=5)if(inside(x,z,.5)){ double h[2]={23+1.62,23+9}; for(int i=0;i<2;i++){cam[nc][0]=x+.3*i;cam[nc][1]=h[i];cam[nc++][2]=z+.4*i;} }
 fprintf(stderr,"%d eyes\n",nc);
 #pragma omp parallel for schedule(dynamic)
 for(int q=0;q<nc;q++){ static __thread uint8_t mine[GX*GZ*GY]; memset(mine,0,sizeof mine); double g=2.399963229728653; int cx=cam[q][0],cy=cam[q][1],cz=cam[q][2]; if(k[((size_t)cy*D+cz)*W+cx]==1)continue;
  for(int i=0;i<N;i++){ double u=.9-1.5*(i+.5)/N,r=sqrt(1-u*u),a=g*i+q; double d[3]={r*cos(a),u,r*sin(a)}; int p[3]={cx,cy,cz},s[3]; double tm[3],td[3]; for(int j=0;j<3;j++){ s[j]=d[j]>0?1:-1; td[j]=fabs(1/d[j]); double e=cam[q][j]-p[j]; tm[j]=(d[j]>0?1-e:e)*td[j]; }
   while(1){ int j=tm[0]<tm[1]?(tm[0]<tm[2]?0:2):(tm[1]<tm[2]?1:2); p[j]+=s[j]; tm[j]+=td[j]; if((unsigned)p[0]>=W||(unsigned)p[2]>=D||p[1]<0)break; if(p[1]>=Y){ if(s[1]>0)break; continue; }
    int kk=k[((size_t)p[1]*D+p[2])*W+p[0]]; if(!kk)continue; int face=j==0?(s[0]>0?1:0):j==1?(s[1]>0?3:2):(s[2]>0?5:4); mine[((p[2]>>4)*GX+(p[0]>>4))*GY+(p[1]>>4)]|=kk==1?1<<face:64|1<<face; if(kk==1)break; } }
  for(int zz=0;zz<ZZ;zz++)for(int zx=0;zx<ZX;zx++){ double x0=492+zx*CELL,z0=374+zz*CELL; if(cam[q][0]<x0-4||cam[q][0]>x0+CELL+4||cam[q][2]<z0-4||cam[q][2]>z0+CELL+4)continue;
   #pragma omp critical
   for(int i=0;i<GX*GZ*GY;i++)see[zz*ZX+zx][i]|=mine[i]; } }
 f=fopen("quads.bin","rb"); fseek(f,0,2); size_t m=ftell(f); rewind(f); uint8_t*b=malloc(m); if(fread(b,1,m,f)!=m)return 1; fclose(f); f=fopen("vis.bin","wb");
 for(int z=0;z<ZX*ZZ;z++){ int groups=0; long quads=0,all=0; for(size_t at=0;at<m;){ int gx=b[at],gz=b[at+1],gy=b[at+2],a=b[at+3]<<8|b[at+4],sm=b[at+5]<<8|b[at+6]; uint8_t s=see[z][(gz*GX+gx)*GY+gy]; fputc(s,f); at+=7; for(int i=0;i<a;i++){ if(s>>(b[at]>>4)&1)quads++; at+=7; } if(s&64)quads+=sm; all+=a+sm; at+=35*sm; groups++; } printf("zone %d: %ld of %ld quads in %d pieces\n",z,quads,all,groups); }
 fclose(f); }
