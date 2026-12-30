"use strict";
const { randomUUID } = require("node:crypto");

function fail(message, status = 400) {
  throw Object.assign(new Error(message), { status });
}
function device(data, id) {
  if (!Object.hasOwn(data.devices, id)) fail("Không tìm thấy máy.", 404);
  return data.devices[id];
}
function list(data, id) {
  const d = device(data, id);
  return {
    count: d.board?.identity?.slotCount || d.catalogCount || 49,
    rows: Object.values(d.catalog || {}),
  };
}
function field(previous, value, reset) {
  if (previous && previous.value === value && !reset) return previous;
  return { value, id: randomUUID(), status: "WAITING", created: Date.now() };
}
function save(store, id, input) {
  const { slot, revision, name, image, price, stock, resetPrice, resetStock } =
    input || {};
  const next = structuredClone(store.data);
  const d = device(next, id);
  const count = list(next, id).count;
  if (
    !Number.isInteger(slot) ||
    slot < 1 ||
    slot > count ||
    typeof name !== "string" ||
    !name.trim() ||
    name.length > 64 ||
    typeof image !== "string" ||
    image.length > 12000 ||
    (image &&
      !/^data:image\/jpeg;base64,\/9j\/[a-zA-Z0-9+/]+=*$/.test(image)) ||
    !Number.isSafeInteger(price) ||
    price < 1 ||
    price > 100000000 ||
    !Number.isInteger(stock) ||
    stock < 0 ||
    stock > 999
  )
    fail("Kiểm tra khay, tên, ảnh JPEG, giá và số lượng (0–999).");
  const rows = (d.catalog ||= {});
  const old = rows[slot];
  if (revision !== (old?.revision || 0))
    fail("Khay đã thay đổi. Mở lại để cập nhật.", 409);
  if (
    old &&
    [old.price, old.stock].some(
      (f) =>
        f.issued && Date.now() - f.issued < 30000 && f.status !== "VERIFIED",
    )
  )
    fail("Máy đang xử lý khay. Vui lòng đợi 30 giây.", 409);
  const p = field(old?.price, price, resetPrice === true),
    s = field(old?.stock, stock, resetStock === true);
  rows[slot] = {
    slot,
    revision: revision + 1,
    name: name.trim(),
    image,
    price: p,
    stock: s,
    received: false,
    boardId: old?.boardId || d.board?.identity?.boardId || null,
  };
  store.save(next);
  return rows[slot];
}

// Only a fresh, identified board can receive a single write request per heartbeat.
// A completed stock setting is never replayed when a later sale lowers the count.
function exchange(d, report, now) {
  const b = d.board;
  if (b.identity) d.catalogCount = b.identity.slotCount;
  if (report?.version !== 1) return;
  const result = { updates: [] };
  const live =
    b.identity &&
    b.listening &&
    !b.conflict &&
    b.lastRxAt != null &&
    now - b.lastRxAt < 60000;
  for (const row of Object.values(d.catalog || {})) {
    const seen = report.slots?.[row.slot];
    row.received = seen?.revision === row.revision;
    const ready = row.price.status === "VERIFIED" && row.stock.status === "VERIFIED";
    if ((!row.received || !!seen?.ready !== ready) && result.updates.length < 12)
      result.updates.push({
        slot: row.slot,
        revision: row.revision,
        name: row.name,
        image: row.image,
        price: row.price.value,
        stock: row.stock.value,
        ready,
        boardId: row.boardId,
      });
    if (!live || !row.received) continue;
    const slot = b.slots.find((x) => x.slot === row.slot);
    if (row.boardId && row.boardId !== b.identity.boardId) {
      for (const f of [row.price, row.stock])
        if (f.status !== "VERIFIED") f.status = "MISMATCH";
      continue;
    }
    if (!slot) continue;
    row.boardId = b.identity.boardId;
    for (const key of ["price", "stock"]) {
      const f = row[key];
      if (f.status === "VERIFIED") continue;
      const price = key === "price";
      const observed = price ? slot.priceObservedAt : slot.inventoryObservedAt;
      const attempted = !!f.attemptedAt || seen[key] === f.id;
      if (attempted && !f.attemptedAt) f.attemptedAt = now;
      const raw = price ? Math.round(Number(slot.priceRaw) * 100) : slot.stock;
      const target = price ? (f.value * 100) / b.unitVnd : f.value;
      if (!Number.isInteger(target) || target > 99999999) {
        f.status = "UNIT";
        continue;
      }
      if (
        observed == null ||
        observed < f.created ||
        now - observed >= 60000 ||
        (attempted && observed <= f.issued)
      ) {
        f.status = attempted ? "READBACK" : "WAITING";
        if (!price) result.inventory = true;
        continue;
      }
      if (raw === target) {
        f.status = "VERIFIED";
        f.verifiedAt = now;
        continue;
      }
      if (attempted) {
        f.status = "REVIEW";
        continue;
      }
      if (f.issued && now - f.issued < 30000) {
        f.status = "SENT";
        continue;
      }
      if (f.issued && f.session !== b.session) {
        f.status = "REVIEW";
        continue;
      }
      f.status = "WAITING";
      if (
        slot.inventoryObservedAt == null ||
        now - slot.inventoryObservedAt >= 60000
      ) {
        result.inventory = true;
        continue;
      }
      if (
        result.command ||
        slot.work !== 0 ||
        !b.unitVnd ||
        !b.balance ||
        +b.balance.raw !== 0 ||
        now - b.balance.observedAt > 45000 ||
        (!price && row.price.status !== "VERIFIED")
      )
        continue;
      if (
        !price &&
        (slot.priceObservedAt == null ||
          now - slot.priceObservedAt >= 60000 ||
          Math.round(Number(slot.priceRaw) * 100) * b.unitVnd !==
            row.price.value * 100)
      ) {
        f.status = "REVIEW";
        continue;
      }
      if (
        !price &&
        (b.model !== "INBOX310" || b.identity.firmware !== "17111.8")
      ) {
        f.status = "UNSUPPORTED";
        continue;
      }
      f.status = "SENT";
      f.issued = now;
      f.session = b.session;
      result.command = {
        key,
        id: f.id,
        slot: row.slot,
        revision: row.revision,
        expected: raw,
        target,
        unit: b.unitVnd,
        boardId: row.boardId,
      };
    }
  }
  return result;
}
module.exports = { list, save, exchange };
