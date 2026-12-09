# Phases — what shipped

Detail of each phase is in git history (this file was a checklist until
2026-12-09) and `CHANGELOG.md`.

| Phase | What | State |
|---|---|---|
| 0 | Zig core, SQLite in OPFS, FSRS-5, drill | done |
| 1 | Personal lexicon, language detection, CC-CEDICT lookup | done |
| 2 | Content packs (HSK 1-6, Lóng neu), lessons, progress | done |
| 3 | Character decomposition + stroke order (Make Me a Hanzi), drill directions | done |
| 3.5 | CSV/TSV/.apkg import, TSV export | done |
| 4 | E2E-encrypted sync over WebSocket | done 2026-03, **removed 2026-12-09** |
| 5.x | Dark mode, Arabic RTL, ⌘K palette, DevTools, Kindle import (later removed) | done |
| 6.1 | iOS in TestFlight, Share extension | done; sync removed 2026-12-09 |
| 6.2 | Server MCP | done, **removed 2026-12-09** (Mac MCP replaces it) |
| 6.3 | Public `/marketplace` for packs | v1 done |
| 6.6 | Streak banner + Web Push | banner stays; push **removed 2026-12-09** |
| 7 | Android "Gramophone for words" + Mac MCP | in progress, see `android.md` |

Not started: community pack PRs (6.3 v2), more languages (6.4), iOS battle
mode (6.5).

## Toolchain notes

**Zig 0.17 (2026-10-22, 0.17.1 on 2026-12-09):** `b.args` → `run_cmd.addPassthruArgs()`;
array `**` removed → `const x: [N]u8 = @splat(v)`; `std.meta.fields` on enums →
`std.enums.values(T).len`; `zig fmt` rewrites `@intFromEnum` → `@backingInt`.
I/O goes through `std.process.Init` (`init.io`, `init.gpa`); see `taijobi-mcp/src/main.zig`
for files, stdin and the clock in 0.17.

**Zig 0.16 (2026-05-25):** `std.io` → `std.Io`; `fixedBufferStream` →
`std.Io.Writer.fixed`; `std.fmt.format(w, …)` → `w.print(…)`;
`std.time.milliTimestamp()` gone (libtaijobi uses `clock_gettime` natively,
`js_time_ms` in WASM); `std.fs.cwd()` → `std.Io.Dir.cwd()` with an `io` argument.
