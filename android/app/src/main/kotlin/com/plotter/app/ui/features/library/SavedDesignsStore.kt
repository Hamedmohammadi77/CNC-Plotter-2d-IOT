package com.plotter.app.ui.features.library

import com.plotter.engine.DocCompileOptions
import com.plotter.engine.LuminanceImage
import com.plotter.engine.PaperPreset
import com.plotter.engine.ParamValues
import com.plotter.engine.PluginCategory
import com.plotter.engine.Point2D
import com.plotter.engine.VectorDocument
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
data class SavedDesignMeta(
    val id: String,
    val title: String,
    val categoryName: String,
    val engineId: String,
    val createdAtMs: Long,
    val pageCount: Int,
    val packetCount: Int,
    val inkMm: Float,
    val boundsXMm: Float,
    val boundsYMm: Float,
    val bedMaxXMm: Float = 100f,
    val bedMaxYMm: Float = 100f
)

@Serializable
data class CompactPolyline(
    val pts: List<Float>
)

@Serializable
data class SavedDesignPreview(
    val bedMaxXMm: Float,
    val bedMaxYMm: Float,
    val polylines: List<CompactPolyline>
)

@Serializable
data class SavedParamEntry(
    val type: String,
    val value: String
)

@Serializable
data class SavedDesignDraft(
    val categoryName: String,
    val patternId: String,
    val params: Map<String, SavedParamEntry> = emptyMap(),
    val paperPresetName: String = PaperPreset.FULL_BED.name,
    val scale: Float = 1f,
    val offsetXMm: Float = 0f,
    val offsetYMm: Float = 0f,
    val rotationDeg: Float = 0f,
    val enableAntiSmudge: Boolean = false,
    val antiSmudgeBandMm: Float = 10f,
    val enableBedClip: Boolean = false,
    val clipMarginMm: Float = 2f,
    val enableRdp: Boolean = false,
    val rdpEpsilonMm: Float = 0.15f,
    val enableAnamorphic: Boolean = false,
    val enableMicroText: Boolean = false,
    val anamorphicParams: Map<String, SavedParamEntry> = emptyMap(),
    val microTextParams: Map<String, SavedParamEntry> = emptyMap(),
    val imageLabel: String? = null,
    val hasImageFile: Boolean = false,
    val docTitle: String = "",
    val docText: String = "",
    val docPageIndex: Int = 0,
    val docFontHeightMm: Float = 3.2f,
    val docLineSpacing: Float = 1.65f,
    val docMarginMm: Float = 5.0f,
    val docSlant: Float = 0f,
    val docCursiveWobble: Boolean = false,
    val docBoldDoublePass: Boolean = true,
    val freehandStrokes: List<CompactPolyline> = emptyList()
)

data class SavedDesignItem(
    val meta: SavedDesignMeta,
    val preview: SavedDesignPreview?
)

