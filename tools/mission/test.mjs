import {transition,fresh} from './mission.mjs'
import assert from 'node:assert/strict'
for(const first of ['skip','briefEnd']){
 let s=fresh()
 function send(e,id){let a;[s,a]=transition(s,e,id);return a}
 send(first);assert(!send('skip').length);send('enter');send('axe');send('pickup');assert(!send('pickup').length);send('kill',3);send('death');assert(!s.book);send('pickup');send('kill',1);send('kill',1);assert.equal(s.down.length,1);assert(!send('deposit').length);s=JSON.parse(JSON.stringify(s));for(let i of [0,2,3,4])send('kill',i)
 assert(send('deposit').includes('awardOnce'));assert(!send('deposit').length);assert.equal(s.stage,'PASSED')
}
console.log('Mission transition tests passed')
