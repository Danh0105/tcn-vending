'use strict';
/* TCN-Vending remote control API. Plain Node http, no dependencies.
 * Stores pending/completed vend commands per device in a JSON file. */
const http = require('http');
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const { CashTransactionManager, CashError } = require('./cash-transactions');
const { CashTransactionRepository } = require('./real-cash');
const slotInventory = require('./inventory');

const PORT = Number(process.env.TCN_PORT || 8097);
const BIND_HOST = process.env.TCN_BIND_HOST || '0.0.0.0';
const TOKEN_FILE = process.env.TCN_TOKEN_FILE || path.join(__dirname, '.token');
const DATA_FILE = process.env.TCN_DATA_FILE || path.join(__dirname, 'data.json');
const CASH_FILE = process.env.TCN_CASH_DATA_FILE || DATA_FILE + '.cash';
const CASH_SIMULATION = process.env.TCN_CASH_SIMULATION === '1';
const CASH_HARDWARE = process.env.TCN_CASH_HARDWARE_OBSERVATION === '1';
const MONITOR_ONLY = process.env.TCN_CASH_MONITOR_ONLY === '1';
const HARDWARE_FILE = process.env.TCN_CASH_HARDWARE_FILE || DATA_FILE + '.cash-hardware';
const MAINTENANCE_DEVICE = process.env.TCN_CASH_MAINTENANCE_BOOTSTRAP_DEVICE;
const MAINTENANCE_TOKEN = process.env.TCN_MAINTENANCE_TOKEN_FILE
    ? fs.readFileSync(process.env.TCN_MAINTENANCE_TOKEN_FILE, 'utf8').trim() : null;
function hardwareToken(variable) {
    const file = process.env[variable];
    if (!CASH_HARDWARE || !file) return null;
    const token = fs.readFileSync(file, 'utf8').trim();
    if (!token) throw new Error(variable + ' is empty');
    return token;
}
const INGEST_TOKEN = hardwareToken('TCN_CASH_INGEST_TOKEN_FILE');
const CUSTOMER_TOKEN = hardwareToken('TCN_CASH_CUSTOMER_TOKEN_FILE');
const CASH_ADMIN_TOKEN = hardwareToken('TCN_CASH_ADMIN_TOKEN_FILE');
if (CASH_HARDWARE && [DATA_FILE, CASH_FILE].some(file => path.resolve(file) === path.resolve(HARDWARE_FILE))) {
    throw new Error('Hardware observations require a separate data file.');
}
if (CASH_SIMULATION && path.resolve(CASH_FILE) === path.resolve(DATA_FILE)) {
    throw new Error('Cash and vend data must use separate files.');
}

let TOKEN;
try {
    TOKEN = fs.readFileSync(TOKEN_FILE, 'utf8').trim();
} catch (err) {
    console.error('Could not read token file: ' + TOKEN_FILE);
    process.exit(1);
}
if (!TOKEN) {
    console.error('Token file is empty: ' + TOKEN_FILE);
    process.exit(1);
}
const roleTokens = [TOKEN, INGEST_TOKEN, CUSTOMER_TOKEN, CASH_ADMIN_TOKEN, MAINTENANCE_TOKEN].filter(Boolean);
if (new Set(roleTokens).size !== roleTokens.length) {
    throw new Error('Use separate admin, hardware ingest and customer tokens.');
}

function loadData() {
    try {
        const data = JSON.parse(fs.readFileSync(DATA_FILE, 'utf8'));
        if (!data || !data.devices || typeof data.devices !== 'object' || Array.isArray(data.devices)) {
            throw new Error('Invalid device store');
        }
        return data;
    } catch (err) {
        if (err.code === 'ENOENT' && !MAINTENANCE_DEVICE) return { devices: {} };
        throw err;
    }
}

function saveData(data, file = DATA_FILE) {
    const tmp = file + '.tmp';
    const fd = fs.openSync(tmp, 'w', 0o600);
    try {
        fs.writeFileSync(fd, JSON.stringify(data, null, 2));
        fs.fsyncSync(fd);
    } finally {
        fs.closeSync(fd);
    }
    fs.renameSync(tmp, file);
}

