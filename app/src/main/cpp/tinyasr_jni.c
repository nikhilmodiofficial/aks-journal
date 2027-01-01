#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include "tinyasr.h"
#include "tinylid.h"

static double monotonic_clock(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (double)ts.tv_sec + (double)ts.tv_nsec * 1e-9;
}

static int pin_to_big_cores(void) {
    int cap[CPU_SETSIZE];
    int n = 0, max = 0, big = 0;
    for (; n < CPU_SETSIZE; n++) {
        char path[64];
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (f == NULL) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max) max = cap[n];
    }
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; i++) {
        if (max > 0 && cap[i] * 10 >= max * 9) {
            CPU_SET(i, &set);
            big++;
        }
    }
    if (big > 0) sched_setaffinity(0, sizeof set, &set);
    return big;
}

static uint8_t *read_all_file(const char *path, size_t *out_len) {
    FILE *f = fopen(path, "rb");
    if (f == NULL) return NULL;
    if (fseek(f, 0, SEEK_END) != 0) { fclose(f); return NULL; }
    long sz = ftell(f);
    if (sz <= 0 || fseek(f, 0, SEEK_SET) != 0) { fclose(f); return NULL; }
    uint8_t *buf = (uint8_t *)malloc((size_t)sz);
    if (buf == NULL) { fclose(f); return NULL; }
    size_t got = fread(buf, 1, (size_t)sz, f);
    fclose(f);
    if (got != (size_t)sz) { free(buf); return NULL; }
    *out_len = got;
    return buf;
}

static void throw_illegal_state(JNIEnv *env, const char *msg) {
    jclass cls = (*env)->FindClass(env, "java/lang/IllegalStateException");
    if (cls != NULL) {
        (*env)->ThrowNew(env, cls, (msg && msg[0]) ? msg : "TinyASR native error");
    }
}

static jbyteArray to_utf8_bytes(JNIEnv *env, const char *s) {
    if (s == NULL) return NULL;
    size_t len = strlen(s);
    jbyteArray out = (*env)->NewByteArray(env, (jsize)len);
    if (out != NULL && len > 0) {
        (*env)->SetByteArrayRegion(env, out, 0, (jsize)len, (const jbyte *)s);
    }
    return out;
}

JNIEXPORT jlong JNICALL
Java_app_aks_journal_TinyAsrNative_nativeLoadFile(
    JNIEnv *env, jclass cls, jstring asrPath, jstring vadPath, jstring paraPath
) {
    (void)cls;
    if (asrPath == NULL || vadPath == NULL) {
        throw_illegal_state(env, "Model path is null");
        return 0;
    }
    const char *asr = (*env)->GetStringUTFChars(env, asrPath, NULL);
    const char *vad = (*env)->GetStringUTFChars(env, vadPath, NULL);
    const char *para = paraPath ? (*env)->GetStringUTFChars(env, paraPath, NULL) : NULL;

    char err[512] = {0};
    tinyasr_models *m = tinyasr_load_file(asr, vad, err, sizeof err);
    if (m != NULL && para != NULL && para[0] != '\0') {
        char para_err[512] = {0};
        tinyasr_set_para_file(m, para, para_err, sizeof para_err);
    }

    (*env)->ReleaseStringUTFChars(env, asrPath, asr);
    (*env)->ReleaseStringUTFChars(env, vadPath, vad);
    if (para != NULL) (*env)->ReleaseStringUTFChars(env, paraPath, para);

    if (m == NULL) {
        throw_illegal_state(env, err);
        return 0;
    }

    int big = pin_to_big_cores();
    tinyasr_set_threads(m, big > 0 ? (uint32_t)big : 2);
    return (jlong)(uintptr_t)m;
}

JNIEXPORT void JNICALL
Java_app_aks_journal_TinyAsrNative_nativeFree(JNIEnv *env, jclass cls, jlong handle) {
    (void)env;
    (void)cls;
    tinyasr_free((tinyasr_models *)(uintptr_t)handle);
}

JNIEXPORT jlong JNICALL
Java_app_aks_journal_TinyAsrNative_nativeSessionNew(
    JNIEnv *env, jclass cls, jlong modelHandle, jstring langStr, jint beam, jboolean lowCpu
) {
    (void)cls;
    tinyasr_models *m = (tinyasr_models *)(uintptr_t)modelHandle;
    if (m == NULL || langStr == NULL) {
        throw_illegal_state(env, "TinyASR model not loaded");
        return 0;
    }
    const char *lang = (*env)->GetStringUTFChars(env, langStr, NULL);
    char err[512] = {0};
    tinyasr_session *s = tinyasr_session_new(
        m, lang, monotonic_clock, (uint32_t)(beam < 0 ? 0 : beam), lowCpu ? 1 : 0, err, sizeof err
    );
    (*env)->ReleaseStringUTFChars(env, langStr, lang);
    if (s == NULL) {
        throw_illegal_state(env, err);
        return 0;
    }
    return (jlong)(uintptr_t)s;
}

