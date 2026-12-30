#!/bin/bash
set -euo pipefail
tag=${1:?release tag required}
[[ "$tag" =~ ^board-[a-zA-Z0-9-]+$ ]]
service=/var/www/tcn-vending-sync
release=/var/www/vending-machine-admin/releases/$tag
backup=$service/backups/$tag
site=/etc/nginx/sites-available/admin.vending.kidoedu.edu.vn
test -f "$service/server.js"
test -f "$site"
test ! -e "$release"
test ! -e "$backup"
mkdir -p "$backup" "$release" "$backup/staged"
chmod 700 "$backup"
cp -a "$service/server.js" "$service/store.js" "$backup/"
if test -f "$service/board.js"; then cp -a "$service/board.js" "$backup/"; fi
for module in advertising media cards catalog; do
  if test -f "$service/$module.js"; then cp -a "$service/$module.js" "$backup/"; fi
done
cp -a "$site" "$backup/nginx.conf"
cp -a /var/lib/tcn-vending-sync/sync.json "$backup/sync.json"
tar -xzf "/tmp/$tag-service.tar.gz" -C "$backup/staged"
tar -xzf "/tmp/$tag-web.tar.gz" -C "$release"
node --check "$backup/staged/server.js"
node --check "$backup/staged/store.js"
node --check "$backup/staged/board.js"
node --check "$backup/staged/advertising.js"
node --check "$backup/staged/media.js"
node --check "$backup/staged/cards.js"
node --check "$backup/staged/catalog.js"
test -f "$release/dist/index.html"
rollback() {
  trap - ERR
  cp -a "$backup/server.js" "$backup/store.js" "$service/"
  if test -f "$backup/board.js"; then cp -a "$backup/board.js" "$service/"; fi
  for module in advertising media cards catalog; do
    if test -f "$backup/$module.js"; then cp -a "$backup/$module.js" "$service/"; fi
  done
  cp -a "$backup/nginx.conf" "$site"
  systemctl restart tcn-vending-sync
  nginx -t && systemctl reload nginx
  echo "Deployment failed; previous application restored. Backup: $backup" >&2
  exit 1
}
trap rollback ERR
install -m 0644 "$backup/staged/server.js" "$service/server.js"
install -m 0644 "$backup/staged/store.js" "$service/store.js"
install -m 0644 "$backup/staged/board.js" "$service/board.js"
install -m 0644 "$backup/staged/advertising.js" "$service/advertising.js"
install -m 0644 "$backup/staged/media.js" "$service/media.js"
install -m 0644 "$backup/staged/cards.js" "$service/cards.js"
install -m 0644 "$backup/staged/catalog.js" "$service/catalog.js"
systemctl restart tcn-vending-sync
for attempt in 1 2 3 4 5; do
  if curl -fsS http://127.0.0.1:8098/health; then break; fi
  sleep 1
done
curl -fsS http://127.0.0.1:8098/health
python3 - "$site" "$release/dist" <<'PY'
import re, sys
from pathlib import Path
p=Path(sys.argv[1])
text=p.read_text()
updated,count=re.subn(r'root /var/www/vending-machine-admin/releases/[^;]+;', 'root '+sys.argv[2]+';', text)
assert count==1, 'Unexpected admin site root'
if 'location = /api/sync/media {' not in updated:
    marker='    location /api/sync/ {'
    assert marker in updated, 'Missing sync proxy location'
    updated=updated.replace(marker, '    location = /api/sync/media {\n        client_max_body_size 80m;\n        client_body_timeout 180s;\n        proxy_read_timeout 180s;\n        proxy_send_timeout 180s;\n        proxy_request_buffering off;\n        proxy_pass http://127.0.0.1:8098;\n        proxy_set_header Host $host;\n    }\n'+marker, 1)
p.write_text(updated)
PY
nginx -t
systemctl reload nginx
systemctl is-active tcn-vending-sync
echo "Release: $release"
echo "Backup: $backup"