function deviceState(data, deviceId) {
    if (!data.devices[deviceId]) {
        data.devices[deviceId] = { commands: [], lastSeen: null };
    }
    return data.devices[deviceId];
}

function send(res, status, body) {
    const text = JSON.stringify(body);
    res.writeHead(status, { 'Content-Type': 'application/json', 'Content-Length': Buffer.byteLength(text) });
    res.end(text);
}

function readBody(req, callback) {
    const chunks = [];
    let size = 0;
    req.on('data', (chunk) => {
        size += chunk.length;
        if (size > 65536) {
            req.destroy();
            return;
        }
        chunks.push(chunk);
    });
    req.on('end', () => {
        if (chunks.length === 0) return callback(null, {});
        let parsed;
        try {
            parsed = JSON.parse(Buffer.concat(chunks).toString('utf8'));
        } catch (err) {
            return callback(err);
        }
        return callback(null, parsed);
    });
}

function authorized(req, token = TOKEN) {
    if (!token) return false;
    const header = Buffer.from(req.headers.authorization || '');
    const expected = Buffer.from('Bearer ' + token);
    return header.length === expected.length && crypto.timingSafeEqual(header, expected);
}

function maintenanceState(device) {
    const active = Boolean(device && device.cashMaintenance && device.cashMaintenance.active);
    return {
        mode: active ? 'CASH_MAINTENANCE' : 'NORMAL',
        dispatchBlocked: active,
        creationBlocked: active,
        inventoryBlocked: active,
        dispatched: device ? device.commands.filter(command => command.status === 'dispatched').length : 0,
        inventoryRunning: Boolean(device && device.inventory && device.inventory.refresh
            && device.inventory.refresh.state === 'RUNNING'),
        generation: device && device.cashMaintenance ? device.cashMaintenance.generation : null,
    };
}

function setMaintenance(data, device, active, reason, actor) {
    const previous = maintenanceState(device);
    if (active && (previous.dispatched || previous.inventoryRunning
            || device.commands.some(command => !['pending', 'done'].includes(command.status)))) {
        return false;
    }
    if (!active && previous.dispatchBlocked && device.commands.some(command => command.status !== 'done')) return false;
    if (Boolean(device.cashMaintenance && device.cashMaintenance.active) !== active) {
        const event = { active, at: new Date().toISOString(), generation: crypto.randomUUID(), reason, actor };
        const history = device.cashMaintenance ? device.cashMaintenance.history : [];
        device.cashMaintenance = { ...event, history: history.concat(event) };
        saveData(data);
    }
    return true;
}

function queueOperation(res, action) {
    try {
        return action(loadData());
    } catch (failure) {
        console.error('Device store operation failed: ' + (failure.code || failure.name));
        return send(res, 503, { error: 'Device store unavailable' });
    }
}

function maintenanceRoute(req, res, id) {
    if (req.method === 'GET' && (authorized(req) || authorized(req, MAINTENANCE_TOKEN))) {
        return queueOperation(res, data => Object.hasOwn(data.devices, id)
            ? send(res, 200, maintenanceState(data.devices[id])) : send(res, 404, { error: 'Device not found' }));
    }
    if (req.method !== 'POST') return send(res, 401, { error: 'unauthorized' });
    if (!authorized(req, MAINTENANCE_TOKEN)) return send(res, 401, { error: 'unauthorized' });
    return readBody(req, (error, body) => {
        if (error || !body || typeof body.active !== 'boolean' || typeof body.reason !== 'string'
                || !body.reason.trim() || body.reason.length > 240) return send(res, 400, { error: 'Invalid maintenance operation' });
        return queueOperation(res, data => {
            if (!Object.hasOwn(data.devices, id)) return send(res, 404, { error: 'Device not found' });
            const device = data.devices[id];
            if (!setMaintenance(data, device, body.active, body.reason.trim(), 'maintenance-operator')) {
                return send(res, 409, { error: 'Outstanding hardware work', ...maintenanceState(device) });
            }
            return send(res, 200, maintenanceState(device));
        });
    });
}

