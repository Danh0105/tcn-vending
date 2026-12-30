'use strict';

// This report is produced only by the existing UART owner, never by the local product database.
const SOURCE = 'BOARD_UART';
const TTL = 60000;
const advertising = require('./advertising');
const catalog = require('./catalog');
function invalid() { throw Object.assign(new Error('Invalid board report'), { status: 400 }); }
function number(n, max = Number.MAX_SAFE_INTEGER) {
  if (!Number.isSafeInteger(n) || n < 0 || n > max) invalid();
  return n;
}
function text(s, max = 100) {
  if (typeof s !== 'string' || !s.length || s.length > max) invalid();
  return s;
}
function raw(s) {
  if (typeof s !== 'string' || !/^[0-9]{1,9}(\.[0-9]{1,2})?$/.test(s)) invalid();
  return s;
}
function observed(age, now) { return age == null ? null : now - number(age); }
function bool(value) { if (typeof value !== 'boolean') invalid(); return value; }
function validate(body, now) {
  if (!body || body.source !== SOURCE || body.schemaVersion !== 1 ||
      !Array.isArray(body.slots) || body.slots.length > 999 ||
      !Array.isArray(body.sales) || body.sales.length > 500) invalid();
  const board = body.identity == null ? null : {
    firmware: text(body.identity.firmware, 80), boardId: text(body.identity.boardId, 100),
    slotCount: number(body.identity.slotCount, 999),
  };
  if (board && board.slotCount < 1) invalid();
  const slots = body.slots.map(p => {
    const slot = number(p.slot, 999);
    if (!board || slot < 1 || slot > board.slotCount) invalid();
    const price = p.priceRaw == null ? null : raw(p.priceRaw);
    const inventory = p.stock == null && p.work == null ? null : {
      stock: number(p.stock, 1000000000), work: number(p.work, 999),
    };
    if (price != null && p.priceAgeMs == null || inventory != null && p.inventoryAgeMs == null) invalid();
    return { slot, priceRaw: price, priceObservedAt: price == null ? null : observed(p.priceAgeMs, now),
      stock: inventory?.stock ?? null, work: inventory?.work ?? null,
      inventoryObservedAt: inventory == null ? null : observed(p.inventoryAgeMs, now) };
  });
  if (new Set(slots.map(p => p.slot)).size !== slots.length) invalid();
  const sales = body.sales.map(s => {
    if (!['SELECTED', 'DISPENSING', 'SOLD', 'FAILED', 'UNAVAILABLE', 'REVIEW'].includes(s.state)) invalid();
    return { id: text(s.id), revision: number(s.revision), slot: number(s.slot, 999),
      state: s.state, priceRaw: s.priceRaw == null ? null : raw(s.priceRaw),
      amountVnd: s.amountVnd == null ? null : number(s.amountVnd),
      observedAt: number(s.observedAt), source: SOURCE };
  });
  if (new Set(sales.map(s => s.id)).size !== sales.length ||
      sales.some(s => s.state === 'SOLD' && (s.slot < 1 || s.priceRaw == null))) invalid();
  const balance = body.balance == null ? null : {
    raw: raw(body.balance.raw), observedAt: observed(body.balance.ageMs, now),
  };
  if (balance && balance.observedAt == null) invalid();
  return { source: SOURCE, schemaVersion: 1, session: text(body.session), sequence: number(body.sequence),
    model: text(body.model, 80), appVersion: text(body.appVersion, 40), uart: text(body.uart, 80),
    deviceTime: number(body.deviceTime), listening: bool(body.listening), conflict: bool(body.conflict),
    unitVnd: number(body.unitVnd, 1000000), identity: board,
    lastRxAt: observed(body.lastRxAgeMs, now), balance, slots, sales };
}
function ingest(store, id, body, now = Date.now()) {
  const report = validate(body, now);
  const adReceipt = advertising.receipt(body.advertising, now);
  const next = structuredClone(store.data);
  const device = next.devices[id] || { commands: [] };
  const previous = device.board;
  if ((device.retiredBoardSessions || []).includes(report.session)) {
    return { accepted: false, serverTime: now, acknowledged: [] };
  }
  if (previous?.session === report.session && previous.sequence >= report.sequence) {
    return { accepted: false, serverTime: now, acknowledged: [] };
  }
  const sales = device.boardSales || {};
  if (previous && previous.session !== report.session) {
    device.retiredBoardSessions = [...(device.retiredBoardSessions || []), previous.session].slice(-32);
  }
  const acknowledged = [];
  for (const sale of report.sales) {
    const old = Object.hasOwn(sales, sale.id) ? sales[sale.id] : null;
    // Retries may contain older revisions. A terminal result never becomes pending again.
    if (!old || sale.revision > old.revision && ['SELECTED', 'DISPENSING'].includes(old.state)) {
      Object.defineProperty(sales, sale.id, { value: sale, enumerable: true, configurable: true, writable: true });
    }
    acknowledged.push({ id: sale.id, revision: sale.revision });
  }
  delete report.sales;
  device.board = { ...report, receivedAt: now };
  device.boardSales = sales;
  const slotConfig = catalog.exchange(device, body.catalog, now);
  if (adReceipt && adReceipt.revision <= (device.advertising?.revision || 0)) device.advertisingReceipt = adReceipt;
  next.devices[id] = device;
  store.save(next);
  return { accepted: true, acknowledged, serverTime: now, advertising: device.advertising || advertising.defaults(), slotConfig };
}
function list(store, now = Date.now()) {
  return Object.entries(store.data.devices).map(([id, device]) => {
    const b = device.board;
    if (!b) return { id, source: SOURCE, status: 'WAITING', gatewayOnline: false,
      lastSeen: null, board: null, slots: [], transactions: [], totals: null };
    const gatewayOnline = now - b.receivedAt < TTL;
    const live = gatewayOnline && b.listening && !b.conflict && b.identity && b.lastRxAt != null && now - b.lastRxAt < TTL;
    const status = b.conflict ? 'CONFLICT' : !gatewayOnline || !b.listening ? 'DISCONNECTED'
      : b.lastRxAt == null || !b.identity ? 'WAITING' : live ? 'LIVE' : 'STALE';
    const transactions = Object.values(device.boardSales || {}).sort((a, c) => c.observedAt - a.observedAt);
    const sold = transactions.filter(t => t.state === 'SOLD');
    return { id, source: SOURCE, status, gatewayOnline, lastSeen: b.receivedAt,
      board: { ...b, slots: undefined, balance: b.balance && { ...b.balance,
        fresh: !!live && now - b.balance.observedAt < 45000 } },
      slots: b.slots.map(s => ({ ...s,
        priceFresh: !!live && s.priceObservedAt != null && now - s.priceObservedAt < TTL,
        inventoryFresh: !!live && s.inventoryObservedAt != null && now - s.inventoryObservedAt < TTL })),
      transactions: transactions.slice(0, 1000),
      totals: !b.identity && transactions.length === 0 ? null : { observedTransactions: transactions.length, sold: sold.length,
        revenueVnd: sold.reduce((sum, s) => sum + (s.amountVnd ?? 0), 0),
        unconverted: sold.filter(s => s.amountVnd == null).length,
        review: transactions.filter(s => s.state === 'REVIEW').length } };
  });
}
module.exports = { ingest, list };
