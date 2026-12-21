// Call once per authoritative 20 Hz tick, after committed transfers and deaths.
// Bind hasBook and delivered to the same unique, run-scoped item. Never infer from display names.
export const vault=[0,2,-9], drop=[-52,2,-47], coords="64353 74 -42942"
export const fresh=()=>({stage:"BOOK",age:0,missing:0,kills:[]})
export function step(s,{hasBook=false,delivered=false,killed=[],dead=false}={}){
 const fx=[]
 const next={...s}
 const result=()=>[next,fx]
 if(["FAILED","PASSED"].includes(s.stage))return result()
 if(dead){next.stage="FAILED";fx.push("death");return result()}
 if(s.stage==="BOOK"){
   if(hasBook){next.stage="GRACE";fx.push("seal","warn","closeChest","startMusic")}
   return result()
 }
 next.age++
 if(s.stage==="GRACE"&&next.age<60)return result()
 if(s.stage==="GRACE"){next.stage="FIGHT";fx.push("spawnFive");return result()}
 if(next.stage==="FIGHT"){
   next.kills=[...new Set([...s.kills,...killed.filter(i=>Number.isInteger(i)&&i>=0&&i<5)])]
   if(next.kills.length===5){next.stage="STASH";fx.push("open","markDrop")}
 }
 if(next.stage==="STASH"&&delivered){
   next.stage="PASSED";next.missing=0;fx.push("clearMarkers","awardOnce");return result()
 }
 next.missing=hasBook?0:s.missing+1
 if(s.missing&&!next.missing)fx.push("clearWarning")
 if(next.missing===1)fx.push("markBook","warnLoss")
 if(next.missing>100){next.stage="FAILED";fx.push("lostBook")}
 return result()
}