function inventoryRoute(req, res, parts) {
    const [, , id, , operation] = parts;
    if (!/^[A-Za-z0-9][A-Za-z0-9_-]{0,79}$/.test(id)) return send(res, 400, { error: 'Invalid device' });
    const read = req.method === 'GET' && parts.length === 4;
    const post = req.method === 'POST' && parts.length === 5;
    if (!read && !(post && ['refresh', 'claim', 'observations'].includes(operation))) {
        return send(res, 404, { error: 'not found' });
    }
    function handle(error, body) {
        if (error || !body || typeof body !== 'object') return send(res, 400, { error: 'Invalid JSON' });
        try {
            const data = loadData();
            const device = deviceState(data, id);
            if (maintenanceState(device).dispatchBlocked && ['refresh', 'claim'].includes(operation)) {
                return send(res, 423, { error: 'CASH_MAINTENANCE' });
            }
            const inventory = device.inventory || { configuredSlots: [], records: {}, refresh: null, lastCapture: null };
            device.inventory = inventory;
            const expired = slotInventory.expire(inventory);
            const refresh = inventory.refresh;
            if (read) {
                if (expired) saveData(data);
                return send(res, 200, slotInventory.snapshot(inventory));
            }
            if (operation === 'refresh') {
                if (!refresh || !['QUEUED', 'RUNNING'].includes(refresh.state)) {
                    inventory.refresh = { id: crypto.randomUUID(), state: 'QUEUED', at: Date.now() };
                    saveData(data);
                }
                return send(res, 202, { refresh: inventory.refresh });
            }
            if (operation === 'claim') {
                if (!refresh || refresh.state !== 'QUEUED') {
                    if (expired) saveData(data);
                    return send(res, 200, {});
                }
                refresh.state = 'RUNNING';
                saveData(data);
                return send(res, 200, { refreshId: refresh.id });
            }
            if (body.refreshId != null && (!refresh || refresh.id !== body.refreshId)) {
                return send(res, 409, { error: 'Refresh no longer current' });
            }
            if (body.refreshId != null && body.captureState === 'SYNC') {
                return send(res, 400, { error: 'A refresh needs a capture result' });
            }
            if (!slotInventory.merge(inventory, body)) return send(res, 400, { error: 'Invalid inventory evidence' });
            if (body.refreshId != null) refresh.state = body.captureState;
            saveData(data);
            return send(res, 200, slotInventory.snapshot(inventory));
        } catch (failure) {
            console.error('Inventory store failed: ' + (failure.code || failure.name));
            return send(res, 500, { error: 'Inventory store unavailable' });
        }
    }
    if (read) return handle(null, {});
    return readBody(req, handle);
}

function hardwareCashRoute(req, res, parts) {
    const [, , device, , operation] = parts;
    const read = req.method === 'GET' && parts.length === 4;
    const customer = req.method === 'GET' && parts.length === 5 && operation === 'customer';
    const ingest = req.method === 'POST' && parts.length === 5 && operation === 'observations';
    const admin = req.method === 'POST' && parts.length === 5 && operation === 'actions';
    if (!(read || customer || ingest || admin)) return send(res, 404, { error: 'not found' });
    if (!authorized(req, ingest ? INGEST_TOKEN : customer ? CUSTOMER_TOKEN : CASH_ADMIN_TOKEN || TOKEN)
            && !(read && authorized(req))) {
        return send(res, 401, { error: 'unauthorized' });
    }
    if (!CASH_HARDWARE) return send(res, 503, { error: 'Giám sát tiền mặt phần cứng chưa được bật.' });
    if (!/^[A-Za-z0-9][A-Za-z0-9_-]{0,79}$/.test(device)) return send(res, 400, { error: 'Mã máy không hợp lệ.' });
    function perform(error, body) {
        if (error) return send(res, 400, { error: 'JSON không hợp lệ.' });
        try {
            let data;
            try {
                data = JSON.parse(fs.readFileSync(HARDWARE_FILE, 'utf8'));
            } catch (failure) {
                if (failure.code !== 'ENOENT') throw failure;
                data = {};
            }
            if (!data || typeof data !== 'object' || Array.isArray(data)) throw new Error('Invalid hardware ledger');
            const repo = new CashTransactionRepository(Object.hasOwn(data, device) ? data[device] : undefined);
            if (ingest) repo.ingest(body && body.entries);
            if (admin) repo.administer(body);
            if (ingest || admin) {
                data[device] = repo.ledger;
                saveData(data, HARDWARE_FILE);
            }
            return send(res, 200, ingest ? { ok: true } : repo.snapshot(customer));
        } catch (failure) {
            if (failure instanceof CashError) return send(res, failure.status, { error: failure.message });
            console.error('Hardware cash store failed: ' + (failure.code || failure.name));
            return send(res, 500, { error: 'Không đọc hoặc lưu được sổ đối soát.' });
        }
    }
    return ingest || admin ? readBody(req, perform) : perform(null, null);
}

