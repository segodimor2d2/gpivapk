package com.rec.gpiv

import android.net.Uri
import com.rec.gpiv.viewmodel.ExportFiles
import kotlinx.coroutines.CancellationException
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.test.platform.app.InstrumentationRegistry
import com.rec.gpiv.viewmodel.CrfEncoder
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CrfTest {
    @Test fun cancelledExportKeepsOnlyOriginal() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val folder = File(app.cacheDir, "test-${java.util.UUID.randomUUID()}")
        check(folder.mkdir())
        val input = File(folder, "original.mkv")
        try {
            instrumentation.context.assets.open("crf.mkv").use { src ->
                input.outputStream().use { src.copyTo(it) }
            }
            val original = input.readBytes()
            val error = runCatching {
                ExportFiles(app.contentResolver, folder).exportCrf(
                    Uri.fromFile(input), Uri.fromFile(folder), input.name, 23, app.applicationInfo.nativeLibraryDir
                ) { throw CancellationException("Cancelar") }
            }.exceptionOrNull()
            assertTrue(error is CancellationException)
            assertEquals(listOf(input), folder.listFiles()?.toList())
            assertArrayEquals(original, input.readBytes())
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test fun videoAndPcmToAvcAndAac() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val encoder = CrfEncoder(app.applicationInfo.nativeLibraryDir)
        val input = File.createTempFile("test", ".mkv", app.cacheDir)
        val output = File.createTempFile("test", ".mp4", app.cacheDir)
        val extractor = MediaExtractor()
        try {
            instrumentation.context.assets.open("crf.mkv").use { src ->
                input.outputStream().use { src.copyTo(it) }
            }
            encoder.encode(input, output, 51) {}
            val compressedSize = output.length()
            encoder.encode(input, output, 16) {}
            assertTrue(output.length() > compressedSize)
            extractor.setDataSource(output.path)
            val video = extractor.getTrackFormat(0)
            assertEquals("video/avc", video.getString(MediaFormat.KEY_MIME))
            assertEquals(128, video.getInteger(MediaFormat.KEY_WIDTH))
            assertEquals(96, video.getInteger(MediaFormat.KEY_HEIGHT))
            assertEquals(24, video.getInteger(MediaFormat.KEY_FRAME_RATE))
            val audio = extractor.getTrackFormat(1)
            assertEquals("audio/mp4a-latm", audio.getString(MediaFormat.KEY_MIME))
            assertEquals(2, audio.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
            val error = runCatching { encoder.encode(output, input, 23) {} }.exceptionOrNull()
            assertTrue(error?.message.orEmpty().contains("já comprimido"))
        } finally {
            extractor.release()
            input.delete()
            output.delete()
        }
    }
}
