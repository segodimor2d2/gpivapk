#include <jni.h>
#include <android/log.h>
#include "frame_accurate_cut.h"
#include <exception>
#include "mpv_context.h"
#include <algorithm>
#include <cmath>
#include <cstring>
#include <stdexcept>
#include <string>
#include <utility>

namespace {
const mpv_node* getEntry(const mpv_node& node, const char* key) {
    if (node.format != MPV_FORMAT_NODE_MAP) return nullptr;
    for (int i = 0; i < node.u.list->num; ++i) {
        if (std::strcmp(node.u.list->keys[i], key) == 0) return &node.u.list->values[i];
    }
    return nullptr;
}

struct ScopedMpvNode {
    mpv_node node{};
    ~ScopedMpvNode() { mpv_free_node_contents(&node); }
};

struct ScopedFilterString {
    JNIEnv* env;
    jstring value;
    const char* text;
    ~ScopedFilterString() { if (text) env->ReleaseStringUTFChars(value, text); }
};
}

extern "C"
JNIEXPORT jobject JNICALL
Java_com_rec_gpiv_player_MpvNative_nativeGetCutVideoSettings(
    JNIEnv* env, jobject, jlong handle, jdoubleArray selection
) {
    try {
        auto* context = reinterpret_cast<MpvContext*>(handle);
        ScopedMpvNode filters;
        if (!context || !context->mpv ||
            mpv_get_property(context->mpv, "vf", MPV_FORMAT_NODE, &filters.node) < 0 ||
            filters.node.format != MPV_FORMAT_NODE_ARRAY)
            throw std::runtime_error("Video filter list unavailable");

        std::string chain;
        for (int i = 0; i < filters.node.u.list->num; ++i) {
            const auto& filter = filters.node.u.list->values[i];
            const auto* enabled = getEntry(filter, "enabled");
            if (enabled && enabled->format == MPV_FORMAT_FLAG && !enabled->u.flag) continue;

            const auto* name = getEntry(filter, "name");
            const auto* parameters = getEntry(filter, "params");
            const auto* graph = parameters ? getEntry(*parameters, "graph") : nullptr;
            if (!name || name->format != MPV_FORMAT_STRING || std::strcmp(name->u.string, "lavfi") != 0 ||
                !graph || graph->format != MPV_FORMAT_STRING || !graph->u.string[0])
                throw std::runtime_error("Unsupported video filter in cut");

            if (!chain.empty()) chain += ',';
            chain += graph->u.string;
        }
        auto property = [&](const char* name) {
            double value = 0;
            if (mpv_get_property(context->mpv, name, MPV_FORMAT_DOUBLE, &value) < 0 || !std::isfinite(value))
                throw std::runtime_error(std::string("Video property unavailable: ") + name);
            return value;
        };
        CutView view;
        view.brightness = property("brightness");
        view.contrast = property("contrast");
        view.gamma = property("gamma");
        view.saturation = property("saturation");
        view.zoom = property("video-zoom");
        const bool rotationBaked = selection || view.zoom != 0 || property("video-rotate") != 0;
        if (rotationBaked) {
            view.width = static_cast<int>(property("video-params/w"));
            view.height = static_cast<int>(property("video-params/h"));
            if (view.width <= 0 || view.height <= 0) throw std::runtime_error("Invalid video size");
            // The renderer may already have baked an angle into video-out-params.
            view.rotation = static_cast<int>(property("video-params/rotate"));
            view.rotation = (view.rotation % 360 + 360) % 360;
        }
        if (selection) {
            if (env->GetArrayLength(selection) != 4) throw std::runtime_error("Invalid crop selection");
            double rect[4];
            env->GetDoubleArrayRegion(selection, 0, 4, rect);
            const double w = property("osd-dimensions/w"), h = property("osd-dimensions/h");
            const double ml = property("osd-dimensions/ml"), mt = property("osd-dimensions/mt");
            const double vw = w - ml - property("osd-dimensions/mr");
            const double vh = h - mt - property("osd-dimensions/mb");
            if (w <= 0 || h <= 0 || vw <= 0 || vh <= 0) throw std::runtime_error("Invalid video geometry");
            view.selection = {
                std::clamp((rect[0] * w - ml) / vw, 0.0, 1.0),
                std::clamp((rect[1] * h - mt) / vh, 0.0, 1.0),
                std::clamp((rect[2] * w - ml) / vw, 0.0, 1.0),
                std::clamp((rect[3] * h - mt) / vh, 0.0, 1.0)
            };
            if (view.selection.left >= view.selection.right || view.selection.top >= view.selection.bottom)
                throw std::runtime_error("Selection outside video");
            view.hasSelection = true;
        } else if (view.zoom > 0) {
            view.panX = property("video-pan-x");
            view.panY = property("video-pan-y");
        }
        chain = buildCutViewFilters(std::move(chain), view);
        jclass settings = env->FindClass("com/rec/gpiv/player/CutVideoSettings");
        if (!settings) return nullptr;
        jmethodID constructor = env->GetMethodID(settings, "<init>", "(Ljava/lang/String;Z)V");
        if (!constructor) return nullptr;
        jstring graph = env->NewStringUTF(chain.c_str());
        if (!graph) return nullptr;
        return env->NewObject(settings, constructor, graph, static_cast<jboolean>(rotationBaked));
    } catch (const std::exception& error) {
        __android_log_print(ANDROID_LOG_ERROR, "GPIV_NATIVE", "Cut filter snapshot: %s", error.what());
        return nullptr;
    }
}

extern "C"
JNIEXPORT jlongArray JNICALL
Java_com_rec_gpiv_player_MpvNative_nativeTestCutFrames(
    JNIEnv* env, jobject thiz, jint fd, jlong frameA, jlong frameB,
    jdouble positionA, jdouble positionB, jboolean fullVideo, jstring videoFilters, jboolean rotationBaked
) {
    try {
        ScopedFilterString filters{env, videoFilters, env->GetStringUTFChars(videoFilters, nullptr)};
        if (!filters.text) return nullptr;
        const auto result = cutFrameAccurately(fd, "/data/data/com.rec.gpiv/cache/frameA.mov",
            positionA, positionB, {}, fullVideo, filters.text, rotationBaked);
        jlongArray array = env->NewLongArray(6);
        if (array) {
            jlong values[] = {frameA, result.startPts, frameB, result.endPts,
                result.timeBaseNum, result.timeBaseDen};
            env->SetLongArrayRegion(array, 0, 6, values);
        }
        return array;
    } catch (const std::exception& error) {
        __android_log_print(ANDROID_LOG_ERROR, "GPIV_NATIVE", "Frame accurate cut: %s", error.what());
        return nullptr;
    }
}
