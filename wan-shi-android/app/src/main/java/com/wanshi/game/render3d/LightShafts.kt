package com.wanshi.game.render3d

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.asin
import kotlin.math.sqrt

/**
 * 体积光近似 (用户 2026-12-20 问「没有类似体积光吗」)。
 *
 * 能力实查: Filament 1.65.0 无真体积光/体积雾/god rays——
 * classes.jar 只有 View.FogOptions 全局指数雾 (已接线, 见
 * VillageFilamentController.updateLighting), 官方特性表也只列
 * "Global fog"。真体积散射 (ray marching) 引擎不提供, 只能近似。
 *
 * 近似做法 (业界手游通用): 光柱面片 (light shaft billboard)
 * - 每道光 = 两张交叉面片 (X 形), 沿太阳光方向斜落,
 *   顶点色 alpha 沿长度/宽度双向渐隐, 无硬边;
 * - 材质 unlit + alphaMode BLEND + emissive 暖阳色, 与已接线的
 *   指数雾/bloom 配合: 雾给空气感, bloom 给辉光, 面片给光束形;
 * - 锚点用真登记源: 窗光源 (NightGlow WINDOW, 窗纸外) 做窗光束,
 *   民居檐口 (同源 houseId 去重, 屋檐高) 做清晨檐口斜光;
 *   林间光柱缺树木位置导出 (VillageParts 未登记 treePos),
 *   本刀不凭空撒浮空光柱, 待 VillageMesh 导出树锚点再补。
 * - 强度时辰联动: 太阳高度角 2°~28° 最强 (清晨/黄昏斜射),
 *   正午趋零 (顶光无光束), 夜里零; 天气: 晴 1 / 多云 0.35 /
 *   雨雪 0 (无直射光不成束)。
 *
 * 限制直说: 面片不是真散射——不随遮挡物形状切分 (树影间隙
 * 不会真漏光), 近看/侧看有面片感 (交叉面缓解), 不投地面光斑
 * (地面亮斑靠真阴影贴图)。重建键 0.25 游戏小时桶+天气+玩家
 * 8m 格, 与 NightGlow 同口径节流, 不逐帧重建。
 */
object LightShafts {

    /** 光束强度 0..1: sunDir 为指向太阳的单位向量 (GI.Params.sunDir 同源)。 */
    fun intensity(sunDir: FloatArray, weather: Int): Float {
        val elevDeg = Math.toDegrees(asin(sunDir[1].coerceIn(-1f, 1f).toDouble())).toFloat()
        if (elevDeg < 1.5f || elevDeg > 34f) return 0f
        // 2° 起、10° 峰、28° 后衰减到 34° 零: 斜射才成束
        val byElev = when {
            elevDeg < 10f -> (elevDeg - 1.5f) / 8.5f
            elevDeg < 22f -> 1f
            else -> 1f - (elevDeg - 22f) / 12f
        }
        val byWeather = when (weather) {
            0 -> 1f        // 晴
            1 -> 0.35f     // 多云: 直射弱
            else -> 0f     // 雨/雪/雾: 无直射不成束
        }
        return (byElev * byWeather).coerceIn(0f, 1f)
    }

    /** 重建键: 0.25 游戏小时桶 + 天气 + 玩家 8m 格 (锚点筛选随格变)。 */
    fun shaftKey(hourFloat: Float, weather: Int, playerX: Float, playerZ: Float): String =
        "${(hourFloat * 4).toInt()}/$weather/${(playerX / 8f).toInt()}/${(playerZ / 8f).toInt()}"

