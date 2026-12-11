package com.moviro.app.data.remote

import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class PlayerMetadataTest {
    private fun fileType() = Buffer().writeInt(32).writeUtf8("ftypisom").writeInt(512).writeUtf8("isomiso2avc1mp41")

    @Test fun `large moov points to the next box without treating the prefix as playable`() {
        val prefix = fileType().writeInt(6_044_197).writeUtf8("moov").readByteArray()
        val result = requireNotNull(PlayerMetadata.probeProgressive(prefix, 592_481_539, "video/mp4", audio = false))
        assertEquals("video/mp4", result.mime)
        assertEquals(6_044_229L, result.nextMp4Box)
        assertNull(PlayerMetadata.probeProgressive(prefix, prefix.size.toLong(), "video/mp4", audio = false))
    }

    @Test fun `extended moov size must include payload and fit within the file`() {
        val length = 2_000_000L
        val valid = fileType().writeInt(1).writeUtf8("moov").writeLong(1_000_000).readByteArray()
        assertEquals(1_000_032L, PlayerMetadata.probeProgressive(valid, length, "video/mp4", audio = false)?.nextMp4Box)
        for (size in listOf(15L, 16L, length, Long.MAX_VALUE)) {
            val malformed = fileType().writeInt(1).writeUtf8("moov").writeLong(size).readByteArray()
            assertNull(PlayerMetadata.probeProgressive(malformed, length, "video/mp4", audio = false))
        }
    }

    @Test fun `split mdat header is probed again at its box boundary`() {
        val prefix = fileType().writeInt(16).writeUtf8("moov").writeLong(0).writeInt(1).writeUtf8("mdat").readByteArray()
        assertEquals(48L, PlayerMetadata.probeProgressive(prefix, 176, "video/mp4", audio = false)?.nextMp4Box)
    }

    @Test fun `continuation needs an mdat with a payload byte and a valid absolute end`() {
        val offset = 6_044_229L
        val length = offset + 128
        val extended = Buffer().writeInt(1).writeUtf8("mdat").writeLong(128)
        assertFalse(PlayerMetadata.hasMp4Payload(extended.clone().readByteArray(), offset, length))
        assertTrue(PlayerMetadata.hasMp4Payload(extended.writeByte(0).readByteArray(), offset, length))
        assertTrue(PlayerMetadata.hasMp4Payload(Buffer().writeInt(0).writeUtf8("mdat").writeByte(0).readByteArray(), offset, length))
        assertFalse(PlayerMetadata.hasMp4Payload(Buffer().writeInt(129).writeUtf8("mdat").writeByte(0).readByteArray(), offset, length))
    }
}
