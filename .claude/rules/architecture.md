# Architecture

```
libtaijobi/ (Zig + sqlite3.c amalgamation)
  src/root.zig        C ABI exports (wasm + native); libtaijobi.h mirrors them
  src/native.zig      native-only: mmap a dictionary by path (hanzi_open_dict)
  src/db.zig          SQLite schema + queries          src/fsrs.zig      FSRS-5
  src/lexicon.zig     add/remove words, enrichment     src/lang.zig      language detection
  src/cedict.zig, wiktdict.zig, decompose.zig, strokes.zig dictionary readers (binary search)
  src/segment.zig     Chinese sentence split           src/compound.zig  German compounds
  src/notes.zig       word notes (one .md per word), shared by Android and the Mac MCP
  src/wordlist.zig    old JSONL word list merge, read only to migrate to notes
  → libtaijobi.wasm (web) · libtaijobi.a (iOS XCFramework) · libtaijobi.so (Android)

taijobi-web/      Svelte 5 PWA; WASM on the main thread; SQLite + .bin files in OPFS
taijobi-ios/      SwiftUI + LibTaijobi.swift over the C ABI; SQLite in the App Group
taijobi-android/  Compose; JNI shim (taijobi_jni.c) → libtaijobi.so; see android.md
taijobi-mcp/      Mac MCP over stdio; links libtaijobi statically
data/, scripts/   dictionary compilers (Bun) → *.bin; deployed to taijobi.com/data
```

- All logic is in libtaijobi; shells call exports that return JSON.
- Exports share one global JSON buffer: call them from one thread.
- Dictionaries are separate `.bin` files with a magic (`CEDI`, `DCMP`, `STRK`,
  `WKE4`, `WKD4`, `WKT4`), downloaded on demand, never embedded in prod builds
  (only `builtin.is_test` embeds them).
- No server logic: the VPS serves static files.
- `hanzi_add_lesson_to_pack` appends a lesson with `INSERT OR IGNORE`, so FSRS
  state survives; `hanzi_install_pack` hard-deletes the pack first and wipes it.
