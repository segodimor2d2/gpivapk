package com.rec.gpiv.model

import com.rec.gpiv.player.SEEK_GESTURE_SENSITIVITY
import com.rec.gpiv.player.SEEK_SECONDS

const val DEFAULT_CRF = 23
val CRF_RANGE = 16..51

enum class OperationStatus { IDLE, RUNNING, SUCCESS, ERROR }

data class ThumbnailEntry(val uri: android.net.Uri, val name: String, val thumbnailPath: String? = null, val processed: Boolean = false, val mediaType: String? = null, val modifiedTime: Long = 0)

data class PlayerUiState(
    val screenshotMpvStatus: OperationStatus = OperationStatus.IDLE,
    val screenshotStatus: OperationStatus = OperationStatus.IDLE,
    val makeFoldersStatus: OperationStatus = OperationStatus.IDLE,
    val moveTagsStatus: OperationStatus = OperationStatus.IDLE,
    val compres: Int = DEFAULT_CRF,
    val crfStatus: OperationStatus = OperationStatus.IDLE,
    val crfProgress: Int = 0,
    val cutStatus: OperationStatus = OperationStatus.IDLE,
    val copyCutStatus: OperationStatus = OperationStatus.IDLE,
    val thumbnailStatus: OperationStatus = OperationStatus.IDLE,
    val thumbnailSelection: List<android.net.Uri> = emptyList(),
    val ahpActive: Boolean = false,
    val ahpValues: List<Int> = emptyList(),
    val ahpReady: Boolean = false,
    val ahpBusy: Boolean = false,
    val ahpMessage: String? = null,
    val galleryVisible: Boolean = false,
    val thumbnails: List<ThumbnailEntry> = emptyList(),
    val playing: Boolean = false,
    val filename: String? = null,
    val filePath: String? = null,
    val fileSizeBytes: Long? = null,
    val fileTag: String? = null,
    val tagsEnabled: Boolean = false,
    val tags: List<String> = emptyList(),
    val movingTaggedFiles: Boolean = false,
    val fileIndex: Int = 0,
    val fileCount: Int = 0,
    val position: Double = 0.0,
    val duration: Double = 0.0,
    val currentFrame: Long = 0L,
    val previousKeyframeFrame: Long? = null,
    val markerASet: Boolean = false,
    val markerBSet: Boolean = false,

    val volume: Double = 100.0,
    val muted: Boolean = false,
    val loading: Boolean = false,

    val brightness: Double = 0.0,
    val contrast: Double = 0.0,
    val gamma: Double = 0.0,
    val saturation: Double = 0.0,
    val grados: Int = 0,
    val velocidade: Double = 1.0,
    val seekvv: Int = SEEK_SECONDS,
    val seekpp: Int = SEEK_GESTURE_SENSITIVITY,
    val joinStatus: OperationStatus = OperationStatus.IDLE,
    val rotationExportStatus: OperationStatus = OperationStatus.IDLE,
)

data class FrameMarker(
    val frame: Long,
    val position: Double
)

internal fun PlayerUiState.adjustedCrf(step: Int): PlayerUiState {
    if (crfStatus == OperationStatus.RUNNING) return this
    return copy(compres = (compres + step).coerceIn(CRF_RANGE))
}
