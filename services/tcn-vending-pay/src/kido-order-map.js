'use strict';

const { DatabaseSync } = require('node:sqlite');
const { openSync, closeSync } = require('node:fs');
const { resolve } = require('node:path');

const file = resolve(__dirname, '..', 'data', 'kido-orders.sqlite');
closeSync(openSync(file, 'a', 0o600));
const db = new DatabaseSync(file);
db.exec(`PRAGMA synchronous = FULL;
  CREATE TABLE IF NOT EXISTS order_link (
    tcn_id INTEGER PRIMARY KEY,
    kido_id INTEGER NOT NULL UNIQUE CHECK (kido_id > 0),
    source TEXT NOT NULL CHECK (source = 'TCN_VENDING')
  ) STRICT`);

const insert = db.prepare('INSERT INTO order_link VALUES (?, ?, ?)');
const select = db.prepare('SELECT kido_id FROM order_link WHERE tcn_id = ?');

module.exports = {
  link: (tcnId, kidoId, source) => insert.run(tcnId, kidoId, source),
  kidoIdFor: tcnId => select.get(tcnId)?.kido_id,
};
