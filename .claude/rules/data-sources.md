# Data sources and licences

Dictionaries are downloaded at runtime (taijobi.com/data/*.bin), never bundled,
so their licences don't bind the apps' code. Each one is credited in the app.

| File | Source | Licence |
|---|---|---|
| cedict.bin | CC-CEDICT (~124k entries) | CC BY-SA 4.0 |
| decomp.bin, strokes.bin | Make Me a Hanzi | LGPL / Arphic |
| endict.bin, dedict.bin, trdict.bin | kaikki.org Wiktextract (English Wiktionary's English, German, Turkish extracts; English glosses) | CC BY-SA |

Packs in `packs/` (served from `static/packs/`):

| Pack | Source | Licence |
|---|---|---|
| Lóng neu | entered by hand from the owner's course | own data |
| HSK 1-6 (3.0) | drkameleon/complete-hsk-vocabulary | MIT |

Third-party code and data with their licences: `THIRD_PARTY.md`; the repo itself is MIT (`LICENSE`).
