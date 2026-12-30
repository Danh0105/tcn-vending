'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const http = require('node:http');
const { randomBytes, createHash } = require('node:crypto');
const { SyncStore } = require('./store');
const { handlers } = require('./server');
const original = { slot: 17, name: 'Tea', price: 10000, stock: 8, enabled: true };
function report() { return { model: 'INBOX310', appVersion: '0.3.12', deviceTime: Date.now(), products: [original],
  transactions: [], totalTransactions: 0, confirmedRevenue: 0, firmware: '17111.8', boardBalance: null,
  flags: { liveEnabled: true, mockEnabled: false, localOnly: true, cashMaintenance: true, unresolvedReview: false }, results: [] }; }
function temp(t) { const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'tcn-sync-test-')); t.after(() => fs.rmSync(dir, { recursive: true })); return dir; }
test('product changes wait for device receipt, persist and do not count as applied early', t => {
  const file = path.join(temp(t), 'state.json');
  const store = new SyncStore(file);
  store.ingest('inbox310-1', report());
  const changed = { ...original, stock: 9 };
  const command = store.edit('inbox310-1', { expected: original, product: changed });
  assert.equal(store.list()[0].snapshot.products[0].stock, 8);
  assert.equal(store.ingest('inbox310-1', report()).commands[0].id, command.id);
  const receipt = { ...report(), products: [changed], results: [{ id: command.id, status: 'APPLIED' }] };
  assert.deepEqual(store.ingest('inbox310-1', receipt).commands, []);
  store.ingest('inbox310-1', receipt);
  const reopened = new SyncStore(file);
  assert.equal(reopened.list()[0].commands[0].status, 'APPLIED');
  assert.equal(reopened.list()[0].snapshot.products[0].stock, 9);
});
test('stale edits, invalid snapshots and duplicate pending changes are rejected without writes', t => {
  const store = new SyncStore(path.join(temp(t), 'state.json'));
  store.ingest('inbox310-1', report());
  assert.throws(() => store.edit('inbox310-1', { expected: { ...original, stock: 99 }, product: original }), { status: 409 });
  assert.throws(() => store.ingest('inbox310-1', { ...report(), products: [original, original] }), { status: 400 });
  assert.equal(store.list()[0].snapshot.products.length, 1);
  store.edit('inbox310-1', { expected: original, product: original });
  assert.throws(() => store.edit('inbox310-1', { expected: original, product: original }), { status: 409 });
});
test('offline edits are blocked and expired commands are not delivered', t => {
  const store = new SyncStore(path.join(temp(t), 'state.json'));
  store.ingest('inbox310-1', report());
  store.edit('inbox310-1', { expected: original, product: original });
  store.data.devices['inbox310-1'].commands[0].expiresAt = 1;
  assert.deepEqual(store.ingest('inbox310-1', report()).commands, []);
  assert.equal(store.list()[0].commands[0].status, 'EXPIRED');
  store.data.devices['inbox310-1'].lastSeen = 1;
  assert.throws(() => store.edit('inbox310-1', { expected: original, product: original }), { status: 409 });
});
test('device and admin auth are separate; mutation requires session and correct Origin', async t => {
  const dir = temp(t), token = randomBytes(32).toString('base64url'), password = randomBytes(32).toString('base64url');
  fs.writeFileSync(path.join(dir, 'password'), password);
  fs.writeFileSync(path.join(dir, 'registry'), JSON.stringify({ 'inbox310-1': { tokenHash: createHash('sha256').update(token).digest('hex') } }));
  const app = handlers({ dataFile: path.join(dir, 'state'), passwordFile: path.join(dir, 'password'), registryFile: path.join(dir, 'registry'), origin: 'https://admin.example' });
  const servers = [];
  async function listen(handler) { const server = http.createServer(handler); servers.push(server); await new Promise(r => server.listen(0, '127.0.0.1', r)); return `http://127.0.0.1:${server.address().port}`; }
  t.after(() => servers.forEach(s => { s.closeAllConnections(); s.close(); }));
  const admin = await listen(app.admin), device = await listen(app.device);
  assert.equal((await fetch(admin + '/api/sync/devices')).status, 401);
  assert.equal((await fetch(device + '/api/sync/device', { method: 'POST', body: JSON.stringify(report()) })).status, 401);
  assert.equal((await fetch(device + '/api/sync/board', { method: 'POST', body: '{}' })).status, 401);
  const headers = { 'X-Device-Id': 'inbox310-1', Authorization: 'Bearer ' + token };
  assert.equal((await fetch(device + '/api/sync/device', { method: 'POST', headers, body: JSON.stringify(report()) })).status, 200);
  assert.equal((await fetch(admin + '/api/sync/devices', { headers })).status, 401);
  const login = await fetch(admin + '/api/sync/login', { method: 'POST', headers: { Origin: 'https://admin.example' }, body: JSON.stringify({ username: 'admin', password }) });
  assert.equal(login.status, 200);
  const cookie = login.headers.get('set-cookie').split(';')[0];
  const cardRoute = admin + '/api/sync/cards';
  assert.equal((await fetch(cardRoute, {headers})).status,401);
  assert.equal((await fetch(device + '/api/sync/card',{method:'POST',body:'{}'})).status,401);
  assert.equal((await fetch(cardRoute,{method:'POST',headers:{Cookie:cookie},body:'{}'})).status,403);
  const createCard = await fetch(cardRoute,{method:'POST',headers:{Cookie:cookie,Origin:'https://admin.example'},
    body:JSON.stringify({action:'create',code:'00123456',name:'Test',limit:50000})});
  assert.equal(createCard.status,200);
  assert.equal((await createCard.json()).cards[0].suffix,'456');
  const denied = await fetch(device+'/api/sync/card',{method:'POST',headers,
    body:JSON.stringify({action:'reserve',id:'a'.repeat(36),code:'00123456',slot:17,amount:10000})});
  assert.equal(denied.status,409);
  assert.equal((await fetch(admin + '/api/sync/devices', { headers: { Cookie: cookie } })).status, 200);
  const view = await (await fetch(admin + '/api/sync/boards', { headers: { Cookie: cookie } })).json();
  assert.equal(view.devices[0].status, 'WAITING');
  assert.deepEqual(view.devices[0].slots, []);
  const telemetry = { source: 'BOARD_UART', schemaVersion: 1, session: 'test-session', sequence: 1,
    model: 'INBOX310', appVersion: '1.11.0', uart: '/dev/ttymxc1', deviceTime: Date.now(),
    listening: true, conflict: false, unitVnd: 0, lastRxAgeMs: null, identity: null, balance: null, slots: [], sales: [] };
  assert.equal((await fetch(device + '/api/sync/board', { method: 'POST', headers, body: JSON.stringify(telemetry) })).status, 200);
  const waiting = await (await fetch(admin + '/api/sync/boards', { headers: { Cookie: cookie } })).json();
  assert.equal(waiting.devices[0].gatewayOnline, true);
  assert.equal(waiting.devices[0].status, 'WAITING');
  assert.equal(waiting.devices[0].totals, null);
  assert.equal((await fetch(admin + '/api/sync/devices/inbox310-1/products', { method: 'POST', headers: { Cookie: cookie }, body: JSON.stringify({ expected: original, product: original }) })).status, 403);
  const edit = await fetch(admin + '/api/sync/devices/inbox310-1/products', { method: 'POST', headers: { Cookie: cookie, Origin: 'https://admin.example' }, body: JSON.stringify({ expected: original, product: original }) });
  assert.equal(edit.status, 409);
});
