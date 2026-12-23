package com.plotter.app.ui.features.library

import com.plotter.engine.CircuitParams
import com.plotter.engine.CircuitPlotKind
import com.plotter.engine.CircuitTopology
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
import java.io.FileOutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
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
    val bedMaxYMm: Float = 100f,
    val rankingScore: Float? = null,
    val tags: List<String> = emptyList()
)

@Serializable data class CompactPolyline(val pts: List<Float>)
@Serializable data class SavedDesignPreview(val bedMaxXMm: Float, val bedMaxYMm: Float, val polylines: List<CompactPolyline>)
@Serializable data class SavedParamEntry(val type: String, val value: String)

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
    val enableNibClamp: Boolean = false,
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
    val freehandStrokes: List<CompactPolyline> = emptyList(),
    val isEeLab: Boolean = false,
    val eeTopology: String = CircuitTopology.RC_LOW_PASS.name,
    val eePlotKind: String = CircuitPlotKind.BODE.name,
    val eeROhm: Double = 10_000.0,
    val eeR2Ohm: Double = 100_000.0,
    val eeCFarad: Double = 100e-9,
    val eeLHenry: Double = 10e-3,
    val eeVThevenin: Double = 5.0,
    val eeGbwHz: Double = 1_000_000.0,
    val eeProbeFreqHz: Double = 159.2,
    val eeManualCsv: String = ""
)

data class SavedDesignItem(
    val meta: SavedDesignMeta,
    val preview: SavedDesignPreview?,
    val isCorrupt: Boolean = false,
    val corruptReason: String? = null
)

