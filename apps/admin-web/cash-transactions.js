'use strict';

const { randomUUID } = require('crypto');
const MAX_VND = 10000000;
const STATES = ['SUCCESS', 'FAILED', 'TIMEOUT', 'UNKNOWN'];
const KEY = /^[A-Za-z0-9][A-Za-z0-9_-]{0,79}$/;
const own = (record, id) => Object.hasOwn(record, id);
const timestamp = () => new Date().toISOString();

class CashError extends Error {
    constructor(status, message) {
        super(message);
        this.status = status;
    }
}

function requireThat(condition, message, status = 409) {
    if (!condition) throw new CashError(status, message);
}

function money(value) {
    return Number.isSafeInteger(value) && value > 0 && value <= MAX_VND;
}

function newLedger() {
    return { mode: 'SIMULATION', current: null, transactions: [], notes: {}, operations: {}, shifts: [] };
}

class CashTransactionManager {
    constructor(ledger = newLedger()) {
        if (!ledger || ledger.mode !== 'SIMULATION' || !Array.isArray(ledger.transactions)
                || !Array.isArray(ledger.shifts) || !ledger.notes || !ledger.operations
                || !Object.hasOwn(ledger, 'current')) throw new Error('Invalid cash ledger');
        this.ledger = ledger;
    }

    apply(body) {
        requireThat(body && KEY.test(body.operationId ?? '') && typeof body.operationId === 'string'
            && typeof body.action === 'string', 'operationId và action không hợp lệ.', 400);
        const entry = Object.fromEntries(Object.entries(body).filter(([key]) => key !== 'operationId').sort());
        const signature = JSON.stringify(entry);
        const { operationId, action } = body;
        const book = this.ledger;
        if (own(book.operations, operationId)) {
            requireThat(book.operations[operationId] === signature, 'Mã thao tác đã dùng cho nội dung khác.');
            return this.snapshot();
        }

        if (action === 'begin') this.begin(body);
        else if (action === 'close') this.closeShift(body);
        else this.updateTransaction(body);
        book.operations[operationId] = signature;
        return this.snapshot();
    }

    begin({ slot, price }) {
        requireThat(!this.ledger.current, 'Máy đang có giao dịch tiền mặt.');
        requireThat(Number.isSafeInteger(slot) && slot >= 1 && slot <= 999 && money(price),
            'Mã khay hoặc giá VND không hợp lệ.', 400);
        this.ledger.current = {
            id: randomUUID(), state: 'ACCEPTING', slot, price, escrow: null, stacked: 0,
            startedAt: timestamp(), result: null,
        };
    }

    updateTransaction(body) {
        const { action, transactionId } = body;
        const tx = this.ledger.current;
        if (['stack', 'reject'].includes(action) && typeof body.noteId === 'string' && own(this.ledger.notes, body.noteId)) {
            const note = this.ledger.notes[body.noteId];
            if (note.transactionId === transactionId && note.state === action.toUpperCase()) return;
        }
        requireThat(tx && tx.id === transactionId, 'Giao dịch hiện tại đã thay đổi.');
        switch (action) {
            case 'escrow': return this.hold(tx, body);
            case 'stack': return this.resolveNote(tx, body.noteId, 'STACK');
            case 'reject': return this.resolveNote(tx, body.noteId, 'REJECT');
            case 'cancel':
                requireThat(tx.state === 'ACCEPTING' && !tx.escrow && tx.stacked === 0, 'Giao dịch đã nhận hoặc đang giữ tiền.');
                return this.finish(tx, 'CANCELLED');
            case 'reserve':
                requireThat(tx.state === 'ACCEPTING' && !tx.escrow && tx.stacked === tx.price,
                    'Cần đủ đúng số tiền và xử lý tờ đang giữ trước khi xuất.');
                tx.state = 'VENDING';
                return;
            case 'result':
                requireThat(tx.state === 'VENDING' && STATES.includes(body.result), 'Kết quả xuất hàng không hợp lệ.');
                tx.result = body.result;
                if (body.result === 'SUCCESS') this.finish(tx, 'COMPLETED');
                else tx.state = 'REVIEW';
                return;
            case 'reconcile':
                requireThat(tx.state === 'REVIEW' || tx.state === 'VENDING'
                    || (tx.state === 'ACCEPTING' && !tx.escrow && tx.stacked > 0), 'Giao dịch chưa cần đối soát.');
                requireThat(typeof body.note === 'string' && body.note.trim().length > 0 && body.note.length <= 300,
                    'Nhập ghi chú đối soát, tối đa 300 ký tự.', 400);
                tx.reconciliation = body.note.trim();
                return this.finish(tx, 'RECONCILED');
            default: throw new CashError(400, 'Thao tác tiền mặt không hợp lệ.');
        }
    }

    hold(tx, { noteId, amount }) {
        requireThat(typeof noteId === 'string' && KEY.test(noteId) && money(amount), 'Mã tờ tiền hoặc mệnh giá không hợp lệ.', 400);
        if (own(this.ledger.notes, noteId)) {
            const note = this.ledger.notes[noteId];
            requireThat(note.transactionId === tx.id && note.amount === amount, 'Mã tờ tiền đã được sử dụng.');
            return;
        }
        requireThat(tx.state === 'ACCEPTING' && !tx.escrow, 'Máy đang xử lý một tờ tiền.');
        requireThat(tx.stacked + amount <= tx.price, 'Mệnh giá vượt số tiền còn thiếu.');
        this.ledger.notes[noteId] = { transactionId: tx.id, amount, state: 'ESCROW' };
        tx.escrow = { id: noteId, amount };
    }

    resolveNote(tx, noteId, state) {
        requireThat(tx.state === 'ACCEPTING' && tx.escrow && tx.escrow.id === noteId, 'Tờ tiền đang giữ đã thay đổi.');
        this.ledger.notes[noteId].state = state;
        if (state === 'STACK') tx.stacked += tx.escrow.amount;
        tx.escrow = null;
    }

    finish(tx, state) {
        tx.state = state;
        tx.finishedAt = timestamp();
        this.ledger.transactions.push(tx);
        this.ledger.current = null;
    }

    closeShift({ counted }) {
        requireThat(!this.ledger.current, 'Xử lý giao dịch hiện tại trước khi chốt ca.');
        requireThat(Number.isSafeInteger(counted) && counted >= 0, 'Số đếm phải là số nguyên VND không âm.', 400);
        const { shift } = this.snapshot();
        this.ledger.shifts.push({
            id: randomUUID(), closedAt: timestamp(), endIndex: this.ledger.transactions.length,
            stacked: shift.stacked, sold: shift.sold, counted, difference: counted - shift.stacked,
        });
    }

    snapshot() {
        const { mode, current, transactions, shifts } = this.ledger;
        const after = shifts.length ? shifts[shifts.length - 1].endIndex : 0;
        const shift = transactions.slice(after).reduce((total, tx) => {
            total.stacked += tx.stacked;
            if (tx.state === 'COMPLETED') total.sold += tx.price;
            return total;
        }, { stacked: current ? current.stacked : 0, sold: 0 });
        return {
            mode, current, shift, history: transactions.slice(-50).reverse(),
            shifts: shifts.slice(-50).reverse(),
        };
    }
}

module.exports = { CashTransactionManager, CashError };
