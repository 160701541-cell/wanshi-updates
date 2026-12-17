package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AssetPackTest {
    @Test fun manifestParsesEntries() {
        val json = """{"fileCount":2,"entries":[
            {"name":"sky_dawn","path":"textures/sky_dawn.png","category":"sky","bytes":12345,"sha256":"ab"},
            {"name":"footstep","path":"audio/footstep.wav","category":"audio","bytes":7494,"sha256":"cd"}]}"""
        val e = AssetPack.parseManifest(json)
        assertEquals(2, e.size)
        assertEquals("sky_dawn", e[0].name)
        assertEquals(12345L, e[0].bytes)
        assertEquals("audio", e[1].category)
    }

    @Test fun skyNameByHour() {
        assertEquals("sky_night", AssetPack.skyName(2f))
        assertEquals("sky_dawn", AssetPack.skyName(7f))
        assertEquals("sky_noon", AssetPack.skyName(12f))
        assertEquals("sky_dusk", AssetPack.skyName(18f))
    }

    @Test fun wavPcmRoundTrip() {
        val samples = shortArrayOf(0, 1000, -1000, 32767, -32768)
        val data = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { data.putShort(it) }
        val out = ByteArrayOutputStream()
        fun u32(v: Int) = out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        fun u16(v: Int) = out.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array())
        out.write("RIFF".toByteArray()); u32(36 + data.array().size); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); u32(16); u16(1); u16(1); u32(22050); u32(44100); u16(2); u16(16)
        out.write("data".toByteArray()); u32(data.array().size); out.write(data.array())
        val parsed = AssetPack.parseWavPcm(ByteArrayInputStream(out.toByteArray()))
        assertTrue(parsed != null && parsed.contentEquals(samples))
        assertNull(AssetPack.parseWavPcm(ByteArrayInputStream(ByteArray(10))))
    }
}
