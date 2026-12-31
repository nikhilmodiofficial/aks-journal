#include <ctype.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "tinyasr.h"
#include "tinylid.h"

static uint8_t *read_bytes(const char *path, size_t *out_len) {
    FILE *f = fopen(path, "rb");
    if (!f) { fprintf(stderr, "open failed: %s\n", path); exit(1); }
    fseek(f, 0, SEEK_END);
    long sz = ftell(f);
    fseek(f, 0, SEEK_SET);
    uint8_t *buf = (uint8_t *)malloc((size_t)sz);
    if (!buf || fread(buf, 1, (size_t)sz, f) != (size_t)sz) { fprintf(stderr, "read failed: %s\n", path); exit(1); }
    fclose(f);
    *out_len = (size_t)sz;
    return buf;
}

static float *read_pcm16_raw(const char *path, size_t *out_samples) {
    size_t bytes = 0;
    uint8_t *raw = read_bytes(path, &bytes);
    size_t n = bytes / 2;
    float *pcm = (float *)malloc(n * sizeof(float));
    if (!pcm) exit(1);
    const int16_t *s = (const int16_t *)raw;
    for (size_t i = 0; i < n; i++) pcm[i] = (float)s[i] / 32768.0f;
    free(raw);
    *out_samples = n;
    return pcm;
}

static int contains_ci(const char *hay, const char *needle) {
    size_t nlen = strlen(needle);
    for (const char *p = hay; *p; p++) {
        size_t i = 0;
        while (i < nlen && p[i] && tolower((unsigned char)p[i]) == tolower((unsigned char)needle[i])) i++;
        if (i == nlen) return 1;
    }
    return 0;
}

