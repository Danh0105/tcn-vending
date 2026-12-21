'use strict';

const { randomUUID } = require('node:crypto');
const { CashError } = require('./cash-transactions');
const MONEY = /^[0-9]{1,15}(\.[0-9]{1,2})?$/;
const ID = /^[A-Za-z0-9][A-Za-z0-9_-]{0,95}$/;
const PHYSICAL = ['ESCROW', 'STACKED', 'REJECTED', 'FAULT', 'REPLAY', 'RECONCILED', 'DELIVERED'];
const validId = value => typeof value === 'string' && ID.test(value);
const isWireAmount = value => typeof value === 'string' && MONEY.test(value);
const isVnd = value => Number.isSafeInteger(value) && value >= 0;
const canonicalAmount = value => {
    const [whole, fractional = ''] = value.split('.');
    return whole.replace(/^0+(?=[0-9])/, '') + '.' + fractional.replace(/0+$/, '');
};

function ensure(condition, message, status = 409) {
    if (!condition) throw new CashError(status, message);
}

function decodeCashEvent(wire) {
    if (typeof wire !== 'string' || wire.length > 1024) return null;
    const parts = /^\$\$\$(\|[ -~]+\|)([0-9]+)%%%$/.exec(wire);
    if (!parts || parts[1].includes('$$$') || parts[1].includes('%%%')) return null;
    const sum = Array.from(parts[1]).reduce((value, character) => value + character.charCodeAt(0), 0);
    if (String(sum) !== parts[2]) return null;
    const fields = parts[1].slice(1, -1).split('|');
    const [code, a, b, c] = fields;
    if (/^[1-4]$/.test(code) && fields.length === 3 && isWireAmount(a) && isWireAmount(b)) {
        const kind = ['COIN_CREDIT_REPORT', 'BILL_CREDIT_REPORT', 'COIN_PAYOUT_REPORT', 'BILL_PAYOUT_REPORT'][Number(code) - 1];
        return { code, kind, denomination: a, balance: b, review: true };
    }
    if (code === '5' && fields.length === 2 && isWireAmount(a)) return { code, kind: 'BALANCE', balance: a };
    if (code === '38' && /^[0-9]{1,3}$/.test(a)) return { code, kind: 'MACHINE_STATE', subtype: a, fields };
    if ((code === '6' || code === '27') && fields.length >= 3) {
        const slotText = code === '6' ? b : a;
        const slot = Number(slotText);
        const price = code === '6' ? a : b;
        if (!isWireAmount(price) || !/^[0-9]{1,3}$/.test(slotText) || slot < 1) return null;
        if (code === '6' && fields.length >= 4 && c) {
            return { code, kind: 'VEND_REPORT', slot, price, boardResult: c === '1' ? 'SUCCESS' : 'FAILED', rawStatus: c, review: true };
        }
        if (code === '27') return { code, kind: 'SELECTED', slot, price };
    }
    if (code === '22' && fields.length >= 12) return { code, kind: 'VALIDATOR_INFO', fields };
    if (code === '23' && fields.length >= 7) return { code, kind: 'COIN_INFO', fields };
    if (code === '29' && fields.length >= 3 && /^[0-9]{1,9}$/.test(a)) {
        return { code, kind: 'REFUND_REPORT', status: a, fields, review: true };
    }
    return null;
}

function createLedger() {
    return { observations: {}, decisions: {}, journal: [], shifts: [], operations: {} };
}

class CashTransactionRepository {
    constructor(ledger = createLedger()) {
        if (!ledger || !ledger.observations || !ledger.decisions || !Array.isArray(ledger.journal)
                || !Array.isArray(ledger.shifts) || !ledger.operations) {
            throw new Error('Invalid hardware cash ledger');
        }
        this.ledger = ledger;
    }

