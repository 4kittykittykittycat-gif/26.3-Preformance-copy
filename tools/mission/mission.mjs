// Engine-neutral reducer. Positions are local [x,z]. Apply effects on the world thread.
export const anchors={start:[0,144],maz:[-2,139],gate:[0,42],lock:[0,23],book:[0,-4],exit:[21,0],eastGate:[42,0],tree:[116,15],stash:[116,14],bandits:[[-6,14],[6,14],[-14,-10],[14,-10],[0,17]]}
export const fresh=()=>({stage:'BRIEF',down:[],book:false,paid:false})
export function transition(s,e,id){
 const result=(stage,effects,patch={})=>[{...s,stage,...patch},effects]
 if(s.stage==='BRIEF'&&['skip','briefEnd'].includes(e))return result('APPROACH',['restoreCamera','kitOnce','markGate'])
 if(s.stage==='APPROACH'&&e==='enter')return result('LOCK',['closeSouthGate','markLock'])
 if(s.stage==='LOCK'&&e==='axe')return result('BOOK',['openVault','checkpoint','markBook'])
 if(s.stage==='BOOK'&&e==='pickup')return result('FIGHT',['grantBook','sealVault','music','spawnFive'],{book:true,down:[]})
 if(s.stage==='FIGHT'){
  if(e==='death')return result('BOOK',['cleanup','restoreCheckpoint','markBook'],{book:false,down:[]})
  if(e==='kill'&&Number.isInteger(id)&&id>=0&&id<5&&!s.down.includes(id)){
   const down=[...s.down,id]
   return down.length===5?result('TREE',['fadeMusic','openEast','save','markTree'],{down}):result('FIGHT',['updateCounter'],{down})
  }
 }
 if(s.stage==='TREE'&&e==='deposit'&&s.book&&s.down.length===5&&!s.paid)return result('PASSED',['stashBook','awardOnce','save','complete'],{paid:true,book:false})
 return [s,[]]
}
