const fs=require('fs'),assert=require('assert'),load=f=>require('zlib').gunzipSync(fs.readFileSync(f)),a=load('blocks.gz'),p=require('./palette.json')
assert.equal(a.length,13000000);assert(load('Law-Outpost.schem').includes(a))
let get=(x,y,z)=>p[a[x+250+500*(z+250+500*(y+6))]].slice(10)
assert.equal(get(116,1,14),'barrel[facing=north]');assert(get(0,2,-4).startsWith('lectern'))
function clear(x,z,phase){
 if(phase===1&&Math.abs(x)<=3&&z>=20&&z<=23||phase===2&&Math.abs(z)<=2&&x>=19&&x<=22)return true
 return ['air','red_carpet'].includes(get(x,1,z))&&get(x,2,z)==='air'&&get(x,0,z)!=='air'
}
function walk(start,end,phase){
 let q=[start],seen=new Set()
 for(let i=0;i<q.length;i++){
  let [x,z]=q[i];if(x===end[0]&&z===end[1])return
  for(let [j,k] of [[x+1,z],[x-1,z],[x,z+1],[x,z-1]]){let key=j+500*k
  if(Math.abs(j)<246&&Math.abs(k)<246&&!seen.has(key)&&clear(j,k,phase)){q.push([j,k]);seen.add(key)}}
 }
 throw Error('Blocked '+start+' to '+end)
}
walk([0,144],[0,24],0);walk([0,24],[0,-2],1)
for(let b of [[-6,14],[6,14],[-14,-10],[14,-10],[0,17]]){assert(clear(...b,0));walk(b,[0,-2],0)}
walk([0,-2],[116,13],2);console.log('Static walking paths and map payload passed')
