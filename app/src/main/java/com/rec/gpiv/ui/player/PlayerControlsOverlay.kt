package com.rec.gpiv.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rec.gpiv.model.CRF_RANGE
import com.rec.gpiv.model.PlayerUiState
import com.rec.gpiv.player.SEEK_FRAMES
import com.rec.gpiv.player.SEEK_FRAMES_PLUS
import androidx.compose.foundation.layout.FlowRow
import android.text.format.Formatter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.rememberTextMeasurer
import com.rec.gpiv.model.OperationStatus

@Composable
fun PlayerControlsOverlay(
    onHideControls: () -> Unit,
    uiState: PlayerUiState,
    gestureToolState: MutableState<GestureTool>,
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
    onTestCut: () -> Unit,
    onTestCopyCut: () -> Unit,
    onSeekBackward: () -> Unit,
    onSeekForward: () -> Unit,
    onDisableABLoop: () -> Unit,
    onSaveFileTag: (String) -> Unit,
    onMakeTags: () -> Unit,
    onTagsEnabledChange: (Boolean) -> Unit,
    onTestMoveTags: () -> Unit,
    onDeleteFile: (Boolean) -> Unit,
    onScreenshot: () -> Unit,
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
    onToggleNegative: () -> Unit,
    onToggleVerticalMirror: () -> Unit,
    onToggleHorizontalMirror: () -> Unit,
    onToggleNoiseReduction: () -> Unit,
    onToggleSharpness: () -> Unit,
    onToggleBlur: () -> Unit,
    onToggleDeband: () -> Unit,
    onToggleEdgeDetection: () -> Unit,
    onResetVideoAdjustments: () -> Unit,
    cropEnabled: Boolean,
    onToggleCrop: () -> Unit
) {
    val context = LocalContext.current
    var gestureTool by gestureToolState
    var controlSubRowA by remember { mutableStateOf(false) }
    var controlSubRowB by remember { mutableStateOf(false) }
    var controlSubRowC by remember { mutableStateOf(false) }
    var controlSubRowD by remember { mutableStateOf(false) }
    var controlSubRowE by remember { mutableStateOf(false) }
    var nextFileAfterTag by remember { mutableStateOf(false) }
    var taggedFileIndex by remember { mutableStateOf<Int?>(null) }
    var texto by remember { mutableStateOf("") }
    val tagFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var ahpConfirmationVisible by remember { mutableStateOf(false) }
    var deletePopupVisible by remember { mutableStateOf(false) }
    var deletePermanent by remember { mutableStateOf(false) }

    LaunchedEffect(controlSubRowD) {
        if (!controlSubRowD) keyboardController?.hide()
    }

    LaunchedEffect(uiState.fileIndex, uiState.tagsEnabled, nextFileAfterTag, taggedFileIndex) {
        if (!uiState.tagsEnabled || !nextFileAfterTag) {
            taggedFileIndex = null
            if (!uiState.tagsEnabled) controlSubRowD = false
        } else if (taggedFileIndex != null && uiState.fileIndex != taggedFileIndex) {
            taggedFileIndex = null
            controlSubRowD = true
        }
    }

    fun saveTag(tag: String) {
        onSaveFileTag(tag)
        texto = ""
        controlSubRowD = false
        if (nextFileAfterTag) {
            taggedFileIndex = if (uiState.fileIndex < uiState.fileCount - 1) {
                uiState.fileIndex
            } else {
                null
            }
            onNextFile()
        }
    }

    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val textStyle = LocalTextStyle.current

    val textWidth = remember(texto, textStyle) {
        textMeasurer
            .measure(
                text = texto.ifEmpty { " " },
                style = textStyle
            )
            .size.width
    }

    if (ahpConfirmationVisible) {
        AlertDialog(
            onDismissRequest = { ahpConfirmationVisible = false },
            title = { Text("Abrir seleção de miniaturas?") },
            text = { Text("Selecione imagens e vídeos na ordem desejada. Depois escolha aplicar o AHP ou renomear diretamente na ordem selecionada. Os arquivos selecionados serão renomeados sem extensão.") },
            confirmButton = {
                TextButton(onClick = {
                    ahpConfirmationVisible = false
                    onOpenThumbnails()
                }) { Text("Continuar") }
            },
            dismissButton = {
                TextButton(onClick = { ahpConfirmationVisible = false }) { Text("Cancelar") }
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
            Column(

                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(
                        Color.Black.copy(
                            alpha = 0.0f
                        )
                    )
                    .navigationBarsPadding()
                    .padding(1.dp),

                horizontalAlignment =
                    Alignment.CenterHorizontally,

            ) {

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement =
                        Arrangement.spacedBy(
                            10.dp,
                            Alignment.CenterHorizontally
                        )
                ) {

                    StatusText(
                        text = "${uiState.fileIndex + 1} / ${uiState.fileCount}",
                        modifier = Modifier.clickable {
                            deletePermanent = false
                            deletePopupVisible = true
                        }
                    )

                    StatusText(
                        text = "${uiState.filePath ?: "--"}",
                        maxLines = 2,
                        modifier = Modifier.clickable { onMoveFile() }
                    )

                    StatusText(
                        text = "${uiState.fileTag}",
                        modifier = Modifier.clickable { onRefreshFiles() }
                    )

                    StatusText(
                        text = uiState.fileSizeBytes?.let { Formatter.formatFileSize(context, it) } ?: "—",
                        modifier = Modifier.clickable(onClick = onShareFile)
                    )


                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement =
                        Arrangement.spacedBy(
                            10.dp,
                            Alignment.CenterHorizontally
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {


                    StatusText(
                        text = uiState.filename ?: "+ + +",
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clickable { onOpenVideo() }
                    )

                }

                if (controlSubRowD) {

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = texto,
                            onValueChange = { texto = it },
                            singleLine = true,

                            textStyle = textStyle.copy(
                                textAlign = TextAlign.Center,
                                lineHeight = 16.sp
                            ),

                            modifier = Modifier
                                .width(
                                    with(density) {
                                        (textWidth + 40.dp.toPx()).toDp()
                                    }
                                )
                                .background(
                                    Color.Black.copy(alpha = 0.6f)
                                )
                                .focusRequester(tagFocusRequester),

                            keyboardOptions = KeyboardOptions(
                                showKeyboardOnFocus = false,
                                imeAction = ImeAction.Done
                            ),

                            keyboardActions = KeyboardActions(
                                onDone = {
                                    saveTag(texto)
                                }
                            ),

                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                disabledBorderColor = Color.Transparent,
                                errorBorderColor = Color.Transparent
                            )
                        )
                    }
                }

            }


            if (controlSubRowD) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {


                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {

                        StatusText(
                            text = "+",
                            modifier = Modifier.clickable {
                                onNextFile()
                            }
                        )

                        StatusText(
                            text = "-",
                            modifier = Modifier.clickable {
                                onPreviousFile()
                            }
                        )

                        StatusText(
                            text =
                                "%.2f".format(
                                    uiState.duration
                                ),
                            backgroundColor =
                                if (uiState.playing) {
                                    Color(0x9900994C)
                                } else {
                                    Color.Transparent
                                },

                            modifier = Modifier.clickable {
                                onTogglePlayPause()
                            }
                        )

                        StatusText(
                            text = "kb",
                            backgroundColor = if (keyboardVisible) {
                                Color(0x9900994C)
                            } else {
                                Color.Transparent
                            },
                            modifier = Modifier.clickable {
                                if (keyboardVisible) {
                                    keyboardController?.hide()
                                } else {
                                    tagFocusRequester.requestFocus()
                                    keyboardController?.show()
                                }
                            }
                        )

                        StatusText(
                            text = "tx",
                            modifier = Modifier.clickable {
                                nextFileAfterTag = false
                                taggedFileIndex = null
                                controlSubRowD = false
                                texto = ""
                            }
                        )

                    }

                    FlowRow(
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .heightIn(max = 280.dp)
                            .verticalScroll(rememberScrollState())
                            .fillMaxWidth(0.8f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        uiState.tags.forEach { tag ->
                            Text(
                                text = tag,
                                modifier = Modifier
                                    .background(
                                        Color.Black.copy(alpha = 0.6f)
                                    )
                                    .clickable {
                                        saveTag(tag)
                                    }
                                    .padding(
                                        horizontal = 12.dp,
                                        vertical = 6.dp
                                    ),
                                textAlign = TextAlign.Center,
                                color = Color.White,
                                fontSize = 16.sp
                            )
                        }
                    }
                }
            }
        }

        /*
         * ----------------------------------------------------
         * POPUP DE EXCLUSÃO
         * ----------------------------------------------------
         */

        if (deletePopupVisible) {
            AlertDialog(
                onDismissRequest = {
                    deletePopupVisible = false
                },
                title = {
                    Text("Excluir arquivo")
                },
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = deletePermanent,
                            onCheckedChange = {
                                deletePermanent = it
                            }
                        )

                        Text(
                            text = "Excluir permanentemente"
                        )
                    }
                },

                confirmButton = {
                    TextButton(
                        onClick = {
                            deletePopupVisible = false
                            onDeleteFile(deletePermanent)
                        }
                    ) {
                        Text("EXCLUIR")
                    }
                },

                dismissButton = {
                    TextButton(
                        onClick = {
                            deletePopupVisible = false
                        }
                    ) {
                        Text("CANCELAR")
                    }
                }
            )
        }

        /*
         * ----------------------------------------------------
         * PAINEL DE CONTROLES
         * ----------------------------------------------------
         */

        Box(modifier = Modifier.fillMaxSize()) {
            Column(

                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Color.Black.copy(
                            alpha = 0.0f
                        )
                    )
                    .navigationBarsPadding()
                    .padding(1.dp),

                horizontalAlignment =
                    Alignment.CenterHorizontally,

                verticalArrangement =
                    Arrangement.spacedBy(6.dp)
            ) {

                if (controlSubRowE) {


                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy( 10.dp, Alignment.CenterHorizontally)
                    ) {

                        StatusText(
                            text = "-",
                            modifier = Modifier.clickable { onAdjustGrados(-90) }
                        )

                        FeedbackButton(
                            text = "${uiState.grados}°",
                            status = uiState.rotationExportStatus,
                            enabled = uiState.grados != 0,
                            onClick = onExportRotation
                        )

                        StatusText(
                            text = "+",
                            modifier = Modifier.clickable { onAdjustGrados(90) }
                        )

                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy( 10.dp, Alignment.CenterHorizontally)
                    ) {


                        StatusText(
                            text = "-",
                            modifier = Modifier.clickable { onAdjustSeekpp(-10) }
                        )

                        StatusText(
                            text = "p ${uiState.seekpp} p",
                        )

                        StatusText(
                            text = "+",
                            modifier = Modifier.clickable { onAdjustSeekpp(10) }
                        )

                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy( 10.dp, Alignment.CenterHorizontally)
                    ) {


                        StatusText(
                            text = "-",
                            modifier = Modifier.clickable { onAdjustSeekvv(-1) }
                        )

                        StatusText(
                            text = "<< ${uiState.seekvv} >>",
                        )

                        StatusText(
                            text = "+",
                            modifier = Modifier.clickable { onAdjustSeekvv(1) }
                        )

                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy( 10.dp, Alignment.CenterHorizontally)
                    ) {


                        StatusText(
                            text = "-",
                            modifier = Modifier.clickable { onAdjustVelocidade(-0.25) }
                        )

                        StatusText(
                            text = "s %.2f s".format(uiState.velocidade),
                        )

                        StatusText(
                            text = "+",
                            modifier = Modifier.clickable { onAdjustVelocidade(0.25) }
                        )

                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy( 10.dp, Alignment.CenterHorizontally)
                    ) {


                        StatusText(
                            text = "-",
                            modifier = Modifier.clickable { onVolumeDown() }
                        )

                        StatusText(
                            text = "v ${uiState.volume} v",
                            modifier = Modifier.clickable { onMute() }
                        )

                        StatusText(
                            text = "+",
                            modifier = Modifier.clickable { onVolumeUp() }
                        )

                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy( 10.dp, Alignment.CenterHorizontally)
                    ) {

                        StatusText(
                            text = "cf",
                            modifier = Modifier.clickable(
                                enabled = uiState.filename != null,
                                onClick = onCopyFilePath
                            )
                        )

                        StatusText(
                            text = "cc",
                            modifier = Modifier.clickable(
                                enabled = uiState.filename != null,
                                onClick = onCopyFolderPath
                            )
                        )

                        StatusText(
                            text = "op",
                            modifier = Modifier.clickable(
                                enabled = uiState.filename != null,
                                onClick = onOpenFolder
                            )
                        )

                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy( 10.dp, Alignment.CenterHorizontally)
                    ) {

                        StatusText(
                            text = "<",
                            backgroundColor = if (uiState.filename?.startsWith(".") == true) Color(0x9900994C) else Color.Transparent,
                            modifier = Modifier.clickable(onClick = onToggleFileHidden)
                        )

                        FeedbackButton(
                            text = "jn",
                            status = uiState.joinStatus,
                            enabled = uiState.filename != null && uiState.duration > 0 && !uiState.loading,
                            onClick = onJoinVideo
                        )

                        StatusText(
                            text = "mv",
                            modifier = Modifier.clickable { onMoveFile() }
                        )

                        StatusText(
                            text = "--",
                            modifier = Modifier.clickable(onClick = onHideControls)
                        )

                        StatusText(
                            text = "!",
                            modifier = Modifier.clickable(onClick = onResetSeekSettings)
                        )

                    }

                }

                if (controlSubRowC) {

                    Column(
                        verticalArrangement =
                            Arrangement.spacedBy(10.dp)
                    ) {

                        Row(
                            modifier = Modifier
                                .fillMaxWidth(),
                                // .padding(vertical = 10.dp),

                            horizontalArrangement = Arrangement.Center,

                            verticalAlignment =
                                Alignment.CenterVertically
                        ) {

                              StatusText(
                                  text = "${uiState.fileIndex + 1} / ${uiState.fileCount}",
                                  backgroundColor =
                                      if (uiState.tagsEnabled) {
                                          Color(0x9900994C)
                                      } else {
                                          Color.Transparent
                                      },
                                  modifier = Modifier.clickable(enabled = !uiState.movingTaggedFiles) {
                                      onTagsEnabledChange(
                                          !uiState.tagsEnabled
                                      )
                                  }
                              )

                              StatusText(
                                  text = "${uiState.filename ?: "+ + +"}",
                                  modifier = Modifier
                                      .clickable {
                                          onOpenVideo()
                                      }
                              )

                        }

                        if (uiState.tagsEnabled) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth(),
                                    // .padding(vertical = 10.dp),

                                horizontalArrangement = Arrangement.Center,

                                verticalAlignment =
                                    Alignment.CenterVertically
                            ) {


                                  FeedbackButton(
                                      text = "mv",
                                      status = uiState.moveTagsStatus,
                                      enabled = !uiState.movingTaggedFiles,
                                      onClick = onTestMoveTags
                                  )

                                  FeedbackButton(
                                      text = "mkd",
                                      status = uiState.makeFoldersStatus,
                                      enabled = !uiState.movingTaggedFiles,
                                      onClick = onMakeTags
                                  )

                                  StatusText(
                                      text = "tx",
                                      modifier = Modifier.clickable {
                                          nextFileAfterTag = false
                                          taggedFileIndex = null
                                          controlSubRowD = false
                                          texto = ""
                                      }
                                  )

                                  StatusText(
                                      text = "+tg",
                                      backgroundColor =
                                          if (controlSubRowD) {
                                              Color(0x9900994C)
                                          } else {
                                              Color.Transparent
                                          },
                                      modifier = Modifier.clickable(enabled = !uiState.movingTaggedFiles) {
                                          controlSubRowD = !controlSubRowD
                                      }
                                  )

                                  StatusText(
                                      text = "t>",
                                      backgroundColor =
                                          if (nextFileAfterTag) {
                                              Color(0x9900994C)
                                          } else {
                                              Color.Transparent
                                          },
                                      modifier = Modifier.clickable {
                                          nextFileAfterTag = !nextFileAfterTag
                                      }
                                  )

                              }
                        }


                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement =
                                Arrangement.spacedBy(
                                    10.dp,
                                    Alignment.CenterHorizontally
                                )
                        ) {


                            StatusText(
                                text = "S",
                                modifier = Modifier.clickable(onClick = onFirstFile)
                            )

                            StatusText(
                                text = "E",
                                modifier = Modifier.clickable(onClick = onLastFile)
                            )

                            StatusText(
                                text = "++",
                                modifier = Modifier.clickable(onClick = onJumpFilesForward)
                            )

                            StatusText(
                                text = "--",
                                modifier = Modifier.clickable(onClick = onJumpFilesBackward)
                            )
                            StatusText(
                                text = "N",
                                modifier = Modifier.clickable(onClick = onNextFolder)
                            )
                            StatusText(
                                text = "P",
                                modifier = Modifier.clickable(onClick = onPreviousFolder)
                            )
                        }


                    }
                }

                if (controlSubRowB) {

                    Column(
                        verticalArrangement =
                            Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement =
                                Arrangement.spacedBy( 10.dp,
                                    Alignment.CenterHorizontally
                                )
                        ) {

                            val adjustable = uiState.crfStatus != OperationStatus.RUNNING

                            StatusText(
                                text = "-",
                                modifier = Modifier.clickable(adjustable && uiState.compres > CRF_RANGE.first) {
                                    onAdjustCrf(-1)
                                }
                            )

                            StatusText(
                                text = "+",
                                modifier = Modifier.clickable(adjustable && uiState.compres < CRF_RANGE.last) {
                                    onAdjustCrf(1)
                                }
                            )

                            StatusText(text = uiState.compres.toString())

                            if (adjustable) {
                                FeedbackButton(
                                    text = "CRF",
                                    status = uiState.crfStatus,
                                    enabled = uiState.filename != null && uiState.duration > 0,
                                    onClick = onCompress
                                )
                            } else {
                                StatusText(
                                    text = "${uiState.crfProgress}%",
                                    backgroundColor = Color(0xFF996600),
                                    modifier = Modifier.clickable(onClick = onCompress)
                                )
                            }

                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement =
                                Arrangement.spacedBy( 10.dp,
                                    Alignment.CenterHorizontally
                                )
                        ) {

                            FeedbackButton(
                                text = "SS",
                                status = uiState.screenshotMpvStatus,
                                enabled = uiState.screenshotStatus != OperationStatus.RUNNING,
                                onClick = {
                                  onSetScreenshotMethod("MPV")
                                  onScreenshot()
                                }
                            )

                            FeedbackButton(
                                text = "CT",
                                status = uiState.copyCutStatus,
                                enabled = uiState.cutStatus != OperationStatus.RUNNING,
                                onClick = onTestCopyCut
                            )

                            FeedbackButton(
                                text = "[SS]",
                                status = uiState.screenshotStatus,
                                enabled = uiState.screenshotMpvStatus != OperationStatus.RUNNING,
                                onClick = {
                                  onSetScreenshotMethod("FRAMEBUFFER")
                                  onScreenshot()
                                }
                            )

                            FeedbackButton(
                                text = "[CUT]",
                                status = uiState.cutStatus,
                                enabled = uiState.copyCutStatus != OperationStatus.RUNNING,
                                onClick = onTestCut
                            )



                            StatusText(
                                text = "//",
                                backgroundColor = if (cropEnabled) Color(0x9900994C) else Color.Transparent,
                                modifier = Modifier.clickable { onToggleCrop() }
                            )

                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),

                            horizontalArrangement =
                                Arrangement.spacedBy(
                                    10.dp,
                                    Alignment.CenterHorizontally
                                ),

                            verticalAlignment =
                                Alignment.CenterVertically
                        ) {

                            StatusText(
                                text = "f${uiState.currentFrame}"
                            )

                            StatusText(
                                text =
                                    uiState.previousKeyframeFrame?.let {
                                        keyframe ->
                                        "KF f$keyframe " +
                                            "(-${uiState.currentFrame - keyframe})"
                                    } ?: "KF --"
                            )

                            CompactButton(
                                text = "A",
                                containerColor =
                                    if (uiState.markerASet) {
                                        Color(0x9900994C)
                                    } else {
                                        Color.Black.copy(alpha = 0.0f)
                                    },
                                onClick = onSetMarkerA
                            )

                            CompactButton(
                                text = "B",
                                containerColor =
                                    if (uiState.markerBSet) {
                                        Color(0x9900994C)
                                    } else {
                                        Color.Black.copy(alpha = 0.0f)
                                    },
                                onClick = onSetMarkerB
                            )

                            CompactButton(
                                text = "0",
                                onClick = onDisableABLoop
                            )

                        }



                    }
                }


                if (controlSubRowA) {



                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement =
                            Arrangement.spacedBy(
                                10.dp,
                                Alignment.CenterHorizontally
                            )
                    ) {



                        StatusText(
                            text = "br",
                            backgroundColor = if (gestureTool == GestureTool.EDGE_DETECTION) Color(0x9900994C) else Color.Transparent,
                            modifier = Modifier
                                .clickable { onToggleEdgeDetection() }
                        )

                        StatusText(
                            text = "ng",
                            modifier = Modifier
                                .clickable { onToggleNegative() }
                        )

                        StatusText(
                            text = "mh",
                            modifier = Modifier
                                .clickable { onToggleHorizontalMirror() }
                        )

                        StatusText(
                            text = "mv",
                            modifier = Modifier
                                .clickable {
                                    onToggleVerticalMirror()
                                    onRefreshFiles()
                                }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement =
                            Arrangement.spacedBy(
                                10.dp,
                                Alignment.CenterHorizontally
                            )
                    ) {



                        StatusText(
                            text = "noi",
                            backgroundColor = if (gestureTool == GestureTool.NOISE_REDUCTION) Color(0x9900994C) else Color.Transparent,
                            modifier = Modifier
                                .clickable { onToggleNoiseReduction() }
                        )

                        StatusText(
                            text = "nit",
                            backgroundColor = if (gestureTool == GestureTool.SHARPNESS) Color(0x9900994C) else Color.Transparent,
                            modifier = Modifier
                                .clickable { onToggleSharpness() }
                        )

                        StatusText(
                            text = "blr",
                            backgroundColor = if (gestureTool == GestureTool.BLUR) Color(0x9900994C) else Color.Transparent,
                            modifier = Modifier
                                .clickable { onToggleBlur() }
                        )

                        StatusText(
                            text = "sav",
                            backgroundColor = if (gestureTool == GestureTool.DEBAND) Color(0x9900994C) else Color.Transparent,
                            modifier = Modifier
                                .clickable { onToggleDeband() }
                        )


                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement =
                            Arrangement.spacedBy(
                                10.dp,
                                Alignment.CenterHorizontally
                            )
                    ) {

                        StatusText(
                            text = "Z",
                            backgroundColor =
                                if (gestureTool == GestureTool.ZOOM) {
                                    Color(0x9900994C)
                                } else {
                                    Color.Transparent
                                },
                            modifier = Modifier
                                .clickable {
                                    gestureTool =
                                        if (gestureTool == GestureTool.ZOOM) {
                                            GestureTool.NONE
                                        } else {
                                            GestureTool.ZOOM
                                        }
                                }
                        )

                        StatusText(
                            text = "B",
                            backgroundColor =
                                if (gestureTool == GestureTool.BRIGHTNESS) {
                                    Color(0x9900994C)
                                } else {
                                    Color.Transparent
                                },
                            modifier = Modifier
                                .clickable {
                                    gestureTool =
                                        if (gestureTool == GestureTool.BRIGHTNESS) {
                                            GestureTool.NONE
                                        } else {
                                            GestureTool.BRIGHTNESS
                                        }
                                }
                        )


                        StatusText(
                            text = "C",
                            backgroundColor =
                                if (gestureTool == GestureTool.CONTRAST) {
                                    Color(0x9900994C)
                                } else {
                                    Color.Transparent
                                },
                            modifier = Modifier
                                .clickable {
                                    gestureTool =
                                        if (gestureTool == GestureTool.CONTRAST) {
                                            GestureTool.NONE
                                        } else {
                                            GestureTool.CONTRAST
                                        }
                                }
                        )

                        StatusText(
                            text = "G",
                            backgroundColor =
                                if (gestureTool == GestureTool.GAMMA) {
                                    Color(0x9900994C)
                                } else {
                                    Color.Transparent
                                },
                            modifier = Modifier
                                .clickable {
                                    gestureTool =
                                        if (gestureTool == GestureTool.GAMMA) {
                                            GestureTool.NONE
                                        } else {
                                            GestureTool.GAMMA
                                        }
                                }
                        )

                        StatusText(
                            text = "S",
                            backgroundColor =
                                if (gestureTool == GestureTool.SATURATION) {
                                    Color(0x9900994C)
                                } else {
                                    Color.Transparent
                                },
                            modifier = Modifier
                                .clickable {
                                    gestureTool =
                                        if (gestureTool == GestureTool.SATURATION) {
                                            GestureTool.NONE
                                        } else {
                                            GestureTool.SATURATION
                                        }
                                }
                        )


                        StatusText(
                            text = "↻",
                            backgroundColor = if (gestureTool == GestureTool.ROTATION)
                                Color(0x9900994C) else Color.Transparent,
                            modifier = Modifier
                                .clickable {
                                    gestureTool = if (gestureTool == GestureTool.ROTATION)
                                        GestureTool.NONE else GestureTool.ROTATION
                                }
                        )

                        StatusText(
                            text = "0",
                            modifier = Modifier
                                .clickable {
                                    gestureTool = GestureTool.NONE
                                }
                        )
                    }
                }





                Column(
                    verticalArrangement =
                        Arrangement.spacedBy(10.dp)
                ) {

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement =
                            Arrangement.spacedBy(
                                10.dp,
                                Alignment.CenterHorizontally
                            )
                    ) {

                        StatusText(
                            text = "<<",
                            modifier = Modifier.clickable(onClick = onSeekBackward)
                        )

                        StatusText(
                            text = "+",
                            modifier = Modifier.clickable { onNextFile() }
                        )
                        StatusText(
                            text = "-",
                            modifier = Modifier.clickable { onPreviousFile() }
                        )

                        StatusText(
                            text = ">>",
                            modifier = Modifier.clickable(onClick = onSeekForward)
                        )

                    }


                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement =
                            Arrangement.spacedBy(
                                10.dp,
                                Alignment.CenterHorizontally
                            )
                    ) {



                        StatusText(
                            text = "<=",
                            modifier = Modifier.clickable(onClick = { onFrameBackward(SEEK_FRAMES_PLUS) })
                        )

                        StatusText(
                            text = "<",
                            modifier = Modifier.clickable(onClick = { onFrameBackward(SEEK_FRAMES) })
                        )

                        StatusText(
                            text = ">",
                            modifier = Modifier.clickable(onClick = { onFrameForward(SEEK_FRAMES) })
                        )

                        StatusText(
                            text = "=>",
                            modifier = Modifier.clickable(onClick = { onFrameForward(SEEK_FRAMES_PLUS) })
                        )
                    }

                }


                /*
                 * --------------------------------------------
                 * STATUS / INFO
                 * --------------------------------------------
                        // modifier = Modifier.clickable { controlsVisible = false }
                 */


                Row(
                    modifier = Modifier.fillMaxWidth(),

                    horizontalArrangement =
                        Arrangement.spacedBy( 10.dp, Alignment.CenterHorizontally),

                    verticalAlignment =
                        Alignment.CenterVertically
                ) {


                    StatusText(
                        text =
                            "%.2f".format(
                                uiState.position
                            ),
                        backgroundColor =
                            if (controlSubRowB) {
                                Color(0x9900994C)
                            } else {
                                Color.Transparent
                            },
                        modifier = Modifier.clickable {
                            controlSubRowB = !controlSubRowB
                        }
                    )


                    StatusText(
                        text =
                            "%.2f".format(
                                uiState.duration
                            ),
                        backgroundColor =
                            if (uiState.playing) {
                                Color(0x9900994C)
                            } else {
                                Color.Transparent
                            },

                        modifier = Modifier.clickable {
                            onTogglePlayPause()
                        }
                    )

                    StatusText(
                        text =
                            if (uiState.duration > 0.0) {
                                "%.1f%%".format(
                                    (uiState.position /
                                        uiState.duration) * 100.0
                                )
                            } else {
                                "0.0%"
                            },
                        backgroundColor =
                            if (controlSubRowC) {
                                Color(0x9900994C)
                            } else {
                                Color.Transparent
                            },
                        modifier = Modifier.clickable {
                            controlSubRowC = !controlSubRowC
                        }

                    )


                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),

                    horizontalArrangement = Arrangement.Center,

                    verticalAlignment =
                        Alignment.CenterVertically
                ) {

                    if (controlSubRowC) {
                        FeedbackButton(
                            text = "#",
                            status = uiState.thumbnailStatus,
                            onClick = { ahpConfirmationVisible = true }
                        )
                    }


                    StatusText(
                        text = "ff",
                        backgroundColor =
                            if (controlSubRowA) {
                                Color(0x9900994C)
                            } else {
                                Color.Transparent
                            },
                        modifier = Modifier.clickable {
                            controlSubRowA = !controlSubRowA
                        }
                    )


                    StatusText(
                        text = "%",
                        backgroundColor =
                            if (gestureTool == GestureTool.SEEK_PERCENT) {
                                Color(0x9900994C)
                            } else {
                                Color.Transparent
                            },
                        modifier = Modifier
                            .clickable {
                                gestureTool =
                                    if (gestureTool == GestureTool.SEEK_PERCENT) {
                                        GestureTool.NONE
                                    } else {
                                        GestureTool.SEEK_PERCENT
                                    }
                            }
                    )

                    StatusText(
                        text = "pp",
                        backgroundColor =
                            if (gestureTool == GestureTool.SEEK) {
                                Color(0x9900994C)
                            } else {
                                Color.Transparent
                            },
                        modifier = Modifier
                            .clickable {
                                gestureTool =
                                    if (gestureTool == GestureTool.SEEK) {
                                        GestureTool.NONE
                                    } else {
                                        GestureTool.SEEK
                                    }
                            }
                    )

                    StatusText(
                        text = "M",
                        backgroundColor =
                            if (controlSubRowE) {
                                Color(0x9900994C)
                            } else {
                                Color.Transparent
                            },
                        modifier = Modifier.clickable {
                            controlSubRowE = !controlSubRowE
                        }
                    )

                    StatusText(
                        text = "↻",
                        modifier =
                            Modifier.clickable {
                                onRotate()
                            }
                    )

                    StatusText(
                        text = "Z",
                        backgroundColor =
                            if (gestureTool == GestureTool.ZOOM) {
                                Color(0x9900994C)
                            } else {
                                Color.Transparent
                            },
                        modifier = Modifier
                            .clickable {
                                gestureTool =
                                    if (gestureTool == GestureTool.ZOOM) {
                                        GestureTool.NONE
                                    } else {
                                        GestureTool.ZOOM
                                    }
                            }
                    )

                    StatusText(
                        text = "()",
                        modifier = Modifier.clickable { onResetVideoAdjustments() }
                    )




                }


            }
        }
    }
