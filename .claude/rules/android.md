# Android — "Gramophone for words" (Phase 7, from 2026-12-07)

Design: `~/Desktop/Taijobi Design Files/Gramophone round 2026-12-07/`
(design-export-round-2/). Android only this round; web and iOS stay as they are.

## Decided (user, 2026-12-07)

- Kotlin + Jetpack Compose + Material 3. No account, no server of its own.
- Word list in `/sdcard/Eigenheim/Taijobi` (your data, Eigenheim syncs it).
  **Built-in dictionaries live in the app** (`filesDir/dictionaries`,
  downloaded from `taijobi.com/data/*.bin`), never in Eigenheim: they are the
  same for everyone, so syncing them costs space and protects nothing (user,
  2026-12-07; wimg keeps its data in `filesDir` too). Dictionaries you add
  yourself (StarDict, …) go in `/sdcard/Eigenheim/Dictionaries`.
- Context is the centre: every lookup and saved word keeps its sentence + source.
- Ask: no chat in the app (changed 2026-12-07). Copy the prompt or open it in
  ChatGPT / Claude; see "Ask" below.
- **Facts never come from a model.** Pinyin, meanings, examples, splits come
  from the dictionaries + libtaijobi. The model only explains; its prompt gets
  the dictionary entry and the user's sentence.
