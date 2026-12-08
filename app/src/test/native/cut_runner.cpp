#include "frame_accurate_cut.h"
#include <fcntl.h>
#include <unistd.h>
#include <cstdio>
#include <cstdlib>
#include <exception>
#include <cstring>
int main(int argc, char** argv) {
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
        const bool fullVideo = std::strcmp(argv[3], "--full") == 0;
        auto r = cutFrameAccurately(fd, argv[2], atof(argv[3]), atof(argv[4]), crop, fullVideo, filters);
        printf("%lld %lld %d %d\n", (long long)r.startPts, (long long)r.endPts, r.timeBaseNum, r.timeBaseDen);
        close(fd);
        return 0;
    } catch (const std::exception& e) { fprintf(stderr, "%s\n", e.what()); close(fd); return 1; }
}