    ingest(entries) {
        ensure(Array.isArray(entries) && entries.length > 0 && entries.length <= 50, 'Gửi từ 1 đến 50 quan sát.', 400);
        for (const entry of entries) {
            ensure(entry && validId(entry.id) && (entry.sessionId == null || validId(entry.sessionId))
                && Number.isSafeInteger(entry.at) && entry.at > 0
                && entry.at <= Date.now() + 60000, 'Định danh bản ghi hoặc thời gian không hợp lệ.', 400);
            const event = decodeCashEvent(entry.wire);
            ensure(event, 'Frame Common không hợp lệ hoặc nằm ngoài phạm vi quan sát.', 400);
            const prior = this.ledger.observations[entry.id];
            if (Object.hasOwn(this.ledger.observations, entry.id)) {
                ensure(prior.at === entry.at && prior.wire === entry.wire
                    && (!prior.sessionId || !entry.sessionId || prior.sessionId === entry.sessionId),
                    'Định danh bản ghi trùng nội dung khác.');
                if (!prior.sessionId && entry.sessionId) prior.sessionId = entry.sessionId;
                continue;
            }
            this.ledger.observations[entry.id] = { ...event, id: entry.id, at: entry.at, wire: entry.wire,
                sessionId: entry.sessionId || null };
        }
    }

    administer(body) {
        ensure(body && validId(body.operationId), 'Mã thao tác không hợp lệ.', 400);
        const signature = JSON.stringify(Object.fromEntries(Object.entries(body).sort()));
        const { operations } = this.ledger;
        if (Object.hasOwn(operations, body.operationId)) {
            ensure(operations[body.operationId] === signature, 'Mã thao tác đã dùng.');
            return;
        }
        if (body.action === 'attest') this.attest(body);
        else if (body.action === 'close') this.close(body.counted);
        else throw new CashError(400, 'Thao tác không hợp lệ.');
        operations[body.operationId] = signature;
    }

    attest({ observationId, state, reference, amount, notes }) {
        const { observations, decisions, shifts } = this.ledger;
        const observation = Object.hasOwn(observations, observationId) ? observations[observationId] : null;
        ensure(validId(observationId) && observation && PHYSICAL.includes(state) && typeof reference === 'string'
            && reference.trim().length > 0 && reference.length <= 300, 'Cần mã quan sát, trạng thái và bằng chứng.', 400);
        const earlier = Object.hasOwn(decisions, observationId) ? decisions[observationId] : null;
        ensure(!earlier || ['ESCROW', 'FAULT'].includes(earlier.state), 'Quan sát đã được đối soát.');
        const ref = reference.trim();
        ensure(!this.ledger.journal.some(item => item.reference === ref), 'Bằng chứng đã được dùng.');
        if (state === 'DELIVERED') {
            this.verifyDelivery(observation, amount, notes);
        } else {
            ensure(observation.kind === 'BILL_CREDIT_REPORT'
                || (observation.review && ['FAULT', 'REPLAY', 'RECONCILED'].includes(state)),
                'Quan sát không hỗ trợ trạng thái đã chọn.');
            if (state === 'STACKED') ensure(isVnd(amount) && amount > 0, 'Cần mệnh giá VND kiểm đếm.', 400);
        }
        if (state === 'STACKED' || state === 'DELIVERED') {
            const key = state === 'STACKED' ? 'stacked' : 'delivered';
            ensure(Number.isSafeInteger(this.totals()[key] + amount), 'Tổng tiền ca vượt phạm vi ghi sổ.');
        }
        decisions[observationId] = {
            observationId, state, reference: ref, at: Date.now(), shift: shifts.length,
            amount: state === 'STACKED' || state === 'DELIVERED' ? amount : null,
            notes: state === 'DELIVERED' ? notes : [],
        };
        this.ledger.journal.push(decisions[observationId]);
    }

    verifyDelivery(observation, amount, notes) {
        const { decisions } = this.ledger;
        ensure(observation.kind === 'VEND_REPORT' && observation.boardResult === 'SUCCESS', 'Cần RX 6 thành công.');
        ensure(isVnd(amount) && amount > 0 && Array.isArray(notes) && notes.length > 0 && notes.length <= 20
            && notes.every(validId) && new Set(notes).size === notes.length, 'Cần giá VND và các mã tờ đã đối soát.', 400);
        const used = new Set(Object.values(decisions).flatMap(entry => entry.notes));
        let total = 0;
        for (const id of notes) {
            const note = Object.hasOwn(decisions, id) ? decisions[id] : null;
            ensure(note && note.state === 'STACKED' && !used.has(id), 'Tờ tiền chưa xác nhận hoặc đã dùng.');
            ensure(this.ledger.observations[id].at <= observation.at, 'Quan sát tờ tiền đến sau kết quả xuất.');
            total += note.amount;
        }
        ensure(total === amount, 'Tổng tờ đã đối soát phải đúng giá VND đã xác nhận.');
    }

