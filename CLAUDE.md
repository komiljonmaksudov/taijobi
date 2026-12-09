# taijobi — personal vocabulary engine

One Zig library, **libtaijobi**, is the app: dictionary lookup, the FSRS
scheduler, SQLite, word splitting, the word list merge. Every shell is a thin
renderer over its C ABI. Inspired by libghostty and wimg's libwimg.

Last updated 2026-12-09.

## What exists now

| Part | Where | State |
|---|---|---|
| libtaijobi (Zig 0.17.1 + SQLite amalgamation) | `libtaijobi/` | Shared core. `libtaijobi/include/libtaijobi.h` is the API; `scripts/check-repo.sh` checks it against the exports. |
| Web PWA (Svelte 5, Tailwind v4, adapter-static) | `taijobi-web/` | taijobi.com. Local-only: SQLite + dictionaries in OPFS, no account, no server calls. |
| iOS (SwiftUI) | `taijobi-ios/` | TestFlight. One Wörter screen (lexicon + lookup) + a Share extension. Local-only. |
| Android (Kotlin, Compose) | `taijobi-android/` | Phase 7, in progress. Reads dictionaries + the word list in Eigenheim. Plan and formats: `.claude/rules/android.md`. |
| Mac MCP (Zig, stdio, MCP 2026-07-28) | `taijobi-mcp/` | Tools over the Eigenheim word list + dictionaries. README has the setup. |
| Hosting | Hetzner VPS `wimg-vps` (shared with eigenheim and wimg), Caddy, DNS at Namecheap | Static web + `/data/*.bin` dictionaries only. |

**Sync is gone (2026-12-09).** `sync.taijobi.com`, `taijobi-sync-zig`, Web Push
and the server MCP were removed; only the owner used them. Words move between
devices as Markdown notes in Eigenheim (`android.md` › Word notes). Both web and iOS delete a
leftover sync key on launch. Server backup (holds the raw key, keep it
private): `~/Library/Application Support/taijobi/sync-backup-2026-12-09/`.

## Commands

`make help` lists them. The ones that matter:

- `make dev` — web on :6173. `make wasm` builds the WASM and the small dictionaries.
- `make check` — zig fmt, oxfmt, oxlint, tests, svelte-check (same as CI).
- `make deploy` / `make deploy-web` — build and rsync the web app to the VPS, install its Caddy fragment (validated, rolled back if invalid). `make deploy-data` ships dictionaries from `data/dist` (`make data-fetch` fills it from the CI artifact), never from `taijobi-web/static/data`: a fresh compile differs by bytes and makes every client re-download.
- `make release-patch` — tag; CI builds iOS for TestFlight and the GitHub Release.
- Never edit the server's main `/etc/caddy/Caddyfile`; only `conf.d/` fragments.

## Rules

- **Simplicity, earned complexity.** Less code; SQL LIKE before FTS; heuristics before models. Add a part only when a real use needs it.
- **Logic lives in libtaijobi.** Shells render. If iOS or Android would need it too, it goes in Zig.
- **Facts never come from a model.** Pinyin, meanings, splits come from the dictionaries; a model only explains.
- **German UI strings** in web and iOS.
- Commits: conventional (`type(scope): …`), checked by `scripts/check-repo.sh` (the Claude hook in `.claude/settings.json` runs it before every commit). No AI attribution lines.
- Ask before deploying, pushing, installing on the phone, or touching DNS/the server.

## Web conventions

- Routing: landing `/` (prerendered, `(public)` group with `/marketplace`, `/about`); app under `(app)` at `/home`, `/drill`, `/lexicon`, `/packs`, `/characters`, `/character/[char]`, `/lessons/[packId]`, `/settings`, `/more`.
- Design "Jade Garden": primary `#195c37`, accent `#52b788`, background `#fefdfb` / dark `#131f18`. Cards `bg-white dark:bg-slate-800/40 border border-slate-100 rounded-2xl shadow-sm`. System font stack, no web fonts. Icons are inline SVG components in `src/lib/icons/`.
- Dark mode: `text-primary` is unreadable on dark; use `text-primary dark:text-accent`. Set explicit text colours on `<td>`/`<span>` that could inherit black.
- Mobile: 4-tab bottom bar (Suche/Start/Üben/Mehr). Desktop `lg:`: 240 px sidebar, 1080 px column.
- `/lexicon` mirrors its query into `?q=` (debounced 300 ms). Compare **trimmed to trimmed**: comparing raw input with the trimmed URL value loops `goto` forever and froze the PWA on Android (v0.7.12).
- FAQ entries live twice: `FAQ_ENTRIES` in `lib/commandPalette.svelte.ts` and `faqs` in `routes/(public)/about/+page.svelte`. Keep them in step.
- WASM stays on the main thread (see decisions.md). Dictionary downloads go through the global store in `lib/download-state.svelte.ts`.
- DevTools: `?devtools` (Info, Data, Flags, SQL).

## Deferred

- iOS has no drill or packs; only worth closing if iOS becomes the main surface.
- More languages' dictionaries (todo.md). Unicode correctness work (NFC, `zg`).
- Atomic `.tmp` + rename for web dictionary updates (`LS_INSTALLED_DICTS` covers the abort case today).

## More detail

`.claude/rules/`: `android.md` (Phase 7 plan, file formats), `architecture.md`,
`schema.md`, `decisions.md` (why things are the way they are), `phases.md`
(what shipped when, toolchain upgrade notes), `data-sources.md` (licences).
History before this date is in git and `CHANGELOG.md`.
