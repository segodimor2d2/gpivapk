#include <jni.h>
#include <android/log.h>
#include "keyframe_copy_cut.h"
#include "mpv_context.h"
#include <exception>

extern "C"
JNIEXPORT jlongArray JNICALL
Java_com_rec_gpiv_player_MpvNative_nativeTestCopyCutFrames(
    JNIEnv* env, jobject, jint fd, jlong frameA, jlong frameB,
    jdouble positionA, jdouble positionB
) {
    try {
        const auto result = copyCutAtKeyframes(fd, "/data/data/com.rec.gpiv/cache/frameA.mov",
            positionA, positionB);
        __android_log_print(ANDROID_LOG_INFO, "GPIV_NATIVE",
            "FFmpeg COPY: markers=%.6f..%.6f resolved PTS=%lld..%lld time_base=%d/%d",
            positionA, positionB, static_cast<long long>(result.startPts),
            static_cast<long long>(result.endPts), result.timeBaseNum, result.timeBaseDen);
        jlongArray array = env->NewLongArray(6);
        if (array) {
            jlong values[] = {frameA, result.startPts, frameB, result.endPts,
                result.timeBaseNum, result.timeBaseDen};
            env->SetLongArrayRegion(array, 0, 6, values);
        }
        return array;
    } catch (const std::exception& error) {
        __android_log_print(ANDROID_LOG_ERROR, "GPIV_NATIVE", "FFmpeg COPY: %s", error.what());
        return nullptr;
    }
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_rec_gpiv_player_MpvNative_copyRotatedVideo(
    JNIEnv* env, jobject, jint fd, jstring outputPath, jint degrees
) {
    const char* path = env->GetStringUTFChars(outputPath, nullptr);
    if (!path) return JNI_FALSE;
    jboolean result = JNI_FALSE;
    try {
        copyRotatedVideo(fd, path, degrees);
        result = JNI_TRUE;
    } catch (const std::exception& error) {
        __android_log_print(ANDROID_LOG_ERROR, "GPIV_NATIVE", "FFmpeg ROT: %s", error.what());
    }
    env->ReleaseStringUTFChars(outputPath, path);
    return result;
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_rec_gpiv_player_MpvNative_joinVideos(
    JNIEnv* env, jobject, jint firstFd, jint secondFd, jstring outputPath
) {
    const char* path = env->GetStringUTFChars(outputPath, nullptr);
    if (!path) return nullptr;
    jstring errorMessage = nullptr;
    try {
        joinVideos(firstFd, secondFd, path);
    } catch (const std::exception& error) {
        __android_log_print(ANDROID_LOG_ERROR, "GPIV_NATIVE", "FFmpeg JOIN: %s", error.what());
        errorMessage = env->NewStringUTF(error.what());
    }
    env->ReleaseStringUTFChars(outputPath, path);
    return errorMessage;
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_rec_gpiv_player_MpvNative_nativeHasCurrentVideoTrack(
    JNIEnv*, jobject, jlong handle
) {
    const auto* context = reinterpret_cast<MpvContext*>(handle);
    if (!context || !context->mpv) return JNI_FALSE;
    int image = 0;
    const int status = mpv_get_property(
        context->mpv, "current-tracks/video/image", MPV_FORMAT_FLAG, &image
    );
    return status >= 0 && !image ? JNI_TRUE : JNI_FALSE;
}
