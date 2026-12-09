#ifndef LIBTAIJOBI_H
#define LIBTAIJOBI_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/* Core lifecycle */
int32_t hanzi_init(const char *db_path);
void    hanzi_close(void);

/* Memory management (FBA) */
void   *hanzi_alloc(size_t len);
void    hanzi_free(void *ptr, size_t len);
void    hanzi_reset_alloc(void);

/* Error reporting — returns length-prefixed string or NULL */
const void *hanzi_get_error(void);

/* Review API — all return length-prefixed JSON or status codes */
const void *hanzi_get_due_cards(uint32_t limit);
int32_t     hanzi_get_due_count(void);
int32_t     hanzi_review_card(const void *id, size_t id_len, uint8_t rating);

/* Phase 1 — Lexicon + Dictionary */
const void *hanzi_add_word(const void *word, size_t len);
int32_t     hanzi_remove_word(const void *id, size_t len);
int32_t     hanzi_update_word(const void *id, size_t id_len,
                              const void *trans, size_t trans_len);
const void *hanzi_lookup(const void *query, size_t len);
const void *hanzi_get_lexicon(void);
const void *hanzi_get_drill_stats(void);

/* Phase 2 — Content Packs */
int32_t     hanzi_install_pack(const void *json, size_t len);
const void *hanzi_get_packs(void);
int32_t     hanzi_remove_pack(const void *id, size_t len);
const void *hanzi_get_lessons(const void *pack_id, size_t len);
const void *hanzi_get_vocabulary(const void *lesson_id, size_t len);
const void *hanzi_get_progress(const void *pack_id, size_t len);

/* Phase 3 — Deep Chinese */
const void *hanzi_decompose(const void *ch, size_t len);
const void *hanzi_get_strokes(const void *ch, size_t len);

/* Phase 3.5 — CSV Import/Export + Anki .apkg */
int32_t     hanzi_import_csv(const void *csv, size_t csv_len,
                              const void *name, size_t name_len);
const void *hanzi_export_csv(void);
int32_t     hanzi_import_apkg(const void *apkg, size_t apkg_len,
                               const void *name, size_t name_len);

/* Phase 5.1 — Stats */
const void *hanzi_get_stats(uint32_t days);

/* Reading mode */
int32_t     hanzi_mark_read(const void *id, size_t len);
const void *hanzi_get_unread_cards(const void *filter, size_t filter_len, uint32_t limit);
int32_t     hanzi_get_unread_count(const void *filter, size_t filter_len);

/* Dictionary data — on-demand loading */
void   *hanzi_persist_alloc(size_t len);
void    hanzi_persist_reset(void);
int32_t hanzi_load_cedict(const void *ptr, size_t len);
int32_t hanzi_load_decomp(const void *ptr, size_t len);
int32_t hanzi_load_strokes(const void *ptr, size_t len);
int32_t hanzi_load_endict(const void *ptr, size_t len);
int32_t hanzi_load_dedict(const void *ptr, size_t len);
int32_t hanzi_unload_chinese(void);
int32_t hanzi_unload_endict(void);
int32_t hanzi_unload_dedict(void);
int32_t hanzi_chinese_data_loaded(void);
int32_t hanzi_endict_loaded(void);
int32_t hanzi_dedict_loaded(void);

/* Wiktionary EN/DE lookup + card search */
const void *hanzi_lookup_word(const void *query, size_t len);
const void *hanzi_search_cards(const void *query, size_t len, uint32_t limit);

/* Heuristic language detection — returns 0=en, 1=de, 2=zh, 3=ar. Same
   detector lexicon insert uses; expose so TS + Swift TTS pick the right
   voice without duplicating the heuristic. */
int32_t hanzi_detect_language(const void *text, size_t len);

/* Phase 7 — split text into CEDICT words (JSON tokens covering the input) and
   German compounds into dedict words. Both length-prefixed JSON. */
const void *hanzi_split_sentence(const void *text, size_t len);
const void *hanzi_split_compound(const void *word, size_t len);

/* One search over all loaded dictionaries, grouped by dictionary:
   {"zh":[…],"de":[…],"en":[…],"umlaut":"Häuser"?} */
const void *hanzi_search(const void *query, size_t len);

/* Merge the word list files. Input: repeated [u32 LE name_len][name]
   [u32 LE data_len][data]. Output: {"max_t","skipped","words":[…]} */
const void *hanzi_words_merge(const void *buf, size_t len);

/* Word notes (Eigenheim/Taijobi/words/<lang>/<Word>.md), notes.zig.
   hanzi_notes_read: same framing as above, paths relative to words/.
   Output: {"notes":[…],"writes":[{"path","text"}],"deletes":[…],"skipped":[…]};
   apply writes, then deletes (conflict copies folded into their note).
   hanzi_note_save: {"text": note or null, "note": {title, lang, now, device,
   reading, meaning, tags, found, number, added, changed}} → the note's text.
   hanzi_note_edit: {"text", "edit": {now, put_away, remove_found}} → text.
   hanzi_note_path: {"lang","title"} → "de/Herz.md". */
const void *hanzi_notes_read(const void *buf, size_t len);
const void *hanzi_note_save(const char *json, size_t len);
const void *hanzi_note_edit(const char *json, size_t len);
const void *hanzi_note_path(const char *json, size_t len);
/* Move the JSONL list to notes: input as hanzi_words_merge, output
   {"words":N,"places":M,"notes":[{"path","note":<save request>}]}. */
const void *hanzi_notes_migrate(const void *buf, size_t len);

/* Native only (Android): mmap a dictionary file by path; kind from its magic.
   Returns 1 cedict, 2 decomp, 3 strokes, 4 endict, 5 dedict, or <0 on error
   (-1 open, -2 empty, -3 mmap, -4 unknown magic, -5 path too long). */
int32_t hanzi_open_dict(const void *path, size_t len);
void    hanzi_close_dict(int32_t kind);

/* Sync — E2E-encrypted change log over HTTP (wimg-sync protocol) */
const void *hanzi_get_changes(int64_t since_ts);
int32_t     hanzi_apply_changes(const void *data, uint32_t len);
const void *hanzi_derive_key(const void *sync_key, uint32_t sync_key_len);
const void *hanzi_encrypt_field(const void *pt, uint32_t pt_len,
                                 const void *key, const void *nonce);
const void *hanzi_decrypt_field(const void *ct, uint32_t ct_len,
                                 const void *key);

/* WASM-only: OPFS persistence helpers */
void   *hanzi_db_ptr(void);
int32_t hanzi_db_size(void);
int32_t hanzi_db_load(const void *data, int32_t len);

#ifdef __cplusplus
}
#endif

#endif /* LIBTAIJOBI_H */
