#!/bin/bash
# Build and ship everything the Hetzner VPS serves for taijobi, straight from
# this Mac (same model as wimg's scripts/deploy-server.sh — no server SSH key
# in CI). CI keeps building iOS + the GitHub Release.
#
# Usage:
#   ./scripts/deploy-server.sh web      # web app + its Caddy fragment (taijobi.com)
#   ./scripts/deploy-server.sh data     # dictionary .bin files → /var/www/taijobi/data
#
# VPS defaults to the `wimg-vps` alias in ~/.ssh/config (the shared box that
# also serves eigenheim and wimg). Override with VPS=root@<ip>.

set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

VPS="${VPS:-wimg-vps}"
WHAT="${1:-web}"
# What `data` ships lives in data/dist (gitignored): filled by `make data-fetch`
# from the CI `dictionaries` artifact, else fetched from the live site so a
# redeploy never changes a file users already have. Deliberately NOT
# taijobi-web/static/data — build-wasm.sh recompiles those for dev, and a
# fresh compile differs by a few bytes, which makes every client re-download.
DATA_DIR=data/dist
DATA_SOURCE="${DATA_SOURCE:-https://taijobi.com/data}"
DICTS=(cedict decomp strokes endict dedict trdict)

die() { echo "error: $1" >&2; exit 1; }

case "$WHAT" in
	web | data) ;;
	*) die "unknown target '$WHAT' (use: web, data)" ;;
esac

ssh -o ConnectTimeout=10 "$VPS" true || die "can't reach $VPS over SSH"
IP="$(ssh -G "$VPS" | awk '/^hostname /{print $2}')"

# Hit the box's public IP with the right SNI/Host, bypassing DNS: before the
# DNS switch the names still resolve to Cloudflare. -k because Caddy has no
# cert for the name until DNS points here.
probe() { curl -sSk -o /dev/null -m10 -w "$2 -> HTTP %{http_code}\n" --resolve "$1:443:$IP" "https://$1$2" || true; }

deploy_web() {
	echo "==> Building web app"
	./scripts/build-wasm.sh
	(cd taijobi-web && bun install --frozen-lockfile && bun run build)
	[[ -f taijobi-web/build/200.html ]] || die "taijobi-web/build/200.html missing — did the build run?"
	ls taijobi-web/build/*.wasm >/dev/null 2>&1 || die "no .wasm in taijobi-web/build"

	echo "==> Syncing to $VPS:/var/www/taijobi"
	ssh "$VPS" 'mkdir -p /var/www/taijobi/data'
	# --delete so removed assets don't linger — but never into data/: the
	# dictionaries are deployed separately and the build only has 3 of the 5.
	rsync -az --delete --exclude '/data/' taijobi-web/build/ "$VPS:/var/www/taijobi/"
	ssh "$VPS" 'chown -R caddy:caddy /var/www/taijobi 2>/dev/null || true'

	# The main Caddyfile serves other sites: only ever touch our fragment, and
	# put the old one back if the new one doesn't validate.
	scp -q infra/taijobi-web.caddy "$VPS:/root/taijobi-web.caddy.new"
	ssh "$VPS" bash <<'REMOTE'
set -euo pipefail
f=/etc/caddy/conf.d/taijobi-web.caddy
if cmp -s /root/taijobi-web.caddy.new "$f"; then rm /root/taijobi-web.caddy.new; exit 0; fi
cp -p "$f" /root/taijobi-web.caddy.prev 2>/dev/null || true
install -m 0644 /root/taijobi-web.caddy.new "$f" && rm /root/taijobi-web.caddy.new
if caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile >/dev/null 2>&1; then
	systemctl reload caddy && echo "Caddy fragment updated"
else
	cp -p /root/taijobi-web.caddy.prev "$f"; echo "new Caddy fragment invalid; kept the old one" >&2; exit 1
fi
REMOTE
	probe taijobi.com /
	probe taijobi.com /home
}

deploy_data() {
	local dir=$DATA_DIR
	local files=()
	mkdir -p "$dir"
	for d in "${DICTS[@]}"; do
		if [[ ! -s "$dir/$d.bin" ]]; then
			echo "==> Fetching $d.bin from $DATA_SOURCE"
			curl -fSL --progress-bar "$DATA_SOURCE/$d.bin" -o "$dir/$d.bin.part"
			mv "$dir/$d.bin.part" "$dir/$d.bin"
		fi
		files+=("$dir/$d.bin")
	done
	echo "==> Syncing dictionaries to $VPS:/var/www/taijobi/data"
	ssh "$VPS" 'mkdir -p /var/www/taijobi/data'
	# --delay-updates: upload under temp names, rename at the end, so a client
	# mid-download never sees a truncated file.
	rsync -az --progress --delay-updates "${files[@]}" "$VPS:/var/www/taijobi/data/"
	ssh "$VPS" 'chown -R caddy:caddy /var/www/taijobi/data 2>/dev/null || true; ls -la /var/www/taijobi/data'
}

[[ "$WHAT" == web ]] && deploy_web
[[ "$WHAT" == data ]] && deploy_data

echo "==> Deployed ($WHAT) to $VPS"
