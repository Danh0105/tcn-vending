module.exports = {
  apps: [
    {
      name: 'tcn-vending-pay',
      cwd: __dirname,
      script: 'src/server.js',
      instances: 1,
      autorestart: true,
      env: { NODE_ENV: 'production' },
    },
  ],
};
