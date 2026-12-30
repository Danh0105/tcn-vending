'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { SyncStore } = require('./store');
const boards = require('./board');
const catalog = require('./catalog');
function store(t) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'board-sync-'));
  t.after(() => fs.rmSync(dir, { recursive: true }));
  return new SyncStore(path.join(dir, 'state.json'));
}
const now = 1800000000000;
function report() { return { source: 'BOARD_UART', schemaVersion: 1, session: 'session-1', sequence: 1,
  model: 'INBOX310', appVersion: '1.11.0', uart: '/dev/ttymxc1', deviceTime: now,
  listening: true, conflict: false, unitVnd: 1000, lastRxAgeMs: 100,
  identity: { firmware: '17111.8', boardId: '1803160058', slotCount: 49 },
  balance: { raw: '0', ageMs: 200 },
  slots: [{ slot: 3, priceRaw: '5', priceAgeMs: 500, stock: 0, work: 0, inventoryAgeMs: 1000 }], sales: [] }; }
test('web edit reaches Android without UART, then board readback unlocks the configured slot', t => {
  const s = store(t), id = 'inbox310-1';
  const receipt = { version: 1, slots: {} };
  const offline = { ...report(), catalog: receipt, listening: false, identity: null,
    lastRxAgeMs: null, unitVnd: 0, balance: null, slots: [] };
  const start = Date.now() + 5000;
  boards.ingest(s, id, offline, start);
  const draft = { slot: 3, name: 'Trà đào', image: 'data:image/jpeg;base64,/9j/AAAA',
    price: 12000, stock: 8, revision: 0 };
  catalog.save(s, id, draft);
  function poll(body, n) {
    return boards.ingest(s, id, { ...body, sequence: n, catalog: receipt }, start + n * 15000).slotConfig;
  }
  const first = poll(offline, 2);
  assert.equal(first.command, undefined);
  assert.deepEqual(first.updates, [{ ...draft, revision: 1, ready: false, boardId: null }]);
  const seen = receipt.slots[3] = { revision: 1, ready: false };
  assert.deepEqual(poll(offline, 3), { updates: [] });
  assert.equal(catalog.list(s.data, id).rows[0].received, true);
  const live = { ...report(), session: 'uart-reconnected' };
  const price = poll(live, 4).command;
  assert.equal(price.key, 'price');
  assert.equal(price.target, 1200);
  seen.price = price.id;
  live.slots[0].priceRaw = '12';
  const stock = poll(live, 5).command;
  assert.equal(stock.key, 'stock');
  assert.equal(stock.target, 8);
  seen.stock = stock.id;
  live.slots[0].stock = 8;
  assert.equal(poll(live, 6).command, undefined);
  const ready = poll(live, 7).updates[0];
  assert.equal(ready.ready, true);
  assert.equal(ready.boardId, live.identity.boardId);
  seen.ready = true;
  live.slots[0].stock--;
  assert.deepEqual(poll(live, 8), { updates: [] });
});
test('legacy database products and totals never become board observations', t => {
  const s = store(t);
  s.data.devices['inbox310-1'] = { lastSeen: now, commands: [], snapshot: {
    products: [{ slot: 1, name: 'local sample', price: 2000, stock: 8 }], confirmedRevenue: 4000 } };
  const device = boards.list(s, now)[0];
  assert.equal(device.status, 'WAITING');
  assert.deepEqual(device.slots, []); assert.equal(device.totals, null);
  const b = { ...report(), identity: null, lastRxAgeMs: null, slots: [], balance: null };
  boards.ingest(s, 'inbox310-1', b, now);
  assert.equal(boards.list(s, now)[0].status, 'WAITING');
  assert.equal(boards.list(s, now)[0].totals, null);
  assert.equal(s.data.devices['inbox310-1'].snapshot.confirmedRevenue, 4000);
});
test('gateway heartbeat does not refresh stale UART values; zero and missing values stay distinct', t => {
  const s = store(t); boards.ingest(s, 'inbox310-1', report(), now);
  let d = boards.list(s, now)[0];
  assert.equal(d.status, 'LIVE'); assert.equal(d.board.balance.raw, '0'); assert.equal(d.slots[0].stock, 0);
  const r = report(); r.sequence++; r.lastRxAgeMs = 70000; r.slots[0].priceAgeMs = 70500;
  r.slots[0].stock = null; r.slots[0].work = null; r.slots[0].inventoryAgeMs = null;
  boards.ingest(s, 'inbox310-1', r, now + 70000);
  d = boards.list(s, now + 70000)[0];
  assert.equal(d.status, 'STALE'); assert.equal(d.gatewayOnline, true);
  assert.equal(d.slots[0].priceFresh, false); assert.equal(d.slots[0].stock, null);
  assert.equal(d.board.balance.fresh, false);
  assert.equal(boards.list(s, now + 140000)[0].status, 'DISCONNECTED');
});
test('retries and delayed sessions cannot duplicate revenue or replace newer board readings', t => {
  const s = store(t); const r = report();
  r.sales = [{ id: 'sale-1', revision: 1, slot: 3, state: 'DISPENSING', priceRaw: '5', amountVnd: null, observedAt: now }];
  boards.ingest(s, 'inbox310-1', r, now);
  r.sequence++; r.sales[0] = { ...r.sales[0], revision: 2, state: 'SOLD', amountVnd: 5000 };
  boards.ingest(s, 'inbox310-1', r, now + 1);
  assert.equal(boards.ingest(s, 'inbox310-1', r, now + 2).accepted, false);
  r.sequence++; boards.ingest(s, 'inbox310-1', r, now + 3);
  assert.equal(boards.list(new SyncStore(s.file), now + 3)[0].totals.revenueVnd, 5000);
  boards.ingest(s, 'inbox310-1', { ...report(), session: 'session-2' }, now + 4);
  r.sequence++; assert.equal(boards.ingest(s, 'inbox310-1', r, now + 5).accepted, false);
  assert.equal(s.data.devices['inbox310-1'].board.session, 'session-2');
});
test('invalid data and duplicate slots are rejected atomically; conflicts are never live', t => {
  const s = store(t); const r = report();
  for (const value of [ { ...r, source: 'LOCAL_DB' }, { ...r, slots: [r.slots[0], r.slots[0]] },
    { ...r, slots: [{ ...r.slots[0], priceAgeMs: null }] }, { ...r, lastRxAgeMs: -1 } ]) {
    assert.throws(() => boards.ingest(s, 'inbox310-1', value, now), { status: 400 });
  }
  assert.deepEqual(s.data.devices, {});
  boards.ingest(s, 'inbox310-1', { ...r, conflict: true }, now);
  assert.equal(boards.list(s, now)[0].status, 'CONFLICT');
  assert.equal(boards.list(s, now)[0].slots[0].priceFresh, false);
});
