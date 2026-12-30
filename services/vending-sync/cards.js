'use strict';
const { randomUUID, createHash } = require('node:crypto');
function fail(message, status = 400) { throw Object.assign(new Error(message), { status }); }
function codeKey(code) {
  if (typeof code !== 'string' || !/^[a-z0-9]{4,32}$/i.test(code)) fail('Mã thẻ nội bộ cần 4–32 chữ hoặc số.');
  return createHash('sha256').update(code.toUpperCase()).digest('hex');
}
function amount(n) {
  if (!Number.isSafeInteger(n) || n < 1 || n > 1000000000) fail('Số tiền phải từ 1 đến 1 tỷ đồng.');
  return n;
}
function book(data) { return data.credit ||= { cards: [], entries: [] }; }
function pending(e) { return e.state === 'RESERVED' || e.state === 'REVIEW'; }
function view(data) {
  const { cards, entries } = book(data);
  return { cards: cards.map(({ key, ...c }) => c), entries: entries.slice().reverse() };
}
function admin(store, input) {
  const next = structuredClone(store.data);
  const { cards, entries } = book(next);
  const { action, id, limit, name, code } = input || {};
  if (action === 'create') {
    const key = codeKey(code);
    if (cards.some(c => c.key === key)) fail('Thẻ đã đăng ký.', 409);
    if (typeof name !== 'string' || !name.trim() || name.length > 80) fail('Nhập tên chủ thẻ.');
    cards.push({ id: randomUUID(), name: name.trim(), key, suffix: code.slice(-3), limit: amount(limit), debt: 0, active: true, revision: 1 });
  } else {
    const card = cards.find(c => c.id === id);
    if (!card || card.revision !== input.revision) fail('Dữ liệu thẻ đã thay đổi. Vui lòng tải lại.', 409);
    if (action === 'collect') {
      const paid = amount(input.amount);
      if (paid > card.debt) fail('Tiền thu vượt dư nợ.');
      card.debt -= paid;
      entries.push({ id: randomUUID(), card: id, at: Date.now(), state: 'COLLECTED', amount: paid });
    } else if (action === 'toggle') card.active = !card.active;
    else if (action === 'limit') {
      const held = entries.find(e => e.card === id && pending(e));
      if (amount(limit) < card.debt + (held?.amount || 0)) fail('Hạn mức thấp hơn dư nợ và khoản đang giữ.');
      card.limit = limit;
    } else if (action === 'release') {
      const e = entries.find(x => x.id === input.entry && x.card === id);
      if (!e || !pending(e) || Date.now() - e.at < 180000) fail('Cần chờ ít nhất 3 phút và kiểm tra máy trước khi gỡ giữ.');
      e.state = 'VOID'; e.closedAt = Date.now();
    } else fail('Thao tác không hợp lệ.');
    card.revision++;
  }
  store.save(next);
  return view(next);
}
function device(store, machine, input) {
  const { id, action, slot, amount: price, code } = input || {};
  if (typeof id !== 'string' || !/^[a-f0-9-]{36}$/.test(id)) fail('Mã giao dịch không hợp lệ.');
  const next = structuredClone(store.data);
  const { cards, entries } = book(next);
  let entry = entries.find(e => e.id === id);
  if (action === 'reserve') {
    const key = codeKey(code);
    const card = cards.find(c => c.key === key);
    if (!card?.active) fail('Thẻ chưa đăng ký hoặc đã khóa.', 403);
    if (entry || entries.some(e => e.card === card.id && pending(e))) fail('Thẻ có giao dịch đang chờ kiểm tra.', 409);
    if (amount(price) + card.debt > card.limit) fail('Không đủ hạn mức thẻ.', 409);
    const b = next.devices[machine]?.board;
    const p = b?.slots.find(x => x.slot === slot);
    const [whole, fraction = ''] = (p?.priceRaw || '').split('.');
    const cents = BigInt(whole + fraction.padEnd(2, '0'));
    const fresh = Date.now() - 60000;
    if (!p || !b.listening || b.conflict || !b.identity || !(b.lastRxAt > fresh) ||
        !(p.priceObservedAt > fresh) || !(p.stock > 0) || p.work !== 0 ||
        cents * BigInt(b.unitVnd) !== BigInt(price) * 100n) fail('Chưa xác nhận được giá hoặc tồn kho trên máy.', 409);
    entry = { id, card: card.id, machine, slot, amount: price, at: Date.now(), state: 'RESERVED' };
    entries.push(entry);
    card.revision++;
  } else {
    if (!entry || entry.machine !== machine || entry.amount !== price || entry.slot !== slot) fail('Không khớp giao dịch thẻ.', 409);
    if (!['DELIVERED','REVIEW','CANCELLED'].includes(action)) fail('Kết quả không hợp lệ.');
    if (entry.state === action) return entry;
    if (!pending(entry)) fail('Giao dịch đã chốt. Cần đối soát.', 409);
    const card = cards.find(c => c.id === entry.card);
    if (action === 'DELIVERED') card.debt += entry.amount;
    card.revision++;
    entry.state = action;
    entry.closedAt = Date.now();
  }
  store.save(next);
  return entry;
}
module.exports = { view, admin, device };
