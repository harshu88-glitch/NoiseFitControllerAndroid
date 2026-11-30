package com.noisefit.halo.controller

import com.noisefit.halo.controller.proto.SEFunctionId
import com.noisefit.halo.controller.proto.SEWearCodec
import com.noisefit.halo.controller.proto.SEWearCommands
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SEWearCodecTest {
    @Test
    fun findWearEncodingMatchesVerifiedPacket() {
        val pkt = SEWearCommands.simple(SEFunctionId.FIND_WEAR)
        assertArrayEquals(byteArrayOf(0x08, 0xa1.toByte(), 0x01), pkt)
    }

    @Test
    fun musicSyncRoundTripDecodesFields() {
        val pkt = SEWearCommands.syncMusicInfo("Count: 42", "Tally Counter", "Target 108", 42, 108)
        val decoded = SEWearCodec.decode(pkt)
        assertEquals(SEFunctionId.SYNC_MUSIC_INFO, decoded.getIntOrNull(1))
        val info = decoded.getMsg(14)?.getMsg(1)
        assertEquals("Count: 42", info?.getStr(2))
        assertEquals("Tally Counter", info?.getStr(3))
        assertEquals(42, info?.getIntOrNull(8))
    }
}
