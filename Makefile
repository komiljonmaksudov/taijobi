# taijobi — one place for the everyday commands. Thin wrappers only: the real
# logic stays in scripts/ and infra/scripts/. Run `make` to list targets.
# Modeled on wimg's Makefile; same VPS, same deploy flow.

SHELL := /bin/bash
.DEFAULT_GOAL := help

.PHONY: help dev wasm web ios data-fetch \
	test check fmt lint \
	deploy deploy-web deploy-data release-patch release-minor

help: ## List targets
	@grep -hE '^[a-z-]+:.*## ' $(MAKEFILE_LIST) | \
		awk -F ':.*## ' '{ printf "  \033[36m%-14s\033[0m %s\n", $$1, $$2 }'

# --- Dev ---------------------------------------------------------------------

dev: ## Web app on :6173
	cd taijobi-web && bun run dev --host --port 6173

# --- Build -------------------------------------------------------------------

wasm: ## Build the web WASM and the small dictionaries
	./scripts/build-wasm.sh

web: wasm ## Build the static web app → taijobi-web/build
	cd taijobi-web && bun install --frozen-lockfile && bun run build

ios: ## Build the XCFramework + regenerate the Xcode project
	./scripts/build-ios.sh
	./scripts/gen-xcodeproj.sh

data-fetch: ## Download the latest CI-built dictionaries into data/dist
	rm -rf data/dist.new && gh run download --name dictionaries -D data/dist.new
	rm -rf data/dist && mv data/dist.new data/dist && ls -la data/dist

# --- Quality (same gate as CI) ----------------------------------------------

test: ## libtaijobi (needs the dictionary .bin files), MCP, web
	cd libtaijobi && zig build test
	cd taijobi-mcp && zig build test && zig build && python3 test/protocol.py zig-out/bin/taijobi-mcp
	cd taijobi-web && bun run test

check: fmt lint test ## fmt + lint + tests + svelte-check
	cd taijobi-web && bun run check

fmt: ## Check formatting (zig fmt + oxfmt)
	zig fmt --check libtaijobi/src libtaijobi/build.zig taijobi-mcp/src taijobi-mcp/build.zig
	cd taijobi-web && bunx oxfmt --check

lint: ## oxlint
	cd taijobi-web && bunx oxlint

# --- Ship (to the shared Hetzner VPS, `wimg-vps`; override with VPS=…) --------

deploy: ## Build + push the web app (same as deploy-web)
	./scripts/deploy-server.sh web

deploy-web: ## Build + push only the web app
	./scripts/deploy-server.sh web

deploy-data: ## Push data/dist dictionaries (missing ones come from the live site)
	./scripts/deploy-server.sh data

release-patch: ## Bump patch, tag, push (CI builds iOS + the GitHub Release)
	./scripts/release.sh patch --push

release-minor: ## Bump minor, tag, push
	./scripts/release.sh minor --push
