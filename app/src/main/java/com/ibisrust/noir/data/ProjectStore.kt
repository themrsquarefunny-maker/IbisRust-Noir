package com.ibisrust.noir.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.ibisrust.noir.model.EditorDocument
import com.ibisrust.noir.model.EditorState
import com.ibisrust.noir.model.Layer
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ProjectInfo(
    val id: String,
    val name: String,
    val width: Int,
    val height: Int,
    val updatedAt: Long
)

/** A consistent, immutable-by-convention snapshot captured on the UI thread. */
data class ProjectRequest(
    val state: EditorState,
    val projectId: String,
    val name: String
)

/** App-private project persistence. All methods that touch disk are synchronous. */
class ProjectStore(private val context: Context) {
    private val projectsDirectory = File(context.filesDir, "projects")
    private val recoveryDirectory = File(context.filesDir, "recovery")
    private val cacheDirectory = File(context.cacheDir, "imports")
    private val lock = Any()

    init {
        projectsDirectory.mkdirs()
        recoveryDirectory.mkdirs()
        cacheDirectory.mkdirs()
    }

    fun listProjects(): List<ProjectInfo> = synchronized(lock) {
        val result = ArrayList<ProjectInfo>()
        val files = projectsDirectory.listFiles() ?: return@synchronized result
        for (directory in files) {
            if (!directory.isDirectory || directory.name.startsWith(".")) continue
            try {
                val info = readInfo(directory) ?: continue
                if (info.id == directory.name) result += info
            } catch (_: Exception) {
                // A damaged project must not prevent the rest of the library opening.
            }
        }
        result.sortByDescending { it.updatedAt }
        result
    }

    fun load(projectId: String): EditorDocument = synchronized(lock) {
        val directory = containedDirectory(projectsDirectory, projectId)
        if (!directory.isDirectory) throw IOException("Project not found")
        val document = readDocument(directory)
        if (document.projectId != projectId) throw IOException("Project metadata does not match its directory")
        document
    }

    fun request(document: EditorDocument): ProjectRequest =
        ProjectRequest(document.snapshot(), document.projectId, document.name)

    fun save(request: ProjectRequest) {
        synchronized(lock) {
            writeProject(projectsDirectory, request.projectId, request.projectId, request.name, request.state)
        }
    }

    fun save(document: EditorDocument) {
        val request = request(document)
        save(request)
        document.markSaved(request.state)
    }

    fun deleteProject(projectId: String) {
        synchronized(lock) {
            val directory = containedDirectory(projectsDirectory, projectId)
            if (directory.exists() && !directory.deleteRecursivelySafe()) {
                throw IOException("Could not delete project")
            }
        }
    }

    fun loadThumbnail(info: ProjectInfo): Bitmap? = synchronized(lock) {
        val file = File(containedDirectory(projectsDirectory, info.id), "cover.png")
        if (!file.isFile) return@synchronized null
        decodeBitmap(file, info.width, info.height, allowScaled = true)
    }

    fun hasRecovery(): Boolean = synchronized(lock) {
        File(recoveryDirectory, "current/project.json").isFile
    }

    fun saveRecovery(request: ProjectRequest) {
        synchronized(lock) {
            writeProject(recoveryDirectory, "current", request.projectId, request.name, request.state)
        }
    }

    fun saveRecovery(document: EditorDocument) {
        saveRecovery(request(document))
    }

    fun loadRecovery(): EditorDocument = synchronized(lock) {
        val document = readDocument(File(recoveryDirectory, "current"))
        document.markRecovery()
        document
    }

    fun clearRecovery() {
        synchronized(lock) {
            val directory = File(recoveryDirectory, "current")
            if (directory.exists()) directory.deleteRecursivelySafe()
        }
    }

