'use strict';
const fs = require('node:fs');
const path = require('node:path');
const http = require('node:http');
const https = require('node:https');
const { randomBytes, createHash, timingSafeEqual } = require('node:crypto');
const { SyncStore } = require('./store');
const boards = require('./board');
const advertising = require('./advertising');
const media = require('./media');
const cards = require('./cards');
const catalog = require('./catalog');

function equal(a, b) {
  const x = Buffer.from(a || ''), y = Buffer.from(b || '');
  return x.length === y.length && timingSafeEqual(x, y);
}
function send(res, status, data) {
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store',
    'X-Content-Type-Options': 'nosniff' });
  res.end(JSON.stringify(data));
}
async function body(req, limit) {
  const chunks = []; let size = 0;
  for await (const chunk of req) {
    size += chunk.length;
    if (size > limit) throw Object.assign(new Error('Body too large'), { status: 413 });
    chunks.push(chunk);
  }
  try { return JSON.parse(Buffer.concat(chunks).toString('utf8')); }
  catch { throw Object.assign(new Error('Invalid JSON'), { status: 400 }); }
}
function handlers(options) {
  const store = new SyncStore(options.dataFile);
  const sessions = new Map();
  let loginAttempts = [];
  const adminPassword = fs.readFileSync(options.passwordFile, 'utf8').trim();
  if (adminPassword.length < 24) throw new Error('Provision a strong admin password');
  const wrap = fn => async (req, res) => {
    try { await fn(req, res); }
    catch (e) { if (!res.headersSent) send(res, e.status || 500, { error: e.status ? e.message : 'Service unavailable' }); }
  };
  return {
    store,
    device: wrap(async (req, res) => {
      // Android 4.2 can reuse a socket after the server's idle timeout between polls.
      res.setHeader('Connection', 'close');
      if (req.method !== 'POST' || !['/api/sync/device', '/api/sync/board', '/api/sync/card'].includes(req.url)) return send(res, 404, { error: 'Not found' });
      const id = req.headers['x-device-id'];
      const token = /^Bearer ([A-Za-z0-9_-]{43})$/.exec(req.headers.authorization || '')?.[1];
      if (!/^[a-z0-9-]{1,64}$/.test(id || '') || !token) return send(res, 401, { error: 'Unauthorized' });
      const registry = JSON.parse(fs.readFileSync(options.registryFile, 'utf8'));
      const device = Object.hasOwn(registry, id) && registry[id];
      if (!device || !equal(createHash('sha256').update(token).digest('hex'), device.tokenHash)) {
        return send(res, 401, { error: 'Unauthorized' });
      }
      if (req.url === '/api/sync/card') return send(res, 200, cards.device(store, id, await body(req, 4096)));
      const report = await body(req, 2 * 1024 * 1024);
      send(res, 200, req.url === '/api/sync/board' ? boards.ingest(store, id, report) : store.ingest(id, report));
    }),
    admin: wrap(async (req, res) => {
      if (req.method === 'GET' && req.url === '/health') return send(res, 200, { ok: true });
      // Advertisement files are public display content; only authenticated admins can upload them.
      const mediaMatch = /^\/api\/sync\/media\/([a-f0-9-]{36}\.mp4)$/.exec(req.url);
      if (mediaMatch && ['GET', 'HEAD'].includes(req.method)) return media.serve(req, res, path.join(path.dirname(options.dataFile), 'media'), mediaMatch[1]);
      if (req.method !== 'GET' && req.headers.origin !== options.origin) return send(res, 403, { error: 'Origin rejected' });
      if (req.method === 'POST' && req.url === '/api/sync/login') {
        loginAttempts = loginAttempts.filter(t => t > Date.now() - 60000);
        if (loginAttempts.length >= 15) return send(res, 429, { error: 'Thử lại sau một phút.' });
        loginAttempts.push(Date.now());
        const input = await body(req, 4096);
        if (input.username !== 'admin' || !equal(input.password, adminPassword)) return send(res, 401, { error: 'Sai thông tin đăng nhập.' });
        for (const [key, expiry] of sessions) if (expiry < Date.now()) sessions.delete(key);
        if (sessions.size >= 100) sessions.delete(sessions.keys().next().value);
        const session = randomBytes(32).toString('base64url');
        sessions.set(session, Date.now() + 12 * 60 * 60 * 1000);
        res.setHeader('Set-Cookie', `vending_session=${session}; HttpOnly; Secure; SameSite=Strict; Path=/api/sync; Max-Age=43200`);
        return send(res, 200, { ok: true });
      }
      const token = /(?:^|;\s*)vending_session=([A-Za-z0-9_-]{43})(?:;|$)/.exec(req.headers.cookie || '')?.[1];
      if (!token || !(sessions.get(token) > Date.now())) return send(res, 401, { error: 'Vui lòng đăng nhập.' });
      const catalogMatch = /^\/api\/sync\/devices\/([a-z0-9-]{1,64})\/catalog$/.exec(req.url);
      if (catalogMatch && req.method === 'GET') return send(res,200,catalog.list(store.data,catalogMatch[1]));
      if (catalogMatch && req.method === 'PUT') return send(res,200,catalog.save(store,catalogMatch[1],await body(req,16384)));
      if (req.url === '/api/sync/cards' && req.method === 'GET') return send(res, 200, cards.view(store.data));
      if (req.url === '/api/sync/cards' && req.method === 'POST') return send(res, 200, cards.admin(store, await body(req, 4096)));
      if (req.method === 'POST' && req.url === '/api/sync/media') return send(res, 201, await media.upload(req, path.join(path.dirname(options.dataFile), 'media'), options.origin));
      if (req.method === 'POST' && req.url === '/api/sync/logout') {
        sessions.delete(token);
        res.setHeader('Set-Cookie', 'vending_session=; HttpOnly; Secure; SameSite=Strict; Path=/api/sync; Max-Age=0');
        return send(res, 200, { ok: true });
      }
      if (req.method === 'GET' && req.url === '/api/sync/devices') return send(res, 200, { devices: store.list(), serverTime: Date.now() });
      if (req.method === 'GET' && req.url === '/api/sync/boards') return send(res, 200, { devices: boards.list(store), serverTime: Date.now() });
      const adMatch = /^\/api\/sync\/devices\/([a-z0-9-]{1,64})\/advertising$/.exec(req.url);
      if (adMatch && req.method === 'GET') return send(res, 200, advertising.get(store, adMatch[1]));
      if (adMatch && req.method === 'PUT') return send(res, 200, advertising.save(store, adMatch[1], await body(req, 16384)));
      const match = /^\/api\/sync\/devices\/([a-z0-9-]{1,64})\/products$/.exec(req.url);
      if (req.method === 'POST' && match) return send(res, 409, { error: 'Đang dùng dữ liệu bo mạch. Chỉnh giá tại máy để bo xác nhận; không ghi vào danh mục cục bộ.' });
      send(res, 404, { error: 'Not found' });
    }),
  };
}
if (require.main === module) {
  const dataDir = process.env.STATE_DIRECTORY || path.resolve(__dirname, 'data');
  const credentials = process.env.CREDENTIALS_DIRECTORY;
  const options = {
    dataFile: path.join(dataDir, 'sync.json'),
    passwordFile: path.join(credentials || dataDir, 'admin-password'),
    registryFile: credentials ? path.join(credentials, 'registry')
      : process.env.TCN_DEVICE_REGISTRY || '/var/www/tcn-vending-pay/data/devices.json',
    origin: 'https://admin.vending.kidoedu.edu.vn',
  };
  const app = handlers(options);
  const tlsDir = process.env.TCN_TLS_DIR || '/var/www/tcn-vending-pay/tls';
  const deviceServer = https.createServer({
    key: fs.readFileSync(credentials ? path.join(credentials, 'tls-key') : path.join(tlsDir, 'key.pem')),
    cert: fs.readFileSync(credentials ? path.join(credentials, 'tls-cert') : path.join(tlsDir, 'cert.pem')),
    minVersion: 'TLSv1.2' }, app.device);
  const adminServer = http.createServer(app.admin);
  for (const server of [deviceServer, adminServer]) { server.requestTimeout = 20000; server.headersTimeout = 15000; }
  adminServer.requestTimeout = 180000;
  deviceServer.listen(8444, '0.0.0.0');
  adminServer.listen(8098, '127.0.0.1');
  console.log('Vending sync: TLS device 8444, loopback admin 8098');
}
module.exports = { handlers };
