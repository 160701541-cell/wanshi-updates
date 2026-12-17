package com.wanshi.game.render3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * GLB 头校验回归。
 *
 * 这些用例盯的是真实事故形态：主线 assets 里放着一个 Git LFS 指针文本、
 * 或者文件传了一半，Filament 侧只会得到 null，玩家看到的是一片空天空。
 */
class GlbHeaderTest {

    private fun glb(length: Int = 32, magic: Int = GlbHeader.MAGIC, version: Int = GlbHeader.VERSION): ByteArray {
        val b = ByteArray(length)
        writeUInt32LE(b, 0, magic)
        writeUInt32LE(b, 4, version)
        writeUInt32LE(b, 8, length)
        return b
    }

    private fun writeUInt32LE(b: ByteArray, offset: Int, value: Int) {
        b[offset] = (value and 0xFF).toByte()
        b[offset + 1] = ((value shr 8) and 0xFF).toByte()
        b[offset + 2] = ((value shr 16) and 0xFF).toByte()
        b[offset + 3] = ((value shr 24) and 0xFF).toByte()
    }

    @Test
    fun legalGlbHeaderPasses() {
        assertTrue(GlbHeader.check(glb()) is GlbHeader.Result.Ok)
    }

    @Test
    fun emptyFileIsTooShort() {
        val r = GlbHeader.check(ByteArray(0))
        assertTrue(r is GlbHeader.Result.TooShort)
        assertEquals(0, (r as GlbHeader.Result.TooShort).actual)
    }

    @Test
    fun lfsPointerTextIsRejectedAsBadMagic() {
        // Git LFS 指针文件的实际开头，最常见的一条静默失败来源。
        val pointer = "version https://git-lfs.github.com/spec/v1\noid sha256:55959022\nsize 139000\n"
            .toByteArray(Charsets.UTF_8)
        val r = GlbHeader.check(pointer)
        assertTrue(r is GlbHeader.Result.BadMagic)
        assertTrue(GlbHeader.describe(r).contains("不是 GLB"))
    }

    @Test
    fun glbVersion1IsRejected() {
        val r = GlbHeader.check(glb(version = 1))
        assertTrue(r is GlbHeader.Result.BadVersion)
        assertEquals(1, (r as GlbHeader.Result.BadVersion).actual)
    }

    @Test
    fun truncatedGlbReportsLengthMismatch() {
        val full = glb(length = 512)
        val cut = full.copyOf(256)
        val r = GlbHeader.check(cut)
        assertTrue(r is GlbHeader.Result.LengthMismatch)
        val mismatch = r as GlbHeader.Result.LengthMismatch
        assertEquals(512, mismatch.declared)
        assertEquals(256, mismatch.actual)
    }

    @Test
    fun fiveByteStubIsTooShortNotBadMagic() {
        // 传入少于头长度的数据必须报“截断”，不能越过下标去读魔数。
        val r = GlbHeader.check(byteArrayOf(0x67, 0x6C, 0x54, 0x46, 0x02))
        assertTrue(r is GlbHeader.Result.TooShort)
        assertEquals(5, (r as GlbHeader.Result.TooShort).actual)
    }

    @Test
    fun messageStatesExpectedMagicInHex() {
        val r = GlbHeader.Result.BadMagic(0x0A0D0A0D)
        val text = GlbHeader.describe(r)
        assertTrue(text.contains("0xa0d0a0d"))
        assertTrue(text.contains("0x46546c67"))
    }
}
