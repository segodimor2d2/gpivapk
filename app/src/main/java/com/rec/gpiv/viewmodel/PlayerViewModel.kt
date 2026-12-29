package com.rec.gpiv.viewmodel
import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rec.gpiv.model.DEFAULT_CRF
import com.rec.gpiv.model.adjustedCrf
import com.rec.gpiv.model.ThumbnailEntry
import com.rec.gpiv.data.ThumbnailRepository
import kotlinx.coroutines.ensureActive
import com.rec.gpiv.model.CRF_RANGE
import com.rec.gpiv.model.PlayerUiState
import com.rec.gpiv.model.OperationStatus
import com.rec.gpiv.data.FolderRepository
import com.rec.gpiv.player.BackgroundPlaybackService
import com.rec.gpiv.player.FileEligibility
import com.rec.gpiv.player.FileItem
import com.rec.gpiv.player.FileList
import com.rec.gpiv.player.LocalFolderFiles
import com.rec.gpiv.player.MpvNative
import com.rec.gpiv.player.MpvPlayer
import com.rec.gpiv.player.PlayerEvent
import com.rec.gpiv.player.PlayerMediaSession
import com.rec.gpiv.player.VideoPlayer
import com.rec.gpiv.player.SEEK_GESTURE_SENSITIVITY
import com.rec.gpiv.player.SEEK_SECONDS
import com.rec.gpiv.player.FILE_JUMP
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.max
import kotlin.math.roundToLong

private const val KEY_SEEK_GESTURE_SENSITIVITY = "seek_gesture_sensitivity"
private const val KEY_CRF = "crf"
private const val KEY_SEEK_SECONDS = "seek_seconds"

