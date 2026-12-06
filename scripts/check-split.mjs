/* The same cases as android SplitTest.kt, for the web split maths. Run: node scripts/check-split.mjs */
import assert from 'node:assert/strict';
import {computeSplit,roundTo5Sen,balanced} from '../src/lib/split.js';
const P=['me','ali','mei'];
const it=(price,people=[],qty=1)=>({price,qty,people});
const near=(a,b)=>assert.ok(Math.abs(a-b)<1e-9,`${a} != ${b}`);
const cases={
  itemsOnlyGoToTheirPeople(){const r=computeSplit(P,[it(10,['me']),it(8,['ali'])]);near(r.total,18);near(r.shares.me,10);near(r.shares.ali,8);near(r.shares.mei,0)},
  unassignedIsShared(){const r=computeSplit(P,[it(30)]);P.forEach(p=>near(r.shares[p],10))},
  sstOnSubtotalPlusService(){const r=computeSplit(P,[it(100,['me'])],{servicePct:10,sstPct:6});near(r.service,10);near(r.sst,6.6);near(r.total,116.6);near(r.shares.me,116.6)},
  chargesProportional(){const r=computeSplit(P,[it(30,['me']),it(10,['ali'])],{servicePct:10,sstPct:6});near(r.total,46.64);near(r.shares.me,34.98);near(r.shares.ali,11.66);assert.ok(balanced(r))},
  addsUpToTheCent(){const r=computeSplit(P,[it(10)]);assert.deepEqual(Object.values(r.shares).sort(),[3.33,3.33,3.34]);assert.ok(balanced(r))},
  quantity(){const r=computeSplit(P,[it(2.5,['me','ali'],4)]);near(r.subtotal,10);near(r.shares.me,5);near(r.shares.ali,5)},
  discountProportional(){const r=computeSplit(P,[it(60,['me']),it(40,['ali'])],{discount:10});near(r.total,90);near(r.shares.me,54);near(r.shares.ali,36)},
  discountClamped(){const r=computeSplit(P,[it(5,['me'])],{discount:50});near(r.total,0);near(r.discount,5)},
  fiveSen(){near(roundTo5Sen(10.03),10.05);near(roundTo5Sen(10.02),10);near(roundTo5Sen(10.08),10.1);near(roundTo5Sen(10.07),10.05);const r=computeSplit(P,[it(10.03,['me'])],{roundTo5:true});near(r.total,10.05);near(r.rounding,0.02);assert.ok(balanced(r))},
  phoneExample(){const r=computeSplit(P,[it(12,['me']),it(8,['ali']),it(15,[],2)],{servicePct:10,sstPct:6});near(r.total,58.3);near(r.shares.me,25.65);near(r.shares.ali,20.99);near(r.shares.mei,11.66)},
  emptyBill(){const r=computeSplit(P,[],{servicePct:10});near(r.total,0);P.forEach(p=>near(r.shares[p],0))},
};
let fail=0;
for(const[n,f]of Object.entries(cases)){try{f();console.log('ok  ',n)}catch(e){fail++;console.log('FAIL',n,e.message)}}
console.log(fail?`${fail} failed`:'ALL SPLIT CHECKS PASS');process.exit(fail?1:0);
