#include "frame_accurate_cut.h"
#include <fcntl.h>
#include <unistd.h>
#include <cstdio>
#include <cstdlib>
#include <exception>
#include <cstring>
int main(int argc, char** argv) {
    CutView view;
    bool applyView = false;
    if (argc >= 7 && std::strcmp(argv[argc - 2], "--view") == 0) {
        if (std::sscanf(argv[argc - 1], "%d,%d,%d,%lf,%lf,%lf,%lf,%lf",
                &view.width, &view.height, &view.rotation, &view.zoom,
                &view.brightness, &view.contrast, &view.gamma, &view.saturation) != 8) return 2;
        applyView = true;
        argc -= 2;
    }
    const char* filters = "";
    if (argc >= 7 && std::strcmp(argv[argc - 2], "--filters") == 0) {
        filters = argv[argc - 1];
        argc -= 2;
    }
    if (argc != 5 && argc != 9) return 2;
    int fd = open(argv[1], O_RDONLY);
    try {
        VideoCrop crop;
        if (argc == 9) crop = {atof(argv[5]), atof(argv[6]), atof(argv[7]), atof(argv[8])};
        if (applyView && argc == 9) {
            view.hasSelection = true;
            view.selection = crop;
            crop = {};
        }
        const bool fullVideo = std::strcmp(argv[3], "--full") == 0;
        const auto chain = applyView ? buildCutViewFilters(filters, view) : std::string(filters);
        auto r = cutFrameAccurately(fd, argv[2], atof(argv[3]), atof(argv[4]), crop, fullVideo, chain,
            applyView && view.rotation != 0);
        printf("%lld %lld %d %d\n", (long long)r.startPts, (long long)r.endPts, r.timeBaseNum, r.timeBaseDen);
        close(fd);
        return 0;
    } catch (const std::exception& e) { fprintf(stderr, "%s\n", e.what()); close(fd); return 1; }
}
