"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { save, exchange, list } = require("./catalog");
const draft = {
  slot: 1,
  name: "Nước",
  price: 8000,
  stock: 8,
  image: "",
  revision: 0,
};
function fixture() {
  const store = {
    data: { devices: { a: { board: {} } } },
    save(next) {
      this.data = next;
    },
  };
  save(store, "a", draft);
  const d = store.data.devices.a,
    row = d.catalog[1],
    now = Date.now() + 1000;
  const slot = {
    slot: 1,
    priceRaw: "10",
    stock: 2,
    work: 0,
    priceObservedAt: now,
    inventoryObservedAt: now,
  };
  const board = {
    identity: { boardId: "A", slotCount: 49, firmware: "17111.8" },
    model: "INBOX310",
    listening: true,
    unitVnd: 500,
    lastRxAt: now,
    balance: { raw: "0", observedAt: now },
    session: "s",
    slots: [slot],
  };
  const seen = { revision: 1 };
  const poll = (time = now) =>
    exchange(d, { version: 1, slots: { 1: seen } }, time);
  return { store, d, now, row, board, slot, seen, poll };
}
test("offline catalog waits for receipt, live board, correct unit and zero balance", () => {
  const { d, board, seen, poll, row } = fixture();
  seen.revision = 0;
  assert.equal(poll().updates[0].name, "Nước");
  d.board = board;
  assert.equal(poll().command, undefined);
  seen.revision = 1;
  board.balance.raw = "1";
  assert.equal(poll().command, undefined);
  board.balance.raw = "0";
  board.unitVnd = 300;
  assert.equal(poll().command, undefined);
  assert.equal(row.price.status, "UNIT");
  board.unitVnd = 500;
  board.identity.boardId = "B";
  assert.equal(poll().command, undefined);
  assert.equal(row.price.status, "MISMATCH");
});
test("price then stock readback, sales and image edits never trigger automatic refill", () => {
  const { store, d, board, slot, seen, poll, now, row } = fixture();
  d.board = board;
  const p = poll().command;
  assert.equal(p.key, "price");
  assert.equal(p.target, 1600);
  seen.price = p.id;
  assert.equal(poll(now + 1).command, undefined);
  slot.priceRaw = "16";
  slot.priceObservedAt = now + 2;
  const s = poll(now + 2).command;
  assert.equal(s.key, "stock");
  assert.equal(s.target, 8);
  seen.stock = s.id;
  assert.equal(poll(now + 3).inventory, true);
  slot.inventoryObservedAt = now + 4;
  slot.stock = 8;
  poll(now + 4);
  assert.equal(row.stock.status, "VERIFIED");
  slot.stock = 7;
  slot.inventoryObservedAt = now + 5;
  assert.equal(poll(now + 5).command, undefined);
  save(store, "a", {
    ...draft,
    revision: 1,
    name: "Trà",
    image: "data:image/jpeg;base64,/9j/AAAA",
  });
  assert.equal(list(store.data, "a").rows[0].stock.id, s.id);
  save(store, "a", { ...draft, revision: 2, resetStock: true });
  assert.notEqual(list(store.data, "a").rows[0].stock.id, s.id);
});
test("ambiguous stock write requires review and never retries after receipt loss", () => {
  const { d, board, slot, seen, poll, now, row } = fixture();
  d.board = board;
  slot.priceRaw = "16";
  seen.stock = poll().command.id;
  slot.inventoryObservedAt = now + 1;
  assert.equal(poll(now + 1).command, undefined);
  assert.equal(row.stock.status, "REVIEW");
  delete seen.stock;
  assert.equal(poll(now + 35000).command, undefined);
});
test("reject stale edit, malformed image, invalid slot and quantity", () => {
  const { store } = fixture();
  assert.throws(() => save(store, "a", draft), { status: 409 });
  for (const change of [
    { image: "javascript:1" },
    { slot: 50 },
    { stock: -1 },
    { price: 0 },
  ])
    assert.throws(
      () => save(store, "a", { ...draft, revision: 1, ...change }),
      { status: 400 },
    );
});
