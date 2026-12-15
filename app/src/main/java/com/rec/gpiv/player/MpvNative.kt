package com.rec.gpiv.player

import android.graphics.Bitmap
import android.graphics.Color
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.FileOutputStream

class MpvNative {

    companion object {
        init {
            System.loadLibrary("gpiv_native")
        }
    }

    private var nativeHandle: Long = 0L

    var edgeDetectionEnabled by mutableStateOf(false)
        private set
    private var edgeDetectionStrength = EDGE_DETECTION_DEFAULT

    private var screenshotDirectory: String? = null

    private var propertyListener:
        ((String, Double) -> Unit)? = null

    private var booleanPropertyListener:
        ((String, Boolean) -> Unit)? = null

    private var stringPropertyListener:
        ((String, String?) -> Unit)? = null

    private var loadingListener:
        ((Boolean) -> Unit)? = null

    fun initialize(
        screenshotDirectory: String
    ) {

        this.screenshotDirectory = screenshotDirectory

        nativeHandle = nativeCreate()

        if (nativeHandle == 0L) {
            throw IllegalStateException(
                "Não foi possível criar o contexto libmpv"
            )
        }

        nativeSetScreenshotDirectory(
            nativeHandle,
            screenshotDirectory
        )

        nativeInitialize(nativeHandle)

        val version = nativeGetVersion()

        println(
            "MpvNative: native version = $version"
        )
    }

    fun setSurface(surface: Surface?) {
        checkInitialized()

        nativeSetSurface(
            nativeHandle,
            surface
        )
    }

    fun setPropertyListener(
        listener: (String, Double) -> Unit
    ) {
        propertyListener = listener
    }

    fun setBooleanPropertyListener(
        listener: (String, Boolean) -> Unit
    ) {
        booleanPropertyListener = listener
    }

    fun setStringPropertyListener(
        listener: (String, String?) -> Unit
    ) {
        stringPropertyListener = listener
    }

    fun setLoadingListener(
        listener: (Boolean) -> Unit
    ) {
        loadingListener = listener
    }

    private fun onNativeLoadingChanged(
        loading: Boolean
    ) {
        println(
            "MpvNative: loading = $loading"
        )

        loadingListener?.invoke(
            loading
        )
    }

    private fun onNativeScreenshot(
      pixels: ByteArray,
      width: Int,
      height: Int
    ) {

      println(
        "MpvNative: screenshot recebido " +
        "${width}x${height}, ${pixels.size} bytes"
      )

      val directory =
      screenshotDirectory?.let {
        File(it)
      }

      if (directory == null) {
        println(
          "MpvNative: screenshot directory não definido"
        )
        return
      }

      if (!directory.exists()) {
        directory.mkdirs()
      }

      val expectedSize =
      width * height * 4

      if (pixels.size != expectedSize) {
        println(
          "MpvNative: tamanho RGBA inválido: " +
          "${pixels.size}, esperado $expectedSize"
        )
        return
      }

      val bitmap =
      Bitmap.createBitmap(
        width,
        height,
        Bitmap.Config.ARGB_8888
      )

      val colors =
      IntArray(width * height)

      var pixelIndex = 0
      var byteIndex = 0

      while (pixelIndex < colors.size) {

        val r =
        pixels[byteIndex].toInt() and 0xFF

        val g =
        pixels[byteIndex + 1].toInt() and 0xFF

        val b =
        pixels[byteIndex + 2].toInt() and 0xFF

        val a =
        pixels[byteIndex + 3].toInt() and 0xFF

        colors[pixelIndex] =
        Color.argb(
          a,
          r,
          g,
          b
        )

        pixelIndex++
        byteIndex += 4
      }

      bitmap.setPixels(
        colors,
        0,
        width,
        0,
        0,
        width,
        height
      )

      val filename =
      "mpv-shot-${System.currentTimeMillis()}.jpg"

      val file =
      File(
        directory,
        filename
      )

      try {

        FileOutputStream(file).use { output ->

          bitmap.compress(
            Bitmap.CompressFormat.JPEG,
            95,
            output
          )
        }

        println(
          "MpvNative: screenshot salvo = " +
          file.absolutePath
        )

      } catch (e: Exception) {

        println(
          "MpvNative: erro ao salvar screenshot: " +
          e.message
        )

      } finally {

        bitmap.recycle()
      }
    }

    fun getVersion(): String {
        return nativeGetVersion()
    }

    fun load(uri: String) {
        checkInitialized()

        nativeLoad(uri)
    }

    fun loadFd(fd: Int) {
        checkInitialized()

        nativeLoadFd(
            nativeHandle,
            fd
        )
    }

