// Run node build.cjs in the extracted kit. Coordinates in the mission plan are relative to ground.
const fs=require('fs'),zlib=require('zlib'),W=500,H=52,Y0=-6
let seed=35;function random(){seed=seed*16807%2147483647;return seed/2147483647}
const blocks=Buffer.alloc(W*W*H),pal=['air']
function id(n){if(!pal.includes(n))pal.push(n);return pal.indexOf(n)}
function at(x,y,z){return x+250+W*(z+250+W*(y-Y0))}
function box(x,y,z,X,Y,Z,n){
 let a=id(n)
 for(let j=y;j<=Y;j++)for(let k=z;k<=Z;k++)blocks.fill(a,at(x,j,k),at(X,j,k)+1)
}
function post(x,y,z,h,n){box(x,y,z,x,h,z,n)}
const stone='stone_bricks',dark='deepslate_tiles',trim='polished_andesite',wood='spruce_planks',leaves='oak_leaves[persistent=true]',lamp='lantern',gold='gold_block'
function tree(x,y,z,h){
 for(let j=-2;j<=1;j++){let r=j>=0?2:3;box(x-r,y+h+j,z-r,x+r,y+h+j,z+r,leaves)}
 box(x-1,y+h+2,z-1,x+1,y+h+2,z+1,leaves)
 post(x,y+1,z,y+h,'oak_log')
}
for(let x=-250;x<250;x++)for(let z=-250;z<250;z++){
 let dist=Math.max(Math.abs(x),Math.abs(z)),u=Math.min(1,Math.max(0,(dist-65)/55))
 let y=Math.floor(u*(5+3*Math.sin(x*.047+z*.04)+2*Math.cos(z*.08)+1.7*Math.cos(x*.14)))+Math.max(0,Math.floor((dist-215)*.56))
 if(Math.abs(x)<10&&z>=0&&z<170||x>0&&x<135&&Math.abs(z)<14||x>=100&&x<=137&&z>=0&&z<=33)y=0
 post(x,-6,z,-6,'bedrock');post(x,-5,z,y-1,'stone');post(x,y,z,y,'grass_block')
 if(dist>46&&dist<245&&Math.abs(x)>13&&Math.abs(z)>16&&!(x>95&&x<143&&Math.abs(z)<36)&&random()<.008)tree(x,y,z,5+Math.floor(random()*5))
}
function wall(x,z,X,Z,h){
 box(x,1,z,X,h,Z,stone);box(x,h,z,X,h,Z,trim)
 for(let i=x;i<=X;i+=4)for(let j=z;j<=Z;j+=4)box(i,h+1,j,i+1,h+2,j+1,dark)
}
box(-43,0,-43,43,0,43,'andesite')
for(let i of [-42,42]){
 wall(-42,i,42,i,8);wall(i,-42,i,42,8)
 for(let j of [-42,42]){
 box(i-5,1,j-5,i+5,13,j+5,stone)
 for(let d=0;d<6;d++)box(i-6+d,14+d,j-6+d,i+6-d,14+d,j+6-d,dark)
 post(i,20,j,23,'iron_bars');post(i,24,j,24,'sea_lantern')
 }}
box(-4,1,42,4,6,43,'air');box(42,1,-3,43,5,3,'air')
box(-4,0,21,4,0,156,'gravel');box(21,0,-3,119,0,3,'gravel')
for(let z=30;z<=150;z+=15)for(let x of [-6,6]){post(x,1,z,3,'spruce_fence');post(x,4,z,4,lamp)}
// Vault shell, ribs and lanterns
box(-22,0,-22,22,15,22,stone);box(-20,1,-20,20,14,20,'air')
box(-20,0,-20,20,0,20,trim)
for(let d=0;d<10;d++)box(-23,16+d,d-23,23,16+d,23-d,dark)
for(let i=-18;i<=18;i+=6){
 box(i,1,-20,i,13,-19,dark)
 for(let x of [-20,20]){post(x,1,i,13,dark);post(x,4,i,4,'shroomlight')}
 box(i,14,-20,i,14,20,wood)
 for(let z=-16;z<=16;z+=8)post(i,13,z,13,'sea_lantern')
}
for(let x of [-15,15]){
 box(x-4,1,19,x+4,23,27,stone)
 for(let j=0;j<5;j++)box(x-5+j,24+2*j,18+j,x+5-j,25+2*j,28-j,dark)
 for(let a of [-3,3])post(x+a,1,28,23,trim)
 post(x,34,23,37,'iron_bars');post(x,38,23,38,gold)
 box(x-1,7,28,x+1,17,28,'white_wool');post(x,10,29,14,'yellow_wool')
 box(x-1,12,29,x+1,12,29,'yellow_wool')
}
// Temporary green and white rosette. Verify the rank against episode footage.
box(-5,9,23,5,19,23,'white_wool')
for(let [j,line] of ['000111000','010111010','001010100','110010011','111101111','110010011','001010100','010111010','000111000'].entries())for(let a=0;a<9;a++)if(line[a]==='1')post(a-4,18-j,24,18-j,'yellow_wool')
box(-3,1,20,3,6,22,'iron_block');post(0,2,23,2,'cracked_stone_bricks')
box(19,1,-2,22,5,2,'iron_block')
for(let x of [-9,9])for(let z of [-9,6]){
 box(x-2,1,z-1,x+2,3,z+1,'bookshelf');box(x-2,4,z-1,x+2,4,z+1,wood);post(x,5,z,5,lamp)
}
box(-2,1,-5,2,1,-3,dark);post(0,2,-4,2,'lectern[facing=south]')
box(-1,1,-2,1,1,16,'red_carpet')
for(let i of [-1,1])for(let k of [-1,1]){
 let x=i*31,z=k*30
 box(x-3,1,z-3,x+3,2,z+3,wood);post(x,3,z,3,lamp)
}
tree(116,0,15,10);box(114,1,15,118,1,15,'oak_log[axis=x]');box(115,4,14,117,4,16,'red_wool');post(116,1,14,1,'barrel[facing=north]')
box(-2,1,140,-1,1,141,'cartography_table');post(-2,2,141,2,lamp)

