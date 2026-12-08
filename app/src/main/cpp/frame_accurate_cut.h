#pragma once

#include <cstdint>
#include <string>

struct AccurateCutResult {
    int64_t startPts;
    int64_t endPts;
    int timeBaseNum;
    int timeBaseDen;
};

struct VideoCrop {
    double left = 0, top = 0, right = 1, bottom = 1;
};

struct CutView {
    int width = 0, height = 0, rotation = 0;
    double brightness = 0, contrast = 0, gamma = 0, saturation = 0;
    double zoom = 0, panX = 0, panY = 0;
    bool hasSelection = false;
    VideoCrop selection;
};

std::string buildCutViewFilters(std::string chain, const CutView& view);

// A e B são tempos de apresentação em segundos; ambos os frames são incluídos.
// Lança std::runtime_error e remove a saída incompleta em caso de falha.
AccurateCutResult cutFrameAccurately(int fd, const std::string& outputPath,
                                   double positionA, double positionB, const VideoCrop& crop = {},
                                   bool fullVideo = false, const std::string& filters = {},
                                   bool rotationBaked = false);
