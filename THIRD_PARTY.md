# Third-party code and data

The MIT licence in `LICENSE` covers taijobi's own code. These parts come from
others and keep their own licences:

| What | Where | Licence |
|------|-------|---------|
| SQLite | `libtaijobi/vendor/sqlite3.c`, `sqlite3.h` | Public domain |
| CC-CEDICT | translations in `packs/official/hsk-*.json`; `cedict.bin` (downloaded, not in git) | CC BY-SA 4.0 |
| complete-hsk-vocabulary (drkameleon) | word lists of `packs/official/hsk-*.json` | MIT |
| Wiktextract / Wiktionary (kaikki.org) | `libtaijobi/src/test_data/fixture_wikt.*`; `endict.bin`, `dedict.bin`, `trdict.bin` (downloaded, not in git) | CC BY-SA |
| Make Me a Hanzi | `decomp.bin`, `strokes.bin` (downloaded, not in git) | LGPL / Arphic Public License |
| Inter (The Inter Project Authors) | `taijobi-android/app/src/main/res/font/inter.ttf` | SIL Open Font License 1.1 |
| Anonymous Pro (Mark Simonson) | `taijobi-android/app/src/main/res/font/anonymous_pro*.ttf` | SIL Open Font License 1.1 |
| Anton (The Anton Project Authors) | `taijobi-android/app/src/main/res/font/anton.ttf` | SIL Open Font License 1.1 |

The dictionary files are built by the scripts in `scripts/` and downloaded by the
apps at runtime; they are not part of the app packages. The font licences ship in the Android app
under `assets/licenses/`.
