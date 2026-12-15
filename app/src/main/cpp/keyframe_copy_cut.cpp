#include "keyframe_copy_cut.h"
extern "C" {
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/display.h>
}
#include <algorithm>
#include <cerrno>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <vector>
#include <stdexcept>
#include <unistd.h>

namespace {
void check(int code, const char* operation) {
    if (code >= 0) return;
    char message[AV_ERROR_MAX_STRING_SIZE];
    av_strerror(code, message, sizeof(message));
    throw std::runtime_error(std::string(operation) + ": " + message);
}
struct Session {
    int fd = -1;
    AVIOContext* io = nullptr;
    AVFormatContext* input = nullptr;
    AVFormatContext* output = nullptr;
    AVPacket* packet = av_packet_alloc();
    std::string path;
    bool complete = false;
    ~Session() {
        av_packet_free(&packet);
        if (output) {
            if (output->pb) avio_closep(&output->pb);
            avformat_free_context(output);
        }
        avformat_close_input(&input);
        if (io) { av_freep(&io->buffer); avio_context_free(&io); }
        if (fd >= 0) close(fd);
        if (!complete && !path.empty()) std::remove(path.c_str());
    }
    void open(int source) {
        if (!packet) throw std::bad_alloc();
        fd = dup(source);
        if (fd < 0) check(AVERROR(errno), "dup");
        if (lseek(fd, 0, SEEK_SET) < 0) check(AVERROR(errno), "seek input");
        auto* buffer = static_cast<unsigned char*>(av_malloc(32768));
        if (!buffer) throw std::bad_alloc();
        io = avio_alloc_context(buffer, 32768, 0, &fd,
            [](void* opaque, uint8_t* data, int size) -> int {
                ssize_t count;
                do { count = read(*static_cast<int*>(opaque), data, size); }
                while (count < 0 && errno == EINTR);
                return count > 0 ? static_cast<int>(count) : count == 0 ? AVERROR_EOF : AVERROR(errno);
            }, nullptr,
            [](void* opaque, int64_t offset, int whence) -> int64_t {
                int sourceFd = *static_cast<int*>(opaque);
                if (whence & AVSEEK_SIZE) {
                    off_t current = lseek(sourceFd, 0, SEEK_CUR);
                    off_t end = lseek(sourceFd, 0, SEEK_END);
                    if (current < 0 || end < 0 || lseek(sourceFd, current, SEEK_SET) < 0)
                        return AVERROR(errno);
                    return end;
                }
                off_t result = lseek(sourceFd, offset, whence & ~AVSEEK_FORCE);
                return result < 0 ? AVERROR(errno) : result;
            });
        if (!io) { av_free(buffer); throw std::bad_alloc(); }
        input = avformat_alloc_context();
        if (!input) throw std::bad_alloc();
        input->pb = io;
        input->flags |= AVFMT_FLAG_CUSTOM_IO;
        check(avformat_open_input(&input, nullptr, nullptr, nullptr), "open input");
        check(avformat_find_stream_info(input, nullptr), "stream info");
    }
};
}