class SavedDesignsStore(
    private val rootDir: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    init {
        if (!rootDir.exists()) rootDir.mkdirs()
    }

    suspend fun listAll(): List<SavedDesignItem> = withContext(ioDispatcher) {
        if (!rootDir.exists()) return@withContext emptyList()
        val dirs = rootDir.listFiles { f -> f.isDirectory } ?: return@withContext emptyList()
        dirs.mapNotNull { dir ->
            runCatching {
                val metaFile = File(dir, "meta.json")
                if (!metaFile.exists()) return@runCatching null
                val meta = json.decodeFromString<SavedDesignMeta>(metaFile.readText())
                val previewFile = File(dir, "preview.json")
                val preview = if (previewFile.exists()) {
                    runCatching { json.decodeFromString<SavedDesignPreview>(previewFile.readText()) }.getOrNull()
                } else null
                SavedDesignItem(meta, preview)
            }.getOrNull()
        }.sortedByDescending { it.meta.createdAtMs }
    }

    suspend fun save(
        title: String,
        category: PluginCategory,
        engineId: String,
        pageCount: Int,
        packetCount: Int,
        inkMm: Float,
        document: VectorDocument,
        draftPayload: SavedDesignDraft,
        existingId: String? = null,
        image: LuminanceImage? = null
    ): SavedDesignItem = withContext(ioDispatcher) {
        val id = existingId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString().take(12)
        val dir = File(rootDir, id).apply { if (!exists()) mkdirs() }
        val box = document.boundingBox()
        val meta = SavedDesignMeta(
            id = id,
            title = title.trim().ifEmpty { "Untitled Plot" },
            categoryName = category.name,
            engineId = engineId,
            createdAtMs = System.currentTimeMillis(),
            pageCount = pageCount.coerceAtLeast(1),
            packetCount = packetCount,
            inkMm = inkMm,
            boundsXMm = (box.maxXMm - box.minXMm).coerceAtLeast(0f),
            boundsYMm = (box.maxYMm - box.minYMm).coerceAtLeast(0f),
            bedMaxXMm = document.bed.maxXMm,
            bedMaxYMm = document.bed.maxYMm
        )
        val preview = buildCompactPreview(document)
        val imageFile = File(dir, IMAGE_FILENAME)
        if (image != null) {
            writeAtomicBytes(imageFile, image.toGrayscaleBytes())
        } else if (imageFile.exists()) {
            imageFile.delete()
        }
        val finalDraft = draftPayload.copy(
            hasImageFile = image != null,
            imageLabel = if (image != null) draftPayload.imageLabel else null
        )

        writeAtomic(File(dir, "meta.json"), json.encodeToString(meta))
        writeAtomic(File(dir, "preview.json"), json.encodeToString(preview))
        writeAtomic(File(dir, "draft.json"), json.encodeToString(finalDraft))
        _revision.update { it + 1 }
        SavedDesignItem(meta, preview)
    }

    suspend fun loadDraft(id: String): SavedDesignDraft? = withContext(ioDispatcher) {
        runCatching {
            val f = File(File(rootDir, id), "draft.json")
            if (!f.exists()) return@runCatching null
            json.decodeFromString<SavedDesignDraft>(f.readText())
        }.getOrNull()
    }

    suspend fun loadImage(id: String): LuminanceImage? = withContext(ioDispatcher) {
        runCatching {
            val f = File(File(rootDir, id), IMAGE_FILENAME)
            if (!f.exists()) return@runCatching null
            LuminanceImage.fromGrayscaleBytes(f.readBytes())
        }.getOrNull()
    }

    suspend fun rename(id: String, newTitle: String): Boolean = withContext(ioDispatcher) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return@withContext false
        runCatching {
            val metaFile = File(File(rootDir, id), "meta.json")
            if (!metaFile.exists()) return@runCatching false
            val cur = json.decodeFromString<SavedDesignMeta>(metaFile.readText())
            writeAtomic(metaFile, json.encodeToString(cur.copy(title = clean)))
            _revision.update { it + 1 }
            true
        }.getOrDefault(false)
    }

    suspend fun delete(id: String): Boolean = withContext(ioDispatcher) {
        runCatching {
            val dir = File(rootDir, id)
            val ok = if (dir.exists()) dir.deleteRecursively() else false
            if (ok) _revision.update { it + 1 }
            ok
        }.getOrDefault(false)
    }

    private fun writeAtomic(target: File, content: String) {
        writeAtomicBytes(target, content.toByteArray(Charsets.UTF_8))
    }

    private fun writeAtomicBytes(target: File, bytes: ByteArray) {
        val parent = target.parentFile ?: return
        if (!parent.exists()) parent.mkdirs()
        val tmp = File(parent, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
    }

    private fun buildCompactPreview(doc: VectorDocument): SavedDesignPreview {
        val maxTotalVertices = 1400
        val totalV = doc.vertexCount.coerceAtLeast(1)
        val stride = (totalV / maxTotalVertices).coerceAtLeast(1)
        val compact = ArrayList<CompactPolyline>()
        var emitted = 0

        for (line in doc.polylines) {
            if (line.points.size < 2) continue
            val flat = ArrayList<Float>()
            for (i in line.points.indices) {
                if (i == 0 || i == line.points.lastIndex || (i % stride == 0)) {
                    val p = line.points[i]
                    flat.add((Math.round(p.xMm * 10f) / 10f))
                    flat.add((Math.round(p.yMm * 10f) / 10f))
                    emitted++
                }
            }
            if (flat.size >= 4) compact.add(CompactPolyline(flat))
            if (emitted >= maxTotalVertices * 2) break
        }
        return SavedDesignPreview(doc.bed.maxXMm, doc.bed.maxYMm, compact)
    }

    companion object {
        private const val IMAGE_FILENAME = "image.lum"

        fun encodeParams(params: ParamValues): Map<String, SavedParamEntry> = buildMap {
            for ((k, v) in params.raw) {
                when (v) {
                    is Float -> put(k, SavedParamEntry("f", v.toString()))
                    is Double -> put(k, SavedParamEntry("f", v.toFloat().toString()))
                    is Int -> put(k, SavedParamEntry("i", v.toString()))
                    is Boolean -> put(k, SavedParamEntry("b", v.toString()))
                    is String -> put(k, SavedParamEntry("s", v))
                }
            }
        }

        fun decodeParams(map: Map<String, SavedParamEntry>): ParamValues = ParamValues(
            buildMap {
                for ((k, e) in map) {
                    when (e.type) {
                        "f" -> e.value.toFloatOrNull()?.let { put(k, it) }
                        "i" -> e.value.toIntOrNull()?.let { put(k, it) }
                        "b" -> put(k, e.value.toBooleanStrictOrNull() ?: false)
                        else -> put(k, e.value)
                    }
                }
            }
        )

        fun encodeFreehand(strokes: List<List<Point2D>>): List<CompactPolyline> =
            strokes.map { s ->
                CompactPolyline(buildList {
                    for (p in s) {
                        add(p.xMm)
                        add(p.yMm)
                    }
                })
            }

        fun decodeFreehand(list: List<CompactPolyline>): List<List<Point2D>> =
            list.mapNotNull { cp ->
                if (cp.pts.size < 4) null
                else buildList {
                    var i = 0
                    while (i + 1 < cp.pts.size) {
                        add(Point2D(cp.pts[i], cp.pts[i + 1]))
                        i += 2
                    }
                }
            }

        fun docOptionsFromSaved(d: SavedDesignDraft): DocCompileOptions = DocCompileOptions(
            fontHeightMm = d.docFontHeightMm,
            lineSpacingFactor = d.docLineSpacing,
            marginMm = d.docMarginMm,
            italicSlant = d.docSlant,
            cursiveWobble = d.docCursiveWobble,
            boldDoublePass = d.docBoldDoublePass
        )
    }
}