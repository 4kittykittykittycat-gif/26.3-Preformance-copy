import {step,fresh} from './mission.mjs'
import assert from 'node:assert/strict'
let s=fresh(),fx
function tick(held=false,other={}){[s,fx]=step(s,{hasBook:held,...other})}
function run(n,held=false){while(n--)tick(held)}
run(200);assert.deepEqual(s,fresh())
tick(true);assert.equal(s.stage,'GRACE')
run(59);assert.equal(s.missing,0)
tick();assert(fx.includes('spawnFive'));assert.equal(s.missing,0);tick();assert.equal(s.missing,1)
run(99);assert.equal(s.stage,'FIGHT');tick(true);assert.equal(s.missing,0)
run(100);let t=s;tick();assert.equal(s.stage,'FAILED')
s=t;tick(true,{killed:[0,1,2,2,3,8]});assert.equal(s.stage,'FIGHT')
tick(false,{delivered:true});assert.equal(s.stage,'FIGHT')
tick(true,{killed:[4]});assert(fx.includes('markDrop'))
run(100);tick(false,{delivered:true});assert.equal(s.stage,'PASSED')
tick(false,{delivered:true});assert.equal(fx.length,0)
console.log('Mission tests passed')