    fun probeFd(fd: Int) {
        checkInitialized()

        nativeProbeFd(fd)
    }

    fun cutVideoSettings(crop: com.rec.gpiv.model.CropRegion?): CutVideoSettings? {
        checkInitialized()
        return nativeGetCutVideoSettings(nativeHandle, crop?.toArray())
    }

    private external fun nativeGetCutVideoSettings(handle: Long, crop: DoubleArray?): CutVideoSettings?

    fun testCutFrames(
        fd: Int,
        frameA: Long,
        frameB: Long,
        positionA: Double,
        positionB: Double,
        copyPackets: Boolean,
        fullVideo: Boolean,
        settings: CutVideoSettings
    ): LongArray? {
        checkInitialized()

        if (copyPackets) return nativeTestCopyCutFrames(fd, frameA, frameB, positionA, positionB)
        return nativeTestCutFrames(
            fd,
            frameA,
            frameB,
            positionA,
            positionB,
            fullVideo,
            settings.filters,
            settings.rotationBaked
        )
    }

    fun findPreviousKeyframeFrame(
        fd: Int,
        frame: Long
    ): Long? {
        checkInitialized()

        return nativeFindPreviousKeyframeFrame(fd, frame)
            .takeIf { it >= 0L }
    }

    fun play() {
        checkInitialized()

        nativeSetPause(
            nativeHandle,
            false
        )
    }

    fun pause() {
        checkInitialized()

        nativeSetPause(
            nativeHandle,
            true
        )
    }

    fun setPause(paused: Boolean) {
        checkInitialized()

        nativeSetPause(
            nativeHandle,
            paused
        )
    }

    fun seekForward(seconds: Double) {
        checkInitialized()

        nativeSeekForward(
            nativeHandle,
            seconds
        )
    }

    fun seekBackward(seconds: Double) {
        checkInitialized()
        println(
            "MpvNative: seekBackward($seconds)"
        )
        nativeSeekBackward(
            nativeHandle,
            seconds
        )
    }

    fun seekTo(position: Double) {
        checkInitialized()

        println("MpvNative: seekTo($position)")

        nativeSeekTo(
            nativeHandle,
            position
        )
    }

    fun setPlaybackSpeed(speed: Double) {
        if (speed !in 0.01..100.0) return
        checkInitialized()
        nativeSetPlaybackSpeed(nativeHandle, speed)
    }

    private external fun nativeSetPlaybackSpeed(handle: Long, speed: Double)

    fun setVolume(value: Double) {
        checkInitialized()

        println("MpvNative: setVolume($value)")

        nativeSetVolume(
            nativeHandle,
            value
        )
    }

    fun mute() {
        checkInitialized()

        println("MpvNative: mute()")

        nativeMute(
            nativeHandle
        )
    }

    fun frameForward(frames: Int) {
        checkInitialized()
        println(
            "MpvNative: frameForward($frames)"
        )
        nativeFrameForward(
            nativeHandle,
            frames
        )
    }

    fun frameBackward(frames: Int) {

        checkInitialized()

        println(
            "MpvNative: frameBackward($frames)"
        )

        nativeFrameBackward(
            nativeHandle,
            frames
        )
    }

    fun screenshot() {

        checkInitialized()

        println(
            "MpvNative: screenshot()"
        )

        nativeScreenshot(
            nativeHandle
        )
    }

    fun screenshotMpv() {
        checkInitialized()
        println("MpvNative: screenshotMpv()")
        nativeScreenshotMpv(nativeHandle)
    }

    fun changeZoom(amount: Double) {

        checkInitialized()

        println(
            "MpvNative: changeZoom($amount)"
        )

        nativeChangeZoom(
            nativeHandle,
            amount
        )
    }

    fun pan(
        x: Double,
        y: Double
    ) {

        checkInitialized()

        println(
            "MpvNative: pan($x, $y)"
        )

        nativePan(
            nativeHandle,
            x,
            y
        )
    }

    fun resetView() {

        checkInitialized()

        println(
            "MpvNative: resetView()"
        )

        nativeResetView(
            nativeHandle
        )
    }

    fun rotateClockwise() {
        checkInitialized()

        println("MpvNative: rotateClockwise()")

        nativeRotateClockwise(nativeHandle)
    }

    fun setPreviewRotation(degrees: Int) {
        checkInitialized()
        nativeSetPreviewRotation(nativeHandle, degrees)
    }

    private external fun nativeSetPreviewRotation(handle: Long, degrees: Int)

    fun changeRotation(amount: Double) {
        checkInitialized()
        nativeChangeRotation(nativeHandle, amount)
    }

    private external fun nativeChangeRotation(handle: Long, amount: Double)

