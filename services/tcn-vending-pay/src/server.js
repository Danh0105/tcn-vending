'use strict';

const express = require('express');
const QRCode = require('qrcode');
const { createServer } = require('node:https');
const { readFileSync } = require('node:fs');
const { resolve } = require('node:path');
const config = require('./config');
const store = require('./store');
const commerce = require('./kido-commerce');
const orderMap = require('./kido-order-map');
const tuition = require('./tuition');
const { authenticate } = require('./devices');

const kiosk = express();
const health = express();
const generating = new Set();

function handleError(error, req, res, next) {
  if (res.headersSent) return next(error);
  if (error.status >= 400 && error.status < 500) {
    return res.status(error.status).json({ error: 'Invalid request body' });
  }
  res.status(500).json({ error: 'Payment service error' });
}

function bankConfigured() {
  return config.paymentRail === 'tuition' || (config.paymentRail === 'kido' && commerce.isConfigured());
}

function healthResponse(req, res) {
  res.json({ ok: true, bankConfigured: bankConfigured() });
}

health.get('/health', healthResponse);
kiosk.get('/health', healthResponse);
kiosk.use('/api/orders', authenticate, express.json({ limit: '4kb' }), (req, res, next) => {
  res.set('Cache-Control', 'no-store');
  next();
});

function serialize(order) {
  const { id, status, amount, slot, productCode, quantity, expiresAt, qrContent } = order;
  return { orderId: id, status, amount, slot, productCode, quantity, expiresAt,
    qrContent: status === 'PENDING' ? qrContent : null };
}

kiosk.post('/api/orders', async (req, res, next) => {
  const { deviceId, productCode, quantity } = req.body || {};
  const requestId = req.get('Idempotency-Key') || '';
  if (deviceId !== req.device.id || typeof productCode !== 'string' || quantity !== 1 ||
      !/^[a-zA-Z0-9_-]{1,64}$/.test(productCode) || !/^[a-fA-F0-9-]{36}$/.test(requestId)) {
    return res.status(400).json({ error: 'Invalid device, product or quantity' });
  }

  let order;
  try {
    const existing = store.findRequest(deviceId, requestId);
    if (existing) {
      if (existing.productCode !== productCode || existing.quantity !== quantity) return res.sendStatus(409);
      if (generating.has(existing.id)) return res.status(409).json({ error: 'QR creation in progress' });
      return res.json(serialize(currentOrder(existing)));
    }
    const products = req.device.products;
    const product = Object.hasOwn(products, productCode) && products[productCode];
    if (!product || !product.enabled || !Number.isSafeInteger(product.slot) || product.slot <= 0 ||
        !Number.isSafeInteger(product.price) || product.price <= 0 || typeof product.name !== 'string') {
      return res.status(404).json({ error: 'Product unavailable' });
    }
    if (!bankConfigured()) return res.status(503).json({ error: 'Thanh toán QR chưa được cấu hình' });
    order = store.createOrder({ deviceId, requestId, productCode, quantity, slot: product.slot,
      productName: product.name, amount: product.price * quantity, paymentRail: config.paymentRail });
    generating.add(order.id);
    let qr;
    if (order.paymentRail === 'tuition') {
      qr = await tuition.generateQr(order);
    } else {
      const kidoOrder = await commerce.createOrder(order);
      orderMap.link(order.id, kidoOrder.orderId, kidoOrder.source);
      qr = await commerce.generateQr(kidoOrder.orderId, order.amount);
    }
    const expiresAt = qr.expiredAt ? Date.parse(qr.expiredAt) : Date.now() + config.qrExpiryMinutes * 60000;
    if (!Number.isFinite(expiresAt) || expiresAt <= Date.now()) throw new Error('Invalid QR expiry');
    return res.json(serialize(store.update(order.id, {
      status: 'PENDING', qrContent: qr.qrContent, custCode: qr.custCode, expiresAt,
    })));
  } catch (error) {
    if (!order) return next(error);
    try {
      store.update(order.id, { status: 'REVIEW_REQUIRED' });
    } catch (writeError) {
      return next(writeError);
    }
    return res.status(502).json({ error: 'QR creation failed', orderId: order.id });
  } finally {
    if (order) generating.delete(order.id);
  }
});

function currentOrder(order) {
  if (order.status === 'PENDING' && order.expiresAt <= Date.now()) {
    return store.update(order.id, { status: 'EXPIRED' });
  }
  if (order.status === 'GENERATING' && !generating.has(order.id)) {
    return store.update(order.id, { status: 'REVIEW_REQUIRED' });
  }
  return order;
}