AccurateCutResult copyCutAtKeyframes(int fd, const std::string& outputPath,
                                    double positionA, double positionB) {
    if (fd < 0 || !std::isfinite(positionA) || !std::isfinite(positionB) ||
        positionA < 0 || positionB < positionA) throw std::runtime_error("Invalid cut markers");
    Session s;
    s.open(fd);
    int videoIndex = -1, audioIndex = -1;
    for (unsigned i = 0; i < s.input->nb_streams; ++i) {
        auto type = s.input->streams[i]->codecpar->codec_type;
        if (type == AVMEDIA_TYPE_VIDEO && videoIndex < 0) videoIndex = i;
        if (type == AVMEDIA_TYPE_AUDIO && audioIndex < 0) audioIndex = i;
    }
    if (videoIndex < 0) throw std::runtime_error("Video stream missing");
    auto* video = s.input->streams[videoIndex];
    const auto tb = video->time_base;
    const int64_t origin = s.input->start_time != AV_NOPTS_VALUE
        ? av_rescale_q(s.input->start_time, AV_TIME_BASE_Q, tb)
        : video->start_time != AV_NOPTS_VALUE ? video->start_time : 0;
    const int64_t targetA = origin + av_rescale_q(std::llround(positionA * AV_TIME_BASE), AV_TIME_BASE_Q, tb);
    const int64_t targetB = origin + av_rescale_q(std::llround(positionB * AV_TIME_BASE), AV_TIME_BASE_Q, tb);
    int64_t start = AV_NOPTS_VALUE, end = AV_NOPTS_VALUE, endExclusive = AV_NOPTS_VALUE;
    int64_t last = AV_NOPTS_VALUE, lastDuration = 0;
    int status;
    // Scan from the beginning: demuxer seek indexes can select an older GOP,
    // and estimated frame numbers / average FPS do not identify VFR markers.
    while ((status = av_read_frame(s.input, s.packet)) >= 0) {
        auto* p = s.packet;
        if (p->stream_index == videoIndex && p->pts != AV_NOPTS_VALUE) {
            if (last == AV_NOPTS_VALUE || p->pts > last) { last = p->pts; lastDuration = p->duration; }
            if (p->flags & AV_PKT_FLAG_KEY) {
                if (p->pts <= targetA && (start == AV_NOPTS_VALUE || p->pts > start)) start = p->pts;
                if (p->pts >= targetB && (end == AV_NOPTS_VALUE || p->pts < end)) {
                    end = p->pts;
                    endExclusive = end + p->duration;
                }
            }
        }
        av_packet_unref(p);
    }
    if (status != AVERROR_EOF) check(status, "scan boundaries");
    if (start == AV_NOPTS_VALUE || last == AV_NOPTS_VALUE || targetA > last)
        throw std::runtime_error("No keyframe at or before A");
    if (end == AV_NOPTS_VALUE) { end = last; endExclusive = last + lastDuration; }
    if (endExclusive <= end) {
        const auto rate = av_guess_frame_rate(s.input, video, nullptr);
        if (rate.num <= 0 || rate.den <= 0) throw std::runtime_error("Frame duration unavailable");
        endExclusive = end + av_rescale_q(1, av_inv_q(rate), tb);
    }
    check(av_seek_frame(s.input, videoIndex, start, AVSEEK_FLAG_BACKWARD), "seek start keyframe");
    s.path = outputPath;
    check(avformat_alloc_output_context2(&s.output, nullptr, "mov", outputPath.c_str()), "create MOV");
    auto addStream = [&](int index) {
        auto* out = avformat_new_stream(s.output, nullptr);
        if (!out) throw std::bad_alloc();
        check(avcodec_parameters_copy(out->codecpar, s.input->streams[index]->codecpar), "copy codec parameters");
        out->codecpar->codec_tag = 0;
        out->time_base = s.input->streams[index]->time_base;
        check(av_dict_copy(&out->metadata, s.input->streams[index]->metadata, 0), "copy metadata");
        return out;
    };
    auto* outputVideo = addStream(videoIndex);
    auto* outputAudio = audioIndex >= 0 ? addStream(audioIndex) : nullptr;
    check(avio_open(&s.output->pb, outputPath.c_str(), AVIO_FLAG_WRITE), "open output");
    check(avformat_write_header(s.output, nullptr), "write header");
    int written = 0;
    bool started = false;
    // Keep reading past the end boundary: B-frames with smaller PTS can occur
    // after it in decode order. Do not stop at the first PTS greater than B.
    while ((status = av_read_frame(s.input, s.packet)) >= 0) {
        auto* p = s.packet;
        AVStream* out = nullptr;
        if (p->stream_index == videoIndex && p->pts != AV_NOPTS_VALUE && p->pts >= start && p->pts <= end) {
            if (!started) {
                if (p->pts != start || !(p->flags & AV_PKT_FLAG_KEY)) {
                    av_packet_unref(p);
                    continue;
                }
                started = true;
            }
            out = outputVideo;
            ++written;
        } else if (p->stream_index == audioIndex && outputAudio && p->pts != AV_NOPTS_VALUE && p->duration > 0) {
            auto audioTB = s.input->streams[audioIndex]->time_base;
            if (av_compare_ts(p->pts + p->duration, audioTB, start, tb) > 0 &&
                av_compare_ts(p->pts, audioTB, endExclusive, tb) < 0) out = outputAudio;
        }
        if (out) {
            const auto inputTB = s.input->streams[p->stream_index]->time_base;
            const int64_t offset = av_rescale_q(start, tb, inputTB);
            p->pts -= offset;
            if (p->dts != AV_NOPTS_VALUE) p->dts -= offset;
            // MOV can change stream time_base in write_header (e.g. 1/1000 to
            // 1/16000). Use the actual output base, for PTS, DTS AND duration.
            av_packet_rescale_ts(p, inputTB, out->time_base);
            p->stream_index = out->index;
            p->pos = -1;
            check(av_interleaved_write_frame(s.output, p), "write packet");
        }
        av_packet_unref(p);
    }
    if (status != AVERROR_EOF) check(status, "read packets");
    if (!written) throw std::runtime_error("Empty cut");
    check(av_write_trailer(s.output), "write trailer");
    s.complete = true;
    return {start, end, tb.num, tb.den};
}