    fun changeBrightness(amount: Double) {

        checkInitialized()

        println(
            "MpvNative: changeBrightness($amount)"
        )

        nativeChangeBrightness(
            nativeHandle,
            amount
        )
    }

    fun changeContrast(amount: Double) {

        checkInitialized()

        println(
            "MpvNative: changeContrast($amount)"
        )

        nativeChangeContrast(
            nativeHandle,
            amount
        )
    }

    fun changeGamma(amount: Double) {

        checkInitialized()

        println(
            "MpvNative: changeGamma($amount)"
        )

        nativeChangeGamma(
            nativeHandle,
            amount
        )
    }

    fun changeSaturation(amount: Double) {

        checkInitialized()

        println(
            "MpvNative: changeSaturation($amount)"
        )

        nativeChangeSaturation(
            nativeHandle,
            amount
        )
    }

    fun toggleNegative() {
        checkInitialized()
        nativeToggleNegative(nativeHandle)
    }

    private external fun nativeToggleNegative(handle: Long)

    fun toggleVerticalMirror() {
        checkInitialized()
        nativeToggleMirror(nativeHandle, true)
    }

    fun toggleHorizontalMirror() {
        checkInitialized()
        nativeToggleMirror(nativeHandle, false)
    }

    private external fun nativeToggleMirror(handle: Long, vertical: Boolean)

    private inner class AdjustableFilter(
        private val id: Int,
        private val default: Double,
        private val min: Double,
        private val max: Double
    ) {
        var enabled by mutableStateOf(false)
            private set
        private var strength = default

        private fun apply(active: Boolean, value: Double): Boolean {
            checkInitialized()
            if (!nativeSetAdjustableFilter(nativeHandle, id, active, value)) return false
            enabled = active
            strength = value
            return true
        }

        fun change(amount: Double) {
            val value = (strength + amount).coerceIn(min, max)
            if (value != strength) apply(value > 0.0, value)
        }

        fun reset() {
            if (!enabled || apply(false, strength)) clear()
        }

        fun clear() {
            enabled = false
            strength = default
        }
    }

    private val noiseReduction = AdjustableFilter(0, NOISE_REDUCTION_DEFAULT,
        NOISE_REDUCTION_MIN, NOISE_REDUCTION_MAX)
    private val sharpness = AdjustableFilter(1, SHARPNESS_DEFAULT, SHARPNESS_MIN, SHARPNESS_MAX)
    private val blur = AdjustableFilter(2, BLUR_DEFAULT, BLUR_MIN, BLUR_MAX)
    private val deband = AdjustableFilter(3, DEBAND_DEFAULT, DEBAND_MIN, DEBAND_MAX)
    private val adjustableFilters = listOf(noiseReduction, sharpness, blur, deband)

    val noiseReductionEnabled get() = noiseReduction.enabled
    val sharpnessEnabled get() = sharpness.enabled
    val blurEnabled get() = blur.enabled
    val debandEnabled get() = deband.enabled

    fun changeNoiseReduction(amount: Double) = noiseReduction.change(amount)
    fun changeSharpness(amount: Double) = sharpness.change(amount)
    fun changeBlur(amount: Double) = blur.change(amount)
    fun changeDeband(amount: Double) = deband.change(amount)

    private external fun nativeSetAdjustableFilter(
        handle: Long, id: Int, enabled: Boolean, strength: Double
    ): Boolean

    fun changeEdgeDetection(amount: Double) {
        checkInitialized()
        val strength = (edgeDetectionStrength + amount)
            .coerceIn(EDGE_DETECTION_MIN, EDGE_DETECTION_MAX)
        if (strength != edgeDetectionStrength) setEdgeDetection(strength > 0.0, strength)
    }

    private fun setEdgeDetection(enabled: Boolean, strength: Double): Boolean {
        // Menores limiares do Canny aumentam a sensibilidade aos contornos.
        val low = (20.0 / 255.0 / (1.0 + strength)).coerceIn(0.0, 1.0)
        val high = (50.0 / 255.0 / (1.0 + strength)).coerceIn(low, 1.0)
        if (!nativeSetEdgeDetection(nativeHandle, enabled, low, high)) return false
        edgeDetectionEnabled = enabled
        edgeDetectionStrength = strength
        return true
    }

    private external fun nativeSetEdgeDetection(
        handle: Long, enabled: Boolean, low: Double, high: Double
    ): Boolean

    fun resetVideoAdjustments() {

        checkInitialized()

        if (!edgeDetectionEnabled || setEdgeDetection(false, edgeDetectionStrength)) {
            edgeDetectionStrength = EDGE_DETECTION_DEFAULT
        }
        adjustableFilters.forEach { it.reset() }

        println(
            "MpvNative: resetVideoAdjustments()"
        )

        nativeResetVideoAdjustments(
            nativeHandle
        )
    }