    /**
     * 生成光柱层 GLB。intensity<=0.03 或无锚点返回 null (控制器摘资产)。
     * 只取玩家 45m 内锚点, 窗光束上限 24 道、檐口光束上限 16 道防 overdraw。
     */
    fun buildShaftGlb(
        sources: List<NightGlow.GlowSource>,
        playerX: Float, playerZ: Float,
        sunDir: FloatArray, sunColor: FloatArray,
        intensity: Float
    ): ByteArray? {
        if (intensity <= 0.03f) return null
        // 光行进方向 = -sunDir; 水平分量决定光束落向
        var lx = -sunDir[0]; var ly = -sunDir[1]; var lz = -sunDir[2]
        val ll = sqrt(lx * lx + ly * ly + lz * lz).coerceAtLeast(1e-4f)
        lx /= ll; ly /= ll; lz /= ll
        if (ly > -0.03f) return null // 太阳贴地平线以下不成束

        data class Anchor(val x: Float, val y: Float, val z: Float,
                          val len: Float, val width: Float, val gain: Float)
        val anchors = ArrayList<Anchor>()
        val near = sources.filter {
            val dx = it.x - playerX; val dz = it.z - playerZ
            dx * dx + dz * dz < 45f * 45f
        }
        // 窗光束: 窗纸面外侧起, 沿光向斜落入院/街面
        near.filter { it.kind == NightGlow.GlowKind.WINDOW }
            .sortedBy { (it.x - playerX) * (it.x - playerX) + (it.z - playerZ) * (it.z - playerZ) }
            .take(24)
            .forEach { anchors.add(Anchor(it.x, it.y + 0.4f, it.z, 7f, 1.15f, 1f)) }
        // 檐口光束: 每户一根, 屋檐高 (窗源 y+1.6) 向阳侧斜落
        near.filter { it.kind == NightGlow.GlowKind.WINDOW }
            .distinctBy { it.houseId }
            .sortedBy { (it.x - playerX) * (it.x - playerX) + (it.z - playerZ) * (it.z - playerZ) }
            .take(16)
            .forEach {
                anchors.add(Anchor(
                    it.x + sunDir[0] * 1.2f, it.y + 1.7f, it.z + sunDir[2] * 1.2f,
                    9f, 1.8f, 0.55f))
            }
        if (anchors.isEmpty()) return null

        val pos = ArrayList<Float>(); val col = ArrayList<Float>()
        val idx = ArrayList<Int>()
        // 面片横向轴: 与光向垂直的水平轴 + 绕光向转 90° 的第二轴 (X 交叉)
        var ax = -lz; var az = lx
        val al = sqrt(ax * ax + az * az).coerceAtLeast(1e-4f); ax /= al; az /= al
        // 第二轴 = 光向 × 第一轴
        val bx = ly * az - lz * 0f; val by = lz * ax - lx * az; val bz = lx * 0f - ly * ax
        val bl = sqrt(bx * bx + by * by + bz * bz).coerceAtLeast(1e-4f)
        val axes = listOf(
            floatArrayOf(ax, 0f, az),
            floatArrayOf(bx / bl, by / bl, bz / bl)
        )
        // 沿长度 5 段、横向 3 列 (左缘/中心/右缘), alpha 双向渐隐
        val segs = 5
        val cols = floatArrayOf(-1f, 0f, 1f)
        val colFade = floatArrayOf(0f, 1f, 0f)
        for (a in anchors) {
            for (axis in axes) {
                val base = pos.size / 3
                for (s in 0..segs) {
                    val t = s.toFloat() / segs
                    // 顶端最亮、落地渐隐; 顶端也留 0.25 防截断硬边
                    val lenFade = (1f - t) * (1f - t) * 0.9f + 0.1f * (1f - t)
                    val w = a.width * (0.55f + 0.75f * t) // 落地扩散
                    val cx = a.x + lx * a.len * t
                    val cy = maxOf(0.06f, a.y + ly * a.len * t)
                    val cz = a.z + lz * a.len * t
                    for (c in cols.indices) {
                        pos.add(cx + axis[0] * cols[c] * w)
                        pos.add(cy + axis[1] * cols[c] * w)
                        pos.add(cz + axis[2] * cols[c] * w)
                        val alpha = intensity * a.gain * lenFade * colFade[c] * 0.34f
                        col.add(sunColor[0]); col.add(sunColor[1]); col.add(sunColor[2])
                        col.add(alpha.coerceIn(0f, 1f))
                    }
                }
                for (s in 0 until segs) for (c in 0 until 2) {
                    val v0 = base + s * 3 + c; val v1 = v0 + 1
                    val v2 = v0 + 3; val v3 = v0 + 4
                    idx.addAll(listOf(v0, v2, v1, v1, v2, v3))
                }
            }
        }
        return packGlb(pos, col, idx)
    }

