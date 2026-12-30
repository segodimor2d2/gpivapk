package com.rec.gpiv.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.rec.gpiv.model.CropRegion
import com.rec.gpiv.model.PlayerUiState
import com.rec.gpiv.player.MpvNative


@Composable
fun PlayerScreen(
    uiState: PlayerUiState,
    mpvNative: MpvNative,

    onOpenVideo: () -> Unit,
    onOpenFolder: () -> Unit,
    onRefreshFiles: () -> Unit,
    onShareFile: () -> Unit,
    onCopyFilePath: () -> Unit,
    onCopyFolderPath: () -> Unit,
    onToggleFileHidden: () -> Unit,
    onMoveFile: () -> Unit,
    onJoinVideo: () -> Unit,
    onOpenThumbnails: () -> Unit,
    onCloseThumbnails: () -> Unit,
    onCompareThumbnails: (Int) -> Unit,
    onFinishAhp: () -> Unit,
    onToggleThumbnailSelection: (android.net.Uri) -> Unit,
    onStartSelectedAhp: () -> Unit,
    onRenameSelectedThumbnails: () -> Unit,

    onPreviousFile: () -> Unit,
    onPreviousFolder: () -> Unit,
    onNextFolder: () -> Unit,
    onFirstFile: () -> Unit,
    onLastFile: () -> Unit,
    onJumpFilesBackward: () -> Unit,
    onJumpFilesForward: () -> Unit,

    onNextFile: () -> Unit,

    onFrameBackward: (Int) -> Unit,
    onFrameForward: (Int) -> Unit,
    onSetMarkerA: () -> Unit,
    onSetMarkerB: () -> Unit,
    onAdjustCrf: (Int) -> Unit,
    onCompress: () -> Unit,
    onTestCut: (CropRegion?) -> Unit,
    onTestCopyCut: () -> Unit,
    onSeekBackward: () -> Unit,
    onSeekForward: () -> Unit,
    onSeekTo: (Double) -> Unit,
    onDisableABLoop: () -> Unit,
    onSaveFileTag: (String) -> Unit,
    onMakeTags: () -> Unit,
    onTagsEnabledChange: (Boolean) -> Unit,
    onTestMoveTags: () -> Unit,
    onDeleteFile: (Boolean) -> Unit,

    onScreenshot: (CropRegion?) -> Unit,
    onSetScreenshotMethod: (String) -> Unit,

    onRotate: () -> Unit,
    onAdjustGrados: (Int) -> Unit,
    onAdjustVelocidade: (Double) -> Unit,
    onAdjustSeekvv: (Int) -> Unit,
    onAdjustSeekpp: (Int) -> Unit,
    onResetSeekSettings: () -> Unit,
    onExportRotation: () -> Unit,

    onTogglePlayPause: () -> Unit,
    onVolumeDown: () -> Unit,
    onVolumeUp: () -> Unit,
    onMute: () -> Unit,

    onResetVideoAdjustments: () -> Unit,

    onSurfaceReady: () -> Unit,

    modifier: Modifier = Modifier
) {

    /*
     * --------------------------------------------------------
     * CONTROLES
     * --------------------------------------------------------
     *
     * false = painel escondido
     * true  = painel visível
     */

    var crop by remember(uiState.filename, uiState.fileIndex) { mutableStateOf<CropRegion?>(null) }

    var controlsVisible by remember {
        mutableStateOf(true)
    }

    val gestureToolState = remember {
        mutableStateOf(GestureTool.NONE)
    }

    fun selectFilter(tool: GestureTool) {
        gestureToolState.value = if (gestureToolState.value == tool) GestureTool.NONE else tool
    }

    /*
     * --------------------------------------------------------
     * TELA INTEIRA
     * --------------------------------------------------------
     *
     * O vídeo ocupa toda a área.
     *
     * Os controles ficam sobrepostos ao vídeo.
     */

    Box(
        modifier = modifier.fillMaxSize().background(Color.Black)
    ) {

        /*
         * ----------------------------------------------------
         * VÍDEO
         * ----------------------------------------------------
         */

        PlayerSurface(
            mpvNative = mpvNative,
            onSurfaceReady = onSurfaceReady,
            modifier = Modifier.fillMaxSize()
        )


        /*
         * ----------------------------------------------------
         * ZOOM/PAN
         * ----------------------------------------------------
         */
        PlayerGestures(
            mpvNative = mpvNative,
            gestureTool = gestureToolState.value,
            seekSensitivity = uiState.seekpp,
            onDoubleTap = {
                // nextControlRow()
            },

            onTwoFingerTap = {
                controlsVisible = !controlsVisible
            },

            onSeekBackward = onSeekBackward,
            onSeekForward = onSeekForward,
            position = uiState.position,
            duration = uiState.duration,
            onSeekTo = onSeekTo,
        )

        if (uiState.filename == null) {
            Box(Modifier.fillMaxSize().background(Color.Black))
        }

        crop?.let { region ->
            CropSelectionOverlay(region = region, onChange = { crop = it })
        }

        if (controlsVisible) {
            PlayerControlsOverlay(
                onHideControls = { controlsVisible = false },
                uiState = uiState,
                gestureToolState = gestureToolState,
                onOpenVideo = onOpenVideo,
                onOpenFolder = onOpenFolder,
                onRefreshFiles = onRefreshFiles,
                onShareFile = onShareFile,
                onCopyFilePath = onCopyFilePath,
                onCopyFolderPath = onCopyFolderPath,
                onToggleFileHidden = onToggleFileHidden,
                onMoveFile = onMoveFile,
                onJoinVideo = onJoinVideo,
                onOpenThumbnails = onOpenThumbnails,
                onPreviousFile = onPreviousFile,
                onPreviousFolder = onPreviousFolder,
                onNextFolder = onNextFolder,
                onFirstFile = onFirstFile,
                onLastFile = onLastFile,
                onJumpFilesBackward = onJumpFilesBackward,
                onJumpFilesForward = onJumpFilesForward,
                onNextFile = onNextFile,
                onFrameBackward = onFrameBackward,
                onFrameForward = onFrameForward,
                onSetMarkerA = onSetMarkerA,
                onSetMarkerB = onSetMarkerB,
                onAdjustCrf = onAdjustCrf,
                onCompress = onCompress,
                onTestCut = { onTestCut(crop) },
                onTestCopyCut = onTestCopyCut,
                onSeekBackward = onSeekBackward,
                onSeekForward = onSeekForward,
                onDisableABLoop = onDisableABLoop,
                onSaveFileTag = onSaveFileTag,
                onMakeTags = onMakeTags,
                onTagsEnabledChange = onTagsEnabledChange,
                onTestMoveTags = onTestMoveTags,
                onDeleteFile = onDeleteFile,
                onScreenshot = { onScreenshot(crop) },
                onSetScreenshotMethod = onSetScreenshotMethod,
                onRotate = onRotate,
                onAdjustGrados = onAdjustGrados,
                onAdjustVelocidade = onAdjustVelocidade,
                onAdjustSeekvv = onAdjustSeekvv,
                onAdjustSeekpp = onAdjustSeekpp,
                onResetSeekSettings = onResetSeekSettings,
                onExportRotation = onExportRotation,
                onTogglePlayPause = onTogglePlayPause,
                onVolumeDown = onVolumeDown,
                onVolumeUp = onVolumeUp,
                onMute = onMute,
                onToggleNegative = mpvNative::toggleNegative,
                onToggleVerticalMirror = mpvNative::toggleVerticalMirror,
                onToggleHorizontalMirror = mpvNative::toggleHorizontalMirror,
                onToggleNoiseReduction = {
                    selectFilter(GestureTool.NOISE_REDUCTION)
                },
                onToggleSharpness = {
                    selectFilter(GestureTool.SHARPNESS)
                },
                onToggleBlur = {
                    selectFilter(GestureTool.BLUR)
                },
                onToggleDeband = {
                    selectFilter(GestureTool.DEBAND)
                },
                onToggleEdgeDetection = {
                    selectFilter(GestureTool.EDGE_DETECTION)
                },
                cropEnabled = crop != null,
                onToggleCrop = {
                    crop = if (crop == null) CropRegion(0.2f, 0.2f, 0.8f, 0.7f) else null
                },
                onResetVideoAdjustments = {
                    onResetVideoAdjustments()
                    gestureToolState.value = GestureTool.NONE
                }
            )
        }
        if (uiState.galleryVisible) {
            ThumbnailGallery(uiState, onCloseThumbnails, onCompareThumbnails, onFinishAhp,
                onToggleThumbnailSelection, onStartSelectedAhp, onRenameSelectedThumbnails)
        }
    }
}
