'use strict';

const { randomUUID, timingSafeEqual } = require('node:crypto');
const { readFileSync, statSync } = require('node:fs');
const { join } = require('node:path');
const { parseEnv } = require('node:util');

const merchant = '9752';
const bankEndpoint = 'https://api.vietinbank.vn/vtb/public/vietqr/v1/generator';
const bankTime = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Ho_Chi_Minh', year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23',
});

function now() {
  const parts = Object.fromEntries(bankTime.formatToParts().map(({ type, value }) => [type, value]));
  return parts.year + parts.month + parts.day + parts.hour + parts.minute + parts.second;
}

function text(value) { return typeof value === 'string' ? value : ''; }
function validId(value) { return Number.isSafeInteger(value) && value > 0; }

function selectVaPrefix(local, kido) {
  const source = local.TCN_VA_SOURCE || 'dedicated';
  if (source === 'kido') return text(kido.VTB_ACCOUNT);
  if (source === 'dedicated') return text(local.TCN_VA_PREFIX);
  return '';
}

function createApps({ express, qr, crypto, relay, prefix, isEnabled, qrToken }) {
  const internal = express();
  const bank = express();
  const expectedAuth = Buffer.from('Bearer ' + qrToken);
  const json = express.json({ limit: '16kb' });
  const tcnReference = prefix + 'TCN';

  function resolveOrder(custCode) {
    if (!text(custCode).startsWith(tcnReference)) return null;
    const suffix = custCode.slice(tcnReference.length);
    const id = Number(suffix);
    return validId(id) && String(id) === suffix ? id : null;
  }

  internal.use((req, res, next) => {
    const actual = Buffer.from(req.get('Authorization') || '');
    if (actual.length !== expectedAuth.length || !timingSafeEqual(actual, expectedAuth)) {
      return res.sendStatus(401);
    }
    next();
  });
  internal.get('/ready', (req, res) => res.json({ ready: isEnabled() }));
  internal.post('/qr', json, async (req, res) => {
    if (!isEnabled()) return res.sendStatus(503);
    const { orderId, amount } = req.body || {};
    if (!validId(orderId) || !validId(amount)) return res.sendStatus(400);
    const reference = 'TCN' + orderId;
    const accountNumber = prefix + reference;
    const purposeOfTrans = 'Thanhtoandonhang' + reference;
    const requestId = randomUUID();
    try {
      const result = await qr.generateQr({ requestId, data: { accountNumber, amount, purposeOfTrans } });
      if (result?.requestId !== requestId || result.providerId !== merchant || result.merchantId !== merchant ||
          !text(result.data?.base64QRCode)) return res.sendStatus(502);
      const qrContent = Buffer.from(result.data.base64QRCode, 'base64').toString('utf8');
      if (!qrContent.trim()) return res.sendStatus(502);
      res.json({ custCode: accountNumber, qrContent, expiredAt: result.data.expiredAt || null });
    } catch {
      res.sendStatus(502);
    }
  });

  function gate(req, res, next) {
    if (!isEnabled()) return res.sendStatus(503);
    next();
  }

  bank.post('/vpg/collection/api/v1/inq-bill', gate, json, async (req, res) => {
    const { header = {}, data = {} } = req.body || {};
    const transId = text(data?.transId);
    const transTime = text(data?.transTime);
    const custCode = text(data?.custCode);
    const send = (errorCode, errorDesc, amount = '0') => {
      const custName = errorCode === '00' ? 'TCNVENDING_' + amount + 'VND' : '';
      const details = { transId, transTime, custCode, custName, billId: null, amount,
        amountMin: null, preseve1: null, preseve2: null, preseve3: null };
      res.json({
        header: { msgId: text(header?.msgId), msgType: '1110', channelId: text(header?.channelId),
          providerId: text(header?.providerId), merchantId: text(header?.merchantId),
          productId: text(header?.productId), timestamp: now(),
          signature: crypto.sign(transId + transTime + custCode + custName + amount + errorCode) },
        data: { errors: { errorCode, errorDesc }, details },
      });
    };
    if (!transId || !transTime || !custCode) return send('99', 'Thieu du lieu bat buoc');
    if (header?.merchantId !== merchant || header.providerId !== merchant || !text(header.signature) ||
        !crypto.verify(transId + transTime + custCode, header.signature)) return send('01', 'Sai chu ky');
    const orderId = resolveOrder(custCode);
    if (orderId === null) return send('02', 'Ma KH/Hoa don khong ton tai');
    let bill;
    try {
      bill = await relay('inq-bill', { orderId, transId, custCode });
    } catch {
      return send('99', 'Loi he thong');
    }
    if (bill.found !== true) return send('02', 'Ma KH/Hoa don khong ton tai');
    if (!validId(bill.amount)) return send('99', 'Loi he thong');
    return send('00', 'Xu ly thanh cong', String(bill.amount));
  });

  bank.post('/api/v1/notify-bill', gate, json, async (req, res) => {
    const dto = req.body || {};
    const transId = text(dto.transId);
    const transTime = text(dto.transTime);
    const custCode = text(dto.custCode);
    const amount = typeof dto.amount === 'number' ? String(dto.amount) : text(dto.amount);
    const bankTransId = text(dto.bankTransId);
    const remark = text(dto.remark);
    const send = (errorCode, errorDesc) => res.json({
      transId, providerId: text(dto.providerId), errorCode, errorDesc,
      signature: crypto.sign(transId + errorCode + errorDesc),
    });
    const signed = transId + transTime + custCode + amount + bankTransId + remark;
    if (dto.providerId !== merchant || !transId || !transTime || !custCode || !text(dto.signature) ||
        !crypto.verify(signed, dto.signature)) return send('01', 'Sai chu ky');
    const orderId = resolveOrder(custCode);
    if (orderId === null) return send('04', 'Sai custCode');
    if (!/^\d+$/.test(amount) || !validId(Number(amount)) || dto.currencyCode !== 'VND') {
      return send('05', 'Sai so tien');
    }
    if (!bankTransId || bankTransId !== bankTransId.trim()) return send('06', 'Thieu bankTransId');
    let result;
    try {
      result = await relay('notify-bill', { orderId, transId, custCode, amount: Number(amount), bankTransId });
    } catch {
      return send('99', 'Loi he thong');
    }
    return send(result.errorCode, result.errorDesc);
  });

  function closeOnError(error, req, res, next) {
    if (res.headersSent) return next(error);
    res.sendStatus(error.status === 400 || error.status === 413 ? error.status : 500);
  }
  internal.use(closeOnError);
  bank.use(closeOnError);
  return { internal, bank };
}

