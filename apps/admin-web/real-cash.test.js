'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { CashTransactionRepository, decodeCashEvent } = require('./real-cash');
const { parseCapture } = require('../../tools/cash/parse-uart');

function wire(payload) {
    return '$$$' + payload + [...payload].reduce((sum, char) => sum + char.charCodeAt(0), 0) + '%%%';
}

test('coin and refund reports require review without recording revenue; restart makes balance stale', () => {
    const now = Date.now() - 1000;
    const repo = new CashTransactionRepository();
    repo.ingest([{ id: 'coin', at: now, sessionId: 'before', wire: wire('|1|50|50|') },
        { id: 'payout', at: now + 1, sessionId: 'before', wire: wire('|3|20|30|') },
        { id: 'refund', at: now + 2, sessionId: 'after', wire: wire('|29|1|opaque|') }]);
    const view = new CashTransactionRepository(JSON.parse(JSON.stringify(repo.ledger))).snapshot();
    assert.equal(view.reconciliationState, 'REVIEW_REQUIRED');
    assert.equal(view.pending, 3);
    assert.equal(view.balance, '30');
    assert.equal(view.balanceFresh, false);
    assert.equal(view.softwareBalance, null);
    assert.equal(view.shift.delivered, 0);
    assert.equal(view.shift.stacked, 0);
    assert.equal(repo.snapshot().history[0].kind, 'REFUND_REPORT');
});

test('capture chunks and preserve identical frames as separate records', () => {
    const note = wire('|2|5000|5000|');
    const prefix = '12-09 18:00:00.001 7 8 I TcnVendUart: read size=';
    const chunk = data => prefix + data.length + ' data=' + data;
    const file = Buffer.from([chunk(note.slice(0, 9)), chunk(note.slice(9)), chunk(note)].join('\n'));
    const result = parseCapture(file, '2026', '+07:00');
    assert.equal(result.frames[2], 2);
    assert.notEqual(result.events[0].id, result.events[1].id);
    assert.deepEqual(parseCapture(file, '2026', '+07:00'), result);
    assert.equal(decodeCashEvent(note.replace('5000', '5001')), null);
    assert.equal(decodeCashEvent(wire('|2|5000|5000|extra|')), null);
    assert.deepEqual(decodeCashEvent(wire('|5|0|')), { code: '5', kind: 'BALANCE', balance: '0' });
});

test('absolute balance never books cash and updated observations survive reload', () => {
    const at = Date.now() - 100;
    let repo = new CashTransactionRepository();
    const note = { id: 'source-1', at, wire: wire('|2|5000|10000|') };
    repo.ingest([note, { ...note, id: 'source-2' },
        { id: 'last-balance', at: at + 10, wire: wire('|5|9000|') }]);
    repo = new CashTransactionRepository(JSON.parse(JSON.stringify(repo.ledger)));
    repo.ingest([note, { id: 'delayed-balance', at: at - 50, wire: wire('|5|5000|') }]);
    const snapshot = repo.snapshot();
    assert.equal(snapshot.balance, '9000');
    assert.equal(snapshot.pending, 2);
    assert.equal(snapshot.shift.stacked, 0);
    assert.equal(snapshot.validatorState, 'UNKNOWN');
    assert.equal(snapshot.acceptance, 'DISABLED');
    assert.equal(snapshot.remainingVerified, null);
    assert.equal(repo.snapshot(true).journal, undefined);
    assert.throws(() => repo.close(0), /đối soát/);
    repo.ingest([{ id: 'same-time', at: at + 10, wire: wire('|5|8000|') }]);
    assert.equal(repo.snapshot().balance, null);
    assert.equal(repo.snapshot().balanceConflict, true);
    repo.administer({ action: 'attest', operationId: 'fault', observationId: note.id, state: 'FAULT', reference: 'inspection-1' });
    assert.equal(repo.snapshot().pending, 2);
    repo.administer({ action: 'attest', operationId: 'review', observationId: note.id, state: 'RECONCILED', reference: 'report-1' });
    assert.equal(repo.snapshot().pending, 1);
    assert.equal(repo.snapshot().shift.stacked, 0);
});

