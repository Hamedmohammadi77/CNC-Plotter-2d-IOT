package com.plotter.app

import com.plotter.app.ui.features.library.SavedDesignDraft
import com.plotter.app.ui.features.library.SavedDesignsStore
import com.plotter.app.ui.features.studio.StudioCompiler
import com.plotter.app.ui.features.studio.StudioDraftHolder
import com.plotter.engine.AnamorphicFilter
import com.plotter.engine.BedBounds
import com.plotter.engine.CircuitParams
import com.plotter.engine.CircuitPlotKind
import com.plotter.engine.CircuitTopology
import com.plotter.engine.LuminanceImage
import com.plotter.engine.MicroTextFilter
import com.plotter.engine.ParamValues
import com.plotter.engine.PluginCategory
import com.plotter.engine.Point2D
import com.plotter.engine.Polyline
import com.plotter.engine.VectorDocument
import com.plotter.protocol.ConfigPayload
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

@OptIn(ExperimentalCoroutinesApi::class)
class SavedDesignsStoreAndStudioTest {
    @Test
    fun savedDesignsStorePersistsImageEeLabAndDetectsCorruptDraft() = runTest {
        val tempDir = createTempDirectory("plotter_saved_test").toFile()
        try {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val store = SavedDesignsStore(tempDir, dispatcher)
            val img = LuminanceImage.syntheticSample(20, 20)
            val doc = VectorDocument(
                name = "img_doc",
                polylines = listOf(Polyline(listOf(Point2D(10f, 10f), Point2D(50f, 50f)))),
                bed = BedBounds(100f, 100f)
            )
            val anaParams = ParamValues().with(AnamorphicFilter.mirrorRadiusParam.key, 18f)
            val microParams = ParamValues().with(MicroTextFilter.charHeightParam.key, 2.4f)
            val draft = SavedDesignDraft(
                categoryName = PluginCategory.IMAGE_CV.name,
                patternId = "art_squiggle",
                enableAnamorphic = true,
                enableMicroText = true,
                anamorphicParams = SavedDesignsStore.encodeParams(anaParams),
                microTextParams = SavedDesignsStore.encodeParams(microParams),
                imageLabel = "portrait.jpg",
                isEeLab = true,
                eeTopology = CircuitTopology.SERIES_RLC.name,
                eePlotKind = CircuitPlotKind.PHASOR.name,
                eeROhm = 4700.0,
                eeProbeFreqHz = 500.0
            )

            val saved = store.save(
                title = "Portrait",
                category = PluginCategory.IMAGE_CV,
                engineId = "art_squiggle",
                pageCount = 1,
                packetCount = 10,
                inkMm = 50f,
                document = doc,
                draftPayload = draft,
                image = img
            )

            val loadedDraft = requireNotNull(store.loadDraft(saved.meta.id))
            assertTrue(loadedDraft.hasImageFile)
            assertTrue(loadedDraft.isEeLab)
            assertEquals("portrait.jpg", loadedDraft.imageLabel)
            assertEquals(18f, SavedDesignsStore.decodeParams(loadedDraft.anamorphicParams).float(AnamorphicFilter.mirrorRadiusParam), 0.01f)
            assertEquals(2.4f, SavedDesignsStore.decodeParams(loadedDraft.microTextParams).float(MicroTextFilter.charHeightParam), 0.01f)

            val loadedImg = requireNotNull(store.loadImage(saved.meta.id))
            assertEquals(20, loadedImg.width)
            assertEquals(20, loadedImg.height)
            assertEquals(img.at(10, 10), loadedImg.at(10, 10), 1f / 255f + 1e-4f)

            val holder = StudioDraftHolder()
            holder.restoreFromSaved(loadedDraft, loadedImage = loadedImg, fallbackTitle = "Portrait")
            assertNotNull(holder.draft.value.image)
            assertTrue(holder.draft.value.isEeLab)
            assertEquals(CircuitTopology.SERIES_RLC, holder.draft.value.eeParams.topology)
            assertEquals(CircuitPlotKind.PHASOR, holder.draft.value.eeParams.plotKind)
            assertEquals(500.0, holder.draft.value.eeParams.probeFreqHz, 0.01)

            val compiledEe = StudioCompiler.compile(holder.draft.value, ConfigPayload.default())
            assertTrue(compiledEe.job.document.name.startsWith("ee_series_rlc"))

            val noImgDraft = loadedDraft.copy(hasImageFile = false, imageLabel = null, isEeLab = false)
            holder.restoreFromSaved(noImgDraft, loadedImage = null, fallbackTitle = "NoImg")
            assertNull(holder.draft.value.image)
            assertNull(holder.draft.value.imageLabel)
            assertFalse(holder.draft.value.isEeLab)

            val savedDir = File(tempDir, saved.meta.id)
            File(savedDir, "draft.json").writeText("{corrupted")
            assertNull(store.loadDraft(saved.meta.id))
            val afterCorrupt = store.listAll()
            assertEquals(1, afterCorrupt.size)
            assertTrue(afterCorrupt[0].isCorrupt)

            File(savedDir, "saving.lock").writeText("1")
            assertNull(store.loadImage(saved.meta.id))
            File(savedDir, "saving.lock").delete()
            File(savedDir, "image.lum").writeBytes(byteArrayOf(0, 1, 2, 3))
            assertNull(store.loadImage(saved.meta.id))

            assertTrue(store.delete(saved.meta.id))
            assertFalse(store.delete(saved.meta.id))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}