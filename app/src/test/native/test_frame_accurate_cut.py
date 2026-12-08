"""Integration test of the production cut routine with host FFmpeg development libraries.
Run: python3 app/src/test/native/test_frame_accurate_cut.py
Requires c++, pkg-config, ffmpeg, ffprobe, libavcodec/format/filter/util and libswscale.
"""
import json
import shlex
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[4]
CPP = ROOT / 'app/src/main/cpp'


def run(*args):
    result = subprocess.run([str(a) for a in args], capture_output=True)
    if result.returncode:
        raise AssertionError(result.stderr.decode())
    return result.stdout


def probe(path):
    return json.loads(run('ffprobe', '-v', 'error', '-select_streams', 'v:0',
                          '-show_frames', '-show_format', '-show_streams', '-of', 'json', path))


def pixels(path):
    raw = run('ffmpeg', '-v', 'error', '-i', path, '-map', '0:v:0',
              '-fps_mode', 'passthrough', '-pix_fmt', 'rgb24', '-f', 'rawvideo', '-')
    size = 160 * 96 * 3
    return [raw[i:i+size] for i in range(0, len(raw), size)]


def check_cut(runner, source, target, a, b, audio):
    info = probe(source)
    frames = info['frames']
    origin = float(info['format']['start_time'])
    times = [float(f['best_effort_timestamp_time']) for f in frames]
    run(runner, source, target, times[a] - origin, times[b] - origin)
    cut = probe(target)
    actual = [float(f['best_effort_timestamp_time']) for f in cut['frames']]
    expected = [t - times[a] for t in times[a:b+1]]
    assert len(actual) == len(expected), (len(actual), len(expected))
    assert all(abs(x-y) < 0.00002 for x, y in zip(actual, expected)), (actual, expected)
    # Verifica o conteúdo dos frames de borda, além da contagem e dos timestamps.
    original, output = pixels(source), pixels(target)
    for output_index, source_index in [(0, a), (-1, b)]:
        candidates = range(max(0, source_index-3), min(len(original), source_index+4))
        def error(index):
            return sum(abs(x-y) for x, y in zip(output[output_index], original[index]))
        best = min(candidates, key=error)
        assert best == source_index, ('wrong boundary frame', best, source_index)
    streams = json.loads(run('ffprobe', '-v', 'error', '-show_streams', '-of', 'json', target))['streams']
    audio_streams = [s for s in streams if s['codec_type'] == 'audio']
    assert bool(audio_streams) == audio
    if audio:
        assert abs(float(audio_streams[0]['start_time'])) < 0.022
        assert abs(float(audio_streams[0]['duration']) - float(cut['streams'][0]['duration'])) < 0.044
    print(f'PASS {source.name}: frames {a}..{b}, {len(actual)} frames, audio={audio}')