void copyRotatedVideo(int fd, const std::string& outputPath, int degrees) {
    if (degrees != 90 && degrees != 180 && degrees != 270)
        throw std::runtime_error("Invalid rotation");

    Session s;
    s.open(fd);
    s.path = outputPath;
    check(avformat_alloc_output_context2(&s.output, nullptr, "mov", outputPath.c_str()), "create MOV");
    check(av_dict_copy(&s.output->metadata, s.input->metadata, 0), "copy metadata");
    std::vector<AVStream*> streams(s.input->nb_streams, nullptr);
    bool hasVideo = false;
    for (unsigned i = 0; i < s.input->nb_streams; ++i) {
        auto* in = s.input->streams[i];
        const auto type = in->codecpar->codec_type;
        const bool video = type == AVMEDIA_TYPE_VIDEO && !(in->disposition & AV_DISPOSITION_ATTACHED_PIC);
        const int supported = avformat_query_codec(s.output->oformat, in->codecpar->codec_id, FF_COMPLIANCE_NORMAL);
        if (!video && type != AVMEDIA_TYPE_AUDIO && supported <= 0) continue;

        auto* out = avformat_new_stream(s.output, nullptr);
        if (!out) throw std::bad_alloc();
        streams[i] = out;
        check(avcodec_parameters_copy(out->codecpar, in->codecpar), "copy codec parameters");
        out->codecpar->codec_tag = 0;
        out->time_base = in->time_base;
        out->disposition = in->disposition;
        out->avg_frame_rate = in->avg_frame_rate;
        out->sample_aspect_ratio = in->sample_aspect_ratio;
        check(av_dict_copy(&out->metadata, in->metadata, 0), "copy stream metadata");
        if (!video) continue;

        hasVideo = true;
        auto* par = out->codecpar;
        auto* sideData = av_packet_side_data_get(par->coded_side_data, par->nb_coded_side_data,
                                               AV_PKT_DATA_DISPLAYMATRIX);
        int32_t matrix[9];
        if (sideData && sideData->size == sizeof(matrix)) {
            std::memcpy(matrix, sideData->data, sizeof(matrix));
        } else {
            av_display_rotation_set(matrix, 0);
        }
        // Apply a clockwise quarter turn after the existing display transform.
        for (int turn = 0; turn < degrees / 90; ++turn) {
            for (int row = 0; row < 9; row += 3) {
                const int32_t x = matrix[row];
                matrix[row] = -matrix[row + 1];
                matrix[row + 1] = x;
            }
        }
        av_packet_side_data_remove(par->coded_side_data, &par->nb_coded_side_data, AV_PKT_DATA_DISPLAYMATRIX);
        auto* rotated = av_packet_side_data_new(&par->coded_side_data, &par->nb_coded_side_data,
                                               AV_PKT_DATA_DISPLAYMATRIX, sizeof(matrix), 0);
        if (!rotated) throw std::bad_alloc();
        std::memcpy(rotated->data, matrix, sizeof(matrix));
        av_dict_set(&out->metadata, "rotate", nullptr, 0);
    }
    if (!hasVideo) throw std::runtime_error("Video stream missing");

    check(avio_open(&s.output->pb, outputPath.c_str(), AVIO_FLAG_WRITE), "open output");
    check(avformat_write_header(s.output, nullptr), "write header");
    int status;
    bool wroteVideo = false;
    while ((status = av_read_frame(s.input, s.packet)) >= 0) {
        auto* packet = s.packet;
        auto* in = s.input->streams[packet->stream_index];
        if (auto* out = streams[packet->stream_index]) {
            wroteVideo |= out->codecpar->codec_type == AVMEDIA_TYPE_VIDEO &&
                          !(out->disposition & AV_DISPOSITION_ATTACHED_PIC);
            av_packet_rescale_ts(packet, in->time_base, out->time_base);
            packet->stream_index = out->index;
            packet->pos = -1;
            check(av_interleaved_write_frame(s.output, packet), "write packet");
        }
        av_packet_unref(packet);
    }
    if (status != AVERROR_EOF) check(status, "read packets");
    if (!wroteVideo) throw std::runtime_error("Empty video");
    check(av_write_trailer(s.output), "write trailer");
    check(avio_closep(&s.output->pb), "close output");
    s.complete = true;
}


