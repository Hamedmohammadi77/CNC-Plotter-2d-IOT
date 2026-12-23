package com.plotter.protocol

import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthPltHttpTest {
    @Test
    fun goldenVector4HmacSha256ChallengeResponse() {
        val secret = requireNotNull(PlotterAuth.parseHexSecret("00112233445566778899AABBCCDDEEFF"))
        val challenge = 0x0102030405060708L
        val nonce = 0x11223344L

        val handshake = PlotterAuth.buildHandshake(secret, challenge, nonce)
        assertEquals(
            "DE3B885893D079634E207477F04529CCD798275FEFB327D7D21BF219CE56A88D",
            PlotterAuth.toHexUpper(handshake.hmacSha256)
        )
        assertTrue(PlotterAuth.verifyHandshake(secret, challenge, handshake))

        val tampered = handshake.hmacSha256.copyOf().apply { this[0] = (this[0].toInt() xor 1).toByte() }
        assertFalse(PlotterAuth.verifyHandshake(secret, challenge, AuthHandshakePayload(nonce, tampered)))
    }

    @Test
    fun constantTimeHexSecretComparisonIsCaseInsensitive() {
        val secret = requireNotNull(PlotterAuth.parseHexSecret("A8F4B92C11E03D7A9C44B20F6E81A5C3"))
        assertTrue(PlotterAuth.constantTimeHexSecretEquals("a8f4b92c11e03d7a9c44b20f6e81a5c3", secret))
        assertFalse(PlotterAuth.constantTimeHexSecretEquals("00000000000000000000000000000000", secret))
        assertFalse(PlotterAuth.constantTimeHexSecretEquals("short", secret))
    }

    @Test
    fun pairingQrParsesSpecExampleAndRejectsInvalidInputs() {
        val raw = "PLT1|192.168.4.1|8080|A8F4B92C11E03D7A9C44B20F6E81A5C3"
        val parsed = PairingQrParser.parse(raw)
        assertNotNull(parsed)
        val ok = requireNotNull(parsed)
        assertEquals("192.168.4.1", ok.host)
        assertEquals(8080, ok.port)
        assertEquals("A8F4B92C11E03D7A9C44B20F6E81A5C3", ok.secretHex)
        assertEquals(raw, PairingQrParser.format(ok.host, ok.port, ok.secretBytes))

        assertNull(PairingQrParser.parse("PLT2|192.168.4.1|8080|A8F4B92C11E03D7A9C44B20F6E81A5C3"))
        assertNull(PairingQrParser.parse("PLT1|192.168.4.1|70000|A8F4B92C11E03D7A9C44B20F6E81A5C3"))
        assertNull(PairingQrParser.parse("PLT1|192.168.4.1/ws|8080|A8F4B92C11E03D7A9C44B20F6E81A5C3"))
        assertNull(PairingQrParser.parse("PLT1|192.168.4.1|8080|NOTHEX"))
    }

    @Test
    fun pltFileEncodeDecodeRoundTripAndValidation() {
        val msgs = listOf(
            DownstreamMessage.Motion(MotionPayload(1L, MotionCmd.RAPID_MOVE, 0, 1000, 1000, 500, 0)),
            DownstreamMessage.Motion(MotionPayload(2L, MotionCmd.PEN_DOWN, 0, ProtocolContract.COORD_UNCHANGED, ProtocolContract.COORD_UNCHANGED, 0, 0)),
            DownstreamMessage.Motion(MotionPayload(3L, MotionCmd.LINEAR_MOVE, MotionFlags.END_JOB, 5000, 5000, 0, 1500))
        )
        val bytes = PltFileCodec.encodeMessages(msgs, boundsX = 5000, boundsY = 5000)
        assertArrayEquals(byteArrayOf(0x50, 0x4C, 0x54, 0x31), bytes.copyOfRange(0, 4))
        assertEquals(16 + 19 * 3, bytes.size)

        val decoded = PltFileCodec.decode(bytes)
        assertTrue(decoded is PltDecodeResult.Success)
        val file = (decoded as PltDecodeResult.Success).file
        assertEquals(3L, file.header.packetCount)
        assertEquals(5000, file.header.boundsX)
        assertEquals(5000, file.header.boundsY)
        assertEquals(3, file.frames.size)
        assertEquals(MessageDecodeResult.Success(msgs[2]), MessageCodec.decodeDownstreamFrame(file.frames[2]))

        val corrupted = bytes.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 0xFF).toByte() }
        assertEquals(PltDecodeResult.Failure(PltError.CORRUPT_FRAME), PltFileCodec.decode(corrupted))

        val badMagic = bytes.copyOf().apply { this[0] = 0x00 }
        assertEquals(PltDecodeResult.Failure(PltError.BAD_MAGIC), PltFileCodec.decode(badMagic))

        val badCount = bytes.copyOf().apply { this[8] = 9 }
        assertEquals(PltDecodeResult.Failure(PltError.PACKET_COUNT_MISMATCH), PltFileCodec.decode(badCount))
    }

    @Test
    fun pltFilenameValidationMatchesFirmwareRules() {
        assertTrue(PltFileCodec.isValidFilename("a.plt"))
        assertTrue(PltFileCodec.isValidFilename("square_50mm-v1.plt"))
        assertFalse(PltFileCodec.isValidFilename(".plt"))
        assertFalse(PltFileCodec.isValidFilename("square.gcode"))
        assertFalse(PltFileCodec.isValidFilename("../escape.plt"))
        assertFalse(PltFileCodec.isValidFilename("has space.plt"))
        assertFalse(PltFileCodec.isValidFilename("a".repeat(45) + ".plt"))
    }

    @Test
    fun httpApiDtosDecodeExactEsp32JsonSchemas() {
        val infoJson = """{"name":"cnc-plotter","fw_version":131072,"protocol_version":2,"boot_id":42,"auth_required":false,"paired":true,"wifi_mode":1,"ip":"192.168.4.1","free_heap":240000,"fs_free_bytes":1048576,"future_field":99}"""
        val info = PlotterJson.instance.decodeFromString(DeviceInfoDto.serializer(), infoJson)
        assertEquals("cnc-plotter", info.name)
        assertEquals(0x00020000L, info.fwVersion)
        assertEquals(2, info.protocolVersion)
        assertTrue(info.paired)
        assertEquals(42L, info.bootId)
        assertEquals("192.168.4.1", info.ip)

        val filesJson = """[{"name":"box.plt","size":73,"packets":3,"bounds_x":5000,"bounds_y":5000,"meta":{"title":"Box","tags":["cal"],"engine_id":"diag_square","score":0.91}}]"""
        val files = PlotterJson.instance.decodeFromString(ListSerializer(PltFileEntryDto.serializer()), filesJson)
        assertEquals(1, files.size)
        assertEquals("box.plt", files[0].name)
        assertEquals("Box", files[0].meta?.title)
        assertEquals("diag_square", files[0].meta?.engineId)

        val ok = PlotterJson.instance.decodeFromString(ApiOkDto.serializer(), """{"ok":true}""")
        assertTrue(ok.ok)

        val err = PlotterJson.instance.decodeFromString(ApiErrorDto.serializer(), """{"error":"unauthorized"}""")
        assertEquals("unauthorized", err.error)
    }
}