kiosk.param('id', (req, res, next, id) => {
  const order = /^[1-9][0-9]*$/.test(id) && store.get(Number(id));
  if (!order || order.deviceId !== req.device.id) return res.sendStatus(404);
  req.order = currentOrder(order);
  next();
});

async function checkReceipt(order) {
  const kidoId = orderMap.kidoIdFor(order.id);
  if (!kidoId || !['PENDING', 'EXPIRED', 'CANCELLED'].includes(order.status)) return order;
  let bankTransId;
  try {
    bankTransId = await commerce.receipt(kidoId, order.amount);
  } catch {
    return store.get(order.id);
  }

  const current = currentOrder(store.get(order.id));
  if (!bankTransId || !['PENDING', 'EXPIRED', 'CANCELLED'].includes(current.status)) return current;
  const duplicate = store.findByBankTransId(bankTransId);
  if (duplicate && duplicate.id !== current.id) {
    return store.update(current.id, { status: 'REVIEW_REQUIRED' });
  }
  return store.update(current.id, {
    status: current.status === 'PENDING' ? 'PAID' : 'REVIEW_REQUIRED',
    bankTransId, paidAt: Date.now(),
  });
}

kiosk.get('/api/orders/:id', async (req, res, next) => {
  try {
    res.json(serialize(await checkReceipt(req.order)));
  } catch (error) {
    next(error);
  }
});
kiosk.get('/api/orders/:id/qr.png', async (req, res, next) => {
  if (req.order.status !== 'PENDING' || !req.order.qrContent) return res.sendStatus(404);
  try {
    const requested = typeof req.query.size === 'string' ? Number(req.query.size) : 0;
    const size = Number.isInteger(requested) && requested >= 128 && requested <= 1024 ? requested : 560;
    const margin = 4;
    const modules = QRCode.create(req.order.qrContent).modules.size;
    const scale = Math.floor(size / (modules + 2 * margin));
    const png = await QRCode.toBuffer(req.order.qrContent, { type: 'png', margin, scale: Math.max(1, scale) });
    res.type('png').send(png);
  } catch (error) {
    next(error);
  }
});

kiosk.post('/api/orders/:id/claim', (req, res) => {
  if (!config.vendReleased) return res.sendStatus(423);
  const registered = req.order.paymentRail === 'tuition' ? req.order.custCode : orderMap.kidoIdFor(req.order.id);
  if (req.order.status !== 'PAID' || !req.order.bankTransId || !registered) return res.sendStatus(409);
  res.json(serialize(store.update(req.order.id, { status: 'DISPENSING', claimedAt: Date.now() })));
});

kiosk.post('/api/orders/:id/delivered', (req, res) => {
  if (req.order.status === 'DELIVERED') return res.json({ ok: true });
  if (req.order.status !== 'DISPENSING') return res.sendStatus(409);
  store.update(req.order.id, { status: 'DELIVERED', deliveredAt: Date.now() });
  res.json({ ok: true });
});

kiosk.post('/api/orders/:id/review', (req, res) => {
  if (req.order.status === 'REVIEW_REQUIRED') return res.json({ ok: true });
  if (!['PAID', 'DISPENSING'].includes(req.order.status)) return res.sendStatus(409);
  store.update(req.order.id, { status: 'REVIEW_REQUIRED' });
  res.json({ ok: true });
});

kiosk.post('/api/orders/:id/cancel', (req, res) => {
  if (req.order.status === 'PENDING') store.update(req.order.id, { status: 'CANCELLED' });
  else if (req.order.status === 'PAID') store.update(req.order.id, { status: 'REVIEW_REQUIRED' });
  else if (!['CANCELLED', 'EXPIRED', 'REVIEW_REQUIRED'].includes(req.order.status)) return res.sendStatus(409);
  res.json({ ok: true });
});
kiosk.use(handleError);

const tls = resolve(__dirname, '..', 'tls');
createServer({
  key: readFileSync(resolve(tls, 'key.pem')),
  cert: readFileSync(resolve(tls, 'cert.pem')),
  minVersion: 'TLSv1.2',
}, kiosk).listen(Number(process.env.TCN_HTTPS_PORT || 8443));
health.listen(config.port, '127.0.0.1');
tuition.callbackApp().listen(4101, '127.0.0.1');