def main():
    with tempfile.TemporaryDirectory(prefix='gpiv-cut-') as directory:
        tmp = Path(directory)
        flags = shlex.split(run('pkg-config', '--cflags', '--libs', 'libavcodec',
                                'libavformat', 'libavfilter', 'libavutil', 'libswscale').decode())
        runner = tmp / 'cut'
        run('c++', '-std=c++17', '-O2', '-I'+str(CPP),
            Path(__file__).with_name('cut_runner.cpp'), CPP/'frame_accurate_cut.cpp',
            '-o', runner, *flags)
        cfr = tmp/'cfr.mp4'
        run('ffmpeg', '-v', 'error', '-y', '-f', 'lavfi', '-i',
            'testsrc2=size=160x96:rate=30:duration=4', '-f', 'lavfi', '-i',
            'sine=frequency=440:sample_rate=48000:duration=4', '-c:v', 'libx264',
            '-g', '60', '-bf', '3', '-c:a', 'aac', cfr)
        check_cut(runner, cfr, tmp/'cfr.mov', 17, 43, True)
        check_cut(runner, cfr, tmp/'eof.mov', 103, 119, True)
        check_cut(runner, cfr, tmp/'start.mov', 0, 11, True)
        check_cut(runner, cfr, tmp/'single.mov', 17, 17, True)
        cropped = tmp/'cropped.mov'
        run(runner, cfr, cropped, 17 / 30, 43 / 30, 0.25, 0.25, 0.75, 0.75)
        cut = probe(cropped)
        assert cut['streams'][0]['width'] == 80 and cut['streams'][0]['height'] == 48
        assert len(cut['frames']) == 27
        # Compare decoded pixels to the same source rectangle (allow MJPEG loss).
        expected = run('ffmpeg', '-v', 'error', '-i', cfr, '-vf',
                       "select='eq(n,17)',crop=80:48:40:24", '-frames:v', '1',
                       '-pix_fmt', 'rgb24', '-f', 'rawvideo', '-')
        actual = run('ffmpeg', '-v', 'error', '-i', cropped, '-frames:v', '1',
                     '-pix_fmt', 'rgb24', '-f', 'rawvideo', '-')
        assert len(expected) == len(actual) == 80 * 48 * 3
        assert sum(abs(a-b) for a, b in zip(expected, actual)) / len(actual) < 12
        print('PASS crop: selected source pixels, dimensions and frame count')
        vfr = tmp/'vfr.mp4'
        run('ffmpeg', '-v', 'error', '-y', '-i', cfr, '-an', '-vf',
            "select='not(eq(mod(n,5),0))'", '-fps_mode', 'vfr', '-c:v', 'libx264',
            '-g', '60', '-bf', '3', vfr)
        check_cut(runner, vfr, tmp/'vfr.mov', 13, 47, False)
        shifted = tmp/'shifted.mp4'
        run('ffmpeg', '-v', 'error', '-y', '-i', cfr, '-c', 'copy',
            '-output_ts_offset', '5', shifted)
        check_cut(runner, shifted, tmp/'shifted.mov', 17, 43, True)
        full = tmp/'full.mov'
        filters = 'negate,hflip,gblur=sigma=1.5'
        run(runner, shifted, full, '--full', '0', 0, 0, 0.5, 0.5, '--filters', filters)
        source_frames = probe(shifted)['frames']
        exported = probe(full)
        exported_frames = exported['frames']
        assert len(exported_frames) == len(source_frames) == 120
        origin = float(source_frames[0]['best_effort_timestamp_time'])
        for source_frame, exported_frame in zip(source_frames, exported_frames):
            expected_pts = float(source_frame['best_effort_timestamp_time']) - origin
            assert abs(float(exported_frame['best_effort_timestamp_time']) - expected_pts) < 0.00002
        assert (exported['streams'][0]['width'], exported['streams'][0]['height']) == (80, 48)
        audio = json.loads(run('ffprobe', '-v', 'error', '-select_streams', 'a:0',
                               '-show_streams', '-of', 'json', full))['streams'][0]
        assert abs(float(audio['duration']) - 4) < 0.044
        select_ends = "select='eq(n,0)+eq(n,119)'"
        expected = run('ffmpeg', '-v', 'error', '-i', shifted, '-vf',
                       f"{filters},crop=80:48:0:0,{select_ends}", '-fps_mode', 'passthrough',
                       '-pix_fmt', 'rgb24', '-f', 'rawvideo', '-')
        actual = run('ffmpeg', '-v', 'error', '-i', full, '-vf', select_ends,
                     '-fps_mode', 'passthrough', '-pix_fmt', 'rgb24', '-f', 'rawvideo', '-')
        assert len(expected) == len(actual) == 2 * 80 * 48 * 3
        assert sum(abs(a-b) for a, b in zip(expected, actual)) / len(actual) < 12
        print('PASS full video: first and last frames, crop, filters, timestamps and audio')
        invalid = tmp/'invalid.mov'
        result = subprocess.run([str(runner), str(cfr), str(invalid), '5', '6'], capture_output=True)
        assert result.returncode != 0 and not invalid.exists()
        print('PASS invalid range: failure without partial output')


if __name__ == '__main__':
    main()
