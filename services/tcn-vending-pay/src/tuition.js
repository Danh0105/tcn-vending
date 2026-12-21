'use strict';

const axios = require('axios');
const { createHash } = require('node:crypto');
const { execFile } = require('node:child_process');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const express = require('express');
const config = require('./config');
const store = require('./store');

const worker = readFileSync(join(__dirname, 'tuition-bank.cjs'), 'utf8');
const callbackPaths = [
  '/vpg/collection/api/v1/inq-bill',
  '/vpg/collection/api/v1/notify-bill',
  '/api/v1/notify-bill',
];

function invoke(payload) {
  return new Promise((resolve, reject) => {
    const child = execFile('docker', ['exec', '-i', 'school-fee-payment-be-api-1', 'node', '-e', worker],
      { timeout: 18000, maxBuffer: 128 * 1024 }, (error, stdout) => {
        if (error) return reject(new Error('Tuition gateway failed'));
        try { resolve(JSON.parse(stdout)); } catch { reject(new Error('Invalid tuition gateway response')); }
      });
    child.stdin.on('error', () => {});
    child.stdin.end(JSON.stringify(payload));
  });
}

function referenceFor(id) {
  if (!Number.isSafeInteger(id) || id < 1 || id > 99999999) throw new Error('Invalid vending order ID');
  return '9900' + String(id).padStart(8, '0');
}

async function generateQr({ id, amount }) {
  const reference = referenceFor(id);
  return invoke({ op: 'generate', reference, amount });
}

function bankOrder(code) {
  if (typeof code !== 'string' || !/^(?:[A-Za-z0-9]{7})?9900\d{8}$/.test(code)) return null;
  const order = store.get(Number(code.slice(-8)));
  if (order?.paymentRail !== 'tuition' || !order.custCode) return null;
  return code === order.custCode || code === referenceFor(order.id) ? order : null;
}

function recordReceipt(id, dto) {
  const order = store.get(id);
  const amount = String(dto.amount ?? '');
  const bankId = dto.bankTransId;
  if (!/^\d+(?:\.0+)?$/.test(amount) || Number(amount) !== order.amount ||
      (dto.currencyCode != null && !['VND', '704'].includes(String(dto.currencyCode)))) return ['05', 'Sai so tien'];
  if (typeof bankId !== 'string' || !bankId || bankId !== bankId.trim()) return ['06', 'Sai bankTransId'];
  const duplicate = store.findByBankTransId(bankId);
  if (duplicate?.id === id) return ['00', 'Already processed'];
  if (duplicate || order.bankTransId) return ['04', 'Giao dich trung'];
  if (!['PENDING', 'EXPIRED', 'CANCELLED'].includes(order.status)) return ['04', 'Trang thai don khong hop le'];
  const paidAt = Date.now();
  store.update(id, {
    status: order.status === 'PENDING' && paidAt < order.expiresAt ? 'PAID' : 'REVIEW_REQUIRED',
    bankTransId: bankId, paidAt,
  });
  return ['00', 'Thanh cong'];
}

async function forward(req, res, code) {
  const isTuition = req.get('X-TCN-Callback-Origin') === 'tuition' ||
    (typeof code === 'string' && code.length > 7 &&
     createHash('sha256').update(code.slice(0, 7)).digest('hex') === config.tuitionVacHash);
  const port = isTuition ? 3030 : 3000;
  const path = req.path.replace(/\/$/, '');
  const upstreamPath = !isTuition && path.endsWith('/notify-bill') ? '/api/v1/notify-bill' : path;
  const headers = {};
  for (const key of ['content-type', 'host', 'user-agent', 'x-real-ip', 'x-forwarded-for', 'x-forwarded-proto',
    'x-forwarded-host', 'x-forwarded-port']) {
    if (req.get(key)) headers[key] = req.get(key);
  }
  const response = await axios.post('http://127.0.0.1:' + port + upstreamPath, req.body, {
    headers, timeout: 12000, proxy: false, maxRedirects: 0, validateStatus: () => true, responseType: 'arraybuffer',
  });
  if (response.headers['content-type']) res.set('Content-Type', response.headers['content-type']);
  res.status(response.status).send(Buffer.from(response.data));
}

function callbackApp() {
  const app = express();
  app.post(callbackPaths, express.raw({ type: '*/*', limit: '32kb' }), async (req, res) => {
    try {
      let dto;
      try { dto = JSON.parse(req.body); } catch { return await forward(req, res); }
      const inquiry = req.path.includes('inq-bill');
      const code = inquiry ? dto?.data?.custCode : dto?.custCode;
      const order = bankOrder(code);
      if (!order) return await forward(req, res, code);

      if (inquiry) {
        const active = order.status === 'PENDING' && Date.now() < order.expiresAt;
        const response = await invoke({ op: 'inquiry', dto, reference: referenceFor(order.id),
          order: active ? { id: order.id, amount: order.amount, expiresAt: order.expiresAt } : null });
        return res.status(201).json(response);
      }
      if (!await invoke({ op: 'verify', dto })) {
        return res.status(201).json(await invoke({ op: 'ack', dto, result: ['01', 'Sai chu ky'] }));
      }
      const result = recordReceipt(order.id, dto);
      return res.status(201).json(await invoke({ op: 'ack', dto, result }));
    } catch {
      return res.sendStatus(502);
    }
  });
  return app;
}

module.exports = { generateQr, callbackApp, ready: () => invoke({ op: 'ready' }) };