test('RX38 stays telemetry and a historical RX38 balance cannot shadow RX5', () => {
    const at = Date.now() - 100;
    const repo = new CashTransactionRepository();
    repo.ingest([{ id: 'current', at, sessionId: 'session1', wire: wire('|5|5000|') },
        { id: 'machine-new', at: at + 1, wire: wire('|38|1|0|0|0|') }]);
    repo.ledger.observations['machine-old'] = { id: 'machine-old', code: '38', kind: 'BALANCE',
        at: at + 10, balance: '99', wire: wire('|38|1|99|0|0|') };
    assert.equal(repo.snapshot().balance, '5000');
    assert.equal(repo.snapshot().balanceSessionId, 'session1');
    assert.equal(repo.snapshot().history.find(event => event.id === 'machine-new').kind, 'MACHINE_STATE');
    assert.equal(repo.snapshot().shift.delivered, 0);
});

test('new diagnostic frames do not change historical import IDs', () => {
    const note = wire('|2|50|50|');
    const prefix = '12-09 18:00:00.001 7 8 I TcnVendUart: read size=';
    const chunks = [wire('|38|15|0|'), wire('|23|0|1|0|factory|5=0|10=0|'), note];
    const parsed = parseCapture(Buffer.from(chunks.map(data => prefix + data.length + ' data=' + data).join('\n')),
        '2026', '+07:00');
    assert.equal(parsed.events[2].id, parsed.captureSha256 + '-0');
    const repo = new CashTransactionRepository();
    const { sessionId, ...legacy } = parsed.events[2];
    repo.ingest([legacy, parsed.events[2]]);
    assert.equal(repo.snapshot().pending, 1);
    assert.equal(repo.snapshot().balanceSessionId, sessionId);
});

test('only attested physical stack and delivery count toward the shift', () => {
    const at = Date.now() - 500;
    const repo = new CashTransactionRepository();
    repo.ingest([
        { id: 'banknote', at, wire: wire('|2|50|50|') },
        { id: 'shipment', at: at + 1, wire: wire('|6|50|17|1|') },
        { id: 'extra-shipment', at: at + 2, wire: wire('|6|50|17|1|') },
    ]);
    const held = { action: 'attest', operationId: 'hold', observationId: 'banknote', state: 'ESCROW', reference: 'video-1' };
    repo.administer(held);
    assert.equal(repo.snapshot().shift.stacked, 0);
    assert.equal(repo.snapshot().pending, 3);
    const stack = { ...held, operationId: 'stack', state: 'STACKED', reference: 'video-2', amount: 5000 };
    repo.administer(stack);
    repo.administer(stack);
    assert.equal(repo.snapshot().shift.stacked, 5000);
    const delivered = { action: 'attest', operationId: 'delivery', observationId: 'shipment',
        state: 'DELIVERED', reference: 'video-3', amount: 5000, notes: ['banknote'] };
    repo.administer(delivered);
    assert.throws(() => repo.administer({ ...delivered, operationId: 'again', observationId: 'extra-shipment',
        reference: 'video-4' }), /đã dùng/);
    assert.throws(() => repo.administer({ ...delivered, operationId: 'replay', observationId: 'extra-shipment',
        state: 'REPLAY', reference: 'video-1' }), /đã được dùng/);
    repo.administer({ ...delivered, operationId: 'replay', observationId: 'extra-shipment', state: 'REPLAY', reference: 'review-1' });
    const close = { action: 'close', operationId: 'close', counted: 4900 };
    repo.administer(close);
    const restarted = new CashTransactionRepository(JSON.parse(JSON.stringify(repo.ledger)));
    restarted.administer(close);
    assert.equal(restarted.snapshot().shifts.length, 1);
    assert.equal(restarted.snapshot().shifts[0].difference, -100);
    assert.equal(restarted.snapshot().shifts[0].delivered, 5000);
    assert.equal(restarted.snapshot().journal.length, 4);
});
