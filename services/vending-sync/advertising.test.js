'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const http = require('node:http');
const { createHash } = require('node:crypto');
const { handlers } = require('./server');
const { SyncStore } = require('./store');
const ads = require('./advertising');
const boards = require('./board');
function temp(t) { const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'kido-ads-')); t.after(() => fs.rmSync(dir, { recursive: true })); return dir; }
const telemetry = () => ({ source: 'BOARD_UART', schemaVersion: 1, session: 'ad-test', sequence: 1, model: 'INBOX310', appVersion: '1.12.0', uart: '/dev/ttymxc1', deviceTime: Date.now(), listening: false, conflict: false, unitVnd: 0, lastRxAgeMs: null, identity: null, balance: null, slots: [], sales: [] });
const config = () => ({ enabled: true, idleSeconds: 45, prompt: 'Chạm để chọn sản phẩm', videos: [{ title: 'KIDO', url: 'https://media.example/kido.mp4' }] });
test('ad settings persist independently from board state and require a current revision', t => {
  const store = new SyncStore(path.join(temp(t), 'state'));
  boards.ingest(store, 'machine-a', telemetry()); boards.ingest(store, 'machine-b', telemetry());
  const saved = ads.save(store, 'machine-a', { expectedRevision: 0, config: config() });
  assert.equal(saved.config.revision, 1); assert.equal(saved.receipt, null);
  assert.equal(ads.get(store, 'machine-b').config.revision, 0);
  assert.throws(() => ads.save(store, 'machine-a', { expectedRevision: 0, config: config() }), { status: 409 });
  assert.throws(() => ads.save(store, 'missing', { expectedRevision: 0, config: config() }), { status: 404 });
  const response = boards.ingest(store, 'machine-a', { ...telemetry(), sequence: 2 });
  assert.deepEqual(response.advertising, saved.config);
  assert.equal(ads.get(store, 'machine-a').receipt, null);
  boards.ingest(store, 'machine-a', { ...telemetry(), sequence: 3, advertising: { revision: 1, status: 'DOWNLOADING', readyVideos: 0 } });
  assert.equal(ads.get(store, 'machine-a').receipt.status, 'DOWNLOADING');
  boards.ingest(store, 'machine-a', { ...telemetry(), sequence: 4, advertising: { revision: 1, status: 'READY', readyVideos: 1 } });
  assert.equal(ads.get(new SyncStore(store.file), 'machine-a').receipt.readyVideos, 1);
  assert.deepEqual(boards.list(store)[0].slots, []);
  const removed = ads.save(store, 'machine-a', { expectedRevision: 1, config: { ...config(), enabled: false, videos: [] } });
  assert.equal(removed.config.revision, 2); assert.equal(removed.receipt.revision, 1);
});
test('invalid media/configuration cannot overwrite a saved playlist', t => {
  const store = new SyncStore(path.join(temp(t), 'state')); boards.ingest(store, 'machine', telemetry());
  for (const url of ['javascript:alert(1)', 'http://example.com/a.mp4', 'https://a:b@example.com/a.mp4', 'https://example.com/watch?v=1', 'file:///tmp/a.mp4', 'https://example.com/a.mp4#x']) {
    assert.throws(() => ads.save(store, 'machine', { expectedRevision: 0, config: { ...config(), videos: [{ title: 'Invalid', url }] } }), { status: 400 });
  }
  for (const value of [{ ...config(), idleSeconds: 1 }, { ...config(), prompt: ' ' }, { ...config(), videos: Array(5).fill(config().videos[0]) }, { ...config(), videos: Array(2).fill(config().videos[0]) }]) {
    assert.throws(() => ads.save(store, 'machine', { expectedRevision: 0, config: value }), { status: 400 });
  }
  assert.equal(ads.get(store, 'machine').config.revision, 0);
  assert.throws(() => boards.ingest(store, 'machine', { ...telemetry(), sequence: 2, advertising: { revision: 0, status: 'READY', readyVideos: 5 } }), { status: 400 });
  assert.equal(store.data.devices.machine.board.sequence, 1);
});
test('advertising API requires admin session and Origin; device token receives only its own playlist', async t => {
  const dir = temp(t), password = 'local-ad-test-password-32-characters', token = 'a'.repeat(43);
  fs.writeFileSync(path.join(dir, 'password'), password);
  fs.writeFileSync(path.join(dir, 'registry'), JSON.stringify({ machine: { tokenHash: createHash('sha256').update(token).digest('hex') } }));
  const app = handlers({ dataFile: path.join(dir, 'state'), passwordFile: path.join(dir, 'password'), registryFile: path.join(dir, 'registry'), origin: 'https://admin.example' });
  boards.ingest(app.store, 'machine', telemetry());
  const servers = [];
  async function listen(handler) { const server = http.createServer(handler); servers.push(server); await new Promise(r => server.listen(0, '127.0.0.1', r)); return 'http://127.0.0.1:' + server.address().port; }
  t.after(() => servers.forEach(s => { s.closeAllConnections(); s.close(); }));
  const admin = await listen(app.admin), device = await listen(app.device), endpoint = admin + '/api/sync/devices/machine/advertising';
  assert.equal((await fetch(endpoint)).status, 401);
  const login = await fetch(admin + '/api/sync/login', { method: 'POST', headers: { Origin: 'https://admin.example' }, body: JSON.stringify({ username: 'admin', password }) });
  const cookie = login.headers.get('set-cookie').split(';')[0];
  const body = JSON.stringify({ expectedRevision: 0, config: config() });
  const mp4 = Buffer.from('000000186674797069736f6d0000020069736f6d69736f32', 'hex');
  assert.equal((await fetch(admin + '/api/sync/media', { method: 'POST', headers: { Origin: 'https://admin.example', 'Content-Type': 'video/mp4' }, body: mp4 })).status, 401);
  const uploaded = await fetch(admin + '/api/sync/media', { method: 'POST', headers: { Cookie: cookie, Origin: 'https://admin.example', 'Content-Type': 'video/mp4' }, body: mp4 });
  assert.equal(uploaded.status, 201);
  const media = await uploaded.json();
  assert.match(media.url, /^https:\/\/admin\.example\/api\/sync\/media\/[a-f0-9-]{36}\.mp4$/);
  const mediaPath = new URL(media.url).pathname;
  const video = await fetch(admin + mediaPath); assert.equal(video.headers.get('content-type'), 'video/mp4');
  assert.deepEqual(Buffer.from(await video.arrayBuffer()), mp4);
  const range = await fetch(admin + mediaPath, { headers: { Range: 'bytes=4-7' } });
  assert.equal(range.status, 206); assert.equal(await range.text(), 'ftyp');
  assert.equal((await fetch(admin + mediaPath, { headers: { Range: 'bytes=100-200' } })).status, 416);
  assert.equal((await fetch(admin + '/api/sync/media', { method: 'POST', headers: { Cookie: cookie, Origin: 'https://admin.example', 'Content-Type': 'video/mp4' }, body: Buffer.alloc(24) })).status, 400);
  assert.equal(fs.readdirSync(path.join(dir, 'media')).length, 1);
  assert.equal((await fetch(endpoint, { method: 'PUT', headers: { Cookie: cookie }, body })).status, 403);
  assert.equal((await fetch(endpoint, { method: 'PUT', headers: { Cookie: cookie, Origin: 'https://admin.example' }, body })).status, 200);
  const response = await fetch(device + '/api/sync/board', { method: 'POST', headers: { 'X-Device-Id': 'machine', Authorization: 'Bearer ' + token }, body: JSON.stringify({ ...telemetry(), sequence: 2 }) });
  assert.equal((await response.json()).advertising.videos[0].url, config().videos[0].url);
  assert.equal((await fetch(device + '/api/sync/devices/machine/advertising', { headers: { Authorization: 'Bearer ' + token } })).status, 404);
});