function cashRoute(res, deviceId, body, write) {
    if (!CASH_SIMULATION) return send(res, 503, { error: 'Mô phỏng tiền mặt chưa được bật trên máy chủ.' });
    if (!/^[A-Za-z0-9][A-Za-z0-9_-]{0,79}$/.test(deviceId)) {
        return send(res, 400, { error: 'Mã máy không hợp lệ.' });
    }
    try {
        let data;
        try {
            data = JSON.parse(fs.readFileSync(CASH_FILE, 'utf8'));
        } catch (error) {
            if (error.code !== 'ENOENT') throw error;
            data = {};
        }
        if (!data || typeof data !== 'object' || Array.isArray(data)) throw new Error('Invalid cash file');
        const device = Object.hasOwn(data, deviceId) ? data[deviceId] : undefined;
        const manager = new CashTransactionManager(device);
        if (!write) return send(res, 200, manager.snapshot());
        const snapshot = manager.apply(body);
        data[deviceId] = manager.ledger;
        saveData(data, CASH_FILE);
        return send(res, 200, snapshot);
    } catch (error) {
        if (error instanceof CashError) return send(res, error.status, { error: error.message });
        console.error('Cash store operation failed: ' + (error.code || error.name));
        return send(res, 500, { error: 'Không truy cập được sổ tiền mặt.' });
    }
}

const PUBLIC_DIR = path.join(__dirname, 'public');

function serveStatic(res, file, contentType) {
    fs.readFile(path.join(PUBLIC_DIR, file), (err, data) => {
        if (err) return send(res, 404, { error: 'not found' });
        res.writeHead(200, { 'Content-Type': contentType, 'Content-Length': data.length });
        res.end(data);
    });
}