class SavedDesignsStore(
    private val rootDir: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    init { if (!rootDir.exists()) rootDir.mkdirs() }

    suspend fun listAll(): List<SavedDesignItem> = withContext(ioDispatcher) {
        if (!rootDir.exists()) return@withContext emptyList()
        val dirs = rootDir.listFiles { f -> f.isDirectory } ?: return@withContext emptyList()
        dirs.map { dir ->
            if (File(dir, SAVING_LOCK).exists()) {
                return@map SavedDesignItem(corruptMeta(dir.name, dir.lastModified()), null, true, "Incomplete save interrupted")
            }
            val metaFile = File(dir, "meta.json")
            if (!metaFile.exists()) {
                return@map SavedDesignItem(corruptMeta(dir.name, dir.lastModified()), null, true, "Missing meta.json")
            }
            try {
                val shaFile = File(dir, "meta.sha256")
                if (shaFile.exists() && shaFile.readText().trim() != sha256HexFile(metaFile)) {
                    return@map SavedDesignItem(corruptMeta(dir.name, dir.lastModified()), null, true, "Checksum mismatch (meta)")
                }
                val meta = json.decodeFromString<SavedDesignMeta>(metaFile.readText())

                val draftFile = File(dir, "draft.json")
                if (!draftFile.exists()) {
                    return@map SavedDesignItem(meta, null, true, "Missing draft.json")
                }
                val draftSha = File(dir, "draft.sha256")
                if (draftSha.exists() && draftSha.readText().trim() != sha256HexFile(draftFile)) {
                    return@map SavedDesignItem(meta, null, true, "Checksum mismatch (draft)")
                }
                val draft = runCatching { json.decodeFromString<SavedDesignDraft>(draftFile.readText()) }.getOrNull()
                    ?: return@map SavedDesignItem(meta, null, true, "Corrupt draft.json")

                val previewFile = File(dir, "preview.json")
                val preview = if (previewFile.exists()) {
                    val pSha = File(dir, "preview.sha256")
                    if (pSha.exists() && pSha.readText().trim() != sha256HexFile(previewFile)) {
                        return@map SavedDesignItem(meta, null, true, "Checksum mismatch (preview)")
                    }
                    runCatching { json.decodeFromString<SavedDesignPreview>(previewFile.readText()) }.getOrNull()
                        ?: return@map SavedDesignItem(meta, null, true, "Corrupt preview.json")
                } else null

                if (draft.hasImageFile) {
                    val imgFile = File(dir, IMAGE_FILENAME)
                    if (!imgFile.exists()) {
                        return@map SavedDesignItem(meta, preview, true, "Missing image.lum")
                    }
                    val imgSha = File(dir, "image.sha256")
                    if (imgSha.exists() && imgSha.readText().trim() != sha256HexFile(imgFile)) {
                        return@map SavedDesignItem(meta, preview, true, "Checksum mismatch (image)")
                    }
                }

                SavedDesignItem(meta, preview)
            } catch (e: Exception) {
                SavedDesignItem(corruptMeta(dir.name, dir.lastModified()), null, true, e.message ?: "Unreadable JSON")
            }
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
        image: LuminanceImage? = null,
        rankingScore: Float? = null,
        tags: List<String> = emptyList()
    ): SavedDesignItem = withContext(ioDispatcher) {
        val id = existingId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString().take(12)
        val dir = File(rootDir, id).apply { if (!exists()) mkdirs() }
        val box = document.boundingBox()
        val autoTags = (tags + listOf(category.name.lowercase(), engineId)).distinct()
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
            bedMaxYMm = document.bed.maxYMm,
            rankingScore = rankingScore,
            tags = autoTags
        )
        val lockFile = File(dir, SAVING_LOCK)
        writeAtomic(lockFile, "1")
        val preview = buildCompactPreview(document)
        val imageFile = File(dir, IMAGE_FILENAME)
        val imageShaFile = File(dir, "image.sha256")
        if (image != null) {
            val lumBytes = image.toGrayscaleBytes()
            writeAtomicBytes(imageFile, lumBytes)
            writeAtomic(imageShaFile, sha256Hex(lumBytes))
        } else {
            if (imageFile.exists()) imageFile.delete()
            if (imageShaFile.exists()) imageShaFile.delete()
        }
        val finalDraft = draftPayload.copy(hasImageFile = image != null, imageLabel = if (image != null) draftPayload.imageLabel else null)
        val metaBytes = json.encodeToString(meta).toByteArray(Charsets.UTF_8)
        val previewBytes = json.encodeToString(preview).toByteArray(Charsets.UTF_8)
        val draftBytes = json.encodeToString(finalDraft).toByteArray(Charsets.UTF_8)
        writeAtomicBytes(File(dir, "meta.json"), metaBytes)
        writeAtomic(File(dir, "meta.sha256"), sha256Hex(metaBytes))
        writeAtomicBytes(File(dir, "preview.json"), previewBytes)
        writeAtomic(File(dir, "preview.sha256"), sha256Hex(previewBytes))
        writeAtomicBytes(File(dir, "draft.json"), draftBytes)
        writeAtomic(File(dir, "draft.sha256"), sha256Hex(draftBytes))
        if (lockFile.exists()) lockFile.delete()
        _revision.update { it + 1 }
        SavedDesignItem(meta, preview)
    }

    suspend fun loadDraft(id: String): SavedDesignDraft? = withContext(ioDispatcher) {
        runCatching {
            val dir = File(rootDir, id)
            if (File(dir, SAVING_LOCK).exists()) return@runCatching null
            val f = File(dir, "draft.json")
            if (!f.exists()) return@runCatching null
            val sha = File(dir, "draft.sha256")
            if (sha.exists() && sha.readText().trim() != sha256HexFile(f)) return@runCatching null
            json.decodeFromString<SavedDesignDraft>(f.readText())
        }.getOrNull()
    }

    suspend fun loadImage(id: String): LuminanceImage? = withContext(ioDispatcher) {
        runCatching {
            val dir = File(rootDir, id)
            if (File(dir, SAVING_LOCK).exists()) return@runCatching null
            val f = File(dir, IMAGE_FILENAME)
            if (!f.exists()) return@runCatching null
            val sha = File(dir, "image.sha256")
            if (sha.exists() && sha.readText().trim() != sha256HexFile(f)) return@runCatching null
            LuminanceImage.fromGrayscaleBytes(f.readBytes())
        }.getOrNull()
    }

    suspend fun rename(id: String, newTitle: String): Boolean = withContext(ioDispatcher) {
        val clean = newTitle.trim(); if (clean.isEmpty()) return@withContext false
        runCatching {
            val metaFile = File(File(rootDir, id), "meta.json"); if (!metaFile.exists()) return@runCatching false
            val cur = json.decodeFromString<SavedDesignMeta>(metaFile.readText())
            val nextBytes = json.encodeToString(cur.copy(title = clean)).toByteArray(Charsets.UTF_8)
            writeAtomicBytes(metaFile, nextBytes)
            writeAtomic(File(File(rootDir, id), "meta.sha256"), sha256Hex(nextBytes))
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

    private fun corruptMeta(id: String, ts: Long) = SavedDesignMeta(id, "Corrupt ($id)", "UNKNOWN", "corrupt", ts, 0, 0, 0f, 0f, 0f)
    private fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private fun sha256HexFile(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(8192)
        DigestInputStream(file.inputStream().buffered(), md).use { dis ->
            while (dis.read(buf) != -1) { /* streaming hash */ }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
    private fun writeAtomic(target: File, content: String) = writeAtomicBytes(target, content.toByteArray(Charsets.UTF_8))
    private fun writeAtomicBytes(target: File, bytes: ByteArray) {
        val parent = target.parentFile ?: return; if (!parent.exists()) parent.mkdirs()
        val tmp = File(parent, "${target.name}.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        if (!tmp.renameTo(target)) {
            FileOutputStream(target).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            tmp.delete()
        }
    }

    private fun buildCompactPreview(doc: VectorDocument): SavedDesignPreview {
        val maxV = 1400; val stride = (doc.vertexCount.coerceAtLeast(1) / maxV).coerceAtLeast(1)
        val compact = ArrayList<CompactPolyline>(); var emitted = 0
        for (line in doc.polylines) {
            if (line.points.size < 2) continue
            val flat = ArrayList<Float>()
            for (i in line.points.indices) {
                if (i == 0 || i == line.points.lastIndex || i % stride == 0) {
                    flat.add(Math.round(line.points[i].xMm * 10f) / 10f)
                    flat.add(Math.round(line.points[i].yMm * 10f) / 10f)
                    emitted++
                }
            }
            if (flat.size >= 4) compact.add(CompactPolyline(flat))
            if (emitted >= maxV * 2) break
        }
        return SavedDesignPreview(doc.bed.maxXMm, doc.bed.maxYMm, compact)
    }

    companion object {
        private const val IMAGE_FILENAME = "image.lum"
        private const val SAVING_LOCK = "saving.lock"
        fun encodeParams(params: ParamValues): Map<String, SavedParamEntry> = buildMap {
            for ((k, v) in params.raw) when (v) {
                is Float -> put(k, SavedParamEntry("f", v.toString()))
                is Double -> put(k, SavedParamEntry("f", v.toFloat().toString()))
                is Int -> put(k, SavedParamEntry("i", v.toString()))
                is Boolean -> put(k, SavedParamEntry("b", v.toString()))
                is String -> put(k, SavedParamEntry("s", v))
            }
        }
        fun decodeParams(map: Map<String, SavedParamEntry>): ParamValues = ParamValues(buildMap {
            for ((k, e) in map) when (e.type) {
                "f" -> e.value.toFloatOrNull()?.let { put(k, it) }
                "i" -> e.value.toIntOrNull()?.let { put(k, it) }
                "b" -> put(k, e.value.toBooleanStrictOrNull() ?: false)
                else -> put(k, e.value)
            }
        })
        fun encodeFreehand(strokes: List<List<Point2D>>) = strokes.map { s -> CompactPolyline(buildList { for (p in s) { add(p.xMm); add(p.yMm) } }) }
        fun decodeFreehand(list: List<CompactPolyline>): List<List<Point2D>> = list.mapNotNull { cp ->
            if (cp.pts.size < 4) null else buildList<Point2D> { var i = 0; while (i + 1 < cp.pts.size) { add(Point2D(cp.pts[i], cp.pts[i + 1])); i += 2 } }
        }
        fun docOptionsFromSaved(d: SavedDesignDraft) = DocCompileOptions(d.docFontHeightMm, d.docLineSpacing, d.docMarginMm, d.docSlant, d.docCursiveWobble, d.docBoldDoublePass)
        fun eeParamsFromSaved(d: SavedDesignDraft) = CircuitParams(
            topology = runCatching { CircuitTopology.valueOf(d.eeTopology) }.getOrDefault(CircuitTopology.RC_LOW_PASS),
            plotKind = runCatching { CircuitPlotKind.valueOf(d.eePlotKind) }.getOrDefault(CircuitPlotKind.BODE),
            rOhm = d.eeROhm,
            r2Ohm = d.eeR2Ohm,
            cFarad = d.eeCFarad,
            lHenry = d.eeLHenry,
            vThevenin = d.eeVThevenin,
            gbwHz = d.eeGbwHz,
            probeFreqHz = d.eeProbeFreqHz,
            manualCsv = d.eeManualCsv
        )
    }
}