int main(int argc, char **argv) {
    if (argc < 7) {
        fprintf(stderr, "usage: %s <en.tzf> <hi.tzf> <vad.onnx> <para.tpar> <lid.bin> <en.pcm> [hi.pcm]\n", argv[0]);
        return 2;
    }
    const char *en_tzf = argv[1];
    const char *hi_tzf = argv[2];
    const char *vad_path = argv[3];
    const char *para_path = argv[4];
    const char *lid_path = argv[5];
    const char *en_pcm_path = argv[6];
    const char *hi_pcm_path = argc > 7 ? argv[7] : NULL;

    size_t en_n = 0;
    float *en_pcm = read_pcm16_raw(en_pcm_path, &en_n);
    printf("[e2e] loaded English PCM: %zu samples (%.2fs)\n", en_n, (double)en_n / 16000.0);

    // 1. Test TinyLID on English audio
    size_t lid_len = 0, vad_len = 0;
    uint8_t *lid_buf = read_bytes(lid_path, &lid_len);
    uint8_t *vad_buf = read_bytes(vad_path, &vad_len);
    TinylidModel *lid = tinylid_load(lid_buf, lid_len);
    free(lid_buf);
    if (!lid) { fprintf(stderr, "tinylid_load failed\n"); return 1; }
    if (tinylid_set_vad(lid, vad_buf, vad_len) != 0) { fprintf(stderr, "tinylid_set_vad failed\n"); return 1; }
    free(vad_buf);

    char detected[32] = {0};
    float prob = 0.0f;
    int32_t rc = tinylid_detect(lid, en_pcm, en_n, "en,hi", detected, sizeof detected, &prob);
    printf("[e2e] tinylid(en clip) -> rc=%d lang=%s p=%.3f\n", rc, detected, prob);
    if (rc != 1 || strcmp(detected, "en") != 0) {
        fprintf(stderr, "FAIL: expected TinyLID to detect 'en', got rc=%d lang='%s'\n", rc, detected);
        return 1;
    }

    // 2. Test English file transcription + TinyPar
    char err[512] = {0};
    tinyasr_models *en_m = tinyasr_load_file(en_tzf, vad_path, err, sizeof err);
    if (!en_m) { fprintf(stderr, "tinyasr_load_file(en) failed: %s\n", err); return 1; }
    if (tinyasr_set_para_file(en_m, para_path, err, sizeof err) != 1) {
        fprintf(stderr, "tinyasr_set_para_file failed: %s\n", err); return 1;
    }
    tinyasr_set_threads(en_m, 2);

    tinyasr_file *ef = tinyasr_file_new(en_m, "en", 4, err, sizeof err);
    if (!ef) { fprintf(stderr, "tinyasr_file_new(en) failed: %s\n", err); return 1; }
    tinyasr_file_push(ef, en_pcm, en_n);
    tinyasr_file_finish(ef);
    char en_out[4096] = {0};
    const char *chunk;
    while ((chunk = tinyasr_file_next(ef)) != NULL) {
        strncat(en_out, chunk, sizeof en_out - strlen(en_out) - 1);
    }
    tinyasr_file_free(ef);
    printf("[e2e] file(en) -> %s\n", en_out);
    if (!contains_ci(en_out, "hello") || !contains_ci(en_out, "journal")) {
        fprintf(stderr, "FAIL: English file transcript missing expected words\n");
        return 1;
    }

    // 3. Test live streaming session on English audio (100ms chunks)
    tinyasr_session *es = tinyasr_session_new(en_m, "en", NULL, 4, 0, err, sizeof err);
    if (!es) { fprintf(stderr, "tinyasr_session_new(en) failed: %s\n", err); return 1; }
    char live_out[8192] = {0};
    size_t step = 1600;
    for (size_t off = 0; off < en_n; off += step) {
        size_t take = (off + step <= en_n) ? step : (en_n - off);
        const char *ev = tinyasr_session_push(es, en_pcm + off, take);
        if (ev && strlen(ev) > 2) strncat(live_out, ev, sizeof live_out - strlen(live_out) - 1);
    }
    const char *tail = tinyasr_session_finish(es);
    if (tail) strncat(live_out, tail, sizeof live_out - strlen(live_out) - 1);
    tinyasr_session_free(es);
    printf("[e2e] live(en) -> %.240s...\n", live_out);
    if (!contains_ci(live_out, "hello") && !contains_ci(live_out, "journal")) {
        fprintf(stderr, "FAIL: English live session produced no expected words\n");
        return 1;
    }
    tinyasr_free(en_m);
    free(en_pcm);

    // 4. Test Hindi model load + transcription
    if (hi_pcm_path) {
        size_t hi_n = 0;
        float *hi_pcm = read_pcm16_raw(hi_pcm_path, &hi_n);
        printf("[e2e] loaded Hindi PCM: %zu samples (%.2fs)\n", hi_n, (double)hi_n / 16000.0);
        char hi_det[32] = {0};
        float hi_p = 0.0f;
        int32_t hrc = tinylid_detect(lid, hi_pcm, hi_n, "en,hi", hi_det, sizeof hi_det, &hi_p);
        printf("[e2e] tinylid(hi clip) -> rc=%d lang=%s p=%.3f\n", hrc, hi_det, hi_p);

        tinyasr_models *hi_m = tinyasr_load_file(hi_tzf, vad_path, err, sizeof err);
        if (!hi_m) { fprintf(stderr, "tinyasr_load_file(hi) failed: %s\n", err); return 1; }
        tinyasr_set_para_file(hi_m, para_path, err, sizeof err);
        tinyasr_file *hf = tinyasr_file_new(hi_m, "hi", 4, err, sizeof err);
        if (!hf) { fprintf(stderr, "tinyasr_file_new(hi) failed: %s\n", err); return 1; }
        tinyasr_file_push(hf, hi_pcm, hi_n);
        tinyasr_file_finish(hf);
        char hi_out[4096] = {0};
        while ((chunk = tinyasr_file_next(hf)) != NULL) {
            strncat(hi_out, chunk, sizeof hi_out - strlen(hi_out) - 1);
        }
        tinyasr_file_free(hf);
        tinyasr_free(hi_m);
        free(hi_pcm);
        printf("[e2e] file(hi) -> %s\n", hi_out);
        if (strlen(hi_out) < 5) {
            fprintf(stderr, "FAIL: Hindi file transcript was empty\n");
            return 1;
        }
    }

    tinylid_free(lid);
    printf("[e2e] ALL TINYASR + TINYLID TESTS PASSED\n");
    return 0;
}