class PlayerViewModel(
    application: Application
) : AndroidViewModel(application) {

    private val folderRepository = FolderRepository(application)

    private val tagsEnabled: Boolean
        get() = _uiState.value.tagsEnabled

    private val fileTags =
        mutableMapOf<String, String>()

    @Volatile
    private var keyframeCounterEnabled = false

    val mpvNative =
        MpvNative()

    private var videoFps = 30.0
    private var frameSyncPending = false

    private val player: VideoPlayer =
        MpvPlayer(
            application.contentResolver,
            mpvNative
        )

    private val markerController = PlayerMarkerController(player)

    private val fileList =
        FileList(
            application.contentResolver
        )

    private var pickerVideoLoaded = false

    private class MoveDestination(val sourceDirectory: File, val directory: File)

    private var moveDestination: MoveDestination? = null
    private var moveDirectoryCheck: Job? = null

    private var selectedUri: Uri? = null
        set(uri) {
            if (field == uri) return
            field = uri
            val destination = moveDestination ?: return
            if (uri == null) return
            val previousCheck = moveDirectoryCheck
            moveDirectoryCheck = viewModelScope.launch {
                previousCheck?.join()
                if (moveDestination !== destination) return@launch
                val directory = localParentDirectory(uri)
                if (moveDestination === destination && directory != destination.sourceDirectory) {
                    moveDestination = null
                }
            }
        }

    fun currentFileUri(): Uri? = selectedUri

    private var renamingFile = false
    private val hiddenExtensions = getApplication<Application>()
        .getSharedPreferences("hidden_file_extensions", android.content.Context.MODE_PRIVATE)

    fun toggleCurrentFileHidden() {
        val uri = selectedUri ?: return
        val name = _uiState.value.filename ?: return
        if (renamingFile) return
        renamingFile = true
        viewModelScope.launch {
            try {
                val (newUri, newName) = withContext(Dispatchers.IO) {
                    val hidden = name.startsWith(".")
                    val extension = if (!hidden) {
                        com.rec.gpiv.player.HiddenFileName.extension(name)
                    } else hiddenExtensions.getString(uri.toString(), null) ?: detectFileExtension(uri)
                    val targetName = com.rec.gpiv.player.HiddenFileName.toggle(name, extension)
                    check(fileList.all().none { it.uri != uri && it.name == targetName &&
                        displayFilePath(it.uri) == displayFilePath(uri) }) { "Já existe um arquivo com esse nome." }
                    val result = if (uri.scheme == "file") {
                        val source = java.io.File(requireNotNull(uri.path))
                        val target = java.io.File(source.parentFile, targetName)
                        check(!target.exists()) { "Já existe um arquivo com esse nome." }
                        check(source.renameTo(target)) { "Não foi possível renomear o arquivo." }
                        Uri.fromFile(target)
                    } else requireNotNull(DocumentsContract.renameDocument(
                        getApplication<Application>().contentResolver, uri, targetName
                    )) { "Não foi possível renomear o arquivo." }
                    hiddenExtensions.edit().remove(uri.toString()).apply {
                        if (!hidden) putString(result.toString(), extension)
                    }.commit()
                    result to targetName
                }
                fileList.replace(uri, newUri, newName)
                fileTags.remove(uri.toString())?.let { fileTags[newUri.toString()] = it }
                if (selectedUri == uri) {
                    selectedUri = newUri
                    if (pendingUri == uri) pendingUri = newUri
                    _uiState.update { it.copy(filename = newName, filePath = displayFilePath(newUri)) }
                }
            } catch (e: Exception) {
                android.widget.Toast.makeText(getApplication(),
                    e.message ?: "Não foi possível renomear o arquivo.", android.widget.Toast.LENGTH_LONG).show()
            } finally {
                renamingFile = false
            }
        }
    }

    private fun detectFileExtension(uri: Uri): String {
        val context = getApplication<Application>()
        val image = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            android.graphics.BitmapFactory.decodeStream(it, null, image)
        }
        val mime = image.outMimeType ?: run {
            val retriever = android.media.MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
            } finally {
                retriever.release()
            }
        }
        return requireNotNull(android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)) {
            "Não foi possível identificar a extensão do arquivo."
        }
    }

    private var fileSizeJob: Job? = null

    private fun updateFileSize(uri: Uri) {
        fileSizeJob?.cancel()
        _uiState.update { it.copy(fileSizeBytes = null) }
        fileSizeJob = viewModelScope.launch {
            val size = withContext(Dispatchers.IO) {
                runCatching {
                    if (uri.scheme == "file") {
                        java.io.File(requireNotNull(uri.path)).takeIf { it.isFile }?.length()
                    } else {
                        getApplication<Application>().contentResolver.query(
                            uri, arrayOf(OpenableColumns.SIZE), null, null, null
                        )?.use { cursor ->
                            val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (cursor.moveToFirst() && index >= 0 && !cursor.isNull(index)) {
                                cursor.getLong(index).takeIf { it >= 0 }
                            } else null
                        }
                    }
                }.getOrNull()
            }
            if (selectedUri == uri) _uiState.update { it.copy(fileSizeBytes = size) }
        }
    }

    private var surfaceReady = false

    private var pendingUri: Uri? = null

    private val seekPreferences = application.getSharedPreferences("player_seek", Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(
        PlayerUiState(
            compres = seekPreferences.getInt(KEY_CRF, DEFAULT_CRF).coerceIn(CRF_RANGE),
            seekpp = seekPreferences.getInt(KEY_SEEK_GESTURE_SENSITIVITY, SEEK_GESTURE_SENSITIVITY),
            seekvv = seekPreferences.getInt(KEY_SEEK_SECONDS, SEEK_SECONDS)
        )
    )

    val uiState: StateFlow<PlayerUiState> =
        _uiState.asStateFlow()

    private val playbackOwner = Any()
    private var playbackUiVisible = false
    private val mediaSession = PlayerMediaSession(
        application,
        onTogglePlayPause = ::togglePlaybackFromMediaSession,
        onNextFile = ::nextFile,
        onPreviousFile = ::previousFile
    )

    private fun togglePlaybackFromMediaSession() {
        val state = _uiState.value
        if (state.filename == null) return
        if (!state.playing) {
            BackgroundPlaybackService.acquire(getApplication<Application>(), playbackOwner)
        }
        togglePlayPause()
    }

    fun setPlaybackUiVisible(visible: Boolean) {
        playbackUiVisible = visible
        val state = _uiState.value
        updateBackgroundPlayback(state.filename, state.playing, state.loading)
    }

    private fun updateBackgroundPlayback(filename: String?, playing: Boolean, loading: Boolean) {
        val application = getApplication<Application>()
        if (filename == null || (!playing && !loading)) {
            BackgroundPlaybackService.release(application, playbackOwner)
        } else if (playing && playbackUiVisible) {
            BackgroundPlaybackService.acquire(application, playbackOwner)
        }
    }

    fun adjustSeekpp(step: Int) {
        val state = _uiState.updateAndGet { it.copy(seekpp = (it.seekpp + step).coerceAtLeast(10)) }
        seekPreferences.edit().putInt(KEY_SEEK_GESTURE_SENSITIVITY, state.seekpp).apply()
    }

    fun adjustSeekvv(step: Int) {
        val state = _uiState.updateAndGet { it.copy(seekvv = (it.seekvv + step).coerceAtLeast(1)) }
        seekPreferences.edit().putInt(KEY_SEEK_SECONDS, state.seekvv).apply()
    }

    fun resetSeekSettings() {
        seekPreferences.edit()
            .remove(KEY_SEEK_GESTURE_SENSITIVITY)
            .remove(KEY_SEEK_SECONDS)
            .apply()
        _uiState.update { it.copy(seekpp = SEEK_GESTURE_SENSITIVITY, seekvv = SEEK_SECONDS) }
        controls.resetVolume()
    }

    fun adjustVelocidade(step: Double) {
        val state = _uiState.updateAndGet { it.copy(velocidade = it.velocidade + step) }
        mpvNative.setPlaybackSpeed(state.velocidade)
    }

    fun adjustGrados(step: Int) {
        val state = _uiState.updateAndGet { it.copy(grados = (it.grados + step).mod(360)) }
        mpvNative.setPreviewRotation(state.grados)
    }

    private val thumbnailRepository = ThumbnailRepository(application.contentResolver, application.cacheDir)
    private var galleryJob: Job? = null

    private val ahpRepository = com.rec.gpiv.data.AhpRepository(application)
    private var ahpFolder: Uri? = null

    fun openThumbnailGallery() {
        if (_uiState.value.ahpBusy) return
        galleryJob?.cancel()
        val folder = fileList.getTagFolderUri() ?: return
        ahpFolder = folder
        _uiState.update { it.copy(galleryVisible = true, thumbnails = emptyList(), ahpValues = emptyList(),
            thumbnailSelection = emptyList(), ahpActive = false,
            ahpReady = false, ahpMessage = "Identificando imagens e vídeos…") }
        setOperationStatus(FeedbackOperation.THUMBNAILS, OperationStatus.RUNNING)
        galleryJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { ahpRepository.recover() }
                if (folder.scheme == "file") fileList.loadFromDirectory(java.io.File(requireNotNull(folder.path)))
                else fileList.loadFromTree(folder)
                val files = fileList.all()
                val persist = withContext(Dispatchers.IO) { thumbnailRepository.prepare(folder) }
                val entries = mutableListOf<ThumbnailEntry>()
                for (file in files) {
                    ensureActive()
                    val type = withContext(Dispatchers.IO) { ahpRepository.mediaType(file.uri) } ?: continue
                    val preview = withContext(Dispatchers.IO) { thumbnailRepository.thumbnail(file, persist) }
                    entries += ThumbnailEntry(file.uri, file.name, preview?.absolutePath, true, type, file.modifiedTime)
                    _uiState.update { it.copy(thumbnails = entries.toList()) }
                }
                _uiState.update { it.copy(ahpReady = true,
                    ahpMessage = if (entries.isEmpty()) "Nenhuma imagem ou vídeo nesta pasta." else null) }
                setOperationStatus(FeedbackOperation.THUMBNAILS, OperationStatus.SUCCESS)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(ahpMessage = e.message ?: "Falha ao preparar a avaliação.") }
                setOperationStatus(FeedbackOperation.THUMBNAILS, OperationStatus.ERROR)
            }
        }
    }

    fun closeThumbnailGallery() {
        if (_uiState.value.ahpBusy) return
        galleryJob?.cancel()
        setOperationStatus(FeedbackOperation.THUMBNAILS, OperationStatus.IDLE)
        _uiState.update { it.copy(galleryVisible = false, thumbnails = emptyList(), ahpReady = false) }
    }

    fun toggleThumbnailSelection(uri: Uri) {
        _uiState.update { state ->
            if (state.ahpBusy || state.ahpActive || state.thumbnails.none { it.uri == uri }) state
            else state.copy(thumbnailSelection = com.rec.gpiv.model.OrderedSelection.toggle(state.thumbnailSelection, uri))
        }
    }

    private fun selectedThumbnails(state: PlayerUiState): List<ThumbnailEntry> {
        return com.rec.gpiv.model.OrderedSelection.entries(state.thumbnails, state.thumbnailSelection, ThumbnailEntry::uri)
    }

    fun startSelectedAhp() {
        val state = _uiState.value
        val folder = ahpFolder ?: return
        val selected = selectedThumbnails(state)
        if (!state.ahpReady || state.ahpBusy || state.ahpActive || selected.isEmpty()) return
        _uiState.update { it.copy(ahpBusy = true) }
        viewModelScope.launch {
            try {
                val values = withContext(Dispatchers.IO) { ahpRepository.read(folder, selected) }
                _uiState.update { it.copy(ahpActive = true, ahpBusy = false, ahpValues = values, ahpMessage = null) }
                if (com.rec.gpiv.ahp.AhpRanking.pair(selected.size, values.size) == null) finishAhp()
            } catch (e: Exception) {
                _uiState.update { it.copy(ahpBusy = false, ahpMessage = e.message) }
            }
        }
    }

    fun renameSelectedThumbnails() = finishSelection(false)

    fun compareThumbnails(value: Int) {
        val state = _uiState.value
        if (!state.ahpReady || !state.ahpActive || state.ahpBusy || value !in -8..8) return
        val selected = selectedThumbnails(state)
        if (com.rec.gpiv.ahp.AhpRanking.pair(selected.size, state.ahpValues.size) == null) return
        val folder = ahpFolder ?: return
        val values = state.ahpValues + value
        _uiState.update { it.copy(ahpBusy = true) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { ahpRepository.save(folder, selected, values) }
                _uiState.update { it.copy(ahpValues = values, ahpBusy = false, ahpMessage = null) }
                if (com.rec.gpiv.ahp.AhpRanking.pair(selected.size, values.size) == null) finishAhp()
            } catch (e: Exception) {
                _uiState.update { it.copy(ahpBusy = false, ahpMessage = e.message) }
            }
        }
    }

    fun finishAhp() = finishSelection(true)

    private fun finishSelection(useAhp: Boolean) {
        val state = _uiState.value
        val folder = ahpFolder ?: return
        val selected = selectedThumbnails(state)
        if (!state.ahpReady || state.ahpBusy || selected.isEmpty() || useAhp != state.ahpActive) return
        if (useAhp && com.rec.gpiv.ahp.AhpRanking.pair(selected.size, state.ahpValues.size) != null) return
        _uiState.update { it.copy(ahpBusy = true, ahpMessage = "Renomeando arquivos…") }
        viewModelScope.launch {
            try {
                val (renamed, consistency) = withContext(Dispatchers.IO) {
                    if (useAhp) ahpRepository.finish(folder, selected, state.ahpValues)
                    else ahpRepository.renameOrdered(folder, selected) to "Ordem selecionada aplicada."
                }
                val cleanupError = withContext(Dispatchers.IO) {
                    runCatching { thumbnailRepository.cleanup(folder, state.thumbnails) }.exceptionOrNull()
                }
                if (fileList.getTagFolderUri() == folder) {
                    if (folder.scheme == "file") fileList.loadFromDirectory(java.io.File(requireNotNull(folder.path)))
                    else fileList.loadFromTree(folder)
                    reloadTags()
                    firstFile()
                }
                _uiState.update { it.copy(ahpBusy = false, ahpReady = false, ahpActive = false,
                    thumbnailSelection = emptyList(), thumbnails = emptyList(),
                    ahpMessage = "${renamed.size} arquivos renomeados. $consistency" +
                        (cleanupError?.let { error -> "\nMiniaturas mantidas: ${error.message}" } ?: "")) }
                setOperationStatus(FeedbackOperation.THUMBNAILS, OperationStatus.SUCCESS)
            } catch (e: Exception) {
                _uiState.update { it.copy(ahpBusy = false, ahpMessage = e.message ?: "Erro ao renomear arquivos.") }
                setOperationStatus(FeedbackOperation.THUMBNAILS, OperationStatus.ERROR)
            }
        }
    }

    private val lisTags = mutableListOf<String>()

    private enum class FeedbackOperation { SCREENSHOT_MPV, SCREENSHOT, CUT, COPY_CUT, CRF, ROTATION, JOIN, MAKE_FOLDERS, MOVE_TAGS, THUMBNAILS }
    private val feedbackTimers = mutableMapOf<FeedbackOperation, Job>()

    private fun setOperationStatus(operation: FeedbackOperation, status: OperationStatus) {
        feedbackTimers.remove(operation)?.cancel()
        updateOperationStatus(operation, status)
        if (status == OperationStatus.SUCCESS || status == OperationStatus.ERROR) {
            feedbackTimers[operation] = viewModelScope.launch {
                delay(if (operation == FeedbackOperation.THUMBNAILS) 2_000 else 2_00)
                updateOperationStatus(operation, OperationStatus.IDLE)
                feedbackTimers.remove(operation)
            }
        }
    }

    private fun updateOperationStatus(operation: FeedbackOperation, status: OperationStatus) {
        _uiState.update {
            when (operation) {
                FeedbackOperation.SCREENSHOT_MPV -> it.copy(screenshotMpvStatus = status)
                FeedbackOperation.SCREENSHOT -> it.copy(screenshotStatus = status)
                FeedbackOperation.CRF -> it.copy(crfStatus = status)
                FeedbackOperation.CUT -> it.copy(cutStatus = status)
                FeedbackOperation.COPY_CUT -> it.copy(copyCutStatus = status)
                FeedbackOperation.ROTATION -> it.copy(rotationExportStatus = status)
                FeedbackOperation.JOIN -> it.copy(joinStatus = status)
                FeedbackOperation.MAKE_FOLDERS -> it.copy(makeFoldersStatus = status)
                FeedbackOperation.MOVE_TAGS -> it.copy(moveTagsStatus = status)
                FeedbackOperation.THUMBNAILS -> it.copy(thumbnailStatus = status)
            }
        }
    }

    private val tagFiles = TagFileManager(
        contentResolver = application.contentResolver,
        currentTreeUri = { fileList.getTagFolderUri() },
        currentFile = { fileList.current() },
        currentIndex = { fileList.currentIndex() },
        tags = lisTags,
        fileTags = fileTags,
        onFileTagChanged = { tag ->
            _uiState.update { it.copy(fileTag = tag) }
        }
    )



    fun makeTagFolders() = runTagOperation(move = false)

    fun testSaveFileTag(tag: String) {
        if (_uiState.value.movingTaggedFiles) return
        tagFiles.testSaveFileTag(tag)
        syncTagsWithUiState()
    }

    fun testMoveTags() = runTagOperation(move = true)

    private fun runTagOperation(move: Boolean) {
        if (_uiState.value.movingTaggedFiles) return
        val operation = if (move) FeedbackOperation.MOVE_TAGS else FeedbackOperation.MAKE_FOLDERS
        val folder = fileList.getTagFolderUri()
        if (folder == null) {
            setOperationStatus(operation, OperationStatus.ERROR)
            return
        }
        val file = fileList.current()
        val index = fileList.currentIndex()
        // The worker owns its collections and keeps the original folder even
        // when the user navigates elsewhere during a long move.
        val movedTags = lisTags.toMutableList()
        val movedFileTags = fileTags.toMutableMap()
        val worker = TagFileManager(
            contentResolver = getApplication<Application>().contentResolver,
            currentTreeUri = { folder },
            currentFile = { file },
            currentIndex = { index },
            tags = movedTags,
            fileTags = movedFileTags,
            onFileTagChanged = {}
        )
        setOperationStatus(operation, OperationStatus.RUNNING)
        _uiState.update { it.copy(movingTaggedFiles = true) }
        viewModelScope.launch {
            try {
                val success = withContext(Dispatchers.IO) {
                    val result = if (move) worker.testMoveTags() else worker.makeTagFolders()
                    worker.loadLisTags(folder)
                    result
                }
                setOperationStatus(operation, if (success) OperationStatus.SUCCESS else OperationStatus.ERROR)
                if (fileList.getTagFolderUri() == folder && tagsEnabled) {
                    lisTags.clear()
                    lisTags.addAll(movedTags)
                    fileTags.clear()
                    fileTags.putAll(movedFileTags)
                    _uiState.update {
                        it.copy(
                            tags = lisTags.toList(),
                            fileTag = fileList.current()?.uri?.toString()?.let(fileTags::get)
                        )
                    }
                }
                if (move && fileList.getTagFolderUri() == folder) {
                    refreshFiles()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                setOperationStatus(operation, OperationStatus.ERROR)
            } finally {
                _uiState.update { it.copy(movingTaggedFiles = false) }
            }
        }
    }

    private fun reloadTags() {
        fileTags.clear()
        lisTags.clear()
        if (tagsEnabled) {
            fileList.getTagFolderUri()?.let {
                tagFiles.ensureGpivTagsFile(it)
                tagFiles.loadLisTags(it)
            }
        }
        syncTagsWithUiState()
    }

    private fun syncTagsWithUiState() {
        _uiState.update { it.copy(tags = lisTags.toList()) }
    }

    init {

        observePlayerEvents()
        viewModelScope.launch {
            uiState.map { Triple(it.filename, it.playing, it.loading) }
                .distinctUntilChanged()
                .collect { (filename, playing, loading) ->
                    mediaSession.update(filename, playing)
                    updateBackgroundPlayback(filename, playing, loading)
                }
        }

        player.initialize(
            application.cacheDir.absolutePath
        )
    }

    fun setTagsEnabled(
        enabled: Boolean
    ) {
        if (_uiState.value.movingTaggedFiles) return

        if (!enabled) {

            fileTags.clear()

            _uiState.update {
                it.copy(
                    tagsEnabled = false,
                    fileTag = null,
                    tags = emptyList()
                )
            }

            return
        }

        _uiState.update {
            it.copy(
                tagsEnabled = true
            )
        }

        val treeUri =
            fileList.getTagFolderUri()
                ?: return

        // tagsEnabled=true sempre garante a estrutura SAF antes da leitura.
        tagFiles.ensureGpivTagsFile(treeUri)
        tagFiles.loadLisTags(treeUri)
        syncTagsWithUiState()

        val currentFile =
            fileList.current()
                ?: return

        val fileTag =
            tagFiles.readFileTag(
                treeUri,
                currentFile.uri
            )

        _uiState.update {
            it.copy(
                fileTag = fileTag
            )
        }
    }

    fun onSurfaceReady() {

        println(
            "PlayerViewModel: Surface pronta"
        )

        surfaceReady = true

        val uri =
            pendingUri

        if (uri != null) {

            println(
                "PlayerViewModel: carregando URI pendente = $uri"
            )

            pendingUri = null

            player.load(uri)
        }
    }

    private var incomingFileJob: Job? = null
    private var folderNavigationJob: Job? = null

    fun onVideoSelected(uri: Uri) = handleIncomingUri(uri)

    fun onLocalFolderSelected(
        directory: java.io.File,
        selectedFile: java.io.File? = null,
        includeSubfolders: Boolean = false,
        maxFilesPerSubfolder: Int? = null
    ) {
        folderNavigationJob?.cancel()
        incomingFileJob?.cancel()
        fileList.loadFromDirectory(directory, includeSubfolders, maxFilesPerSubfolder)
        _uiState.update { it.copy(fileTag = null, tags = emptyList(), fileIndex = -1, fileCount = fileList.size()) }
        reloadTags()
        if (selectedFile != null) load(Uri.fromFile(selectedFile)) else firstFile()
    }

    fun openAdjacentFolder(offset: Int) {
        val folderUri = fileList.getTagFolderUri()?.takeIf { it.scheme == "file" } ?: return
        val directory = File(folderUri.path ?: return)
        val parent = directory.parentFile ?: return

        folderNavigationJob?.cancel()
        folderNavigationJob = viewModelScope.launch {
            val destination = withContext(Dispatchers.IO) {
                val siblings = parent.listFiles().orEmpty()
                    .filter { it.isDirectory && it.canRead() }
                    .sortedWith(LocalFolderFiles.browserOrder)
                val index = siblings.indexOf(directory)
                if (index >= 0) siblings.getOrNull(index + offset) else null
            }
            if (destination != null && fileList.getTagFolderUri() == folderUri) {
                folderNavigationJob = null
                onLocalFolderSelected(destination)
            }
        }
    }

    fun refreshFiles() {
        val folder = fileList.getTagFolderUri() ?: return
        incomingFileJob?.cancel()
        val currentUri = selectedUri
        if (folder.scheme == "file") {
            fileList.loadFromDirectory(java.io.File(requireNotNull(folder.path)))
        } else {
            fileList.loadFromTree(folder)
        }
        reloadTags()
        if (currentUri != null && fileList.setCurrent(currentUri)) {
            val current = requireNotNull(fileList.current())
            updateFileSize(current.uri)
            _uiState.update { it.copy(
                filename = current.name,
                filePath = displayFilePath(current.uri),
                fileIndex = fileList.currentIndex(),
                fileCount = fileList.size(),
                fileTag = if (tagsEnabled) tagFiles.readFileTag(folder, current.uri) else null
            ) }
        } else {
            firstFile()
        }
    }

    fun currentFilePath(): String? {
        val folder = currentFolderPath() ?: return null
        val filename = _uiState.value.filename ?: return null
        return folder + filename
    }

    fun currentFolderPath(): String? = selectedUri?.let { uri ->
        displayFilePath(uri).trimEnd('/') + "/"
    }

    fun currentLocalFolder(): File? = selectedUri?.let { uri ->
        val path = File(resolveFilePath(uri))
        if (path.isAbsolute) path.parentFile else null
    }

    private fun resolveFilePath(uri: Uri): String =
        if (uri.scheme == "file") uri.path ?: uri.toString()
        else if (uri.authority == "com.android.externalstorage.documents") {
            val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
            if (id != null && id.contains(':')) {
                val volume = id.substringBefore(':')
                val root = if (volume == "primary") "/storage/emulated/0" else "/storage/$volume"
                "$root/${id.substringAfter(':')}"
            } else uri.toString()
        } else uri.toString()

    private fun displayFilePath(uri: Uri): String {
        val folder = resolveFilePath(uri).substringBeforeLast('/', "")
        return when {
            folder == "/storage/emulated/0" -> "/"
            folder.startsWith("/storage/emulated/0/") -> folder.removePrefix("/storage/emulated/0")
            else -> folder.ifEmpty { "/" }
        }
    }

    private fun clearCurrentFile() {
        player.pause()
        selectedUri = null
        pendingUri = null
        markerController.clear()
        _uiState.update { it.copy(
            filename = null, filePath = null, fileSizeBytes = null, fileTag = null, fileIndex = -1, fileCount = 0,
            playing = false, loading = false, position = 0.0, duration = 0.0,
            currentFrame = 0L, previousKeyframeFrame = null,
            markerASet = false, markerBSet = false
        ) }
    }

    fun onFolderSelected(uri: Uri) {
        folderNavigationJob?.cancel()
        incomingFileJob?.cancel()
        folderRepository.saveFolder(uri)
        loadFolder(uri)
        firstFile()
    }

    fun handleIncomingUri(uri: Uri) {
        folderNavigationJob?.cancel()
        incomingFileJob?.cancel()
        incomingFileJob = viewModelScope.launch {
            val localFile = withContext(Dispatchers.IO) { folderRepository.findLocalFile(uri) }
            val incomingName = localFile?.name ?: tagFiles.getFileName(uri)
            if (FileEligibility.isMarkdown(incomingName) ||
                FileEligibility.isMarkdown(uri.lastPathSegment.orEmpty())) return@launch
            // Limpa a pasta anterior para nunca abrir outro arquivo com o mesmo nome.
            fileList.clear()
            _uiState.update { it.copy(fileTag = null, tags = emptyList(), fileIndex = -1, fileCount = 0) }
            if (localFile != null) {
                fileList.loadFromDirectory(requireNotNull(localFile.parentFile))
                reloadTags()
                load(Uri.fromFile(localFile))
            } else {
                folderRepository.findMatchingFolder(uri)?.let(::loadFolder)
                load(uri)
            }
        }
    }

    private fun observePlayerEvents() {

        viewModelScope.launch {

            player.events.collect { event ->
                if (selectedUri == null) return@collect

                when (event) {

                  is PlayerEvent.TimePositionChanged -> {

                      val frame =
                          (event.position * videoFps)
                              .roundToLong()
                      val frameChanged = frame != _uiState.value.currentFrame

                      frameSyncPending = false

                      _uiState.value =
                          _uiState.value.copy(
                              position = event.position,
                              currentFrame = frame
                          )

                      if (keyframeCounterEnabled && frameChanged) {
                          updatePreviousKeyframeCounter(frame)
                      }

                      if (markerController.onPositionChanged(event.position)) {
                          println(
                              "PlayerViewModel: B atingido, voltando para A"
                          )
                          frameSyncPending = true
                      }
                    }

                    is PlayerEvent.FrameNumberChanged -> {
                      // Ignorado.
                    }

                    is PlayerEvent.DurationChanged -> {

                        _uiState.value =
                            _uiState.value.copy(
                                duration = event.duration
                            )
                    }

                    is PlayerEvent.VideoFpsChanged -> {
                        videoFps = event.fps

                        println(
                            "PlayerViewModel: video FPS = $videoFps"
                        )
                    }

                    is PlayerEvent.PauseChanged -> {

                        _uiState.value =
                            _uiState.value.copy(
                                playing = !event.paused
                            )

                    }

                    is PlayerEvent.FilenameChanged -> {

                        /*
                         * Quando existe uma lista de arquivos carregada,
                         * o nome oficial vem do FileItem.
                         *
                         * O mpv pode informar um filename diferente
                         * quando o vídeo foi aberto através de FD/URI.
                         * Não devemos deixar esse evento sobrescrever
                         * o nome real obtido pelo SAF.
                         */
                        if (
                            selectedUri != null &&
                            fileList.size() == 0 &&
                            !pickerVideoLoaded
                        ) {

                            _uiState.value =
                                _uiState.value.copy(
                                    filename = event.filename
                                )
                        }
                    }

                    is PlayerEvent.LoadingChanged -> {

                        _uiState.value =
                            _uiState.value.copy(
                                loading = event.loading
                            )
                    }
                }
            }
        }
    }

    fun load(uri: Uri) {

        /*
         * Primeiro tentamos encontrar o arquivo na FileList
         * através do Document ID.
         *
         * Isso funciona quando a URI recebida também é uma
         * URI SAF/DocumentsContract.
         */
        var fileFromList =
            fileList
                .all()
                .firstOrNull { file ->
                    if (uri.scheme == "file") file.uri == uri else try {
                        file.uri.authority == uri.authority && DocumentsContract.getDocumentId(file.uri) ==
                            DocumentsContract.getDocumentId(uri)
                    } catch (e: Exception) {
                        false
                    }
                }

        /*
         * Se encontramos o arquivo na FileList, usamos a URI SAF
         * oficial criada a partir da pasta autorizada.
         *
         * Caso contrário, mantemos a URI original.
         */
        val loadUri =
            fileFromList?.uri ?: uri

        val filename =
            fileFromList?.name
                ?: if (uri.scheme == "file") java.io.File(requireNotNull(uri.path)).name else tagFiles.getFileName(uri)

        if (FileEligibility.isMarkdown(filename) ||
            FileEligibility.isMarkdown(uri.lastPathSegment.orEmpty())) return

        println(
            "PlayerViewModel: URI recebida = $uri"
        )

        println(
            "PlayerViewModel: URI usada para carregar = $loadUri"
        )

        println(
            "PlayerViewModel: arquivo = $filename"
        )

        selectedUri =
            loadUri
        updateFileSize(loadUri)

        pickerVideoLoaded =
            true

        /*
         * Sincroniza o currentIndex com o arquivo encontrado
         * na FileList.
         */
        val found =
            fileList.setCurrent(loadUri)

        _uiState.value =
            _uiState.value.copy(
                filename = filename,
                filePath = displayFilePath(loadUri),
                fileTag = if (tagsEnabled) fileTags[loadUri.toString()] else null,
                fileIndex = fileList.currentIndex(),
                fileCount = fileList.size(),
                playing = false,
                loading = true,
                position = 0.0,
                duration = 0.0
            )

        if (surfaceReady) {

            player.load(loadUri)

        } else {

            pendingUri = loadUri
        }
    }

    fun loadFolder(
        uri: Uri
    ) {

        println(
            "PlayerViewModel: carregando pasta = $uri"
        )

        val loaded =
            fileList.loadFromTree(
                uri
            )

        if (loaded && tagsEnabled) {
            tagFiles.ensureGpivTagsFile(uri)
            tagFiles.loadLisTags(uri)
            syncTagsWithUiState()
        }

        val currentUri =
            selectedUri

        if (
            loaded &&
            currentUri != null
        ) {

            val found =
                fileList.setCurrent(
                    currentUri
                )

            if (found) {

                val currentFile =
                    fileList.current()

                if (currentFile != null) {

                    val fileTag =
                        if (tagsEnabled) {
                            tagFiles.readFileTag(
                                uri,
                                currentFile.uri
                            )
                        } else {
                            ""
                        }

                    _uiState.value =
                        _uiState.value.copy(
                            filename = currentFile.name,
                            filePath = displayFilePath(currentFile.uri),
                            fileTag = fileTag,
                            fileIndex = fileList.currentIndex(),
                            fileCount = fileList.size()
                        )
                }
            }

        }
    }

    private val mediaExport = MediaExportManager(
        contentResolver = application.contentResolver,
        cacheDir = application.cacheDir,
        player = player,
        scope = viewModelScope,
        currentTreeUri = { fileList.getCurrentTreeUri() },
        currentFileName = { _uiState.value.filename },
        currentFileUri = { fileList.current()?.uri },
        onScreenshotStatus = { mpv, status ->
            setOperationStatus(
                if (mpv) FeedbackOperation.SCREENSHOT_MPV else FeedbackOperation.SCREENSHOT,
                status
            )
        }
    )

    private val cutController = PlayerCutController(
        player = player,
        cacheDir = application.cacheDir,
        scope = viewModelScope,
        currentTreeUri = { fileList.getTagFolderUri() },
        mediaExport = mediaExport,
        currentFileName = { _uiState.value.filename },
        onStatus = { copyPackets, status ->
            setOperationStatus(if (copyPackets) FeedbackOperation.COPY_CUT else FeedbackOperation.CUT, status)
        }
    )

    private val trashManager = FileTrashManager(
        resolver = application.contentResolver,
        currentTreeUri = { fileList.getCurrentTreeUri() }
    )

    private fun getTrashUri(): Uri? = trashManager.findTrashUri()

    fun testTrashUri() {
        println("PlayerViewModel: testTrashUri = ${getTrashUri()}")
    }

    private fun moveToTrash(uri: Uri): Boolean =
        trashManager.moveToTrash(uri)

    private suspend fun localParentDirectory(uri: Uri): File? = withContext(Dispatchers.IO) {
        folderRepository.findLocalFile(uri)?.parentFile
    }

    suspend fun initialMoveDirectory(uri: Uri): File? {
        moveDirectoryCheck?.join()
        val sourceDirectory = localParentDirectory(uri)
        val destination = moveDestination
        return if (destination != null && destination.sourceDirectory == sourceDirectory &&
            withContext(Dispatchers.IO) { destination.directory.isDirectory && destination.directory.canRead() }
        ) destination.directory else sourceDirectory
    }

    suspend fun moveCurrentFile(uri: Uri, directory: File): String {
        if (selectedUri != uri) return "O arquivo aberto mudou. Selecione o destino novamente."
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val source = folderRepository.findLocalFile(uri)
                    ?: error("Não foi possível acessar o arquivo local.")
                val sourceDirectory = requireNotNull(source.parentFile)
                com.rec.gpiv.data.LocalFileMover.move(source, directory) to sourceDirectory
            }
        }
        val (destination, sourceDirectory) = result.getOrElse {
            return "Não foi possível mover: ${it.message}"
        }
        fileTags.remove(uri.toString())
        if (selectedUri == uri) {
            moveDestination = MoveDestination(sourceDirectory, directory)
            player.pause()
            val next = fileList.remove(uri)
            selectedUri = null
            pendingUri = null
            markerController.clear()
            if (next != null) updateCurrentFileState(next)
            else clearCurrentFile()
        } else {
            fileList.remove(uri)
        }
        return "Movido para ${destination.absolutePath}"
    }

    fun deleteFile(permanent: Boolean): Boolean {
        val uri = selectedUri ?: return false

        if (!permanent && !moveToTrash(uri)) {
            return false
        }

        if (!permanent) {
            player.pause()
            val nextFile = fileList.remove(uri)
            selectedUri = null
            pendingUri = null
            markerController.clear()

            if (nextFile != null) {
                updateCurrentFileState(nextFile)
            } else {
                _uiState.value = _uiState.value.copy(
                    filename = "Nenhum arquivo",
                    filePath = null,
                    fileSizeBytes = null,
                    fileTag = null,
                    playing = false,
                    loading = false,
                    position = 0.0,
                    duration = 0.0,
                    fileIndex = 0,
                    fileCount = 0
                )
            }
            return true
        }

        println("PlayerViewModel: apagando arquivo = $uri")
        player.pause()
        val deleted = trashManager.deletePermanently(uri)

        if (!deleted) {
            return false
        }

        val nextFile = fileList.remove(uri)
        selectedUri = null
        pendingUri = null
        markerController.clear()

        if (nextFile != null) {
            updateCurrentFileState(nextFile)
        } else {
            _uiState.value = _uiState.value.copy(
                filename = "Nenhum arquivo",
                    filePath = null,
                    fileSizeBytes = null,
                fileTag = null,
                playing = false,
                loading = false,
                position = 0.0,
                duration = 0.0,
                fileIndex = 0,
                fileCount = 0
            )
        }

        return true
    }

    private fun updateCurrentFileState(
        file: FileItem
    ) {
        if (file.uri.scheme == "file") {
            _uiState.update { it.copy(fileTag = if (tagsEnabled) fileTags[file.uri.toString()] else null) }
            load(file.uri)
            return
        }

        val treeUri =
            fileList.getCurrentTreeUri()
                ?: return

        selectedUri =
            file.uri
        updateFileSize(file.uri)

        val fileTag =
            if (tagsEnabled) {
                            tagFiles.readFileTag(
                    treeUri,
                    file.uri
                )
            } else {
                ""
            }

        _uiState.value =
            _uiState.value.copy(
                filename = file.name,
                filePath = displayFilePath(file.uri),
                fileTag = fileTag,
                fileIndex = fileList.currentIndex(),
                fileCount = fileList.size(),
                loading = true,
                position = 0.0,
                duration = 0.0
            )

        player.load(
            file.uri
        )
    }

    fun nextFile() {

        val file =
            fileList.next()

        if (file == null) {

            println(
                "PlayerViewModel: já está no último arquivo"
            )

            return
        }

        updateCurrentFileState(file)
    }

    fun previousFile() {

        val file =
            fileList.previous()

        if (file == null) {

            println(
                "PlayerViewModel: já está no primeiro arquivo"
            )

            return
        }

        updateCurrentFileState(file)
    }

    fun firstFile() {

        val file =
            fileList.first()

        if (file == null) {
            println(
                "PlayerViewModel: lista vazia"
            )
            clearCurrentFile()
            return
        }

        updateCurrentFileState(file)
    }

    fun lastFile() {

        val file =
            fileList.last()

        if (file == null) {
            println(
                "PlayerViewModel: lista vazia"
            )
            return
        }

        updateCurrentFileState(file)
    }

    fun jumpFiles(offset: Int) {

        val file =
            fileList.jump(offset)

        if (file == null) {
            println(
                "PlayerViewModel: não foi possível pular arquivos"
            )
            return
        }

        updateCurrentFileState(file)
    }

    fun jumpFilesForward() {
        jumpFiles(FILE_JUMP)
    }

    fun jumpFilesBackward() {
        jumpFiles(-FILE_JUMP)
    }

    fun togglePlayPause() {

        if (_uiState.value.playing) {
            pause()
        } else {
            play()
        }
    }

    private fun play() {

        keyframeCounterEnabled = false

        _uiState.update {
            it.copy(previousKeyframeFrame = null)
        }

        if (
            markerController.markerA() != null &&
            markerController.markerB() != null &&
            markerController.markerA()!!.position < markerController.markerB()!!.position
        ) {
            println(
                "PlayerViewModel: A/B loop ON " +
                "A=${markerController.markerA()!!.position} " +
                "B=${markerController.markerB()!!.position}"
            )
        }

        markerController.startPlayback()
    }

    private fun pause() {

        player.pause()
    }

    fun seekBackward() {
        frameSyncPending = true
        player.seekBackward(_uiState.value.seekvv.toDouble())
    }

    fun seekForward() {
        frameSyncPending = true
        player.seekForward(_uiState.value.seekvv.toDouble())
    }

    fun seekTo(position: Double) {
        frameSyncPending = true
        player.seekTo(position)
    }

    fun setMarkerA() {
        markerController.setA(FrameMarker(
            frame = _uiState.value.currentFrame,
            position = _uiState.value.position
        ))
        _uiState.value = _uiState.value.copy(markerASet = true)
        keyframeCounterEnabled = true
        updatePreviousKeyframeCounter(
            _uiState.value.currentFrame
        )

        println(
            "PlayerViewModel: A = frame=${markerController.markerA()?.frame}, position=${markerController.markerA()?.position}"
        )
    }

    fun setMarkerB() {
        markerController.setB(FrameMarker(
            frame = _uiState.value.currentFrame,
            position = _uiState.value.position
        ))
        _uiState.value = _uiState.value.copy(markerBSet = true)
        keyframeCounterEnabled = true
        updatePreviousKeyframeCounter(
            _uiState.value.currentFrame
        )

        println(
            "PlayerViewModel: B = frame=${markerController.markerB()?.frame}, position=${markerController.markerB()?.position}"
        )
    }

    fun testCurrentCut(crop: com.rec.gpiv.model.CropRegion? = null) {
        val markers = markerController.markersForCut()
        clearABMarkers()
        cutController.testCurrentCut(markers, crop = crop)
    }
    fun testCurrentCopyCut() {
        val markers = markerController.markersForCut()
        clearABMarkers()
        cutController.testCurrentCut(markers, copyPackets = true)
    }

    fun toggleABLoop() {
        if (markerController.markerA() != null && markerController.markerB() != null) {
            markerController.enableLoop()
            println("PlayerViewModel: A/B loop ON")
        }
    }

    fun disableABLoop() {
        clearABMarkers()
        println("PlayerViewModel: A/B loop OFF e marcadores limpos")
    }

    private fun clearABMarkers() {
        markerController.clear()
        _uiState.value =
            _uiState.value.copy(
                markerASet = false,
                markerBSet = false
            )
    }

    fun frameForward(frames: Int) {

        player.frameForward(frames)

        _uiState.update {
            it.copy(
                currentFrame =
                    it.currentFrame + frames
            )
        }

        keyframeCounterEnabled = true
        updatePreviousKeyframeCounter(
            _uiState.value.currentFrame
        )
    }

    fun frameBackward(frames: Int) {

        player.frameBackward(frames)

        _uiState.update {
            it.copy(
                currentFrame =
                    maxOf(
                        0L,
                        it.currentFrame - frames
                    )
            )
        }

        keyframeCounterEnabled = true
        updatePreviousKeyframeCounter(
            _uiState.value.currentFrame
        )
    }

    private fun updatePreviousKeyframeCounter(
        frame: Long
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val keyframe =
                player.findPreviousKeyframeFrame(frame)

            _uiState.update { state ->
                if (
                    keyframeCounterEnabled &&
                    state.currentFrame == frame
                ) {
                    state.copy(
                        previousKeyframeFrame = keyframe
                    )
                } else {
                    state
                }
            }
        }
    }

    internal data class JoinSource(val uri: Uri, val folder: Uri, val name: String)

    internal fun joinSource(): JoinSource? {
        val state = _uiState.value
        if (state.joinStatus == OperationStatus.RUNNING || state.loading || state.duration <= 0 ||
            !mpvNative.hasCurrentVideoTrack()
        ) return null
        val uri = selectedUri ?: return null
        val name = state.filename ?: return null
        val folder = fileList.getTagFolderUri() ?: currentLocalFolder()?.let(Uri::fromFile)
        return JoinSource(uri, folder ?: return null, name)
    }

    internal fun joinVideos(source: JoinSource, second: Uri, onResult: (String) -> Unit) {
        if (_uiState.value.joinStatus == OperationStatus.RUNNING) return
        setOperationStatus(FeedbackOperation.JOIN, OperationStatus.RUNNING)
        viewModelScope.launch {
            val result = try {
                mediaExport.exportJoinedVideos(source.uri, second, source.folder, source.name, mpvNative::joinVideos)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("PlayerViewModel", "Erro ao juntar vídeos", e)
                "Não foi possível salvar o vídeo unido."
            }
            if (result == null) {
                if (fileList.getTagFolderUri() == source.folder) refreshFiles()
                setOperationStatus(FeedbackOperation.JOIN, OperationStatus.SUCCESS)
            } else {
                setOperationStatus(FeedbackOperation.JOIN, OperationStatus.ERROR)
            }
            onResult(result ?: "Vídeos unidos na pasta do primeiro vídeo.")
        }
    }

    fun adjustCrf(step: Int) {
        val state = _uiState.updateAndGet { it.adjustedCrf(step) }
        seekPreferences.edit().putInt(KEY_CRF, state.compres).apply()
    }

    fun compressCurrentVideo() {
        val state = _uiState.value
        if (state.crfStatus == OperationStatus.RUNNING || state.duration <= 0) return
        val source = selectedUri ?: return
        val name = state.filename ?: return
        val app = getApplication<Application>()
        val folder = if (source.scheme == "file") {
            source.path?.let { File(it).parentFile }?.let(Uri::fromFile)
        } else fileList.getCurrentTreeUri()
        _uiState.update { it.copy(crfProgress = 0) }
        setOperationStatus(FeedbackOperation.CRF, OperationStatus.RUNNING)
        viewModelScope.launch {
            val message = try {
                requireNotNull(folder) { "Abra a pasta do vídeo para salvar a cópia." }
                val result = mediaExport.exportCrf(source, folder, name, state.compres, app.applicationInfo.nativeLibraryDir) { percent ->
                    _uiState.update { it.copy(crfProgress = percent) }
                }
                setOperationStatus(FeedbackOperation.CRF, OperationStatus.SUCCESS)
                "CRF ${state.compres} concluído — $result"
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("PlayerViewModel", "Erro na compressão CRF", e)
                setOperationStatus(FeedbackOperation.CRF, OperationStatus.ERROR)
                e.message ?: "Falha ao comprimir vídeo."
            }
            android.widget.Toast.makeText(app, message, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    fun exportRotation() {
        val state = _uiState.value
        if (state.grados == 0 || state.rotationExportStatus == OperationStatus.RUNNING) return
        val source = selectedUri ?: return
        val name = state.filename ?: return
        val folder = if (source.scheme == "file") {
            source.path?.let { File(it).parentFile }?.let(Uri::fromFile)
        } else {
            fileList.getCurrentTreeUri()
        }
        if (folder == null) {
            setOperationStatus(FeedbackOperation.ROTATION, OperationStatus.ERROR)
            return
        }
        setOperationStatus(FeedbackOperation.ROTATION, OperationStatus.RUNNING)
        viewModelScope.launch {
            try {
                mediaExport.exportRotation(source, folder, name, state.grados, mpvNative::copyRotatedVideo)
                if (fileList.getTagFolderUri() == folder) refreshFiles()
                setOperationStatus(FeedbackOperation.ROTATION, OperationStatus.SUCCESS)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("PlayerViewModel", "Erro ao exportar mídia girada", e)
                setOperationStatus(FeedbackOperation.ROTATION, OperationStatus.ERROR)
            }
        }
    }

    fun screenshot(crop: com.rec.gpiv.model.CropRegion? = null) = mediaExport.screenshot(crop)

    fun setScreenshotMethod(method: String) =
        mediaExport.setScreenshotMethod(method)

    private val controls = PlayerControls(
        player = player,
        mpvNative = mpvNative,
        readState = { _uiState.value },
        writeState = { _uiState.value = it }
    )

    fun volumeUp(amount: Double = 5.0) = controls.volumeUp(amount)
    fun volumeDown(amount: Double = 5.0) = controls.volumeDown(amount)
    fun mute() = controls.mute()
    fun brightnessUp() = controls.brightnessUp()
    fun brightnessDown() = controls.brightnessDown()
    fun contrastUp() = controls.contrastUp()
    fun contrastDown() = controls.contrastDown()
    fun gammaUp() = controls.gammaUp()
    fun gammaDown() = controls.gammaDown()
    fun saturationUp() = controls.saturationUp()
    fun saturationDown() = controls.saturationDown()
    fun resetVideoAdjustments() = controls.resetVideoAdjustments()

    override fun onCleared() {

        mediaSession.release()
        BackgroundPlaybackService.release(getApplication<Application>(), playbackOwner)
        player.release()

        super.onCleared()
    }
}
