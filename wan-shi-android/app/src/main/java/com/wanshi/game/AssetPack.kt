package com.wanshi.game

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 真文件资产包（v0.4.4 资产管线）：assets/ 下纹理 PNG 与音频 WAV 由
 * tools/asset_pipeline/generate_assets.py 批量生成落盘，manifest.json 登记
 * 每文件类别/字节/sha256。游戏启动时读取清单并解码天空/地面纹理，
 * 音频后端优先播放 assets/audio/<cue>.wav，缺失才回退程序合成。
 * 程序化参数组合数不算资产；这里只认落盘文件。
 */
object AssetPack {
    data class Entry(val name: String, val path: String, val category: String, val bytes: Long)

    @Volatile var entries: List<Entry> = emptyList()
        private set
    @Volatile var totalBytes: Long = 0
        private set
    private val bitmaps = HashMap<String, ImageBitmap?>()
    private var assets: AssetManager? = null

    /** 纯解析（可单测）：从 manifest.json 文本提取条目。 */
    fun parseManifest(json: String): List<Entry> {
        val out = ArrayList<Entry>()
        val re = Regex(
            "\\{\\s*\"name\":\\s*\"([^\"]+)\",\\s*\"path\":\\s*\"([^\"]+)\"," +
                "\\s*\"category\":\\s*\"([^\"]+)\",\\s*\"bytes\":\\s*(\\d+)"
        )
        for (m in re.findAll(json)) {
            out.add(Entry(m.groupValues[1], m.groupValues[2], m.groupValues[3],
                m.groupValues[4].toLong()))
        }
        return out
    }

    fun init(assetManager: AssetManager) {
        if (assets != null) return
        assets = assetManager
        try {
            val json = assetManager.open("manifest.json").bufferedReader().use { it.readText() }
            entries = parseManifest(json)
            totalBytes = entries.sumOf { it.bytes }
        } catch (_: Exception) {
            entries = emptyList(); totalBytes = 0
        }
    }

    fun summary(): String =
        if (entries.isEmpty()) "资产包未加载"
        else "真资产 ${entries.size} 文件 · ${totalBytes / 1024 / 1024}MB" +
            "（纹理 ${entries.count { it.path.endsWith(".png") }} · 音频 ${entries.count { it.path.endsWith(".wav") }}）"

    /** 解码纹理（缓存）；缺失返回 null，调用方回退程序化绘制。 */
    fun texture(name: String): ImageBitmap? {
        if (bitmaps.containsKey(name)) return bitmaps[name]
        val bmp = try {
            assets?.open("textures/$name.png")?.use { BitmapFactory.decodeStream(it) }
                ?.asImageBitmap()
        } catch (_: Exception) { null }
        bitmaps[name] = bmp
        return bmp
    }

    /** 按小时选天空纹理名。 */
    fun skyName(hour: Float): String = when {
        hour < 5.5f || hour >= 19.5f -> "sky_night"
        hour < 8.5f -> "sky_dawn"
        hour < 16.5f -> "sky_noon"
        else -> "sky_dusk"
    }

    /** 读取 assets/audio/<cue>.wav 的 PCM16 采样；格式不符返回 null。 */
    fun audioPcm(cueId: String): ShortArray? {
        val am = assets ?: return null
        return try {
            am.open("audio/$cueId.wav").use { parseWavPcm(it) }
        } catch (_: Exception) { null }
    }

    /** 纯解析 WAV（RIFF/fmt/data，PCM16 单声道），可单测。 */
    fun parseWavPcm(input: InputStream): ShortArray? {
        val bytes = input.readBytes()
        if (bytes.size < 44) return null
        if (String(bytes, 0, 4) != "RIFF" || String(bytes, 8, 4) != "WAVE") return null
        var pos = 12
        var channels = 0; var bits = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            val size = ByteBuffer.wrap(bytes, pos + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (size < 0 || pos + 8 + size > bytes.size + 1) return null
            when (id) {
                "fmt " -> {
                    val bb = ByteBuffer.wrap(bytes, pos + 8, size).order(ByteOrder.LITTLE_ENDIAN)
                    bb.short // audioFormat
                    channels = bb.short.toInt()
                    bb.int // sampleRate
                    bb.int // byteRate
                    bb.short // blockAlign
                    bits = bb.short.toInt()
                }
                "data" -> {
                    if (channels != 1 || bits != 16) return null
                    val count = size / 2
                    val out = ShortArray(count)
                    ByteBuffer.wrap(bytes, pos + 8, count * 2)
                        .order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out)
                    return out
                }
            }
            pos += 8 + size + (size % 2)
        }
        return null
    }
}
