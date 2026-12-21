'use strict';

// Runs inside the existing tuition API container with its original configuration.
const fs = require('node:fs');
const { createHash } = require('node:crypto');
const { Logger } = require('/app/node_modules/@nestjs/common');
const Decimal = require('/app/node_modules/decimal.js');
const options = require('/app/dist/config/configuration').default();
const { CryptoKeyService } = require('/app/dist/viettinbank/crypto-key.service');
const { ViettinbankApiService } = require('/app/dist/viettinbank/viettinbank-api.service');
const { ViettinbankController } = require('/app/dist/viettinbank/viettinbank.controller');
const { ViettinbankProvider } = require('/app/dist/payment-providers/providers/viettinbank.provider');

Logger.overrideLogger(false);
const config = { get: key => options.viettinbank[key.split('.')[1]] };
const crypto = new CryptoKeyService(config);
const provider = new ViettinbankProvider(config, crypto, new ViettinbankApiService(config));

async function run({ op, reference, amount, dto, order, result }) {
  const vac = options.viettinbank.account;
  if (!/^[A-Za-z0-9]{7}$/.test(vac) || options.viettinbank.accountOnly) throw Error('Wrong tuition QR mode');
  if (op === 'ready') {
    crypto.onModuleInit();
    return { ready: true, vacHash: createHash('sha256').update(vac).digest('hex') };
  }
  if (op === 'generate') {
    if (!/^9900\d{8}$/.test(reference) || !Number.isSafeInteger(amount) || amount < 1) throw Error('Invalid TCN QR input');
    const qr = await provider.generateQr({
      amount: new Decimal(amount), transferContent: reference, paymentContent: reference,
      bankAccountName: options.viettinbank.accountName,
    });
    if (!qr.qrPayload) throw Error('No tuition QR result');
    return { custCode: vac + reference, qrContent: qr.qrPayload,
      expiredAt: qr.raw?.data?.expiredAt ?? null };
  }
  const controller = new ViettinbankController(crypto, {
    findByTransferContent: async code => order && code === reference ? {
      orderCode: 'TCN' + order.id, status: 'PENDING', requestedAmount: new Decimal(order.amount),
      expiresAt: new Date(order.expiresAt),
    } : null,
  }, {}, config);
  if (op === 'inquiry') return controller.inqBill(dto);
  if (op === 'verify') return provider.verifyWebhook(dto, {});
  if (op === 'ack') return controller.buildNotifyResponse(dto, ...result);
  throw Error('Unknown operation');
}

Promise.resolve().then(() => run(JSON.parse(fs.readFileSync(0, 'utf8'))))
  .then(result => process.stdout.write(JSON.stringify(result)))
  .catch(() => { process.exitCode = 1; });
