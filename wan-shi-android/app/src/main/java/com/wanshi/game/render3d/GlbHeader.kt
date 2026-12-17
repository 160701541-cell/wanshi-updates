package com.wanshi.game.render3d

/**
 * GLB 容器头校验（glTF 2.0 binary）。
 *
 * 只校验前 12 字节头，不解析 JSON/BIN 块。目的是在交给 Filament 之前，先把
 * “文件根本不存在”“被 Git LFS 指针文件替换”“传输/下载被截断”这几类问题分开，
 * 而不是让 createAsset 返回 null 后在屏幕上留一片静默的空白。
 *
 * 纯 Kotlin，不依赖 Android，可直接 JVM 单测。
 */
object GlbHeader {
    /** "glTF" 的小端读法。 */
    const val MAGIC = 0x46546C67
    const val VERSION = 2
    const val HEADER_BYTES = 12

    sealed class Result {
        /** 头合法。 */
        object Ok : Result()
        data class TooShort(val actual: Int) : Result()
        data class BadMagic(val actual: Int) : Result()
        data class BadVersion(val actual: Int) : Result()
        data class LengthMismatch(val declared: Int, val actual: Int) : Result()
    }

    fun check(bytes: ByteArray): Result {
        if (bytes.size < HEADER_BYTES) return Result.TooShort(bytes.size)
        val magic = readUInt32LE(bytes, 0)
        if (magic != MAGIC) return Result.BadMagic(magic)
        val version = readUInt32LE(bytes, 4)
        if (version != VERSION) return Result.BadVersion(version)
        val declared = readUInt32LE(bytes, 8)
        if (declared != bytes.size) return Result.LengthMismatch(declared, bytes.size)
        return Result.Ok
    }

    /** 给人看的结论，会直接进状态条和 logcat，所以不写英文缩写。 */
    fun describe(result: Result): String = when (result) {
        is Result.Ok -> "GLB 头校验通过"
        is Result.TooShort -> "文件被截断：只有 ${result.actual} 字节，不足 $HEADER_BYTES 字节头"
        is Result.BadMagic ->
            "不是 GLB：文件头为 0x${Integer.toHexString(result.actual)}，应为 0x46546c67（\"glTF\"）"
        is Result.BadVersion -> "GLB 版本不支持：${result.actual}，需要 $VERSION"
        is Result.LengthMismatch ->
            "长度不符：头声明 ${result.declared} 字节，实际 ${result.actual} 字节" +
                "（常见于被 Git LFS 指针替换或传输截断）"
    }

    private fun readUInt32LE(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or
            ((b[offset + 1].toInt() and 0xFF) shl 8) or
            ((b[offset + 2].toInt() and 0xFF) shl 16) or
            ((b[offset + 3].toInt() and 0xFF) shl 24)
}
