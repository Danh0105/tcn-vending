'use strict';

// Run on the live VPS through authenticated SSH. Print only safety evidence.
const fs = require('node:fs');
const path = require('node:path');
const { execFileSync } = require('node:child_process');

async function main() {
    const id = process.argv[2];
    if (!/^[A-Za-z0-9_-]{1,80}$/.test(id || '')) throw new Error('Invalid device');
    const pid = execFileSync('systemctl',
        ['show', 'tcn-vending-api', '-p', 'MainPID', '--value'], { encoding: 'utf8' }).trim();
    if (!/^[1-9][0-9]*$/.test(pid)) throw new Error('Vending API unavailable');
    const environment = Object.fromEntries(fs.readFileSync('/proc/' + pid + '/environ', 'utf8').split('\0')
        .filter(entry => entry.includes('=')).map(entry => [entry.slice(0, entry.indexOf('=')), entry.slice(entry.indexOf('=') + 1)]));
    const cwd = fs.readlinkSync('/proc/' + pid + '/cwd');
    const vend = fs.readFileSync(path.resolve(cwd, environment.TCN_TOKEN_FILE || '.token'), 'utf8').trim();
    const cash = environment.TCN_CASH_ADMIN_TOKEN_FILE
        ? fs.readFileSync(path.resolve(cwd, environment.TCN_CASH_ADMIN_TOKEN_FILE), 'utf8').trim() : vend;
    const port = Number(environment.TCN_PORT || 8097);
    if (!vend || !cash || !Number.isInteger(port) || port < 1 || port > 65535) throw new Error('Invalid service configuration');
    async function get(route, token) {
        const response = await fetch('http://127.0.0.1:' + port + '/api/devices/' + id + '/' + route,
            { headers: { authorization: 'Bearer ' + token }, signal: AbortSignal.timeout(1800), redirect: 'error' });
        if (!response.ok) throw new Error('Vending API status ' + response.status);
        return response.json();
    }
    const [maintenance, summary] = await Promise.all([get('cash-maintenance', vend), get('cash-hardware', cash)]);
    process.stdout.write(JSON.stringify({ device: id, ...maintenance, cash: {
        pending: summary.pending, reviewRequired: summary.reviewRequired, balanceConflict: summary.balanceConflict,
        balanceKnown: typeof summary.balance === 'string' && summary.balanceFresh === true,
        positiveBalance: typeof summary.balance === 'string' && !/^0+(?:\.0+)?$/.test(summary.balance),
    } }) + '\n');
}

main().catch(() => {
    console.error('Could not verify the live maintenance gate and cash ledger');
    process.exitCode = 1;
});
