'use strict';

const { createHash, timingSafeEqual } = require('node:crypto');
const { readFileSync } = require('node:fs');
const { resolve } = require('node:path');

const registryPath = resolve(__dirname, '..', 'data', 'devices.json');

function authenticate(req, res, next) {
  const id = req.get('X-Device-Id');
  const token = /^Bearer ([A-Za-z0-9_-]{43})$/.exec(req.get('Authorization') || '')?.[1];
  if (!id || !/^[a-z0-9-]{1,64}$/.test(id) || !token) return res.sendStatus(401);

  let devices;
  try {
    devices = JSON.parse(readFileSync(registryPath, 'utf8'));
  } catch {
    return res.status(503).json({ error: 'Device registry unavailable' });
  }
  const device = Object.hasOwn(devices, id) && devices[id];
  if (!device || !/^[a-f0-9]{64}$/.test(device.tokenHash) ||
      !timingSafeEqual(createHash('sha256').update(token).digest(), Buffer.from(device.tokenHash, 'hex'))) {
    return res.sendStatus(401);
  }
  req.device = { id, products: device.products || {} };
  next();
}

module.exports = { authenticate };
