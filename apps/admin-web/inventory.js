'use strict';

const STALE_MS = 24 * 60 * 60 * 1000;
const RUN_LIMIT_MS = 2 * 60 * 1000;
const SOURCE = 'TCN_COMMON_RX25';
const validSlot = slot => Number.isInteger(slot) && slot > 0 && slot <= 999;

function decode(observation) {
    const { rawFrame, verifiedAt, source } = observation || {};
    if (source !== SOURCE || !Number.isSafeInteger(verifiedAt) || verifiedAt <= 0
            || verifiedAt > Date.now() + 5 * 60 * 1000 || typeof rawFrame !== 'string') return null;
    const match = /^\$\$\$(\|25\|[ -~]*\|)([0-9]+)%%%$/.exec(rawFrame);
    if (!match || rawFrame.length > 512) return null;
    const checksum = [...match[1]].reduce((sum, character) => sum + character.charCodeAt(0), 0);
    const fields = match[1].slice(1, -1).split('|');
    const status = (fields[6] || '').trim();
    if (String(checksum) !== match[2] || fields.length < 11 || !/^\d{1,3}$/.test(fields[2])
            || !/^\d{1,9}$/.test(fields[5]) || !/^\d{1,3}(?:\.0+)?$/.test(status)) return null;
    const slot = Number(fields[2]);
    if (!validSlot(slot)) return null;
    return { slot, workStatus: Number(status), quantity: Number(fields[5]), rawFrame, checksum, verifiedAt, source };
}

function merge(inventory, body) {
    const configured = body && body.configuredSlots;
    const observations = body && body.observations;
    if (!Array.isArray(configured) || configured.length > 25 || !configured.every(validSlot)
            || new Set(configured).size !== configured.length || !Array.isArray(observations)
            || observations.length > 150 || !['COMPLETE', 'PARTIAL', 'TIMEOUT', 'IO_ERROR', 'SYNC'].includes(body.captureState)) return false;
    const decoded = observations.map(decode);
    if (decoded.some(row => !row)) return false;
    const capturedRecords = body.capturedRecords == null ? decoded.length : body.capturedRecords;
    if (!Number.isInteger(capturedRecords) || capturedRecords < 0 || capturedRecords > decoded.length) return false;
    inventory.configuredSlots = configured;
    for (const row of decoded) {
        const previous = inventory.records[row.slot];
        if (!previous || row.verifiedAt > previous.verifiedAt) inventory.records[row.slot] = row;
    }
    if (body.captureState !== 'SYNC') {
        inventory.lastCapture = { state: body.captureState, at: Date.now(), records: capturedRecords };
    }
    return true;
}

function snapshot(inventory, now = Date.now()) {
    const configured = new Set(inventory.configuredSlots);
    const ids = new Set([...configured, ...Object.keys(inventory.records).map(Number)]);
    const counts = { verified: 0, working: 0, fault: 0, unverified: 0, outOfStock: 0, saleLocked: 0,
        selectable: 0, stale: 0, outsideSaleConfiguration: 0 };
    const slots = [...ids].sort((a, b) => a - b).map(slot => {
        const row = inventory.records[slot];
        const saleConfigured = configured.has(slot);
        const hardwareState = !row ? 'UNKNOWN' : row.workStatus === 0 ? 'WORKING'
            : row.workStatus === 255 ? 'UNAVAILABLE' : 'FAULT';
        const stockState = !row ? 'UNKNOWN' : row.quantity === 0 ? 'OUT_OF_STOCK' : 'IN_STOCK';
        const stale = !!row && now - row.verifiedAt >= STALE_MS;
        const selectable = saleConfigured && hardwareState === 'WORKING' && stockState !== 'OUT_OF_STOCK';
        if (saleConfigured) {
            counts[row ? 'verified' : 'unverified']++;
            if (hardwareState === 'WORKING') counts.working++;
            if (hardwareState === 'FAULT') counts.fault++;
            if (stockState === 'OUT_OF_STOCK') counts.outOfStock++;
            if (stale) counts.stale++;
            if (selectable) counts.selectable++;
        } else {
            counts.outsideSaleConfiguration++;
            counts.saleLocked++;
        }
        return { slot, ...row, hardwareState, stockState, saleConfigured,
            saleState: saleConfigured ? 'CONFIGURED' : 'NOT_CONFIGURED',
            stale, selectable };
    });
    return { counts, slots, refresh: inventory.refresh, lastCapture: inventory.lastCapture };
}

function expire(inventory, now = Date.now()) {
    if (inventory.refresh && ['QUEUED', 'RUNNING'].includes(inventory.refresh.state)
            && now - inventory.refresh.at >= RUN_LIMIT_MS) {
        inventory.refresh.state = 'EXPIRED';
        return true;
    }
    return false;
}

module.exports = { decode, merge, snapshot, expire };