    /** Imports a .ibis zip archive without allowing paths outside the extraction directory. */
    fun importArchive(uri: Uri): EditorDocument {
        val token = UUID.randomUUID().toString()
        val archive = File(cacheDirectory, "$token.zip")
        val extraction = File(cacheDirectory, token)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(archive).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > 256L * 1024L * 1024L) throw IOException("Project archive is too large")
                        output.write(buffer, 0, count)
                    }
                }
            } ?: throw IOException("Could not open selected project")
            extractArchive(archive, extraction)
            val imported = readDocument(extraction)
            val document = EditorDocument(
                imported.snapshot(),
                projectId = UUID.randomUUID().toString(),
                name = imported.name.ifBlank { "Imported project" },
                initiallyDirty = true
            )
            save(document)
            return document
        } finally {
            archive.delete()
            extraction.deleteRecursivelySafe()
        }
    }

    fun exportPng(state: EditorState, uri: Uri, transparent: Boolean) {
        val bitmap = CanvasRenderer.render(state, transparent)
            ?: throw IOException("Could not render PNG")
        try {
            val output = context.contentResolver.openOutputStream(uri, "w")
                ?: throw IOException("Could not open PNG destination")
            output.use {
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) {
                    throw IOException("PNG compression failed")
                }
            }
        } finally {
            bitmap.recycle()
            CanvasRenderer.clearCache()
        }
    }

    /** Writes a complete, importable .ibis archive to a user-selected document. */
    fun exportArchive(request: ProjectRequest, uri: Uri) {
        val temporaryRoot = File(context.cacheDir, "archive-${UUID.randomUUID()}")
        try {
            writeProject(temporaryRoot, "project", request.projectId, request.name, request.state)
            val projectDirectory = File(temporaryRoot, "project")
            val output = context.contentResolver.openOutputStream(uri, "w")
                ?: throw IOException("Could not open project destination")
            output.use { stream ->
                ZipOutputStream(stream).use { zip ->
                    val files = projectDirectory.walkTopDown()
                        .filter { it.isFile }
                        .toList()
                        .sortedBy { it.relativeTo(projectDirectory).path }
                    val buffer = ByteArray(16 * 1024)
                    for (file in files) {
                        val entryName = file.relativeTo(projectDirectory).path.replace(File.separatorChar, '/')
                        zip.putNextEntry(ZipEntry(entryName))
                        FileInputStream(file).use { input ->
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                zip.write(buffer, 0, count)
                            }
                        }
                        zip.closeEntry()
                    }
                }
            }
        } finally {
            temporaryRoot.deleteRecursivelySafe()
            CanvasRenderer.clearCache()
        }
    }

    private fun writeProject(
        root: File,
        directoryName: String,
        metadataId: String,
        name: String,
        state: EditorState
    ) {
        root.mkdirs()
        val token = UUID.randomUUID().toString()
        val temporary = File(root, ".$directoryName.tmp-$token")
        val backup = File(root, ".$directoryName.backup-$token")
        val target = File(root, directoryName)
        try {
            if (!temporary.mkdirs()) throw IOException("Could not create project directory")
            val layersDirectory = File(temporary, "layers")
            if (!layersDirectory.mkdirs()) throw IOException("Could not create layers directory")
            val layerArray = JSONArray()
            state.layers.forEachIndexed { index, layer ->
                val fileName = String.format(Locale.US, "layers/%04d.png", index)
                writeBitmap(layer.bitmap, File(temporary, fileName))
                layerArray.put(JSONObject()
                    .put("id", layer.id)
                    .put("name", layer.name)
                    .put("visible", layer.visible)
                    .put("opacity", layer.opacity)
                    .put("file", fileName))
            }
            val cover = CanvasRenderer.thumbnail(state, 256)
                ?: throw IOException("Could not create project thumbnail")
            try {
                writeBitmap(cover, File(temporary, "cover.png"))
            } finally {
                cover.recycle()
            }
            val metadata = JSONObject()
                .put("format", 1)
                .put("id", metadataId)
                .put("name", name.ifBlank { "Untitled" })
                .put("width", state.width)
                .put("height", state.height)
                .put("background", state.backgroundColor)
                .put("selectedLayer", state.selectedLayer)
                .put("updatedAt", System.currentTimeMillis())
                .put("layers", layerArray)
            File(temporary, "project.json").writeText(metadata.toString(2))

            if (target.exists() && !target.renameTo(backup)) {
                throw IOException("Could not back up existing project")
            }
            if (!temporary.renameTo(target)) {
                if (backup.exists()) backup.renameTo(target)
                throw IOException("Could not commit project")
            }
            if (backup.exists()) backup.deleteRecursivelySafe()
        } catch (_: OutOfMemoryError) {
            throw IOException("Not enough memory to save project")
        } finally {
            if (temporary.exists()) temporary.deleteRecursivelySafe()
        }
    }

    private fun readInfo(directory: File): ProjectInfo? {
        val file = File(directory, "project.json")
        if (!file.isFile) return null
        val json = JSONObject(file.readText())
        if (json.optInt("format", 1) != 1) throw IOException("Unsupported project format")
        return ProjectInfo(
            id = json.getString("id"),
            name = json.optString("name", "Untitled"),
            width = json.getInt("width"),
            height = json.getInt("height"),
            updatedAt = json.optLong("updatedAt", 0L)
        )
    }

    private fun readDocument(directory: File): EditorDocument {
        val info = readInfo(directory) ?: throw IOException("Invalid project metadata")
        EditorDocument.validateDimensions(info.width, info.height)
        val json = JSONObject(File(directory, "project.json").readText())
        val layerArray = json.getJSONArray("layers")
        if (layerArray.length() == 0 || layerArray.length() > EditorDocument.MAX_LAYERS) {
            throw IOException("Invalid layer count")
        }
        val layers = ArrayList<Layer>(layerArray.length())
        val layerIds = HashSet<Long>()
        var pendingBitmap: Bitmap? = null
        try {
            for (index in 0 until layerArray.length()) {
                val layerJson = layerArray.getJSONObject(index)
                val id = layerJson.optLong("id", index + 1L)
                if (!layerIds.add(id)) throw IOException("Duplicate layer id")
                val relative = layerJson.getString("file")
                val file = containedFile(directory, relative)
                val bitmap = decodeBitmap(file, info.width, info.height, allowScaled = false)
                    ?: throw IOException("Could not decode layer $index")
                pendingBitmap = bitmap
                layers += Layer(
                    id = id,
                    name = layerJson.optString("name", "Layer ${index + 1}"),
                    bitmap = bitmap,
                    visible = layerJson.optBoolean("visible", true),
                    opacity = layerJson.optInt("opacity", 255).coerceIn(0, 255)
                )
                pendingBitmap = null
            }
        } catch (error: Throwable) {
            pendingBitmap?.let { if (!it.isRecycled) it.recycle() }
            for (layer in layers) if (!layer.bitmap.isRecycled) layer.bitmap.recycle()
            throw error
        }
        try {
            val selected = json.optInt("selectedLayer", 0)
            if (selected !in layers.indices) throw IOException("Invalid selected layer")
            val state = EditorState(
                width = info.width,
                height = info.height,
                backgroundColor = json.optInt("background", 0),
                layers = layers,
                selectedLayer = selected
            )
            return EditorDocument(state, projectId = info.id, name = info.name, initiallyDirty = false)
        } catch (error: Throwable) {
            for (layer in layers) if (!layer.bitmap.isRecycled) layer.bitmap.recycle()
            throw error
        }
    }

    private fun decodeBitmap(
        file: File,
        expectedWidth: Int,
        expectedHeight: Int,
        allowScaled: Boolean
    ): Bitmap? {
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        if (!allowScaled && (bounds.outWidth != expectedWidth || bounds.outHeight != expectedHeight)) return null
        if (bounds.outWidth.toLong() * bounds.outHeight.toLong() > EditorDocument.MAX_CANVAS_PIXELS) return null
        val options = BitmapFactory.Options()
        options.inPreferredConfig = Bitmap.Config.ARGB_8888
        options.inScaled = false
        return BitmapFactory.decodeFile(file.absolutePath, options)
    }

    private fun writeBitmap(bitmap: Bitmap, file: File) {
        FileOutputStream(file).use { output ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                throw IOException("Could not encode ${file.name}")
            }
        }
    }

    private fun extractArchive(archive: File, destination: File) {
        if (!destination.mkdirs()) throw IOException("Could not create import directory")
        val canonicalDestination = destination.canonicalPath + File.separator
        var totalBytes = 0L
        var entries = 0
        ZipInputStream(FileInputStream(archive)).use { zip ->
            while (true) {
                val entry: ZipEntry = zip.nextEntry ?: break
                entries++
                if (entries > 128) throw IOException("Project archive has too many entries")
                val output = File(destination, entry.name).canonicalFile
                if (!output.path.startsWith(canonicalDestination)) {
                    throw IOException("Unsafe path in project archive")
                }
                if (entry.isDirectory) {
                    output.mkdirs()
                    continue
                }
                if (entry.size > 64L * 1024L * 1024L) throw IOException("Project layer is too large")
                val parent = output.parentFile ?: throw IOException("Invalid archive entry")
                parent.mkdirs()
                FileOutputStream(output).use { outputStream ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        totalBytes += count
                        if (totalBytes > 256L * 1024L * 1024L) {
                            throw IOException("Project archive is too large")
                        }
                        outputStream.write(buffer, 0, count)
                    }
                }
                zip.closeEntry()
            }
        }
    }

    private fun containedDirectory(root: File, id: String): File {
        if (id.isBlank() || id.contains('/') || id.contains('\\') || id == "." || id == "..") {
            throw IOException("Invalid project id")
        }
        return File(root, id).canonicalFile.also {
            val rootPath = root.canonicalPath + File.separator
            if (!it.path.startsWith(rootPath)) throw IOException("Invalid project path")
        }
    }

    private fun containedFile(root: File, relative: String): File {
        val canonicalRoot = root.canonicalPath + File.separator
        val file = File(root, relative).canonicalFile
        if (!file.path.startsWith(canonicalRoot)) throw IOException("Unsafe project path")
        return file
    }

    private fun File.deleteRecursivelySafe(): Boolean {
        var success = true
        if (isDirectory) {
            val children = listFiles()
            if (children != null) {
                for (child in children) success = child.deleteRecursivelySafe() && success
            }
        }
        return delete() && success
    }
}