    fun release() {

        if (nativeHandle != 0L) {

            nativeDestroy(
                nativeHandle
            )

            nativeHandle = 0L
        }

        propertyListener = null
        edgeDetectionEnabled = false
        edgeDetectionStrength = EDGE_DETECTION_DEFAULT
        adjustableFilters.forEach { it.clear() }
        booleanPropertyListener = null
        stringPropertyListener = null
        loadingListener = null

        println("MpvNative: release()")
    }

    private fun checkInitialized() {

        if (nativeHandle == 0L) {
            throw IllegalStateException(
                "MpvNative não foi inicializado"
            )
        }
    }

    /*
     * Chamados pelo código nativo através de JNI.
     */

    private fun onNativeDoubleProperty(
        name: String,
        value: Double
    ) {

        propertyListener?.invoke(
            name,
            value
        )
    }

    private fun onNativeBooleanProperty(
        name: String,
        value: Boolean
    ) {
        println(
            "MpvNative: boolean property " +
                "$name = $value"
        )

        booleanPropertyListener?.invoke(
            name,
            value
        )
    }

    private fun onNativeStringProperty(
        name: String,
        value: String?
    ) {
        println(
            "MpvNative: string property " +
                "$name = $value"
        )

        stringPropertyListener?.invoke(
            name,
            value
        )
    }

    private external fun nativeCreate(): Long

    private external fun nativeSetScreenshotDirectory(
        handle: Long,
        directory: String
    )

    private external fun nativeInitialize(
        handle: Long
    )

    private external fun nativeDestroy(
        handle: Long
    )

    private external fun nativeGetVersion(): String

    private external fun nativeLoad(
        uri: String
    )

    fun hasCurrentVideoTrack(): Boolean = nativeHandle != 0L && nativeHasCurrentVideoTrack(nativeHandle)

    private external fun nativeHasCurrentVideoTrack(handle: Long): Boolean

    external fun joinVideos(firstFd: Int, secondFd: Int, outputPath: String): String?

    external fun copyRotatedVideo(fd: Int, outputPath: String, degrees: Int): Boolean

    private external fun nativeTestCopyCutFrames(
        fd: Int, frameA: Long, frameB: Long, positionA: Double, positionB: Double
    ): LongArray?

    private external fun nativeTestCutFrames(
        fd: Int,
        frameA: Long,
        frameB: Long,
        positionA: Double,
        positionB: Double,
        fullVideo: Boolean,
        filters: String,
        rotationBaked: Boolean
    ): LongArray?

    private external fun nativeFindPreviousKeyframeFrame(
        fd: Int,
        frame: Long
    ): Long

    private external fun nativeProbeFd(
        fd: Int
    )

    private external fun nativeLoadFd(
        handle: Long,
        fd: Int
    )

    private external fun nativeSetPause(
        handle: Long,
        paused: Boolean
    )

    private external fun nativeSeekForward(
        handle: Long,
        seconds: Double
    )

    private external fun nativeSeekBackward(
        handle: Long,
        seconds: Double
    )

    private external fun nativeSeekTo(
        handle: Long,
        position: Double
    )

    private external fun nativeFrameForward(
        handle: Long,
        frames: Int
    )

    private external fun nativeFrameBackward(
        handle: Long,
        frames: Int
    )

    private external fun nativeScreenshot(
        handle: Long
    )

    private external fun nativeScreenshotMpv(handle: Long)

    private external fun nativeSetSurface(
        handle: Long,
        surface: Surface?
    )

    private external fun nativeRender(handle: Long): Boolean

    fun render(): Boolean {
        return nativeRender(nativeHandle)
    }

    private external fun nativeChangeZoom(
        handle: Long,
        amount: Double
    )

    private external fun nativePan(
        handle: Long,
        x: Double,
        y: Double
    )

    private external fun nativeResetView(
        handle: Long
    )

    private external fun nativeRotateClockwise(
        handle: Long
    )

    private external fun nativeSetVolume(
        handle: Long,
        value: Double
    )

    private external fun nativeMute(
        handle: Long
    )

    private external fun nativeChangeBrightness(
        handle: Long,
        amount: Double
    )

    private external fun nativeChangeContrast(
        handle: Long,
        amount: Double
    )

    private external fun nativeChangeGamma(
        handle: Long,
        amount: Double
    )

    private external fun nativeChangeSaturation(
        handle: Long,
        amount: Double
    )

    private external fun nativeResetVideoAdjustments(
        handle: Long
    )

}
