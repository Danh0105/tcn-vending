#!/bin/sh
set -eu
service_dir=/var/www/tcn-vending-sync
release=/var/www/vending-machine-admin/releases/sync-20261222
nginx_site=/etc/nginx/sites-available/admin.vending.kidoedu.edu.vn
test ! -e "$release"
test ! -e "$service_dir"
test -f /var/www/tcn-vending-pay/data/devices.json
test -f /var/www/tcn-vending-pay/tls/cert.pem
mkdir -p "$release" "$service_dir/config"
chmod 700 "$service_dir/config"
tar -xzf /tmp/tcn-sync-service.tar.gz -C "$service_dir"
tar -xzf /tmp/tcn-sync-web.tar.gz -C "$release"
node -e 'const fs=require("node:fs");fs.writeFileSync("/var/www/tcn-vending-sync/config/admin-password",require("node:crypto").randomBytes(32).toString("base64url"),{mode:0o600,flag:"wx"})'
node --check "$service_dir/server.js"
node --check "$service_dir/store.js"
cp "$service_dir/tcn-vending-sync.service" /etc/systemd/system/tcn-vending-sync.service
systemctl daemon-reload
systemctl enable --now tcn-vending-sync
for attempt in 1 2 3 4 5; do
  if curl -fsS http://127.0.0.1:8098/health; then break; fi
  sleep 1
done
curl -fsS http://127.0.0.1:8098/health
cp "$nginx_site" "$service_dir/config/nginx-before-sync.conf"
python3 - <<'PY'
from pathlib import Path
p = Path('/etc/nginx/sites-available/admin.vending.kidoedu.edu.vn')
s = p.read_text()
assert 'root /var/www/vending-machine-admin/releases/9779681/dist;' in s
s = s.replace('root /var/www/vending-machine-admin/releases/9779681/dist;', 'root /var/www/vending-machine-admin/releases/sync-20261222/dist;')
assert 'location /api/sync/' not in s
s = s.replace('    location / {', '    location /api/sync/ {\n        proxy_pass http://127.0.0.1:8098;\n        proxy_set_header Host $host;\n        proxy_set_header X-Real-IP $remote_addr;\n        proxy_read_timeout 20s;\n        client_max_body_size 16k;\n    }\n    location / {')
p.write_text(s)
PY
if ! nginx -t; then
  cp "$service_dir/config/nginx-before-sync.conf" "$nginx_site"
  exit 1
fi
systemctl reload nginx
ufw allow 8444/tcp comment 'TCN authenticated device sync TLS'
systemctl is-active tcn-vending-sync
