#!/usr/bin/env bash
set -eu
root=$(pwd)
work=$(mktemp -d)
echo "$work"
ffmpeg=$(sed -n 's/^GPIV_FFMPEG_ROOT=//p' local.properties)
export PATH="${ANDROID_HOME:-$HOME/Android/Sdk}/ndk/28.2.13676358/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
export CC=aarch64-linux-android24-clang AR=llvm-ar RANLIB=llvm-ranlib STRIP=llvm-strip
cd "$work"
archive=${1:-$work/x264.tar.gz}
if [ ! -f "$archive" ]; then
    curl -fL https://deb.debian.org/debian/pool/main/x/x264/x264_0.164.3108+git31e19f9.orig.tar.gz -o "$archive"
fi
echo "41606cb8e788a7f8c4514290646d4ba5c7bc68d9e1ccd1a73f446a90546913eb  $archive" | sha256sum -c -
mkdir x264 build
cd x264
tar xf "$archive" --strip-components=1
./configure --host=aarch64-linux-android --prefix="$work/install" --enable-static --enable-pic --disable-cli --disable-opencl
make -j12 install
cd ../build
export PKG_CONFIG_LIBDIR="$work/install/lib/pkgconfig"
"$ffmpeg/configure" --enable-cross-compile --target-os=android --arch=aarch64 --cc="$CC" --ar=llvm-ar --ranlib=llvm-ranlib --strip=llvm-strip --nm=llvm-nm \
 --enable-gpl --enable-libx264 --disable-autodetect --disable-network --disable-doc --disable-ffplay --disable-debug --disable-avdevice --disable-encoders --enable-encoder=libx264,aac,wrapped_avframe --disable-muxers --enable-muxer=mp4,null --disable-protocols --enable-protocol=file,pipe --extra-ldflags="-pie -Wl,-z,max-page-size=16384"
make -j14 ffmpeg ffprobe
for tool in ffmpeg ffprobe; do
    cp "$tool" "$root/app/src/main/jniLibs/arm64-v8a/libcrf$tool.so"
done
