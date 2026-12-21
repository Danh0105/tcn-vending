'use strict';

const { resolve } = require('node:path');

try {
  process.loadEnvFile(resolve(__dirname, '..', '.env'));
} catch (error) {
  if (error.code !== 'ENOENT') throw new Error('Cannot load TCN payment configuration');
}

module.exports = {
  port: Number(process.env.PORT || 4100),
  qrExpiryMinutes: Number(process.env.QR_EXPIRY_MINUTES || 5),
  kidoMerchantApproved: process.env.TCN_KIDO_MERCHANT_APPROVED === 'true',
  paymentRail: process.env.TCN_PAYMENT_RAIL || 'kido',
  tuitionVacHash: process.env.TCN_TUITION_VAC_HASH || '',
  vendReleased: process.env.TCN_VEND_RELEASED === 'true',
  kidoOrderPath: process.env.TCN_KIDO_ORDER_CREATE_PATH || '',
  kidoTokenPath: process.env.TCN_KIDO_ORDER_TOKEN_PATH || '',
};
