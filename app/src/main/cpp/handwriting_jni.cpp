#include <jni.h>
#include <memory>
#include <string>
#include <vector>
#include <utility>
#include "metasequoia/handwriting.h"

using metasequoia::handwriting::Point;
using metasequoia::handwriting::Recognizer;
using metasequoia::handwriting::Stroke;

extern "C" JNIEXPORT jlong JNICALL
Java_com_ztesfyfi_ime_HandwritingRecognizer_nativeCreate(JNIEnv *env, jclass, jstring model_path) {
    if (model_path == nullptr) return 0;
    const char *path = env->GetStringUTFChars(model_path, nullptr);
    if (path == nullptr) return 0;
    try {
        auto *recognizer = new Recognizer(path);
        env->ReleaseStringUTFChars(model_path, path);
        return reinterpret_cast<jlong>(recognizer);
    } catch (...) {
        env->ReleaseStringUTFChars(model_path, path);
        return 0;
    }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_ztesfyfi_ime_HandwritingRecognizer_nativeRecognize(
        JNIEnv *env, jclass, jlong handle, jobjectArray raw_strokes, jfloat width, jfloat height) {
    jclass string_class = env->FindClass("java/lang/String");
    if (string_class == nullptr) return nullptr;
    jobjectArray output = env->NewObjectArray(0, string_class, nullptr);
    if (handle == 0 || raw_strokes == nullptr) return output;
    auto *recognizer = reinterpret_cast<Recognizer *>(handle);
    std::vector<Stroke> strokes;
    const jsize count = env->GetArrayLength(raw_strokes);
    strokes.reserve(static_cast<size_t>(count));
    for (jsize i = 0; i < count; ++i) {
        auto values = static_cast<jfloatArray>(env->GetObjectArrayElement(raw_strokes, i));
        if (values == nullptr) continue;
        const jsize length = env->GetArrayLength(values);
        std::vector<jfloat> coordinates(static_cast<size_t>(length));
        env->GetFloatArrayRegion(values, 0, length, coordinates.data());
        env->DeleteLocalRef(values);
        Stroke stroke;
        for (jsize p = 0; p + 1 < length; p += 2) {
            stroke.push_back(Point{coordinates[static_cast<size_t>(p)], coordinates[static_cast<size_t>(p + 1)]});
        }
        strokes.push_back(std::move(stroke));
    }
    try {
        const auto candidates = recognizer->recognize(strokes, width, height);
        output = env->NewObjectArray(static_cast<jsize>(candidates.size()), string_class, nullptr);
        for (size_t i = 0; i < candidates.size(); ++i) {
            jstring value = env->NewStringUTF(candidates[i].c_str());
            env->SetObjectArrayElement(output, static_cast<jsize>(i), value);
            env->DeleteLocalRef(value);
        }
    } catch (...) {
        // Invalid ink is treated as an empty candidate list at the Java boundary.
    }
    return output;
}

extern "C" JNIEXPORT void JNICALL
Java_com_ztesfyfi_ime_HandwritingRecognizer_nativeDestroy(JNIEnv *, jclass, jlong handle) {
    delete reinterpret_cast<Recognizer *>(handle);
}