- MCP runs locally on the Mac against the word list files. taijobi-sync-zig and
  sync.taijobi.com were removed 2026-12-09 (user's yes; web and iOS are local-only).
- No login, streaks, drill, packs this round.
- Defaults taken (user didn't object): MANAGE_EXTERNAL_STORAGE like Eigenheim
  (F-Droid, see below); the Gemma model file lives in app storage, never in
  `Eigenheim/`; StarDict before MDX.

## Distribution: F-Droid (user, 2026-12-07)

F-Droid builds from source on its own server, so from the start:

- **No prebuilt binaries in git.** `jniLibs/*.so` are gitignored; the F-Droid
  recipe runs `scripts/build-android.sh` (Zig fetched by version + sha256 in the
  recipe's prebuild step, NDK via the recipe's `ndk:` field).
- **FOSS dependencies only.** No Play Services, Firebase, or Google Maven
  artifacts that wrap proprietary code. Check LiteRT-LM's license and what it
  pulls in before adding it; the Gemma weights (Gemma Terms of Use) are
  downloaded by the user at runtime, never bundled — expect an anti-feature
  label for that.
- **License: MIT** (`LICENSE`, user, 2026-12-09, same as Eigenheim).
  sqlite3.c is public domain. Dictionary data isn't in the APK (downloaded at
  runtime), so CC BY-SA / LGPL data licenses don't bind the app; each row in
  Settings names its licence.
- MANAGE_EXTERNAL_STORAGE is fine on F-Droid (it's a Play Store policy).
- Aim for reproducible builds (pinned Zig, NDK, Gradle, AGP; no timestamps),
  so F-Droid can ship the APK signed with the user's own key.

## How Kotlin calls libtaijobi

wimg pattern: `scripts/build-android.sh` builds `libtaijobi.so` for
`aarch64-linux-android` against the NDK sysroot (`-Dlibc=` libc file on the
artifact only), then `zig cc` builds the JNI shim `taijobi-jni.so` from
`taijobi-android/app/src/main/cpp/taijobi_jni.c`. No CMake. Both land in
`jniLibs/arm64-v8a/`.

- `object TaijobiJni { external fun … }` — every call returns a JSON string.
- Dictionaries are **mmapped by path** (`hanzi_open_dict`), never copied
  through the Java heap (endict is 141 MB). Kind is detected by magic
  (`CEDI`, `DCMP`, `STRK`, `WKE3`, `WKD3`), not file name.
- Exports share one global `json_buf` → all native calls on one thread.

## Engine pieces new in Zig

- `segment.zig` — Chinese sentence split, greedy longest match 4→3→2→1 against
  CEDICT (was TS in the web `/read` route, deleted 2026-05-25).
- `compound.zig` — German compound split into dedict words, with linking
  elements (s, es, n, en, e). Fewest parts wins; parts ≥ 3 letters.
- Umlaut variants for German queries (ae/oe/ue/ss → ä/ö/ü/ß; bare a/o/u ≤ 16
  exact-match variants).

## Word list format

`Eigenheim/Taijobi/words/<device>-<8 hex>.jsonl`, one file per device (id made
on first start), append-only, one change per line:

```jsonl
{"k":"w","id":"zh:画蛇添足","t":1765100000000,"set":{"word":"画蛇添足","lang":"zh"}}
{"k":"s","id":"01JEX4…","t":1765100000000,"set":{"w":"zh:画蛇添足","sentence":"…","at":[9,4],"src":{"kind":"file","name":"chengyu-reader.pdf","page":4}}}
{"k":"w","id":"zh:画蛇添足","t":1765200000000,"set":{"deleted":true}}
```

- `w` = word, id `lang:word` (two devices saving 了 → one word).
  `s` = sighting (sentence, position, source `file|web|app`); "found in 5
  places" = sighting count; "source gone" is checked at display time.
- Facts are not stored; they come from the dictionaries when shown.
- Merge (Zig, shared by app and Mac MCP): per field, version `(t, device id)`,
  higher wins. On write `t = max(now, highest t seen + 1)`. A last line without
  `\n` is skipped until complete. Unknown fields kept. Delete is a field.

## Dictionary downloads

`Fetch.kt`: `Fetch.file` downloads to `name.bin.part`, continues a part with
`Range`, checks length and magic, then renames, so a half file never gets the
name the app mmaps (`FetchTest`, against a local HTTP server). `Downloads`
queues kinds, reloads after each. Search shows "Chinese + German · 31 MB" when
nothing is installed; English (141 MB) and Turkish are picked in Settings.
A copy of a built-in kind in Eigenheim is listed but not used.

Turkish (`trdict.bin`, magic `WKT3`, kind 6): kaikki.org Turkish extract,
English glosses, `scripts/build-trdict.sh`. Keys store "İ" as "i" (JS lowercases
it to i + U+0307); the app maps İ→i in queries. Android only for now.

## Dictionary scan

Kotlin (`Dictionaries.kt` `DictScan`, `StarDict.kt`), not Zig: it is file
listing and a few header bytes, and the Mac MCP reads only taijobi `.bin`
files. Tested on a fixture folder (`DictionaryTest`, including dictzip).
Groups StarDict sets by `.ifo` basename and taijobi `.bin` files by magic; a
second file of one kind is flagged, not loaded. States: `ok`, `new`,
`unreadable`, `missing`. MDX is listed as "can't be read yet".
On/off and "seen" are per-device app preferences, not in the synced folder.

The wiktdict `.bin` files key headwords in lowercase, so the app capitalises
German nouns and names from the dictionary's own POS.

## Ask (changed 2026-12-07)

**The built-in chat goes** (user, 2026-12-07: chatting in the app "is never gonna
work good"). Instead an entry and a sentence get an "Ask" menu: Copy prompt,
Open in ChatGPT, Open in Claude. The prompt (`Prompt` in `Ask.kt`, the part
worth keeping) carries the word, the dictionary entry, the sentence and its
source. Ollama, Gemma/LiteRT-LM, the `full`/`fdroid` flavors and the WorkManager
queue left with the chat (2026-12-09; one build again, no cleartext HTTP, no
notification permission). Links: `chatgpt.com/?q=` and `claude.ai/new?q=`.
An offline model may come back as one more menu line; see `todo.md`. The new look comes from the design round in
`~/Desktop/Taijobi Design Files/App round 2026-12-07/`. What follows is the old plan.


Two build flavors: `full` links LiteRT-LM (Apache-2.0, but prebuilt `.so` from
Google Maven) for the phone model; `fdroid` builds without it and Ask uses the
Mac only. The user picks the `.litertlm` file in Settings; it is copied to app
storage. The prompt (`Prompt` in `Ask.kt`, tested in `AskTest`) carries the
dictionary entry and the sentence and tells the model not to give pronunciation,
meanings, splits or examples of its own.

- Mac: phone → Ollama on the LAN (`http://<mac>:11434`, `OLLAMA_HOST=0.0.0.0`).
  Mac address entered once in Settings. Ollama has no auth (anyone on the
  Wi-Fi can use it) — accepted for v1.
- Phone: Gemma 4 E2B, only after "Short answer from this phone".
- "Ask when the Mac is back": queued; WorkManager (≥ 15 min) + notification.
- Settings design's "API key · [PROVIDER]" row becomes "This phone · Gemma 4 E2B".

## MCP on the Mac (done 2026-12-09)

`taijobi-mcp/`: native Zig over stdio, MCP 2026-07-28 only (the latest spec;
`initialize` gets -32022 naming it). Claude Code 2.1.340 connects and calls
tools (tested 2026-12-09); Claude Desktop not tested yet. Links libtaijobi
as a static lib and calls the same exports as the app (`hanzi_search`,
`hanzi_split_sentence`, `hanzi_split_compound`, `hanzi_decompose`,
`hanzi_words_merge`, `hanzi_open_dict`). Reads `words/*.jsonl`, the built-in
`.bin` files from `~/Library/Application Support/taijobi/dictionaries`, and
`~/Eigenheim/Dictionaries`; appends only to its own `mac-<id>.jsonl`. Tools:
`lookup_word`, `split_sentence`, `search_words`, `get_word`, `add_word`,
`remove_word`. Word ids must equal Kotlin's `trim().lowercase()`
(`text.zig`, tested). README has the setup.

## Order

1. Plan ✅ 2. libtaijobi for Android + smoke test (画蛇添足, a German compound)
3. App shell (Search, Word list, Settings sheet) 4. Entry + character page
5. PROCESS_TEXT + share sheet 6. Ask (copy / open in ChatGPT or Claude) 7. MCP on the Mac ✅
8. Remove taijobi-sync-zig ✅ (2026-12-09: words exported first, server data backed up, service, Caddy rule and repo code removed).

Installs on the user's phone: ask first, batch them. Smoke tests run on the
emulator (`Medium_Phone_API_37.0`).
