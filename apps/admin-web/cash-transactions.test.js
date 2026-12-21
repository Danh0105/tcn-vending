'use strict';

const assert = require('node:assert/strict');
const test = require('node:test');
const { CashTransactionManager } = require('./cash-transactions');

function fixture() {
    let manager = new CashTransactionManager();
    let operation = 0;
    return {
        apply(action, fields) {
            return manager.apply({ operationId: 'op-' + (++operation), action, ...fields });
        },
        restart() { manager = new CashTransactionManager(JSON.parse(JSON.stringify(manager.ledger))); },
        replay(body) { return manager.apply(body); },
        read() { return manager.snapshot(); },
    };
}

test('escrow and reject do not affect cashbox; note IDs survive restart', () => {
    const cash = fixture();
    const tx = cash.apply('begin', { slot: 17, price: 10000 }).current.id;
    const deposit = { operationId: 'replay-key', action: 'escrow', transactionId: tx, noteId: 'note-1', amount: 5000 };
    assert.equal(cash.replay(deposit).shift.stacked, 0);
    assert.equal(cash.replay(deposit).current.escrow.amount, 5000);
    assert.throws(() => cash.replay({ ...deposit, amount: 10000 }), /đã dùng/);
    cash.apply('reject', { transactionId: tx, noteId: 'note-1' });
    assert.equal(cash.read().current.stacked, 0);
    cash.apply('escrow', { transactionId: tx, noteId: 'note-2', amount: 5000 });
    const stack = { operationId: 'stack-2', action: 'stack', transactionId: tx, noteId: 'note-2' };
    assert.equal(cash.replay(stack).current.stacked, 5000);
    cash.restart();
    assert.equal(cash.replay(stack).current.stacked, 5000);
    assert.equal(cash.replay({ ...stack, operationId: 'stack-redelivered' }).current.stacked, 5000);
    assert.throws(() => cash.apply('escrow', { transactionId: tx, noteId: 'note-3', amount: 10000 }), /vượt/);
    assert.throws(() => cash.apply('reserve', { transactionId: tx }), /đủ đúng/);
    assert.throws(() => cash.apply('close', { counted: 0 }), /hiện tại/);
    cash.apply('escrow', { transactionId: tx, noteId: 'note-4', amount: 5000 });
    assert.throws(() => cash.apply('reserve', { transactionId: tx }), /đang giữ/);
    cash.apply('stack', { transactionId: tx, noteId: 'note-4' });
    cash.apply('reserve', { transactionId: tx });
    cash.restart();
    assert.throws(() => cash.apply('reserve', { transactionId: tx }), /đủ đúng/);
    assert.equal(cash.apply('result', { transactionId: tx, result: 'SUCCESS' }).history[0].state, 'COMPLETED');
    const close = { operationId: 'shift-close', action: 'close', counted: 9000 };
    assert.deepEqual(cash.replay(close).shift, { stacked: 0, sold: 0 });
    cash.restart();
    assert.equal(cash.replay(close).shifts.length, 1);
    assert.equal(cash.read().shifts[0].difference, -1000);
    assert.equal(cash.read().shifts[0].sold, 10000);
    assert.equal(cash.replay(stack).history[0].stacked, 10000);
});

test('an interrupted vend requires review and never counts as a sale', () => {
    const cash = fixture();
    const tx = cash.apply('begin', { slot: 17, price: 5000 }).current.id;
    cash.apply('escrow', { transactionId: tx, noteId: 'held', amount: 5000 });
    cash.apply('stack', { transactionId: tx, noteId: 'held' });
    cash.apply('reserve', { transactionId: tx });
    cash.apply('result', { transactionId: tx, result: 'TIMEOUT' });
    cash.restart();
    assert.throws(() => cash.apply('begin', { slot: 17, price: 5000 }), /đang có/);
    assert.throws(() => cash.apply('result', { transactionId: tx, result: 'SUCCESS' }), /không hợp lệ/);
    const state = cash.apply('reconcile', { transactionId: tx, note: 'Không xác định kết quả' });
    assert.equal(state.history[0].state, 'RECONCILED');
    assert.deepEqual(state.shift, { stacked: 5000, sold: 0 });
});