JNIEXPORT jbyteArray JNICALL
Java_app_aks_journal_TinyAsrNative_nativeSessionPush(
    JNIEnv *env, jclass cls, jlong sessionHandle, jfloatArray pcm, jint len
) {
    (void)cls;
    tinyasr_session *s = (tinyasr_session *)(uintptr_t)sessionHandle;
    if (s == NULL || pcm == NULL || len <= 0) return NULL;
    jfloat *buf = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (buf == NULL) return NULL;
    const char *json = tinyasr_session_push(s, buf, (size_t)len);
    (*env)->ReleaseFloatArrayElements(env, pcm, buf, JNI_ABORT);
    return to_utf8_bytes(env, json);
}

JNIEXPORT jbyteArray JNICALL
Java_app_aks_journal_TinyAsrNative_nativeSessionFinish(
    JNIEnv *env, jclass cls, jlong sessionHandle
) {
    (void)cls;
    tinyasr_session *s = (tinyasr_session *)(uintptr_t)sessionHandle;
    if (s == NULL) return NULL;
    const char *json = tinyasr_session_finish(s);
    return to_utf8_bytes(env, json);
}

JNIEXPORT void JNICALL
Java_app_aks_journal_TinyAsrNative_nativeSessionSetContext(
    JNIEnv *env, jclass cls, jlong sessionHandle, jstring wordsStr, jfloat score
) {
    (void)cls;
    tinyasr_session *s = (tinyasr_session *)(uintptr_t)sessionHandle;
    if (s == NULL) return;
    const char *w = wordsStr ? (*env)->GetStringUTFChars(env, wordsStr, NULL) : NULL;
    tinyasr_session_set_context(s, w, NULL, NULL, score);
    if (w != NULL) (*env)->ReleaseStringUTFChars(env, wordsStr, w);
}

JNIEXPORT void JNICALL
Java_app_aks_journal_TinyAsrNative_nativeSessionFree(
    JNIEnv *env, jclass cls, jlong sessionHandle
) {
    (void)env;
    (void)cls;
    tinyasr_session_free((tinyasr_session *)(uintptr_t)sessionHandle);
}

JNIEXPORT void JNICALL
Java_app_aks_journal_TinyAsrNative_nativeFileSetContext(
    JNIEnv *env, jclass cls, jlong fileHandle, jstring wordsStr, jfloat score
) {
    (void)cls;
    tinyasr_file *f = (tinyasr_file *)(uintptr_t)fileHandle;
    if (f == NULL) return;
    const char *w = wordsStr ? (*env)->GetStringUTFChars(env, wordsStr, NULL) : NULL;
    tinyasr_file_set_context(f, w, NULL, NULL, score);
    if (w != NULL) (*env)->ReleaseStringUTFChars(env, wordsStr, w);
}

JNIEXPORT jlong JNICALL
Java_app_aks_journal_TinyAsrNative_nativeFileNew(
    JNIEnv *env, jclass cls, jlong modelHandle, jstring langStr, jint beam
) {
    (void)cls;
    tinyasr_models *m = (tinyasr_models *)(uintptr_t)modelHandle;
    if (m == NULL || langStr == NULL) {
        throw_illegal_state(env, "TinyASR model not loaded");
        return 0;
    }
    const char *lang = (*env)->GetStringUTFChars(env, langStr, NULL);
    char err[512] = {0};
    tinyasr_file *f = tinyasr_file_new(
        m, lang, (uint32_t)(beam < 0 ? 0 : beam), err, sizeof err
    );
    (*env)->ReleaseStringUTFChars(env, langStr, lang);
    if (f == NULL) {
        throw_illegal_state(env, err);
        return 0;
    }
    return (jlong)(uintptr_t)f;
}