// ${uiState.fileIndex + 1} / ${uiState.fileCount}

/*
 * ============================================================
 * BOTÃO COMPACTO
 * ============================================================
 */

@Composable
private fun FeedbackButton(
    text: String,
    status: OperationStatus,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val color = when (status) {
        OperationStatus.IDLE -> Color.Transparent
        OperationStatus.RUNNING -> Color(0xFF996600)
        OperationStatus.SUCCESS -> Color(0xFF00994C)
        OperationStatus.ERROR -> Color(0xFFB3261E)
    }
    StatusText(
        text = text,
        backgroundColor = color,
        modifier = Modifier.clickable(
            enabled = enabled && status != OperationStatus.RUNNING,
            onClick = onClick
        )
    )
}

@Composable
private fun CompactButton(
    text: String,
    onClick: () -> Unit,
    containerColor: Color = Color.Black.copy(alpha = 0.0f),
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {

    CompositionLocalProvider(
        LocalMinimumInteractiveComponentSize
            provides 0.dp
    ) {

        Button(
            onClick = onClick,
            enabled = enabled,

            modifier = modifier
                .height(28.dp),

            colors = ButtonDefaults.buttonColors(
                containerColor = containerColor,
                disabledContainerColor = containerColor,
                disabledContentColor = Color.White,
                contentColor =
                    Color.White
            ),

            contentPadding =
                PaddingValues(
                    horizontal = 8.dp,
                    vertical = 0.dp
                )
        ) {

            Text(
                text = text,
                fontSize = 16.sp,

                style = LocalTextStyle.current.copy(
                    shadow = Shadow(
                        color = Color.Black,
                        offset = Offset(0f, 0f),
                        blurRadius = 3f
                    )
                )

            )
        }
    }
}

@Composable
private fun StatusText(
    text: String,
    modifier: Modifier = Modifier,
    backgroundColor: Color = Color.Black.copy(alpha = 0.0f),
    maxLines: Int = 1,
    textAlign: TextAlign = TextAlign.Start
) {

    Text(
        text = text,
        fontSize = 16.sp,
        color = Color.White,
        maxLines = maxLines,
        textAlign = textAlign,

        style = LocalTextStyle.current.copy(
            shadow = Shadow(
                color = Color.Black,
                offset = Offset(0f, 0f),
                blurRadius = 3f
            )
        ),

        modifier = modifier
            .background(backgroundColor)
            .padding(
                horizontal = 8.dp,
        vertical = 5.dp
            )
    )
}
