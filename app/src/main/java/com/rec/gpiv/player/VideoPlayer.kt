package com.rec.gpiv.player

import android.net.Uri
import kotlinx.coroutines.flow.Flow

interface VideoPlayer {

    val events: Flow<PlayerEvent>

    fun initialize(
        screenshotDirectory: String
    )

    fun load(uri: Uri)

    fun play()

    fun pause()

    fun seekForward(seconds: Double)
    fun seekBackward(seconds: Double)
    fun seekTo(position: Double)

    fun setVolume(volume: Double)

    fun mute()

    fun frameForward(frames: Int)
    fun frameBackward(frames: Int)

    fun findPreviousKeyframeFrame(
        frame: Long
    ): Long?

    fun cutVideoSettings(crop: com.rec.gpiv.model.CropRegion?): CutVideoSettings? = CutVideoSettings()

    fun testCutFrames(
        frameA: Long,
        frameB: Long,
        positionA: Double,
        positionB: Double,
        copyPackets: Boolean = false,
        fullVideo: Boolean = false,
        settings: CutVideoSettings = CutVideoSettings()
    ): LongArray?

    fun screenshot()

    fun screenshotMpv()

    fun release()
}

data class CutVideoSettings(val filters: String = "", val rotationBaked: Boolean = false)
