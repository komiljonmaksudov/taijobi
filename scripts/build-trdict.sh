#!/bin/bash
set -euo pipefail

# Download and compile the Turkish Wiktionary dictionary (kaikki.org/wiktextract:
# English Wiktionary's Turkish words, so the glosses are English, like dedict).

DATA_DIR="data"
STATIC_DIR="taijobi-web/static/data"
OUTPUT="$STATIC_DIR/trdict.bin"
COMBINED="$DATA_DIR/kaikki-tr-core.jsonl"

mkdir -p "$DATA_DIR" "$STATIC_DIR"

BASE="https://kaikki.org/dictionary/Turkish"
POS_FILES=(
    "pos-noun/kaikki.org-dictionary-Turkish-by-pos-noun.jsonl"
    "pos-verb/kaikki.org-dictionary-Turkish-by-pos-verb.jsonl"
    "pos-adj/kaikki.org-dictionary-Turkish-by-pos-adj.jsonl"
    "pos-adv/kaikki.org-dictionary-Turkish-by-pos-adv.jsonl"
    "pos-name/kaikki.org-dictionary-Turkish-by-pos-name.jsonl"
)

if [ ! -f "$COMBINED" ]; then
    echo "=== Downloading Turkish Wiktextract (noun + verb + adj + adv + name) ==="
    > "$COMBINED.tmp"
    for pf in "${POS_FILES[@]}"; do
        echo "  Downloading $pf..."
        curl -fL --progress-bar "$BASE/$pf" >> "$COMBINED.tmp"
    done
    mv "$COMBINED.tmp" "$COMBINED"
    echo "  Downloaded $(wc -l < "$COMBINED") lines"
fi

echo "=== Compiling Turkish dictionary ==="
bun scripts/compile-wiktdict.ts "$COMBINED" "$OUTPUT" WKT3

echo "=== Done ==="
ls -lh "$OUTPUT"
