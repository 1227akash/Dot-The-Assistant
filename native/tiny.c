#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "tinyasr.h"

#define JNI(name) Java_com_akash_dot_TinySpeech_##name
typedef struct {
    tinyasr_models *model;
    tinyasr_session *session;
    const char *language;
} Stream;

JNIEXPORT void JNICALL JNI(release)(JNIEnv *env, jobject obj, jlong handle) {
    Stream *s = (Stream *)(intptr_t)handle;
    if (!s) return;
    tinyasr_session_free(s->session);
    tinyasr_free(s->model);
    free(s);
}

JNIEXPORT jboolean JNICALL JNI(reset)(JNIEnv *env, jobject obj, jlong handle) {
    Stream *s = (Stream *)(intptr_t)handle;
    tinyasr_session_free(s->session);
    s->session = tinyasr_session_new(s->model, s->language, NULL, 0, 0, NULL, 0);
    return s->session != NULL;
}

JNIEXPORT jlong JNICALL JNI(create)(JNIEnv *env, jobject obj, jbyteArray model, jbyteArray vad, jboolean hindi) {
    Stream *s = calloc(1, sizeof(Stream));
    if (!s) return 0;
    s->language = hindi ? "hi" : "en";
    jbyte *m = (*env)->GetByteArrayElements(env, model, NULL);
    if (m) {
        jbyte *v = (*env)->GetByteArrayElements(env, vad, NULL);
        if (v) {
            s->model = tinyasr_load((uint8_t *)m, (*env)->GetArrayLength(env, model),
                                    (uint8_t *)v, (*env)->GetArrayLength(env, vad), NULL, 0);
            (*env)->ReleaseByteArrayElements(env, vad, v, JNI_ABORT);
        }
        (*env)->ReleaseByteArrayElements(env, model, m, JNI_ABORT);
    }
    jlong handle = (jlong)(intptr_t)s;
    if (!s->model || !JNI(reset)(env, obj, handle)) {
        JNI(release)(env, obj, handle);
        return 0;
    }
    return handle;
}

// Use bytes for standard UTF-8 (JNI NewStringUTF takes modified UTF-8).
JNIEXPORT jbyteArray JNICALL JNI(push)(JNIEnv *env, jobject obj, jlong handle, jshortArray input, jint n) {
    Stream *s = (Stream *)(intptr_t)handle;
    if (n <= 0 || n > 480 || n > (*env)->GetArrayLength(env, input)) return NULL;
    jshort samples[480];
    float pcm[480];
    (*env)->GetShortArrayRegion(env, input, 0, n, samples);
    for (int i = 0; i < n; i++) pcm[i] = samples[i] / 32768.0f;
    const char *json = tinyasr_session_push(s->session, pcm, n);
    if (!json) return NULL;
    jsize len = (jsize)strlen(json);
    jbyteArray out = (*env)->NewByteArray(env, len);
    if (out) (*env)->SetByteArrayRegion(env, out, 0, len, (const jbyte *)json);
    return out;
}
