'use strict';

const axios = require('axios');
const { readFileSync } = require('node:fs');
const config = require('./config');

const origin = 'https://kidoedu.vn';
const source = 'TCN_VENDING';

function credentials() {
  if (!config.kidoMerchantApproved || !/^\/api\/[a-zA-Z0-9_-]+(?:\/[a-zA-Z0-9_-]+)*\/?$/.test(config.kidoOrderPath) ||
      config.kidoOrderPath.replace(/\/+$/, '').toLowerCase() === '/api/orders' || !config.kidoTokenPath) return null;
  try {
    const token = readFileSync(config.kidoTokenPath, 'utf8').trim();
    return token ? { Authorization: 'Bearer ' + token } : null;
  } catch {
    return null;
  }
}

function request(method, path, data, headers = {}) {
  return axios.request({ method, url: origin + path, data, headers, timeout: 5000, maxRedirects: 0 });
}

async function createOrder(order) {
  const auth = credentials();
  if (!auth) throw new Error('Kido commerce is disabled');
  const { data } = await request('POST', config.kidoOrderPath, {
    source, externalOrderId: String(order.id), amount: order.amount,
    productCode: order.productCode, quantity: order.quantity, deviceId: order.deviceId,
    paymentMethod: 'vietqr',
  }, { ...auth, 'Idempotency-Key': source + ':' + order.id });
  if (data?.source !== source || !Number.isSafeInteger(data.orderId) || data.orderId < 1 ||
      Number(data.totalAmount) !== order.amount) throw new Error('Invalid Kido vending order');
  return data;
}

async function generateQr(orderId, amount) {
  const auth = credentials();
  if (!auth) throw new Error('Kido commerce is disabled');
  const { data } = await request('POST', '/api/vietqr/generate', {
    orderId, amount, purpose: 'Thanhtoandonhang' + orderId,
  }, auth);
  const qr = data?.data;
  if (typeof qr?.base64QRCode !== 'string') throw new Error('Invalid Kido QR response');
  const qrContent = Buffer.from(qr.base64QRCode, 'base64').toString('utf8');
  if (!qrContent.trim()) throw new Error('Empty Kido QR response');
  return { qrContent, expiredAt: qr.expiredAt };
}

async function receipt(orderId, amount) {
  const auth = credentials();
  if (!auth) return null;
  const path = '/api/orders/' + orderId;
  const { data: status } = await request('GET', path + '/status');
  if (status?.orderId !== orderId || status.paymentStatus !== 'Paid') return null;
  const { data } = await request('GET', path, undefined, auth);
  if (data?.orderId !== orderId || data.source !== source || data.paymentMethod !== 'vietqr' ||
      data.paymentStatus !== 'Paid' || Number(data.totalAmount) !== amount ||
      typeof data.bankTransId !== 'string' || !data.bankTransId || data.bankTransId !== data.bankTransId.trim()) {
    return null;
  }
  return data.bankTransId;
}

module.exports = { isConfigured: () => credentials() !== null, createOrder, generateQr, receipt };
