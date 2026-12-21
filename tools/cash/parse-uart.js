'use strict';

const fs = require('node:fs');
const { createHash } = require('node:crypto');
const { decodeCashEvent } = require('../../apps/admin-web/real-cash');

function parseCapture(bytes, year, offset) {
    const frames = {};
    const events = [];
    const streams = new Map();
    const hash = createHash('sha256').update(bytes).digest('hex');
    let legacyIndex = 0;
    let frameIndex = 0;
    for (const line of bytes.toString('utf8').split(/\r?\n/)) {
        const match = /^(\d\d-\d\d) (\d\d:\d\d:\d\d\.\d\d\d)\s+(\d+)\s+\d+\s+I TcnVendUart\s*:\s+read size=(\d+) data=(.*)$/.exec(line.replace(/^\uFEFF/, ''));
        if (!match) continue;
        const [, date, time, pid, size, data] = match;
        if (data.length !== Number(size)) {
            streams.delete(pid);
            continue;
        }
        let buffer = (streams.get(pid) || '') + data;
        const at = Date.parse(year + '-' + date + 'T' + time + offset);
        for (;;) {
            const start = buffer.indexOf('$$$');
            if (start === -1) {
                buffer = buffer.slice(-2);
                break;
            }
            buffer = buffer.slice(start);
            const end = buffer.indexOf('%%%', 3);
            if (end === -1) break;
            const next = buffer.lastIndexOf('$$$', end - 1);
            const wire = buffer.slice(Math.max(0, next), end + 3);
            buffer = buffer.slice(end + 3);
            const parsed = /^\$\$\$(\|([0-9]+)\|(?:[ -~]*\|)?)([0-9]+)%%%$/.exec(wire);
            if (!parsed || Array.from(parsed[1]).reduce((sum, ch) => sum + ch.charCodeAt(0), 0) !== Number(parsed[3])) continue;
            frames[parsed[2]] = (frames[parsed[2]] || 0) + 1;
            frameIndex++;
            const event = decodeCashEvent(wire);
            if (Number.isFinite(at)) {
                const [code, subtype, amount] = parsed[1].slice(1, -1).split('|');
                // Preserve capture IDs created before Phase 11 when a file is imported again.
                const legacy = code === '38' ? subtype === '1' && /^[0-9]{1,15}(\.[0-9]{1,2})?$/.test(amount || '')
                    : ['1', '3', '23', '29'].includes(code) ? false
                    : code === '22' ? parsed[1].slice(1, -1).split('|').length >= 11 : Boolean(event);
                const id = legacy ? hash + '-' + legacyIndex++ : hash + '-p11-' + frameIndex;
                // A capture offset identifies this record only. It is never a physical banknote ID.
                if (event) events.push({ id, sessionId: hash + '-' + pid, at, wire, kind: event.kind });
            }
        }
        streams.set(pid, buffer.slice(-1024));
    }
    return { captureSha256: hash, frames, events };
}

async function main() {
    const [file, year, offset] = process.argv.slice(2);
    if (!file || !/^20[0-9]{2}$/.test(year || '') || !/^[+-][0-9]{2}:[0-9]{2}$/.test(offset || '')) {
        throw new Error('Usage: node tools/cash/parse-uart.js capture.txt YEAR +HH:MM');
    }
    const summary = parseCapture(fs.readFileSync(file), year, offset);
    const server = process.env.TCN_CASH_IMPORT_URL;
    if (server) {
        const device = process.env.TCN_CASH_IMPORT_DEVICE;
        const tokenFile = process.env.TCN_CASH_INGEST_TOKEN_FILE;
        if (!device || !/^[A-Za-z0-9][A-Za-z0-9_-]{0,79}$/.test(device) || !tokenFile) {
            throw new Error('Import requires a device ID and hardware ingest token file.');
        }
        const token = fs.readFileSync(tokenFile, 'utf8').trim();
        const endpoint = server.replace(/\/+$/, '') + '/api/devices/' + device + '/cash-hardware/observations';
        for (let i = 0; i < summary.events.length; i += 50) {
            const res = await fetch(endpoint, {
                method: 'POST', redirect: 'error', signal: AbortSignal.timeout(10000),
                headers: { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' },
                body: JSON.stringify({ entries: summary.events.slice(i, i + 50) }),
            });
            if (!res.ok) throw new Error('Import request failed: HTTP ' + res.status);
        }
    }
    process.stdout.write(JSON.stringify(summary, null, 2) + '\n');
}

if (require.main === module) main().catch(error => { console.error(error.message); process.exitCode = 1; });
module.exports = { parseCapture };