JNIEXPORT void JNICALL
Java_app_aks_journal_TinyAsrNative_nativeFilePush(
    JNIEnv *env, jclass cls, jlong fileHandle, jfloatArray pcm, jint offset, jint len
) {
    (void)cls;
    tinyasr_file *f = (tinyasr_file *)(uintptr_t)fileHandle;
    if (f == NULL || pcm == NULL || offset < 0 || len <= 0) return;
    jfloat *buf = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (buf == NULL) return;
    tinyasr_file_push(f, buf + offset, (size_t)len);
    (*env)->ReleaseFloatArrayElements(env, pcm, buf, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_app_aks_journal_TinyAsrNative_nativeFileFinish(
    JNIEnv *env, jclass cls, jlong fileHandle
) {
    (void)cls;
    tinyasr_file_finish((tinyasr_file *)(uintptr_t)fileHandle);
}

JNIEXPORT jbyteArray JNICALL
Java_app_aks_journal_TinyAsrNative_nativeFileNext(
    JNIEnv *env, jclass cls, jlong fileHandle
) {
    (void)cls;
    tinyasr_file *f = (tinyasr_file *)(uintptr_t)fileHandle;
    if (f == NULL) return NULL;
    const char *json = tinyasr_file_next(f);
    return to_utf8_bytes(env, json);
}

JNIEXPORT jfloat JNICALL
Java_app_aks_journal_TinyAsrNative_nativeFileProgress(
    JNIEnv *env, jclass cls, jlong fileHandle
) {
    (void)env;
    (void)cls;
    return tinyasr_file_progress((tinyasr_file *)(uintptr_t)fileHandle);
}

JNIEXPORT void JNICALL
Java_app_aks_journal_TinyAsrNative_nativeFileFree(
    JNIEnv *env, jclass cls, jlong fileHandle
) {
    (void)env;
    (void)cls;
    tinyasr_file_free((tinyasr_file *)(uintptr_t)fileHandle);
}

JNIEXPORT jlong JNICALL
Java_app_aks_journal_TinyAsrNative_nativeLidLoadFile(
    JNIEnv *env, jclass cls, jstring lidPath, jstring vadPath
) {
    (void)cls;
    if (lidPath == NULL) {
        throw_illegal_state(env, "TinyLID model path is null");
        return 0;
    }
    const char *lp = (*env)->GetStringUTFChars(env, lidPath, NULL);
    const char *vp = vadPath ? (*env)->GetStringUTFChars(env, vadPath, NULL) : NULL;

    size_t lid_len = 0, vad_len = 0;
    uint8_t *lid_buf = read_all_file(lp, &lid_len);
    uint8_t *vad_buf = vp ? read_all_file(vp, &vad_len) : NULL;

    (*env)->ReleaseStringUTFChars(env, lidPath, lp);
    if (vp != NULL) (*env)->ReleaseStringUTFChars(env, vadPath, vp);

    if (lid_buf == NULL) {
        free(vad_buf);
        throw_illegal_state(env, "Could not read tinylid.bin");
        return 0;
    }

    TinylidModel *m = tinylid_load(lid_buf, lid_len);
    free(lid_buf);
    if (m != NULL && vad_buf != NULL) {
        tinylid_set_vad(m, vad_buf, vad_len);
    }
    free(vad_buf);

    if (m == NULL) {
        throw_illegal_state(env, "Failed to parse tinylid.bin");
        return 0;
    }

    int big = pin_to_big_cores();
    tinylid_set_threads(m, big > 0 ? (uint32_t)big : 2);
    return (jlong)(uintptr_t)m;
}

JNIEXPORT jbyteArray JNICALL
Java_app_aks_journal_TinyAsrNative_nativeLidDetect(
    JNIEnv *env, jclass cls, jlong lidHandle, jfloatArray pcm, jint len, jstring candidatesStr
) {
    (void)cls;
    TinylidModel *m = (TinylidModel *)(uintptr_t)lidHandle;
    if (m == NULL || pcm == NULL || len <= 0) return NULL;
    const char *cand = candidatesStr ? (*env)->GetStringUTFChars(env, candidatesStr, NULL) : NULL;
    jfloat *buf = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (buf == NULL) {
        if (cand != NULL) (*env)->ReleaseStringUTFChars(env, candidatesStr, cand);
        return NULL;
    }
    char lang_out[32] = {0};
    float prob = 0.0f;
    int32_t rc = tinylid_detect(m, buf, (size_t)len, cand, lang_out, sizeof lang_out, &prob);
    (*env)->ReleaseFloatArrayElements(env, pcm, buf, JNI_ABORT);
    if (cand != NULL) (*env)->ReleaseStringUTFChars(env, candidatesStr, cand);
    if (rc != 1 || lang_out[0] == '\0') return NULL;
    char res[64];
    snprintf(res, sizeof res, "%s:%.4f", lang_out, prob);
    return to_utf8_bytes(env, res);
}

JNIEXPORT void JNICALL
Java_app_aks_journal_TinyAsrNative_nativeLidFree(JNIEnv *env, jclass cls, jlong lidHandle) {
    (void)env;
    (void)cls;
    tinylid_free((TinylidModel *)(uintptr_t)lidHandle);
}
