'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { merge, snapshot } = require('./inventory');

function observation(slot, status, quantity, verifiedAt) {
    const payload = `|25|2|${slot}|5000|199|${quantity}|${status}|1|0|0||`;
    const checksum = [...payload].reduce((sum, byte) => sum + byte.charCodeAt(0), 0);
    return { rawFrame: `$$$${payload}${checksum}%%%`, verifiedAt, source: 'TCN_COMMON_RX25' };
}

test('keeps hardware, stock, stale evidence and the sale configuration independent', () => {
    const now = Date.now();
    const state = { configuredSlots: [], records: {} };
    const configuredSlots = [1, 3, 5, 7, 9];
    const observations = [observation(1, 0, 7, now), observation(2, 255, 4, now),
        observation(3, 0, 0, now), observation(5, 4, 3, now), observation(9, 0, 2, now - 86400000)];
    assert.equal(merge(state, { configuredSlots, observations, captureState: 'COMPLETE' }), true);
    assert.deepEqual(snapshot(state, now).counts, { verified: 4, working: 3, fault: 1,
        unverified: 1, outOfStock: 1, saleLocked: 1, selectable: 2, stale: 1, outsideSaleConfiguration: 1 });
    assert.equal(snapshot(state, now).slots.find(row => row.slot === 2).hardwareState, 'UNAVAILABLE');
    assert.equal(snapshot(state, now).slots.find(row => row.slot === 7).hardwareState, 'UNKNOWN');
    assert.equal(merge(state, { configuredSlots, observations: [], captureState: 'TIMEOUT' }), true);
    assert.equal(snapshot(state, now).counts.selectable, 2);
    assert.equal(snapshot(state, now).lastCapture.records, 0);
});

test('rejects mock and corrupt records and ignores older observations', () => {
    const now = Date.now();
    const state = { configuredSlots: [1], records: {} };
    const update = observations => merge(state, { configuredSlots: [1], captureState: 'COMPLETE', observations });
    const real = observation(1, 0, 9, now);
    assert.equal(update([{ ...real, source: 'MOCK' }]), false);
    assert.equal(update([{ ...real, rawFrame: real.rawFrame.replace('5000', '6000') }]), false);
    assert.equal(update([real]), true);
    assert.equal(update([observation(1, 4, 9, now - 1000)]), true);
    assert.equal(snapshot(state).counts.selectable, 1);
});
