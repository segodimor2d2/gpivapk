package com.rec.gpiv.viewmodel

import com.rec.gpiv.model.CRF_RANGE
import java.io.File
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

internal class CrfEncoder(private val nativeDir: String) {
    private suspend fun runTool(tool: String, args: List<String>, line: (String) -> Unit) {
        val process = ProcessBuilder(listOf("$nativeDir/libcrf$tool.so") + args)
            .redirectErrorStream(true).start()
        suspendCancellableCoroutine<Unit> { continuation ->
            continuation.invokeOnCancellation {
                if (android.os.Build.VERSION.SDK_INT >= 26) process.destroyForcibly() else process.destroy()
            }
            continuation.resumeWith(runCatching {
                try {
                    process.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach {
                            continuation.context.ensureActive()
                            line(it)
                        }
                    }
                    check(process.waitFor() == 0) { "Falha em $tool. Verifique o formato e o espaço livre." }
                } finally {
                    process.destroy()
                }
            })
        }
    }

    private suspend fun probe(file: File): JSONObject {
        val json = StringBuilder()
        runTool("ffprobe", listOf("-v", "quiet", "-show_streams", "-show_format", "-of", "json", file.path)) {
            json.appendLine(it)
        }
        return JSONObject(json.toString())
    }

    private fun streams(info: JSONObject, type: String): List<JSONObject> {
        val streams = info.getJSONArray("streams")
        return (0 until streams.length()).map { streams.getJSONObject(it) }.filter {
            it.optString("codec_type") == type && it.optJSONObject("disposition")?.optInt("attached_pic") != 1
        }
    }

    suspend fun encode(input: File, output: File, crf: Int, progress: (Int) -> Unit) {
        require(crf in CRF_RANGE)
        val info = probe(input)
        val format = info.getJSONObject("format")
        val duration = format.optDouble("duration", 0.0)
        val video = streams(info, "video").firstOrNull()
        require(video != null && duration > 0) { "Abra um vídeo com duração conhecida." }
        require(format.optJSONObject("tags")?.optString("comment")?.startsWith("GPIV_CRF") != true) {
            "Vídeo já comprimido. Abra o original."
        }
        val sideData = video.optJSONArray("side_data_list")?.toString().orEmpty()
        require(video.optString("color_transfer") !in setOf("smpte2084", "arib-std-b67") &&
            !Regex("DOVI|HDR|Mastering display|Content light", RegexOption.IGNORE_CASE).containsMatchIn(sideData) &&
            video.optString("codec_tag_string") !in setOf("dvhe", "dvh1", "dvav", "dva1")) {
            "HDR detectado. Exportação interrompida para preservar as cores."
        }
        val args = mutableListOf("-nostdin", "-y", "-v", "error", "-progress", "pipe:1",
            "-noautorotate", "-i", input.path, "-map", "0:${video.getInt("index")}", "-map", "0:a?",
            "-c:v", "libx264", "-crf", crf.toString(), "-preset", "slow", "-fps_mode", "passthrough",
            "-enc_time_base:v", "demux", "-metadata", "comment=GPIV_CRF$crf")
        val audio = streams(info, "audio")
        audio.forEachIndexed { index, stream ->
            if (stream.optString("codec_name") in setOf("aac", "mp3", "ac3", "eac3", "alac", "opus", "flac")) {
                args += listOf("-c:a:$index", "copy")
            } else {
                args += listOf("-c:a:$index", "aac", "-ac:a:$index", "2", "-b:a:$index", "128k")
            }
        }
        args += listOf("-movflags", "+faststart", "-f", "mp4", output.path)
        runTool("ffmpeg", args) { line ->
            if (line.startsWith("out_time_us=")) {
                line.substringAfter('=').toLongOrNull()?.let {
                    progress((it / (duration * 10000)).toInt().coerceIn(0, 99))
                }
            } else if ('=' !in line) android.util.Log.w("CrfEncoder", line)
        }
        val result = probe(output)
        val encoded = streams(result, "video").single()
        check(encoded.optString("codec_name") == "h264" && streams(result, "audio").size == audio.size)
        for (key in listOf("width", "height", "sample_aspect_ratio", "color_range", "color_space",
                "color_transfer", "color_primaries", "nb_frames")) {
            check(!video.has(key) || video.getString(key) == encoded.optString(key)) {
                "Não foi possível preservar $key. Exportação interrompida."
            }
        }
    }
}
