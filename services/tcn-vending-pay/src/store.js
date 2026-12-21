'use strict';

const fs = require('fs');
const path = require('path');

const FILE = path.join(__dirname, '..', 'data', 'orders.json');

function load() {
  try {
    return JSON.parse(fs.readFileSync(FILE, 'utf8'));
  } catch (error) {
    if (error.code !== 'ENOENT') throw new Error('Cannot load TCN payment orders');
    return { nextId: 1, orders: {} };
  }
}

// Single in-process mutation queue: this service has exactly one writer, so a plain in-memory
// object plus atomic temp+rename write is enough — no concurrent-writer races to guard against.
let state = load();

function persist(nextState) {
  const tmp = FILE + '.tmp';
  const fd = fs.openSync(tmp, 'w', 0o600);
  try {
    fs.writeFileSync(fd, JSON.stringify(nextState, null, 2));
    fs.fsyncSync(fd);
  } finally {
    fs.closeSync(fd);
  }
  fs.renameSync(tmp, FILE);
  state = nextState;
  const directory = fs.openSync(path.dirname(FILE), 'r');
  try {
    fs.fsyncSync(directory);
  } finally {
    fs.closeSync(directory);
  }
}

function createOrder({ deviceId, requestId, productCode, quantity, slot, productName, amount, paymentRail }) {
  const id = state.nextId;
  const order = {
    id,
    deviceId,
    requestId,
    productCode,
    quantity,
    slot,
    productName,
    amount,
    paymentRail,
    qrContent: null,
    status: 'GENERATING',
    bankTransId: null,
    createdAt: Date.now(),
    expiresAt: null,
    paidAt: null,
    deliveredAt: null,
  };
  persist({ nextId: id + 1, orders: { ...state.orders, [id]: order } });
  return order;
}

function get(id) {
  return state.orders[id] || null;
}

function findRequest(deviceId, requestId) {
  return Object.values(state.orders).find((o) => o.deviceId === deviceId && o.requestId === requestId);
}

function findByBankTransId(bankTransId) {
  if (!bankTransId) return null;
  return Object.values(state.orders).find((o) => o.bankTransId === bankTransId) || null;
}

function update(id, patch) {
  const order = state.orders[id];
  if (!order) return null;
  const updated = { ...order, ...patch };
  persist({ ...state, orders: { ...state.orders, [id]: updated } });
  return updated;
}

module.exports = { createOrder, get, findRequest, findByBankTransId, update };