function start() {
  const kido = '/var/www/kidoedu/be/be';
  const shared = '/etc/tcn-kido-qrmap';
  const local = parseEnv(readFileSync(join(shared, 'bridge.env'), 'utf8'));
  const env = parseEnv(readFileSync(join(kido, '.env'), 'utf8'));
  const bankVariables = ['VIETINBANK_BASE_URL', 'VIETINBANK_CLIENT_ID', 'VIETINBANK_CLIENT_SECRET',
    'VIETINBANK_PRIVATE_KEY_PATH', 'VIETINBANK_PUBLIC_KEY_PATH', 'VIETINBANK_NOTIFY_CERT_PATH'];
  for (const name of bankVariables) if (env[name]) process.env[name] = env[name];
  const express = require(join(kido, 'node_modules', 'express'));
  const axios = require(join(kido, 'node_modules', 'axios', 'dist', 'node', 'axios.cjs'));
  axios.defaults.maxRedirects = 0;
  const { VietQrService } = require(join(kido, 'dist', 'viettinbank', 'vietqr', 'vietqr.service'));
  const { CryptoKeyService } = require(join(kido, 'dist', 'viettinbank', 'crypto', 'crypto-key.service'));
  const prefix = selectVaPrefix(local, env);
  const qrToken = readFileSync(join(shared, 'qr.token'), 'utf8').trim();
  const relayToken = readFileSync(join(shared, 'callback.token'), 'utf8').trim();
  if (![qrToken, relayToken].every(token => /^[a-f0-9]{64}$/.test(token))) {
    throw new Error('Invalid internal authentication configuration');
  }
  function isEnabled() {
    return local.TCN_MERCHANT_APPROVED === 'true' && /^[A-Za-z0-9]+$/.test(prefix) &&
      env.VIETINBANK_BASE_URL === bankEndpoint && bankVariables.every(name => Boolean(env[name])) &&
      bankVariables.filter(name => name.endsWith('_PATH')).every(name => {
        try { return statSync(env[name]).isFile(); } catch { return false; }
      });
  }
  async function relay(kind, payload) {
    const response = await axios.post('http://127.0.0.1:4101/internal/' + kind, payload, {
      headers: { Authorization: 'Bearer ' + relayToken }, timeout: 3000, proxy: false, maxRedirects: 0,
    });
    return response.data;
  }
  const { internal, bank } = createApps({
    express, qr: new VietQrService(), crypto: new CryptoKeyService(), relay, prefix, qrToken, isEnabled,
  });
  internal.listen('/run/tcn-kido-qrmap/qr.sock');
  bank.listen(4103, '127.0.0.1');
}

if (require.main === module) start();
module.exports = { createApps, selectVaPrefix };