// Unstable art pass: masonry recesses, arrow slits, buttresses, cart tracks, a guard desk and a raised root.
const slab='stone_brick_slab[type=bottom]',bars='iron_bars',chain='iron_chain[axis=y]',rail='rail[shape=north_south]',railx='rail[shape=east_west]'
// Outer walls: buttresses every 8 blocks on the outside and arrow slits between them.
for(let a=-34;a<=34;a+=8){
 for(let [x,z,dx,dz] of [[a,43,0,1],[a,-43,0,-1],[43,a,1,0],[-43,a,-1,0]]){
  if((z===43&&Math.abs(a)<=6)||(x===43&&Math.abs(a)<=4))continue
  box(Math.min(x,x+dx),1,Math.min(z,z+dz),Math.max(x,x+dx),5,Math.max(z,z+dz),stone)
  post(x+dx,6,z+dz,6,slab)
 }
 for(let [x,z] of [[a+4,42],[a+4,-42],[42,a+4],[-42,a+4]]){
  if((z===42&&Math.abs(a+4)<=6)||(x===42&&Math.abs(a+4)<=4))continue
  if(Math.abs(a+4)<=38)box(x,4,z,x,5,z,bars)
 }
}
// Vault walls: recessed panels and buttresses between the ribs, lamps in the recesses.
for(let i=-15;i<=15;i+=6){
 for(let [x,z,dx,dz] of [[i,-21,0,-1],[-21,i,-1,0],[21,i,1,0]]){
  box(x,3,z,x,9,z,dark)
  post(x+dx,1,z+dz,7,stone);post(x+dx,8,z+dz,8,slab)
 }
}
for(let i=-15;i<=15;i+=6)for(let x of [-20,20])if(Math.abs(i)>3)post(x,6,i,6,lamp)
// Hanging standards inside the vault (cloth hung on chains), either side of the lectern.
for(let x of [-8,8]){post(x,10,-19,13,chain);box(x-1,5,-19,x+1,9,-19,'white_wool');post(x,7,-18,7,'yellow_wool')}
// Cart tracks along the road and to the gate, a guard desk by the south gate.
box(-8,1,46,-8,1,150,rail);box(-9,0,46,-9,0,150,'gravel')
box(5,1,48,8,1,49,wood);post(5,2,48,2,lamp);post(8,2,49,2,'barrel[facing=up]');post(6,1,50,1,'spruce_stairs[facing=south]')
// The oak's raised root over the barrel; the barrel sits in the dirt with its front open to the path.
box(114,2,14,118,2,14,'oak_log[axis=x]');post(114,1,14,1,'oak_log');post(118,1,14,1,'oak_log')
post(115,1,15,1,'coarse_dirt');post(117,1,15,1,'coarse_dirt');post(116,1,15,1,'coarse_dirt')
// Dawn street lamps along the east route.
for(let x=30;x<=110;x+=16)for(let z of [-5,5]){post(x,1,z,3,'spruce_fence');post(x,4,z,4,lamp)}
for(let x of [-1,1])for(let z of [-250,249])box(x<0?-250:0,0,z,x<0?-1:249,45,z,'barrier')
for(let x of [-250,249])box(x,0,-250,x,45,249,'barrier')
if(pal.length>=128)throw Error('palette too large')
let n=v=>{let b=Buffer.alloc(4);b.writeInt32BE(v);return b},s=v=>{let b=Buffer.alloc(2);b.writeUInt16BE(v);return b},str=v=>Buffer.concat([s(v.length),Buffer.from(v)]),tag=(t,k,v)=>Buffer.concat([Buffer.from([t]),str(k),v]),end=Buffer.from([0])
let root=tag(10,'Schematic',Buffer.concat([tag(3,'Version',n(2)),tag(3,'DataVersion',n(3465)),tag(2,'Width',s(W)),tag(2,'Height',s(H)),tag(2,'Length',s(W)),tag(11,'Offset',Buffer.concat([n(3),n(-250),n(Y0),n(-250)])),tag(3,'PaletteMax',n(pal.length)),tag(10,'Palette',Buffer.concat([...pal.map((p,i)=>tag(3,'minecraft:'+p,n(i))),end])),tag(7,'BlockData',Buffer.concat([n(blocks.length),blocks])),tag(9,'BlockEntities',Buffer.concat([Buffer.from([10]),n(0)])),end]))
fs.writeFileSync('Law-Outpost.schem',zlib.gzipSync(root))
fs.writeFileSync('palette.json',JSON.stringify(pal.map(p=>'minecraft:'+p),null,2))
fs.writeFileSync('blocks.gz',zlib.gzipSync(blocks))
