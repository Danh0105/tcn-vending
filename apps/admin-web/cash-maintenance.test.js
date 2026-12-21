'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { spawn } = require('node:child_process');
const { once } = require('node:events');

test('CASH_MAINTENANCE serializes with dispatch and preserves pending commands across restart', async t => {
    const directory = fs.mkdtempSync(path.join(os.tmpdir(), 'tcn-maintenance-'));
    t.after(() => fs.rmSync(directory, { recursive: true, force: true }));
    const state = path.join(directory, 'vend.json');
    const token = path.join(directory, 'token');
    const maintenance = path.join(directory, 'maintenance');
    fs.writeFileSync(token, 'test-vend');
    fs.writeFileSync(maintenance, 'test-maintenance');
    const id = 'inbox310-1';
    const pending = { id: 'retained', slot: 1, status: 'pending', dispatchedAt: null, result: null };
    fs.writeFileSync(state, JSON.stringify({ devices: { [id]: { commands: [pending] } } }));

    async function start() {
        const child = spawn(process.execPath, [path.join(__dirname, 'server.js')], {
            env: { ...process.env, TCN_PORT: '0', TCN_BIND_HOST: '127.0.0.1', TCN_TOKEN_FILE: token,
                TCN_MAINTENANCE_TOKEN_FILE: maintenance, TCN_CASH_MAINTENANCE_BOOTSTRAP_DEVICE: '',
                TCN_DATA_FILE: state, TCN_CASH_HARDWARE_OBSERVATION: '1', TCN_CASH_MONITOR_ONLY: '0',
                TCN_CASH_CUSTOMER_TOKEN_FILE: '', TCN_CASH_INGEST_TOKEN_FILE: '', TCN_CASH_ADMIN_TOKEN_FILE: '' },
        });
        const exited = once(child, 'exit');
        t.after(async () => { if (child.exitCode === null) { child.kill(); await exited; } });
        const port = await Promise.race([
            once(child.stdout, 'data').then(([data]) => /127\.0\.0\.1:(\d+)/.exec(data.toString())[1]),
            exited.then(() => { throw new Error('Test server exited'); }),
        ]);
        const request = (route, body, role = 'test-vend') => fetch('http://127.0.0.1:' + port + '/api/devices/' + id + route,
            { method: body === undefined ? 'GET' : 'POST', headers: { Authorization: 'Bearer ' + role,
                'Content-Type': 'application/json' }, body: body === undefined ? undefined : JSON.stringify(body) });
        return { request, stop: async () => { child.kill(); await exited; } };
    }
    const enable = { active: true, reason: 'operator test' };
    const first = await start();
    assert.equal((await first.request('/cash-maintenance', enable)).status, 401);
    const [entered, dispatch] = await Promise.all([
        first.request('/cash-maintenance', enable, 'test-maintenance'), first.request('/next'),
    ]);
    if (entered.status === 409) {
        assert.equal(dispatch.status, 200);
        assert.equal((await dispatch.json()).commandId, 'retained');
        const data = JSON.parse(fs.readFileSync(state));
        assert.equal(data.devices[id].commands[0].status, 'dispatched');
        // Restore the isolated fixture only. No production queue is used by this test.
        fs.writeFileSync(state, JSON.stringify({ devices: { [id]: { commands: [pending] } } }));
        assert.equal((await first.request('/cash-maintenance', enable, 'test-maintenance')).status, 200);
    } else {
        assert.equal(entered.status, 200);
        assert.equal(dispatch.status, 423);
    }
    const active = await (await first.request('/cash-maintenance')).json();
    assert.equal(active.dispatched, 0);
    assert.equal(active.dispatchBlocked, true);
    assert.equal((await first.request('/vend', { slot: 1 })).status, 423);
    assert.equal((await first.request('/inventory/claim', {})).status, 423);
    assert.equal((await first.request('/commands/retained/result', { state: 'SUCCESS' })).status, 409);
    assert.equal((await first.request('/cash-maintenance', { active: false, reason: 'exit' }, 'test-maintenance')).status, 409);
    const cash = await (await first.request('/cash-hardware')).json();
    assert.equal(cash.balance, null);
    assert.equal(cash.reconciliationState, 'NO_EVIDENCE');
    await first.stop();
    const second = await start();
    assert.equal((await second.request('/next')).status, 423);
    const data = JSON.parse(fs.readFileSync(state));
    assert.deepEqual(data.devices[id].commands, [pending]);
    assert.equal(data.devices[id].cashMaintenance.history.length, 1);
    await second.stop();
});
