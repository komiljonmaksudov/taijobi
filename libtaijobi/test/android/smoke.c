// Smoke test for libtaijobi.so on Android (emulator or device via adb).
// Usage: smoke <dictionary dir>
// Opens cedict.bin + dedict.bin by path (mmap), then prints three lookups.
// Exit code 0 only if every expectation holds.
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include "libtaijobi.h"

static int fails = 0;

static const char *json(const void *p, uint32_t *len) {
    if (!p) { *len = 0; return ""; }
    memcpy(len, p, 4);
    return (const char *)p + 4;
}

static void expect(const char *what, const void *p, const char *needle) {
    uint32_t n;
    const char *s = json(p, &n);
    int ok = n > 0 && memmem(s, n, needle, strlen(needle)) != NULL;
    printf("%s %s\n  %.*s\n", ok ? "PASS" : "FAIL", what, (int)(n > 400 ? 400 : n), s);
    if (!ok) fails++;
}

static void open_dict(const char *dir, const char *file, int want) {
    char path[1024];
    snprintf(path, sizeof path, "%s/%s", dir, file);
    int got = hanzi_open_dict(path, strlen(path));
    printf("%s open %s -> %d\n", got == want ? "PASS" : "FAIL", file, got);
    if (got != want) fails++;
}

int main(int argc, char **argv) {
    const char *dir = argc > 1 ? argv[1] : ".";
    open_dict(dir, "cedict.bin", 1);
    open_dict(dir, "dedict.bin", 5);
    open_dict(dir, "missing.bin", -1);

    const char *idiom = "画蛇添足";
    expect("lookup 画蛇添足", hanzi_lookup(idiom, strlen(idiom)), "huà shé tiān zú");

    const char *sentence = "否则就是画蛇添足，反而会削弱文章的说服力。";
    expect("split sentence", hanzi_split_sentence(sentence, strlen(sentence)),
           "{\"t\":\"画蛇添足\",\"k\":\"zh\",\"hit\":true}");

    const char *word = "Bundesverfassungsgericht";
    expect("split compound", hanzi_split_compound(word, strlen(word)), "\"base\":\"Bund\",\"link\":\"es\"");

    // Not asserted: how real compounds split against the real dedict.
    const char *more[] = {"Haustürschlüssel", "Arbeitsplatz", "Fernweh", "Unterlagen",
                          "Kindergarten", "Leseübung", "Donaudampfschifffahrt", "Seminararbeit"};
    for (size_t i = 0; i < sizeof more / sizeof *more; i++) {
        uint32_t n;
        const char *s = json(hanzi_split_compound(more[i], strlen(more[i])), &n);
        printf("  %s -> %.*s\n", more[i], (int)n, s);
    }

    printf(fails ? "\n%d FAILED\n" : "\nALL PASS\n", fails);
    return fails ? 1 : 0;
}