    pending() {
        return Object.values(this.ledger.observations).filter(event => {
            const reviewed = Object.hasOwn(this.ledger.decisions, event.id) ? this.ledger.decisions[event.id] : null;
            return event.review && (!reviewed || ['ESCROW', 'FAULT'].includes(reviewed.state));
        });
    }

    totals() {
        const records = Object.values(this.ledger.decisions);
        const totals = { stacked: 0, delivered: 0, denominations: {} };
        for (const entry of records.filter(item => item.shift === this.ledger.shifts.length)) {
            if (entry.state === 'STACKED') {
                totals.stacked += entry.amount;
                totals.denominations[entry.amount] = (totals.denominations[entry.amount] || 0) + 1;
            }
            if (entry.state === 'DELIVERED') totals.delivered += entry.amount;
        }
        return totals;
    }

    close(counted) {
        ensure(isVnd(counted), 'Nhập số VND kiểm đếm không âm.', 400);
        ensure(this.pending().length === 0, 'Xử lý quan sát chưa đối soát trước khi chốt ca.');
        const totals = this.totals();
        this.ledger.shifts.push({
            id: randomUUID(), at: Date.now(), ...totals, counted, difference: counted - totals.stacked,
        });
    }

    snapshot(customerOnly = false) {
        const events = Object.values(this.ledger.observations).sort((a, b) => b.at - a.at);
        // Old ledgers can still contain historical RX38 rows classified as balance.
        const balanceEvents = events.filter(event => /^[1-5]$/.test(event.code) && event.balance !== undefined);
        const balance = balanceEvents[0];
        const balanceConflict = Boolean(balance && balanceEvents.some(event => event.at === balance.at
            && canonicalAmount(event.balance) !== canonicalAmount(balance.balance)));
        const latest = events[0];
        const selected = events.find(event => event.kind === 'SELECTED' || event.kind === 'VEND_REPORT');
        const note = events.find(event => event.kind === 'BILL_CREDIT_REPORT');
        const physical = note && Object.hasOwn(this.ledger.decisions, note.id) ? this.ledger.decisions[note.id] : null;
        const fresh = event => event && event.at <= Date.now() && Date.now() - event.at <= 30000;
        const pending = this.pending();
        const interrupted = Boolean(balance && latest && balance.sessionId && latest.sessionId && balance.sessionId !== latest.sessionId);
        const balanceFresh = !balanceConflict && !interrupted && Boolean(fresh(balance));
        const reviewRequired = balanceConflict || pending.length > 0 || Boolean(balance && !balanceFresh
            && canonicalAmount(balance.balance) !== '0.');
        const info = events.find(event => event.kind === 'VALIDATOR_INFO');
        const result = {
            mode: 'HARDWARE_OBSERVATION', acceptance: 'DISABLED',
            validatorState: 'UNKNOWN', lastObservedAt: latest ? latest.at : null,
            balance: balance && !balanceConflict ? balance.balance : null,
            balanceAt: balance ? balance.at : null, balanceFresh, balanceConflict,
            balanceSessionId: balance ? balance.sessionId || null : null,
            reviewRequired,
            reconciliationState: reviewRequired ? 'REVIEW_REQUIRED' : events.length === 0 ? 'NO_EVIDENCE' : 'OBSERVATION_ONLY',
            mainboardObservationFresh: Boolean(fresh(latest)),
            softwareBalance: null, totalInserted: null, discrepancy: null,
            validatorInfo: info ? { decimalPoint: info.fields[2], scaleFactor: info.fields[3],
                reportedAmount: info.fields[4], at: info.at } : null,
            selected: fresh(selected) && selected.kind === 'SELECTED' ? { slot: selected.slot, price: selected.price, at: selected.at } : null,
            lastNote: note ? { denomination: note.denomination, at: note.at,
                physicalState: physical ? physical.state : 'UNKNOWN' } : null,
            currencyVerified: false, remainingVerified: null, unreconciledVnd: null, pending: pending.length,
        };
        if (customerOnly) return result;
        return { ...result, shift: this.totals(), history: events.slice(0, 50),
            reviews: pending.slice(0, 50),
            journal: this.ledger.journal.slice(-50).reverse(),
            shifts: this.ledger.shifts.slice(-50).reverse() };
    }
}

module.exports = { decodeCashEvent, CashTransactionRepository };
