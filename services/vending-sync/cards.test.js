'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const {randomUUID}=require('node:crypto');
const {SyncStore}=require('./store');
const cards=require('./cards');
const fs=require('node:fs');
const os=require('node:os');
const path=require('node:path');

function setup(t) {
  const dir=fs.mkdtempSync(path.join(os.tmpdir(),'kido-credit-'));
  t.after(()=>fs.rmSync(dir,{recursive:true,force:true}));
  const store=new SyncStore(path.join(dir,'state'));
  const now=Date.now();
  store.data.devices.a={board:{identity:{slotCount:49},unitVnd:1000,listening:true,lastRxAt:now,
    slots:[{slot:1,priceRaw:'12.5',priceObservedAt:now,stock:3,work:0}]}};
  store.data.devices.b=structuredClone(store.data.devices.a);
  const create={action:'create',name:'Thử nghiệm',code:'00012345',limit:20000};
  const user=cards.admin(store,create).cards[0];
  const request={action:'reserve',id:randomUUID(),amount:12500,slot:1,code:create.code};
  return {store,user,request,create};
}
test('credit: hold across machines, confirm delivery once, partial collection and revision control',t=>{
  const {store,user,request,create}=setup(t);
  assert.throws(()=>cards.admin(store,create));
  assert.ok(!JSON.stringify(store.data).includes(create.code));
  const read=()=>cards.view(new SyncStore(store.file).data).cards[0];
  assert.equal(cards.device(store,'a',request).state,'RESERVED');
  assert.equal(read().debt,0);
  assert.throws(()=>cards.device(store,'b',{...request,id:randomUUID()}));
  const delivered={...request,action:'DELIVERED'};
  assert.throws(()=>cards.device(store,'b',delivered));
  assert.throws(()=>cards.device(store,'a',{...delivered,amount:1}));
  cards.device(store,'a',delivered);
  cards.device(store,'a',delivered);
  assert.equal(read().debt,12500);
  assert.throws(()=>cards.device(store,'a',{...request,id:randomUUID()}));
  const payment={action:'collect',id:user.id,revision:read().revision,amount:5000};
  assert.throws(()=>cards.admin(store,{...payment,amount:12501}));
  cards.admin(store,payment);
  assert.throws(()=>cards.admin(store,payment));
  assert.equal(read().debt,7500);
  assert.equal(cards.device(store,'b',{...request,id:randomUUID()}).state,'RESERVED');
});
test('credit: stale board, wrong price, locked or unknown card cannot authorize a vend',t=>{
  const {store,user,request}=setup(t);
  for(const patch of [{code:'12345'},{code:'%B123456?'},{slot:2},{amount:12000},{amount:-1}])
    assert.throws(()=>cards.device(store,'a',{...request,...patch}));
  store.data.devices.b.board.lastRxAt-=90000;
  assert.throws(()=>cards.device(store,'b',request));
  cards.admin(store,{action:'toggle',id:user.id,revision:1});
  assert.throws(()=>cards.device(store,'a',request));
  assert.equal(cards.view(store.data).entries.length,0);
});
test('credit: unknown delivery stays held and cannot be invoiced by admin',t=>{
  const {store,user,request}=setup(t);
  cards.device(store,'a',request);
  cards.device(store,'a',{...request,action:'REVIEW'});
  const release={action:'release',id:user.id,revision:3,entry:request.id};
  assert.throws(()=>cards.admin(store,release));
  store.data.credit.entries[0].at-=181000;
  cards.admin(store,release);
  assert.equal(cards.view(store.data).cards[0].debt,0);
  assert.throws(()=>cards.device(store,'a',{...request,action:'DELIVERED'}));
});
