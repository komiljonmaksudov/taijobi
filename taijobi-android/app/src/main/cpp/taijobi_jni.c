// JNI shim: Kotlin passes UTF-8 bytes in, gets UTF-8 bytes back.
// One entry point for every string-in, JSON-out export (op numbers in Native.kt).
#include <jni.h>
#include <stdint.h>
#include <string.h>
#include "libtaijobi.h"

typedef const void *(*fn_t)(const void *, size_t);

static fn_t op_fn(jint op) {
    switch (op) {
    case 1: return hanzi_search;
    case 2: return hanzi_lookup;
    case 3: return hanzi_lookup_word;
    case 4: return hanzi_split_sentence;
    case 5: return hanzi_split_compound;
    case 6: return hanzi_decompose;
    case 7: return hanzi_get_strokes;
    case 8: return hanzi_words_merge;
    case 9: return hanzi_notes_read;
    case 10: return (fn_t)hanzi_note_save;
    case 11: return (fn_t)hanzi_note_edit;
    case 12: return (fn_t)hanzi_note_path;
    case 13: return hanzi_notes_migrate;
    default: return 0;
    }
}

JNIEXPORT jbyteArray JNICALL
Java_com_taijobi_app_Native_call(JNIEnv *env, jclass cls, jint op, jbyteArray input) {
    fn_t fn = op_fn(op);
    if (!fn) return NULL;
    jsize len = (*env)->GetArrayLength(env, input);
    jbyte *in = (*env)->GetByteArrayElements(env, input, NULL);
    const uint8_t *res = fn(in, (size_t)len);
    (*env)->ReleaseByteArrayElements(env, input, in, JNI_ABORT);

    jbyteArray out = NULL;
    if (res) {
        uint32_t n;
        memcpy(&n, res, 4);
        out = (*env)->NewByteArray(env, (jsize)n);
        if (out) (*env)->SetByteArrayRegion(env, out, 0, (jsize)n, (const jbyte *)(res + 4));
    }
    hanzi_reset_alloc(); // results are copied; free the scratch for the next call
    return out;
}

JNIEXPORT jint JNICALL
Java_com_taijobi_app_Native_openDict(JNIEnv *env, jclass cls, jbyteArray path) {
    jsize len = (*env)->GetArrayLength(env, path);
    jbyte *p = (*env)->GetByteArrayElements(env, path, NULL);
    int32_t rc = hanzi_open_dict(p, (size_t)len);
    (*env)->ReleaseByteArrayElements(env, path, p, JNI_ABORT);
    return rc;
}

JNIEXPORT void JNICALL
Java_com_taijobi_app_Native_closeDict(JNIEnv *env, jclass cls, jint kind) {
    hanzi_close_dict(kind);
}
