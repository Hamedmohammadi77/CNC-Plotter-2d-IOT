package com.plotter.simulator

import com.plotter.protocol.AxisInvertMask
import com.plotter.protocol.BacklashMode
import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.DownstreamMessage
import com.plotter.protocol.MotionCmd
import com.plotter.protocol.MotionFlags
import com.plotter.protocol.MotionPayload
import com.plotter.protocol.PlotterAxis
import com.plotter.protocol.PlotterJson
import com.plotter.protocol.PltFileCodec
import com.plotter.protocol.PltFileEntryDto
import com.plotter.protocol.StatusFlags
import com.plotter.protocol.SystemState
import com.plotter.protocol.ZeroMask
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VirtualMechanicsAndStorageTest {
    @Test
    fun fixedMmAndStepsUseSymmetricRounding() {
        assertEquals(326, VirtualMechanics.fixedMmToSteps(500, 6519))
        assertEquals(-326, VirtualMechanics.fixedMmToSteps(-500, 6519))
        assertEquals(0, VirtualMechanics.fixedMmToSteps(0, 6519))
        assertEquals(500.toShort(), VirtualMechanics.stepsToFixedMm(326, 6519))
        assertEquals((-500).toShort(), VirtualMechanics.stepsToFixedMm(-326, 6519))
    }

    @Test
    fun sanitizeConfigAppliesAllFirmwareClamps() {
        val raw = ConfigPayload(
            backlashMode = BacklashMode.FIRMWARE,
            axisInvertMask = 0xFF,
            reserved = 0x55,
            defaultDrawDelayUs = 100,
            defaultRapidDelayUs = 200,
            defaultZDelayUs = 300,
            zUpPos = 2000,
            zDownPos = -900,
            zMinPos = 500,
            zMaxPos = 100,
            maxTravelX = 50000,
            maxTravelY = 40000,
            stepsPerMmXX100 = 0,
            stepsPerMmYX100 = 0,
            stepsPerMmZX100 = 0,
            coilIdleTimeoutMs = 9999
        )
        val clean = VirtualMechanics.sanitizeConfig(raw)
        assertEquals(AxisInvertMask.VALID_MASK, clean.axisInvertMask)
        assertEquals(0, clean.reserved)
        assertEquals(700, clean.defaultDrawDelayUs)
        assertEquals(700, clean.defaultRapidDelayUs)
        assertEquals(700, clean.defaultZDelayUs)
        assertEquals((-200).toShort(), clean.zMinPos)
        assertEquals(1000.toShort(), clean.zMaxPos)
        assertEquals(1000.toShort(), clean.zUpPos)
        assertEquals((-200).toShort(), clean.zDownPos)
        assertEquals(32766, clean.maxTravelX)
        assertEquals(32766, clean.maxTravelY)
        assertEquals(6519, clean.stepsPerMmXX100)
        assertEquals(2000, clean.coilIdleTimeoutMs)
    }

    @Test
    fun bootStartsPenUpAndZeroedRequiresBothXy() {
        val mech = VirtualMechanics()
        assertEquals(500.toShort(), mech.currentZFixed)
        assertFalse(mech.isPenDown)
        assertFalse(mech.isZeroed)

        mech.setZero(ZeroMask.X)
        assertFalse(mech.isZeroed)

        mech.setZero(ZeroMask.XY)
        assertTrue(mech.isZeroed)
    }

    @Test
    fun backlashReversalDoesNotDriftLogicalPositionAndCoilsAutoCutoff() {
        val mech = VirtualMechanics()
        val p1 = mech.moveSteps(100, 0, 0, nowMs = 1000L)
        assertEquals(100, p1)
        assertEquals(100, mech.stepsX)
        assertEquals(0, mech.backlashInjectionsX)
        assertEquals(StatusFlags.COIL_X, mech.coilMask)

        val p2 = mech.moveSteps(-100, 0, 0, nowMs = 1100L)
        assertEquals(122, p2)
        assertEquals(0, mech.stepsX)
        assertEquals(1, mech.backlashInjectionsX)

        mech.checkThermalWatchdog(nowMs = 1599L)
        assertEquals(StatusFlags.COIL_X, mech.coilMask)
        mech.checkThermalWatchdog(nowMs = 1600L)
        assertEquals(0, mech.coilMask)
    }

    @Test
    fun softLimitClampingReportsExceedance() {
        val mech = VirtualMechanics()
        val (clampedNeg, negExceeded) = mech.clampTargetSteps(PlotterAxis.X, -50)
        assertEquals(0, clampedNeg)
        assertTrue(negExceeded)

        val maxSteps = mech.fixedMmToSteps(PlotterAxis.X, 10000)
        val (clampedPos, posExceeded) = mech.clampTargetSteps(PlotterAxis.X, maxSteps + 500)
        assertEquals(maxSteps, clampedPos)
        assertTrue(posExceeded)
    }

    @Test
    fun inkRecorderSeparatesPenDownAndTravelAndIgnoresZeroXy() {
        val recorder = VirtualInkRecorder()
        recorder.record(0, 0, 0, 0, 500, isPenDown = false, seqId = 1L)
        recorder.record(0, 0, 1000, 1000, 500, isPenDown = false, seqId = 2L)
        recorder.record(1000, 1000, 5000, 1000, 0, isPenDown = true, seqId = 3L)

        assertEquals(2, recorder.snapshot().size)
        assertEquals(1, recorder.travelStrokeCount())
        assertEquals(1, recorder.inkStrokeCount())
        assertEquals(10f, recorder.snapshot()[1].x1Mm, 0.001f)
        assertEquals(50f, recorder.snapshot()[1].x2Mm, 0.001f)
    }

    @Test
    fun virtualStorageEnforcesAuthValidationAndBounds() {
        val settings = SimulatorSettings(profile = FirmwareProfile.FULL)
        val secret = settings.secretBytes()
        val storage = VirtualStorage(capacityBytes = 4096L, mounted = true)
        val pltBytes = PltFileCodec.encodeMessages(
            listOf(
                DownstreamMessage.Motion(
                    MotionPayload(1L, MotionCmd.LINEAR_MOVE, MotionFlags.END_JOB, 12000, 5000, 0, 1500)
                )
            ),
            boundsX = 12000,
            boundsY = 5000
        )

        assertEquals(401, storage.listFiles(true, null, secret).statusCode)
        assertEquals(400, storage.uploadFile("../bad.plt", pltBytes, SystemState.IDLE, true, settings.secretHex, secret).statusCode)
        assertEquals(400, storage.uploadFile("big.plt", pltBytes, SystemState.STREAMING, true, settings.secretHex, secret).statusCode)
        assertEquals(200, storage.uploadFile("big.plt", pltBytes, SystemState.IDLE, true, settings.secretHex, secret).statusCode)

        val listResp = storage.listFiles(true, settings.secretHex.lowercase(), secret)
        assertEquals(200, listResp.statusCode)
        val entries = PlotterJson.instance.decodeFromString(ListSerializer(PltFileEntryDto.serializer()), listResp.bodyJson)
        assertEquals(1, entries.size)
        assertEquals("big.plt", entries[0].name)

        val runTooBig = storage.loadForRun("big.plt", SystemState.IDLE, 10000, 10000, true, settings.secretHex, secret)
        assertTrue(runTooBig is LoadForRunResult.Rejected)
        assertTrue((runTooBig as LoadForRunResult.Rejected).softLimitExceeded)
        assertEquals(409, runTooBig.response.statusCode)

        val runOk = storage.loadForRun("big.plt", SystemState.IDLE, 15000, 10000, true, settings.secretHex, secret)
        assertTrue(runOk is LoadForRunResult.Ready)

        assertEquals(200, storage.deleteFile("big.plt", SystemState.IDLE, true, settings.secretHex, secret).statusCode)
        assertEquals(409, storage.deleteFile("big.plt", SystemState.IDLE, true, settings.secretHex, secret).statusCode)
    }
}