namespace {
std::vector<unsigned> joinStreamIndices(const AVFormatContext* input) {
    std::vector<unsigned> indices;
    bool hasVideo = false;
    // Group by type so that different container track orders can still match.
    for (const auto type : {AVMEDIA_TYPE_VIDEO, AVMEDIA_TYPE_AUDIO}) {
        for (unsigned i = 0; i < input->nb_streams; ++i) {
            const auto* stream = input->streams[i];
            if (stream->codecpar->codec_type != type ||
                (stream->disposition & AV_DISPOSITION_ATTACHED_PIC)) continue;
            indices.push_back(i);
            hasVideo |= type == AVMEDIA_TYPE_VIDEO;
        }
    }
    if (!hasVideo) throw std::runtime_error("Selecione dois arquivos de vídeo.");
    return indices;
}

bool sameDisplayMatrix(const AVCodecParameters* first, const AVCodecParameters* second) {
    const auto* a = av_packet_side_data_get(first->coded_side_data, first->nb_coded_side_data,
                                           AV_PKT_DATA_DISPLAYMATRIX);
    const auto* b = av_packet_side_data_get(second->coded_side_data, second->nb_coded_side_data,
                                           AV_PKT_DATA_DISPLAYMATRIX);
    if (!a || !b) return a == b;
    return a->size == b->size && std::memcmp(a->data, b->data, a->size) == 0;
}

bool compatibleJoinStreams(const AVStream* first, const AVStream* second) {
    const auto* a = first->codecpar;
    const auto* b = second->codecpar;
    if (a->codec_type != b->codec_type || a->codec_id != b->codec_id ||
        a->extradata_size != b->extradata_size ||
        (a->extradata_size && std::memcmp(a->extradata, b->extradata, a->extradata_size) != 0)) {
        return false;
    }
    if (a->codec_type == AVMEDIA_TYPE_VIDEO) {
        return a->width == b->width && a->height == b->height &&
               av_cmp_q(first->sample_aspect_ratio, second->sample_aspect_ratio) == 0 &&
               sameDisplayMatrix(a, b);
    }
    return a->sample_rate == b->sample_rate &&
           av_channel_layout_compare(&a->ch_layout, &b->ch_layout) == 0;
}

// Shift all streams by the same amount and return the rendered end of this segment.
int64_t appendVideoSegment(Session& source, AVFormatContext* output,
                           const std::vector<unsigned>& indices, int64_t offset, bool second) {
    std::vector<AVStream*> tracks(source.input->nb_streams, nullptr);
    std::vector<bool> videoStarted(source.input->nb_streams, false);
    for (unsigned i = 0; i < indices.size(); ++i) tracks[indices[i]] = output->streams[i];
    auto origin = source.input->start_time;
    int64_t end = offset;
    bool wroteVideo = false;
    int status;
    while ((status = av_read_frame(source.input, source.packet)) >= 0) {
        auto* packet = source.packet;
        auto* out = tracks[packet->stream_index];
        if (out) {
            const auto* in = source.input->streams[packet->stream_index];
            const auto timeBase = in->time_base;
            if (packet->pts == AV_NOPTS_VALUE || packet->dts == AV_NOPTS_VALUE)
                throw std::runtime_error("Um dos vídeos não tem marcações de tempo válidas.");
            if (origin == AV_NOPTS_VALUE) origin = av_rescale_q(packet->pts, timeBase, AV_TIME_BASE_Q);
            const auto originInStream = av_rescale_q(origin, AV_TIME_BASE_Q, timeBase);
            const bool isVideo = in->codecpar->codec_type == AVMEDIA_TYPE_VIDEO;
            // The second stream's encoder priming belongs before its presentation origin.
            if (second && !isVideo && packet->pts < originInStream &&
                packet->duration <= originInStream - packet->pts) {
                av_packet_unref(packet);
                continue;
            }
            if (isVideo && !videoStarted[packet->stream_index]) {
                if (!(packet->flags & AV_PKT_FLAG_KEY))
                    throw std::runtime_error("Um dos vídeos não começa com um quadro-chave.");
                videoStarted[packet->stream_index] = true;
                wroteVideo = true;
            }
            const auto packetEnd = av_rescale_q_rnd(packet->pts - originInStream + packet->duration,
                timeBase, AV_TIME_BASE_Q, AV_ROUND_UP);
            end = std::max(end, offset + packetEnd);
            packet->pts -= originInStream;
            packet->dts -= originInStream;
            av_packet_rescale_ts(packet, timeBase, out->time_base);
            const auto shift = av_rescale_q_rnd(offset, AV_TIME_BASE_Q, out->time_base, AV_ROUND_UP);
            packet->pts += shift;
            packet->dts += shift;
            packet->stream_index = out->index;
            packet->pos = -1;
            check(av_interleaved_write_frame(output, packet), "write joined packet");
        }
        av_packet_unref(packet);
    }
    if (status != AVERROR_EOF) check(status, "read join packets");
    if (!wroteVideo || end <= offset) throw std::runtime_error("Um dos vídeos está vazio.");
    return end;
}
}

