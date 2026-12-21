// Provide an unlocked Web Audio context and a read(path) returning Promise<ArrayBuffer>.
// Use the client's own asset reader for offline builds. Route through existing volume buses.
export async function prepareScore(ctx,read,music=ctx.destination,sfx=ctx.destination){
 const names=['road','suspicion','ambush','danger','delivered','parry']
 const buffers=await Promise.all(names.map(async n=>ctx.decodeAudioData(await read('audio/'+n+'.wav'))))
 if(buffers.slice(0,4).some(b=>b.length!==buffers[0].length)) throw Error('Stem length mismatch')
 const levels={road:[1,0,0,0],gate:[.95,.92,.38,0],warning:[.85,1,.15,0],fight:[.9,1,1,0],danger:[.85,.95,.98,1],escape:[1,.56,0,0],silent:[0,0,0,0]}
 let loops=[],mode='',last=-10,done=false
 const shots=new Set()
 function one(i,out){
  const s=ctx.createBufferSource();s.buffer=buffers[i];s.connect(out);shots.add(s)
  s.onended=()=>{shots.delete(s);s.disconnect()};s.start()
 }
 function set(next,d=.45){
  if(!loops.length||next===mode||!levels[next]||done)return
  mode=next
  loops.forEach(({g},i)=>g.gain.setTargetAtTime(levels[next][i],ctx.currentTime,Math.max(.005,d/4)))
 }
 function stop(){
  for(const {s,g} of loops){s.stop();s.disconnect();g.disconnect()}
  for(const s of shots)s.stop()
  shots.clear();loops=[];mode='';last=-10
 }
 return {start(initial='road'){
  stop();done=false
  const t=ctx.currentTime+.055
  loops=buffers.slice(0,4).map(buffer=>{
   const s=ctx.createBufferSource(),g=ctx.createGain();g.gain.value=0
   s.buffer=buffer;s.loop=true;s.connect(g);g.connect(music);s.start(t);return {s,g}
  });set(initial)
 },set,parry(){if(loops.length&&!done&&ctx.currentTime-last>.15){last=ctx.currentTime;one(5,sfx)}},
 delivered(){if(done||!loops.length)return;set('silent',.35);done=true;one(4,music)},stop}
}
