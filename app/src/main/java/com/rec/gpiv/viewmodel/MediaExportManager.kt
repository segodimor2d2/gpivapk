package com.rec.gpiv.viewmodel

import com.rec.gpiv.model.OperationStatus
import kotlinx.coroutines.CancellationException
import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import com.rec.gpiv.player.VideoPlayer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ScreenshotMethod {
    FRAMEBUFFER,
    MPV
}

/** Exporta screenshots e vídeos cortados para o armazenamento SAF. */
class MediaExportManager(
    private val contentResolver: ContentResolver,
    private val cacheDir: File,
    private val player: VideoPlayer,
    private val scope: CoroutineScope,
    private val currentTreeUri: () -> Uri?,
    private val currentFileName: () -> String?,
    private val currentFileUri: () -> Uri?,
    private val onScreenshotStatus: (Boolean, OperationStatus) -> Unit = { _, _ -> }
) {

    private var screenshotMethod = ScreenshotMethod.FRAMEBUFFER

    private var screenshotRunning = false

    fun screenshot(crop: com.rec.gpiv.model.CropRegion? = null) {
        if (screenshotRunning) return
        val method = screenshotMethod
        val mpv = method == ScreenshotMethod.MPV
        val treeUri = currentTreeUri()
        val fileUri = currentFileUri()
        val localDirectory = if (fileUri?.scheme == "file") fileUri.path?.let { File(it).parentFile } else null
        val originalName = currentFileName() ?: "screenshot"
        onScreenshotStatus(mpv, OperationStatus.RUNNING)
        if (treeUri == null && localDirectory == null) {
            onScreenshotStatus(mpv, OperationStatus.ERROR)
            return
        }
        screenshotRunning = true
        scope.launch {
            try {
                val existingFiles = withContext(Dispatchers.IO) {
                    cacheDir.listFiles()?.filter { it.name.startsWith("mpv-shot") && it.name.endsWith(".jpg") }
                        ?.map { it.name }?.toSet().orEmpty()
                }
                when (method) {
                    ScreenshotMethod.FRAMEBUFFER -> player.screenshot()
                    ScreenshotMethod.MPV -> player.screenshotMpv()
                }
                val success = withContext(Dispatchers.IO) {
                    val screenshotFile = waitForNewScreenshot(cacheDir, existingFiles)
                    if (screenshotFile == null) false
                    else {
                        if (!mpv && crop != null) cropScreenshot(screenshotFile, crop)
                        if (localDirectory != null) copyScreenshotToDirectory(screenshotFile, localDirectory, originalName)
                        else copyScreenshotToTree(screenshotFile, requireNotNull(treeUri), originalName)
                    }
                }
                onScreenshotStatus(mpv, if (success) OperationStatus.SUCCESS else OperationStatus.ERROR)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("PlayerViewModel: erro no screenshot: ${e.message}")
                onScreenshotStatus(mpv, OperationStatus.ERROR)
            } finally {
                screenshotRunning = false
            }
        }
    }

    private fun cropScreenshot(file: File, crop: com.rec.gpiv.model.CropRegion) {
        val bitmap = requireNotNull(android.graphics.BitmapFactory.decodeFile(file.path))
        try {
            val left = (crop.left * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
            val top = (crop.top * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
            val right = (crop.right * bitmap.width).toInt().coerceIn(left + 1, bitmap.width)
            val bottom = (crop.bottom * bitmap.height).toInt().coerceIn(top + 1, bitmap.height)
            val selected = android.graphics.Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
            try {
                file.outputStream().use { check(selected.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, it)) }
            } finally { if (selected !== bitmap) selected.recycle() }
        } finally { bitmap.recycle() }
    }

    private suspend fun copyScreenshotToDirectory(
        screenshotFile: File,
        directory: File,
        originalName: String
    ) = withContext(Dispatchers.IO) {
        try {
            val lastDot = originalName.lastIndexOf('.')
            val hasExtension = lastDot > 0 && lastDot < originalName.length - 1
            val baseName = if (hasExtension) originalName.substring(0, lastDot) else originalName
            val extension = if (hasExtension) ".jpg" else ""
            var number = 1
            var destination: File
            do {
                destination = File(directory, String.format("%s_%03d%s", baseName, number++, extension))
            } while (destination.exists())
            screenshotFile.copyTo(destination, overwrite = false)
            println("PlayerViewModel: screenshot salvo = ${destination.absolutePath}")
            true
        } catch (e: Exception) {
            println("PlayerViewModel: erro ao copiar screenshot: ${e.message}")
            false
        }
    }

    fun setScreenshotMethod(method: String) {

        screenshotMethod =
            when (method) {

                "MPV" ->
                    ScreenshotMethod.MPV

                else ->
                    ScreenshotMethod.FRAMEBUFFER
            }

        println(
            "PlayerViewModel: screenshot method = $screenshotMethod"
        )
    }

    private suspend fun waitForNewScreenshot(
        cacheDir: File,
        existingFiles: Set<String>
    ): File? {

        repeat(50) {

            val file =
                cacheDir
                    .listFiles()
                    ?.firstOrNull {

                        it.isFile &&
                        it.name.startsWith("mpv-shot") &&
                        it.name.endsWith(".jpg") &&
                        it.name !in existingFiles
                    }

            if (file != null) {

                /*
                 * O mpv pode ter criado o arquivo,
                 * mas ainda estar escrevendo nele.
                 *
                 * Esperamos o tamanho estabilizar.
                 */

                var previousSize =
                    file.length()

                repeat(10) {

                    delay(100)

                    val currentSize =
                        file.length()

                    if (
                        currentSize > 0L &&
                        currentSize == previousSize
                    ) {

                        return file
                    }

                    previousSize =
                        currentSize
                }
            }

            delay(100)
        }

        return null
    }


    private fun findNextScreenshotName(
        resolver: ContentResolver,
        parentDocumentUri: Uri,
        baseName: String,
        screenshotExtension: String
    ): String {

        val childrenUri =
            DocumentsContract.buildChildDocumentsUriUsingTree(
                parentDocumentUri,
                DocumentsContract.getDocumentId(
                    parentDocumentUri
                )
            )

        val usedNumbers =
            mutableSetOf<Int>()

        resolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DISPLAY_NAME
            ),
            null,
            null,
            null
        )?.use { cursor ->

            val nameColumn =
                cursor.getColumnIndex(
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME
                )

            while (cursor.moveToNext()) {

                if (nameColumn < 0)
                    continue

                val name =
                    cursor.getString(nameColumn)

                val prefix =
                    baseName

                if (!name.startsWith(prefix))
                    continue

                if (!name.endsWith(screenshotExtension))
                    continue


                val numberText =
                    name
                        .removePrefix(prefix)
                        .removeSuffix(screenshotExtension)
                        .removePrefix("_")

                val number =
                    numberText.toIntOrNull()

                if (number != null) {
                    usedNumbers.add(number)
                }
            }
        }

        var number = 1

        while (number in usedNumbers) {
            number++
        }

        return String.format(
            "%s_%03d%s",
            baseName,
            number,
            screenshotExtension
        )
    }

    private fun findNextExportName(
        resolver: ContentResolver,
        parentDocumentUri: Uri,
        baseName: String,
        extension: String
    ): String {

        val childrenUri =
            DocumentsContract.buildChildDocumentsUriUsingTree(
                parentDocumentUri,
                DocumentsContract.getDocumentId(
                    parentDocumentUri
                )
            )

        val usedNumbers =
            mutableSetOf<Int>()

        resolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DISPLAY_NAME
            ),
            null,
            null,
            null
        )?.use { cursor ->

            val nameColumn =
                cursor.getColumnIndex(
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME
                )

            while (cursor.moveToNext()) {

                if (nameColumn < 0) {
                    continue
                }

                val name =
                    cursor.getString(nameColumn)

                val match =
                    Regex(
                        "^${Regex.escape(baseName)}_(\\d+)${Regex.escape(extension)}$",
                        RegexOption.IGNORE_CASE
                    ).matchEntire(name)

                val number =
                    match
                        ?.groupValues
                        ?.getOrNull(1)
                        ?.toIntOrNull()

                if (number != null) {
                    usedNumbers.add(number)
                }
            }
        }

        var number = 1

        while (number in usedNumbers) {
            number++
        }

        return String.format(
            "%s_%03d%s",
            baseName,
            number,
            extension
        )
    }
    private suspend fun copyScreenshotToTree(
        screenshotFile: File,
        treeUri: Uri,
        originalName: String
    ): Boolean = withContext(Dispatchers.IO) {

            try {

                val resolver = contentResolver

                /*
                 * ------------------------------------------------
                 * CONVERTER treeUri -> documentUri DA PASTA
                 * ------------------------------------------------
                 */

                val treeDocumentId =
                    DocumentsContract.getTreeDocumentId(
                        treeUri
                    )

                val parentDocumentUri =
                    DocumentsContract.buildDocumentUriUsingTree(
                        treeUri,
                        treeDocumentId
                    )

                /*
                 * ------------------------------------------------
                 * NOME DO SCREENSHOT
                 * ------------------------------------------------
                 */

                val lastDot =
                    originalName.lastIndexOf(".")

                val hasExtension =
                    lastDot > 0 &&
                        lastDot < originalName.length - 1

                val baseName =
                    if (hasExtension) {
                        originalName.substring(
                            0,
                            lastDot
                        )
                    } else {
                        originalName
                    }

                val screenshotExtension =
                    if (hasExtension) {
                        ".jpg"
                    } else {
                        ""
                    }

                val destinationName =
                    findNextScreenshotName(
                        resolver,
                        parentDocumentUri,
                        baseName,
                        screenshotExtension
                    )

                /*
                 * ------------------------------------------------
                 * CRIAR ARQUIVO NA PASTA
                 * ------------------------------------------------
                 */


                val mimeType =
                    if (hasExtension) {
                        "image/jpeg"
                    } else {
                        "application/octet-stream"
                    }

                val hiddenWithoutExtension =
                    !hasExtension &&
                        destinationName.startsWith(".")

                val createName =
                    if (hiddenWithoutExtension) {
                        destinationName.removePrefix(".")
                    } else {
                        destinationName
                    }


                val destinationUri =
                    DocumentsContract.createDocument(
                        resolver,
                        parentDocumentUri,
                        mimeType,
                        createName
                    )

                if (destinationUri == null) {

                    println(
                      "PlayerViewModel: não foi possível criar " +
                          "arquivo SAF"
                  )

                  return@withContext false
                }

                val finalDestinationUri =
                    if (hiddenWithoutExtension) {

                        DocumentsContract.renameDocument(
                            resolver,
                            destinationUri,
                            destinationName
                        )

                    } else {
                        destinationUri
                    } ?: run {

                        println(
                            "PlayerViewModel: não foi possível " +
                                "renomear arquivo SAF"
                        )

                        return@withContext false
                    }


                /*
                 * ------------------------------------------------
                 * COPIAR JPEG
                 * ------------------------------------------------
                 */

                resolver
                    .openOutputStream(
                        finalDestinationUri
                    )
                    ?.use { output ->

                        screenshotFile
                            .inputStream()
                            .use { input ->

                                input.copyTo(
                                    output
                                )
                            }
                    }
                    ?: run {

                        println(
                            "PlayerViewModel: não foi possível " +
                                "abrir outputStream"
                        )

                        return@withContext false
                    }


                /*
                 * ------------------------------------------------
                 * SUCESSO
                 * ------------------------------------------------
                 */

                println(
                    "PlayerViewModel: screenshot copiado " +
                        "com sucesso para a pasta SAF"
                )


                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {

                println(
                    "PlayerViewModel: erro ao copiar screenshot: " +
                        e.message
                )
                false
            }
        }

    suspend fun copyCutVideoToTree(
        cutFile: File,
        treeUri: Uri,
        originalName: String = currentFileName() ?: "video"
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            copyNumberedExport(cutFile, treeUri, originalName, ".mov")
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("MediaExportManager", "Erro ao copiar vídeo cortado", e)
            false
        }
    }

    suspend fun exportJoinedVideos(
        first: Uri,
        second: Uri,
        folder: Uri,
        originalName: String,
        join: (Int, Int, String) -> String?
    ): String? = withContext(Dispatchers.IO) {
        val temporary = File.createTempFile("join-", ".mov", cacheDir)
        try {
            val error = requireNotNull(contentResolver.openFileDescriptor(first, "r")).use { firstFile ->
                requireNotNull(contentResolver.openFileDescriptor(second, "r")).use { secondFile ->
                    join(firstFile.fd, secondFile.fd, temporary.path)
                }
            }
            if (error != null) return@withContext error
            currentCoroutineContext().ensureActive()
            copyNumberedExport(temporary, folder, originalName, ".mov")
            null
        } finally {
            temporary.delete()
        }
    }

    suspend fun exportCrf(
        source: Uri, folder: Uri, name: String, crf: Int, nativeDir: String, progress: (Int) -> Unit
    ): String = withContext(Dispatchers.IO) {
        require(!Regex("_CRF[0-9]+", RegexOption.IGNORE_CASE).containsMatchIn(name)) { "Selecione o vídeo original." }
        // SAF providers may return non-seekable descriptors. Keep the child process on local files.
        val temp = File(cacheDir, "crf-${java.util.UUID.randomUUID()}").also { check(it.mkdir()) }
        try {
            val input = File(temp, "input")
            val output = File(temp, "output.mp4")
            requireNotNull(contentResolver.openInputStream(source)).use { stream ->
                input.outputStream().use { stream.copyTo(it) }
            }
            CrfEncoder(nativeDir).encode(input, output, crf, progress)
            currentCoroutineContext().ensureActive()
            val before = input.length()
            val after = output.length()
            input.delete()
            val target = name.substringBeforeLast('.').replace('/', '_') + "_CRF$crf.mp4"
            copyNumberedExport(output, folder, target, ".mp4", preferExactName = true)
            val change = (after - before) * 100.0 / before
            "%.2f → %.2f MiB (%+.1f%%)".format(before / 1048576.0, after / 1048576.0, change)
        } finally {
            temp.deleteRecursively()
        }
    }

    suspend fun exportRotation(
        source: Uri,
        folder: Uri,
        originalName: String,
        degrees: Int,
        rotateVideo: (Int, String, Int) -> Boolean
    ) = withContext(Dispatchers.IO) {
        if (degrees == 0) return@withContext
        val temporary = File.createTempFile("rotation-", ".tmp", cacheDir)
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            requireNotNull(contentResolver.openInputStream(source)).use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            val extension = if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                rotateImage(source, temporary, bounds.outMimeType, degrees)
            } else {
                requireNotNull(contentResolver.openFileDescriptor(source, "r")).use {
                    check(rotateVideo(it.fd, temporary.path, degrees)) { "Falha ao girar vídeo" }
                }
                ".mov"
            }
            check(temporary.length() > 0)
            copyNumberedExport(temporary, folder, originalName, extension)
        } finally {
            temporary.delete()
        }
    }

    private fun rotateImage(source: Uri, output: File, mime: String?, degrees: Int): String {
        val matrix = Matrix()
        val bitmap = if (Build.VERSION.SDK_INT >= 28) {
            val imageSource = if (source.scheme == "file") {
                ImageDecoder.createSource(File(requireNotNull(source.path)))
            } else {
                ImageDecoder.createSource(contentResolver, source)
            }
            ImageDecoder.decodeBitmap(imageSource) { decoder, info, _ ->
                check(!info.isAnimated) { "Imagem animada não suportada" }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            check(mime != "image/gif") { "Imagem animada não suportada" }
            val orientation = requireNotNull(contentResolver.openInputStream(source)).use {
                try {
                    ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                } catch (_: java.io.IOException) {
                    ExifInterface.ORIENTATION_NORMAL
                }
            }
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    matrix.setRotate(90f)
                    matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    matrix.setRotate(-90f)
                    matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            }
            requireNotNull(contentResolver.openInputStream(source)).use {
                requireNotNull(BitmapFactory.decodeStream(it))
            }
        }
        try {
            matrix.postRotate(degrees.toFloat())
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, false)
            val jpeg = mime == "image/jpeg"
            try {
                val format = if (jpeg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG
                output.outputStream().use { check(rotated.compress(format, 95, it)) }
            } finally {
                if (rotated !== bitmap) rotated.recycle()
            }
            return if (jpeg) ".jpg" else ".png"
        } finally {
            bitmap.recycle()
        }
    }

    private fun copyNumberedExport(file: File, folder: Uri, originalName: String, formatExtension: String,
                                   preferExactName: Boolean = false) {
        val lastDot = originalName.lastIndexOf('.')
        val baseName = if (lastDot in 1 until originalName.lastIndex) originalName.substring(0, lastDot) else originalName
        val extension = if (!preferExactName && originalName.startsWith(".")) "" else formatExtension
        if (folder.scheme == "file") {
            val directory = File(requireNotNull(folder.path))
            var number = 1
            var destination = File(directory, originalName)
            if (!preferExactName || !destination.createNewFile()) do {
                destination = File(directory, "%s_%03d%s".format(baseName, number++, extension))
            } while (!destination.createNewFile())
            try {
                file.inputStream().use { input ->
                    destination.outputStream().use { output -> input.copyTo(output) }
                }
            } catch (e: Exception) {
                destination.delete()
                throw e
            }
            return
        }

        val parentUri = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        val name = if (preferExactName) originalName else findNextExportName(contentResolver, parentUri, baseName, extension)
        val destination = requireNotNull(DocumentsContract.createDocument(
            contentResolver, parentUri, if (preferExactName) "video/mp4" else "application/octet-stream", name
        ))
        try {
            requireNotNull(contentResolver.openOutputStream(destination)).use { output ->
                file.inputStream().use { input -> input.copyTo(output) }
            }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(contentResolver, destination) }
            throw e
        }
    }
}