    private fun packGlb(
        pos: ArrayList<Float>, col: ArrayList<Float>, idx: ArrayList<Int>
    ): ByteArray {
        val bin = ByteArrayOutputStream()
        fun pad4() { while (bin.size() % 4 != 0) bin.write(0) }
        val vCount = pos.size / 3
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (i in 0 until vCount) {
            minX = minOf(minX, pos[i * 3]); maxX = maxOf(maxX, pos[i * 3])
            minY = minOf(minY, pos[i * 3 + 1]); maxY = maxOf(maxY, pos[i * 3 + 1])
            minZ = minOf(minZ, pos[i * 3 + 2]); maxZ = maxOf(maxZ, pos[i * 3 + 2])
        }
        pad4(); val posOff = bin.size()
        val pb = ByteBuffer.allocate(pos.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        pos.forEach { pb.putFloat(it) }; bin.write(pb.array())
        pad4(); val colOff = bin.size()
        val cb = ByteBuffer.allocate(col.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        col.forEach { cb.putFloat(it) }; bin.write(cb.array())
        pad4(); val idxOff = bin.size()
        val ib = ByteBuffer.allocate(idx.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        idx.forEach { ib.putInt(it) }; bin.write(ib.array())
        val binBytes = bin.toByteArray()
        val json = "{\"asset\":{\"version\":\"2.0\",\"generator\":\"wanshi-light-shafts\"}," +
            "\"extensionsUsed\":[\"KHR_materials_unlit\"]," +
            "\"scene\":0,\"scenes\":[{\"nodes\":[0]}]," +
            "\"nodes\":[{\"mesh\":0,\"name\":\"light-shafts\"}]," +
            "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0,\"COLOR_0\":1}," +
            "\"indices\":2,\"material\":0}]}]," +
            "\"materials\":[{\"name\":\"light-shaft\",\"alphaMode\":\"BLEND\"," +
            "\"pbrMetallicRoughness\":{\"baseColorFactor\":[1,1,1,1]," +
            "\"metallicFactor\":0,\"roughnessFactor\":1}," +
            "\"emissiveFactor\":[0.55,0.42,0.26],\"doubleSided\":true," +
            "\"extensions\":{\"KHR_materials_unlit\":{}}}]," +
            "\"accessors\":[" +
            "{\"bufferView\":0,\"componentType\":5126,\"count\":$vCount,\"type\":\"VEC3\"," +
            "\"min\":[$minX,$minY,$minZ],\"max\":[$maxX,$maxY,$maxZ]}," +
            "{\"bufferView\":1,\"componentType\":5126,\"count\":$vCount,\"type\":\"VEC4\"}," +
            "{\"bufferView\":2,\"componentType\":5125,\"count\":${idx.size},\"type\":\"SCALAR\"}]," +
            "\"bufferViews\":[" +
            "{\"buffer\":0,\"byteOffset\":$posOff,\"byteLength\":${pos.size * 4}}," +
            "{\"buffer\":0,\"byteOffset\":$colOff,\"byteLength\":${col.size * 4}}," +
            "{\"buffer\":0,\"byteOffset\":$idxOff,\"byteLength\":${idx.size * 4}}]," +
            "\"buffers\":[{\"byteLength\":${binBytes.size}}]}"
        val jsonBytes = json.toByteArray(Charsets.UTF_8)
        val jsonPad = (4 - jsonBytes.size % 4) % 4
        val binPad = (4 - binBytes.size % 4) % 4
        val total = 12 + 8 + jsonBytes.size + jsonPad + 8 + binBytes.size + binPad
        val out = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(0x46546C67); out.putInt(2); out.putInt(total)
        out.putInt(jsonBytes.size + jsonPad); out.putInt(0x4E4F534A)
        out.put(jsonBytes); repeat(jsonPad) { out.put(0x20) }
        out.putInt(binBytes.size + binPad); out.putInt(0x004E4942)
        out.put(binBytes); repeat(binPad) { out.put(0) }
        return out.array()
    }
}