const server = http.createServer((req, res) => {
    const url = new URL(req.url, 'http://localhost');
    const parts = url.pathname.split('/').filter(Boolean);

    // GET /  — the control page itself. The token lives in the browser, not here, so no auth gate.
    if (req.method === 'GET' && parts.length === 0) {
        return serveStatic(res, 'index.html', 'text/html; charset=utf-8');
    }

    if (parts[0] === 'api' && parts[1] === 'devices' && parts[3] === 'cash-hardware') {
        return hardwareCashRoute(req, res, parts);
    }

    if (MONITOR_ONLY) return send(res, 404, { error: 'Dịch vụ này chỉ giám sát tiền mặt.' });
    if (parts.length === 4 && parts[0] === 'api' && parts[1] === 'devices' && parts[3] === 'cash-maintenance') {
        return maintenanceRoute(req, res, parts[2]);
    }
    if (!authorized(req)) {
        return send(res, 401, { error: 'unauthorized' });
    }

    if (parts[0] === 'api' && parts[1] === 'devices' && parts[3] === 'cash') {
        if (req.method === 'GET' && parts.length === 4) return cashRoute(res, parts[2], null, false);
        if (req.method === 'POST' && parts.length === 5 && parts[4] === 'actions') {
            return readBody(req, (error, body) => error
                ? send(res, 400, { error: 'JSON không hợp lệ.' })
                : cashRoute(res, parts[2], body, true));
        }
        return send(res, 404, { error: 'not found' });
    }

    if (parts[0] === 'api' && parts[1] === 'devices' && parts[3] === 'inventory') {
        return inventoryRoute(req, res, parts);
    }

    // POST /api/devices/:deviceId/vend  { "slot": 17 }
    if (req.method === 'POST' && parts.length === 4 && parts[0] === 'api' && parts[1] === 'devices' && parts[3] === 'vend') {
        const deviceId = parts[2];
        return readBody(req, (err, body) => {
            if (err || !body || typeof body.slot !== 'number' || body.slot <= 0) {
                return send(res, 400, { error: 'slot (positive number) is required' });
            }
            return queueOperation(res, data => {
                const device = deviceState(data, deviceId);
                if (maintenanceState(device).creationBlocked) return send(res, 423, { error: 'CASH_MAINTENANCE' });
                if (device.inventory && !slotInventory.snapshot(device.inventory).slots.some(row => row.slot === body.slot && row.selectable)) {
                    return send(res, 409, { error: 'Slot unavailable in the current inventory' });
                }
                const command = {
                    id: crypto.randomUUID(),
                    slot: body.slot,
                    createdAt: new Date().toISOString(),
                    dispatchedAt: null,
                    status: 'pending',
                    result: null
                };
                device.commands.push(command);
                if (device.commands.length > 200) device.commands.splice(0, device.commands.length - 200);
                saveData(data);
                return send(res, 202, { commandId: command.id, status: command.status });
            });
        });
    }

    // GET /api/devices/:deviceId/next
    if (req.method === 'GET' && parts.length === 4 && parts[0] === 'api' && parts[1] === 'devices' && parts[3] === 'next') {
        const deviceId = parts[2];
        return queueOperation(res, data => {
            const device = deviceState(data, deviceId);
            if (maintenanceState(device).dispatchBlocked) return send(res, 423, { error: 'CASH_MAINTENANCE' });
            device.lastSeen = new Date().toISOString();
            const next = device.commands.find((c) => c.status === 'pending');
            if (next) {
                next.status = 'dispatched';
                next.dispatchedAt = new Date().toISOString();
            }
            saveData(data);
            return send(res, 200, next ? { commandId: next.id, slot: next.slot } : {});
        });
    }

    // POST /api/devices/:deviceId/commands/:commandId/result  { "state": "SUCCESS" }
    if (req.method === 'POST' && parts.length === 6 && parts[0] === 'api' && parts[1] === 'devices'
            && parts[3] === 'commands' && parts[5] === 'result') {
        const deviceId = parts[2];
        const commandId = parts[4];
        return readBody(req, (err, body) => {
            if (err || !body || typeof body.state !== 'string') {
                return send(res, 400, { error: 'state (string) is required' });
            }
            return queueOperation(res, data => {
                const device = deviceState(data, deviceId);
                const command = device.commands.find((c) => c.id === commandId);
                if (!command) return send(res, 404, { error: 'command not found' });
                if (command.status !== 'dispatched') return send(res, 409, { error: 'Command was not dispatched' });
                if (maintenanceState(device).dispatchBlocked) return send(res, 423, { error: 'CASH_MAINTENANCE' });
                command.status = 'done';
                command.result = body.state;
                command.completedAt = new Date().toISOString();
                saveData(data);
                return send(res, 200, { ok: true });
            });
        });
    }

    // GET /api/devices/:deviceId
    if (req.method === 'GET' && parts.length === 3 && parts[0] === 'api' && parts[1] === 'devices') {
        const deviceId = parts[2];
        return queueOperation(res, data => {
            const device = deviceState(data, deviceId);
            const { inventory, cashMaintenance, ...status } = device;
            return send(res, 200, { ...status, maintenance: maintenanceState(device) });
        });
    }

    send(res, 404, { error: 'not found' });
});

if (MAINTENANCE_DEVICE && !MONITOR_ONLY) {
    const data = loadData();
    if (!Object.hasOwn(data.devices, MAINTENANCE_DEVICE) || !MAINTENANCE_TOKEN) {
        throw new Error('Maintenance bootstrap requires an existing device and operator credential');
    }
    const device = data.devices[MAINTENANCE_DEVICE];
    if (!device.cashMaintenance && !setMaintenance(data, device, true, 'Phase 13 cash isolation', 'deployment')) {
        throw new Error('Cannot enter maintenance with outstanding hardware work');
    }
}
server.listen(PORT, BIND_HOST, () => {
    console.log('tcn-vending-api listening on ' + BIND_HOST + ':' + server.address().port);
});
