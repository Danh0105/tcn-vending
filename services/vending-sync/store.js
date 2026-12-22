'use strict';
const fs = require('node:fs');
const path = require('node:path');
const { randomUUID } = require('node:crypto');

function fail(message, status = 400) { throw Object.assign(new Error(message), { status }); }
function integer(value, min = 0, max = Number.MAX_SAFE_INTEGER) {
  if (!Number.isSafeInteger(value) || value < min || value > max) fail('Invalid number');
  return value;
}
function string(value, max = 160) {
  if (typeof value !== 'string' || !value.trim() || value.length > max) fail('Invalid text');
  return value;
}
function boolean(value) { if (typeof value !== 'boolean') fail('Invalid boolean'); return value; }
function product(value) {
  if (!value || typeof value !== 'object') fail('Invalid product');
  return { slot: integer(value.slot, 1, 999), name: string(value.name, 120),
    price: integer(value.price, 0, 100000000), stock: integer(value.stock, 0, 100000),
    enabled: boolean(value.enabled) };
}
function snapshot(value) {
  if (!value || !Array.isArray(value.products) || value.products.length > 999 ||
      !Array.isArray(value.transactions) || value.transactions.length > 1000) fail('Invalid snapshot');
  const products = value.products.map(product);
  if (new Set(products.map(p => p.slot)).size !== products.length) fail('Duplicate slot');
  const transactions = value.transactions.map(t => {
    if (!['MOCK', 'LIVE', 'BANK_QR'].includes(t.source) ||
        !['PAID', 'DELIVERED', 'REVIEW_REQUIRED', 'CANCELLED'].includes(t.status)) fail('Invalid transaction');
    return { id: string(t.id, 100), ts: integer(t.ts), slot: integer(t.slot, 1, 999),
      productName: string(t.productName, 160), price: integer(t.price), received: integer(t.received),
      changeDue: integer(t.changeDue), status: t.status, source: t.source,
      revenueConfirmed: boolean(t.revenueConfirmed), deliveredAt: t.deliveredAt == null ? null : integer(t.deliveredAt) };
  });
  const flags = {};
  for (const key of ['liveEnabled', 'mockEnabled', 'localOnly', 'cashMaintenance', 'unresolvedReview']) {
    flags[key] = boolean(value.flags?.[key]);
  }
  const results = (value.results || []).map(r => {
    if (!['APPLIED', 'CONFLICT', 'REJECTED'].includes(r.status)) fail('Invalid result');
    return { id: string(r.id, 100), status: r.status };
  });
  if (results.length > 100) fail('Too many results');
  return { model: string(value.model, 80), appVersion: string(value.appVersion, 40),
    deviceTime: integer(value.deviceTime), products, transactions, flags,
    confirmedRevenue: integer(value.confirmedRevenue), totalTransactions: integer(value.totalTransactions),
    firmware: typeof value.firmware === 'string' ? value.firmware.slice(0, 80) : null,
    boardBalance: value.boardBalance == null ? null : {
      amount: string(value.boardBalance.amount, 40), fresh: boolean(value.boardBalance.fresh),
      reviewRequired: boolean(value.boardBalance.reviewRequired) }, results };
}
function sameProduct(a, b) { return JSON.stringify(product(a)) === JSON.stringify(product(b)); }

class SyncStore {
  constructor(file) {
    this.file = file;
    try { this.data = JSON.parse(fs.readFileSync(file, 'utf8')); }
    catch (e) { if (e.code !== 'ENOENT') throw e; this.data = { devices: {} }; }
  }
  save(next) {
    fs.mkdirSync(path.dirname(this.file), { recursive: true, mode: 0o700 });
    const fd = fs.openSync(this.file + '.tmp', 'w', 0o600);
    try { fs.writeFileSync(fd, JSON.stringify(next)); fs.fsyncSync(fd); } finally { fs.closeSync(fd); }
    fs.renameSync(this.file + '.tmp', this.file);
    this.data = next;
  }
  ingest(id, body) {
    const report = snapshot(body);
    const next = structuredClone(this.data);
    const device = next.devices[id] || { commands: [] };
    for (const result of report.results) {
      const command = device.commands.find(c => c.id === result.id);
      if (command?.status === 'PENDING') Object.assign(command, { status: result.status, completedAt: Date.now() });
    }
    delete report.results;
    device.snapshot = report;
    device.lastSeen = Date.now();
    // Expired commands never reach the device after a prolonged disconnection.
    for (const c of device.commands) if (c.status === 'PENDING' && c.expiresAt < Date.now()) c.status = 'EXPIRED';
    device.commands = device.commands.filter(c => c.status === 'PENDING').concat(
      device.commands.filter(c => c.status !== 'PENDING').slice(-100));
    next.devices[id] = device;
    this.save(next);
    return { commands: device.commands.filter(c => c.status === 'PENDING'), serverTime: Date.now() };
  }
  list() {
    return Object.entries(this.data.devices).map(([id, device]) => ({ id, ...device,
      online: Date.now() - device.lastSeen < 60000 }));
  }
  edit(id, body) {
    const device = this.data.devices[id];
    if (!device?.snapshot) fail('Máy chưa gửi dữ liệu.', 409);
    if (Date.now() - device.lastSeen >= 60000) fail('Máy đang mất kết nối. Chờ máy trực tuyến rồi lưu.', 409);
    const requested = product(body.product);
    if (requested.price < 1) fail('Giá bán phải lớn hơn 0.');
    const current = device.snapshot.products.find(p => p.slot === requested.slot);
    if (!current || !body.expected || !sameProduct(current, body.expected) || body.expected.slot !== requested.slot) {
      fail('Dữ liệu đã thay đổi. Tải lại trước khi sửa.', 409);
    }
    if (device.commands.some(c => c.status === 'PENDING' && c.product.slot === requested.slot && c.expiresAt > Date.now())) {
      fail('Khay này đang có thay đổi chờ máy xác nhận.', 409);
    }
    if (device.commands.filter(c => c.status === 'PENDING').length >= 50) fail('Hàng chờ đã đầy.', 409);
    const command = { id: randomUUID(), type: 'PRODUCT_UPDATE', product: requested, expected: current,
      status: 'PENDING', createdAt: Date.now(), expiresAt: Date.now() + 10 * 60 * 1000 };
    const next = structuredClone(this.data);
    next.devices[id].commands.push(command);
    this.save(next);
    return command;
  }
}
module.exports = { SyncStore, product, snapshot };
