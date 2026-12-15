#include <jni.h>
#include <android/log.h>

#include "mpv_context_mpv.h"

#include <string>

#define LOG_TAG "GPIV_NATIVE"

#define LOGI(...) \
    __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

extern "C"
JNIEXPORT void JNICALL
Java_com_rec_gpiv_player_MpvNative_nativeSetPlaybackSpeed(
    JNIEnv*, jobject, jlong handle, jdouble speed
) {
    auto* context = reinterpret_cast<MpvContext*>(handle);
    if (!context || !context->mpv) return;

    const int status = mpv_set_property(context->mpv, "speed", MPV_FORMAT_DOUBLE, &speed);
    LOGI("JNI: playback speed %.2f -> %d (%s)", speed, status, mpv_error_string(status));
}

extern "C"
JNIEXPORT void JNICALL
Java_com_rec_gpiv_player_MpvNative_nativeSetVolume(
    JNIEnv* env,
    jobject thiz,
    jlong handle,
    jdouble value
)
{
    MpvContext* context =
        reinterpret_cast<MpvContext*>(handle);

    if (!context || !context->mpv) {

        LOGI(
            "JNI: nativeSetVolume() -> contexto inválido"
        );

        return;
    }

    constexpr double normalVolume = 100.0;
    constexpr const char* boostLabel = "@gpiv-volume";
    const bool boost = value > normalVolume;

    if (boost) {
        // Replace the labelled filter so each step applies the requested gain once.
        const std::string filter = std::string(boostLabel) + ":lavfi=[volume=" +
            std::to_string(value / normalVolume) + "]";
        const char* command[] = {"af", "add", filter.c_str(), nullptr};
        const int status = mpv_command(context->mpv, command);
        if (status < 0) {
            LOGI("JNI: volume boost %.1f failed: %s", value, mpv_error_string(status));
            return;
        }
        context->volumeBoostActive = true;
    } else if (context->volumeBoostActive) {
        const char* command[] = {"af", "remove", boostLabel, nullptr};
        const int status = mpv_command(context->mpv, command);
        if (status < 0) {
            LOGI("JNI: volume boost removal failed: %s", mpv_error_string(status));
            return;
        }
        context->volumeBoostActive = false;
    }

    double volume = boost ? normalVolume : value;
    const int status = mpv_set_property(context->mpv, "volume", MPV_FORMAT_DOUBLE, &volume);
    LOGI("JNI: set volume %.1f -> %d (%s)", value, status, mpv_error_string(status));
}

extern "C"
JNIEXPORT void JNICALL
Java_com_rec_gpiv_player_MpvNative_nativeMute(
    JNIEnv* env,
    jobject thiz,
    jlong handle
)
{
    MpvContext* context =
        reinterpret_cast<MpvContext*>(handle);

    if (!context || !context->mpv) {
        LOGI(
            "JNI: nativeMute() -> contexto inválido"
        );
        return;
    }

    const char* command[] = {
        "cycle",
        "mute",
        nullptr
    };

    int status =
        mpv_command(
            context->mpv,
            command
        );

    LOGI(
        "JNI: mute -> %d",
        status
    );
}

extern "C"
JNIEXPORT void JNICALL
Java_com_rec_gpiv_player_MpvNative_nativeFrameForward(
    JNIEnv* env,
    jobject thiz,
    jlong handle,
    jint frames
)
{
    MpvContext* context =
        reinterpret_cast<MpvContext*>(handle);

    if (!context || !context->mpv) {

        LOGI(
            "JNI: nativeFrameForward() -> contexto inválido"
        );

        return;
    }

    std::string frameCount = std::to_string(frames);

    const char* command[] = {
        "frame-step",
        frameCount.c_str(),
        nullptr
    };

    int status =
        mpv_command(
            context->mpv,
            command
        );

    LOGI(
        "JNI: mpv_command(frame-step %d) -> %d",
        frames,
        status
    );
}

extern "C"
JNIEXPORT void JNICALL
Java_com_rec_gpiv_player_MpvNative_nativeFrameBackward(
    JNIEnv* env,
    jobject thiz,
    jlong handle,
    jint frames
)
{
    MpvContext* context =
        reinterpret_cast<MpvContext*>(handle);

    if (!context || !context->mpv) {

        LOGI(
            "JNI: nativeFrameBackward() -> contexto inválido"
        );

        return;
    }

    if (frames > 0 && mpv_context_seek_last_frame_if_at_start(context->mpv)) {
        return;
    }

    std::string frameCount = std::to_string(-frames);

    const char* command[] = {
        "frame-step",
        frameCount.c_str(),
        nullptr
    };

    int status =
        mpv_command(
            context->mpv,
            command
        );

    LOGI(
        "JNI: mpv_command(frame-step %d) -> %d",
        -frames,
        status
    );
}

extern "C"
JNIEXPORT void JNICALL
Java_com_rec_gpiv_player_MpvNative_nativeScreenshot(
    JNIEnv* env,
    jobject thiz,
    jlong handle
)
{
    MpvContext* context =
        reinterpret_cast<MpvContext*>(handle);

    if (!context || !context->mpv) {
        LOGI(
            "JNI: nativeScreenshot() -> contexto inválido"
        );
        return;
    }

    LOGI(
        "JNI: screenshot(%p)",
        static_cast<void*>(context)
    );

    context->screenshotRequested = true;

    LOGI(
        "JNI: screenshot solicitado"
    );
}

extern "C"
JNIEXPORT void JNICALL
Java_com_rec_gpiv_player_MpvNative_nativeScreenshotMpv(
    JNIEnv* env,
    jobject thiz,
    jlong handle
)
{
    MpvContext* context =
        reinterpret_cast<MpvContext*>(handle);

    if (!context || !context->mpv) {
        LOGI("JNI: nativeScreenshotMpv() -> contexto inválido");
        return;
    }

    LOGI(
        "JNI: screenshot MPV(%p)",
        static_cast<void*>(context)
    );

    const char* command[] = {
        "screenshot",
        nullptr
    };

    int status =
        mpv_command(
            context->mpv,
            command
        );

    LOGI(
        "JNI: mpv_command(screenshot) -> %d",
        status
    );
}