void joinVideos(int firstFd, int secondFd, const std::string& outputPath) {
    Session first, second;
    first.open(firstFd);
    second.open(secondFd);
    const auto firstIndices = joinStreamIndices(first.input);
    const auto secondIndices = joinStreamIndices(second.input);
    auto incompatible = [] {
        return std::runtime_error("Os vídeos precisam ter faixas, formatos e dimensões compatíveis.");
    };
    if (firstIndices.size() != secondIndices.size()) throw incompatible();
    for (unsigned i = 0; i < firstIndices.size(); ++i) {
        if (!compatibleJoinStreams(first.input->streams[firstIndices[i]],
                                   second.input->streams[secondIndices[i]])) throw incompatible();
    }

    first.path = outputPath;
    check(avformat_alloc_output_context2(&first.output, nullptr, "mov", outputPath.c_str()), "create MOV");
    for (auto index : firstIndices) {
        const auto* in = first.input->streams[index];
        auto* out = avformat_new_stream(first.output, nullptr);
        if (!out) throw std::bad_alloc();
        check(avcodec_parameters_copy(out->codecpar, in->codecpar), "copy join stream parameters");
        out->codecpar->codec_tag = 0;
        out->time_base = in->time_base;
        out->sample_aspect_ratio = in->sample_aspect_ratio;
        out->disposition = in->disposition;
        check(av_dict_copy(&out->metadata, in->metadata, 0), "copy join stream metadata");
    }

    check(avio_open(&first.output->pb, outputPath.c_str(), AVIO_FLAG_WRITE), "open joined MOV");
    check(avformat_write_header(first.output, nullptr), "write join header");
    const auto end = appendVideoSegment(first, first.output, firstIndices, 0, false);
    appendVideoSegment(second, first.output, secondIndices, end, true);
    check(av_write_trailer(first.output), "write join trailer");
    check(avio_closep(&first.output->pb), "close joined MOV");
    first.complete = true;
}
