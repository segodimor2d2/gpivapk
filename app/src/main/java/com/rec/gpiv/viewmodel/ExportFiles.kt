package com.rec.gpiv.viewmodel

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal class ExportFiles(private val contentResolver: ContentResolver, private val cacheDir: File) {
    private suspend fun InputStream.copyActive(output: OutputStream) {
        val buffer = ByteArray(128 * 1024)
        val context = currentCoroutineContext()
        while (true) {
            context.ensureActive()
            val size = read(buffer)
            if (size < 0) break
            output.write(buffer, 0, size)
        }
        context.ensureActive()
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
                input.outputStream().use { stream.copyActive(it) }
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

    suspend fun copyNumberedExport(file: File, folder: Uri, originalName: String, formatExtension: String,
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
                    destination.outputStream().use { output -> input.copyActive(output) }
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
                file.inputStream().use { input -> input.copyActive(output) }
            }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(contentResolver, destination) }
            throw e
        }
    }
}
