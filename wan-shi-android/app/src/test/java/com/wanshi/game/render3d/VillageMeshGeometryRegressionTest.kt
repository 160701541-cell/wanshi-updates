package com.wanshi.game.render3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * T19 村落几何回归门（纯 JVM，无 Android 依赖）。
 *
 * 为什么存在：T16 查出并修掉的两个缺陷 —— `Mesh.sphere()` 球体极点圈白耗
 * 2×seg 个零面积三角（整村 9.7% 的三角是空转），`Mesh.ridge()` 法线写死
 * (0,0.45,0.89) 而模长只有 0.99729 —— 都只是一次性本地审计发现的，
 * 仓库里没有任何测试守着它。谁以后动一下那两个内部函数，都可能悄悄改回去，
 * 而 CI 又是断的，没人会发现。
 *
 * 本测试只读 `VillageMesh.buildVillageParts()` 返回的 GLB 字节，不改生产代码：
 * 1. 所有部件（基础层 + 每栋建筑的不透明版与半透明版，夏冬两季）必须没有零面积三角；
 * 2. 所有法线模长必须 1±1e-4，且位置/法线不得出现 NaN/Inf；
 * 3. 基础层包围盒必须是文档记录的 600 m × 488 m 量级；
 * 4. 每栋建筑的包围盒必须在米级（不是 0.01 或 1000）；
 * 5. 冬季确实换季（字节不同），且布局统计口径不坏。
 */
class VillageMeshGeometryRegressionTest {

    // ---------------------------------------------------------------- 几何审计

    private data class Geo(
        val name: String,
        val triangles: Int,
        val degenerateTriangles: Int,
        val nonUnitNormals: Int,
        val nonFinite: Int,
        val minX: Float, val maxX: Float,
        val minY: Float, val maxY: Float,
        val minZ: Float, val maxZ: Float
    ) {
        val width: Float get() = maxX - minX
        val depth: Float get() = maxZ - minZ
        val height: Float get() = maxY - minY
        val maxDim: Float get() = maxOf(width, height, depth)
    }

    private val unitNormalTolerance = 1e-4f
    private val degenerateAreaEpsilon = 1e-9

    private fun audit(name: String, glb: ByteArray): Geo {
        val g = GlbFile(glb)
        assertTrue("$name: 找不到 POSITION 数据", g.positions.isNotEmpty())
        assertTrue("$name: 顶点数与法线数不一致", g.positions.size == g.normals.size)

        var nonFinite = 0
        for (v in g.positions) if (!v.isFinite()) nonFinite++
        for (v in g.normals) if (!v.isFinite()) nonFinite++

        var nonUnit = 0
        var i = 0
        while (i + 2 < g.normals.size) {
            val x = g.normals[i]; val y = g.normals[i + 1]; val z = g.normals[i + 2]
            if (x.isFinite() && y.isFinite() && z.isFinite()) {
                val len = kotlin.math.sqrt(x * x + y * y + z * z)
                if (kotlin.math.abs(len - 1f) > unitNormalTolerance) nonUnit++
            }
            i += 3
        }

        val vertexCount = g.positions.size / 3
        val idx = g.indices
        val triangles = if (idx != null) idx.size / 3 else vertexCount / 3
        var degenerate = 0
        val corner = IntArray(3)
        for (t in 0 until triangles) {
            for (k in 0 until 3) {
                val vi = if (idx != null) idx[t * 3 + k] else t * 3 + k
                if (vi < 0 || vi >= vertexCount) {
                    throw AssertionError("$name: 三角 $t 引用了越界顶点 $vi (共 $vertexCount 个顶点)")
                }
                corner[k] = vi * 3
            }
            val a = corner[0]; val b = corner[1]; val c = corner[2]
            val ux = g.positions[b] - g.positions[a]
            val uy = g.positions[b + 1] - g.positions[a + 1]
            val uz = g.positions[b + 2] - g.positions[a + 2]
            val vx = g.positions[c] - g.positions[a]
            val vy = g.positions[c + 1] - g.positions[a + 1]
            val vz = g.positions[c + 2] - g.positions[a + 2]
            val cx = uy * vz - uz * vy
            val cy = uz * vx - ux * vz
            val cz = ux * vy - uy * vx
            val crossLen = kotlin.math.sqrt(cx * cx + cy * cy + cz * cz)
            if (!crossLen.isFinite() || crossLen <= degenerateAreaEpsilon) degenerate++
        }

        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        var p = 0
        while (p + 2 < g.positions.size) {
            val x = g.positions[p]; val y = g.positions[p + 1]; val z = g.positions[p + 2]
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
            p += 3
        }

        return Geo(name, triangles, degenerate, nonUnit, nonFinite, minX, maxX, minY, maxY, minZ, maxZ)
    }

    private fun assertClean(season: String, all: List<Geo>): Int {
        assertTrue("$season: 没有任何部件", all.isNotEmpty())
        var total = 0
        val problems = StringBuilder()
        for (g in all) {
            total += g.triangles
            if (g.triangles <= 0) problems.append("\n  ${g.name}: 零三角")
            if (g.degenerateTriangles > 0) problems.append("\n  ${g.name}: ${g.degenerateTriangles} 个零面积三角")
            if (g.nonUnitNormals > 0) problems.append("\n  ${g.name}: ${g.nonUnitNormals} 条法线模长偏离 1")
            if (g.nonFinite > 0) problems.append("\n  ${g.name}: ${g.nonFinite} 个 NaN/Inf 分量")
        }
        assertTrue("$season 几何有缺陷:$problems", problems.isEmpty())
        return total
    }

    // ---------------------------------------------------------------- 用例

    @Test
    fun summerVillageHasNoDegenerateTrianglesAndUnitNormals() {
        val parts = VillageMesh.buildVillageParts(SEED, false)
        val all = ArrayList<Geo>()
        all += audit("base", parts.base)
        for (b in parts.buildings) {
            all += audit("bld_${b.id}-opaque", b.opaque)
            all += audit("bld_${b.id}-faded", b.faded)
        }
        val total = assertClean("夏", all)
        assertTrue("夏: 部件数应为基础层 + 每栋两版，实得 ${all.size}", all.size == 1 + parts.buildings.size * 2)
        assertTrue("夏: 总三角 $total 异常（预期万级）", total > 10_000)
    }

    @Test
    fun winterVillageHasNoDegenerateTrianglesAndUnitNormals() {
        val parts = VillageMesh.buildVillageParts(SEED, true)
        val all = ArrayList<Geo>()
        all += audit("base", parts.base)
        for (b in parts.buildings) {
            all += audit("bld_${b.id}-opaque", b.opaque)
            all += audit("bld_${b.id}-faded", b.faded)
        }
        val total = assertClean("冬", all)
        assertTrue("冬: 总三角 $total 异常（预期万级）", total > 10_000)
    }

    @Test
    fun baseLayerKeepsWorldScale() {
        val parts = VillageMesh.buildVillageParts(SEED, false)
        val base = audit("base", parts.base)
        assertEquals("基础层东西跨度应为 600 m（±1 m）", 600f, base.width, 1f)
        assertEquals("基础层南北跨度应为 488 m（±2 m）", 488f, base.depth, 2f)
        assertTrue("基础层高度 ${base.height} m 超过 60 m，远山尺度失控", base.height < 60f)
        assertTrue("基础层最低点 ${base.minY} m 异常（地面应在 0 附近）", base.minY > -2f && base.minY < 1f)
    }

    @Test
    fun everyBuildingPartStaysInMetreRange() {
        val parts = VillageMesh.buildVillageParts(SEED, false)
        assertTrue("村落至少应有一栋建筑", parts.buildings.isNotEmpty())
        for (b in parts.buildings) {
            val g = audit("bld_${b.id}", b.opaque)
            assertTrue(
                "bld_${b.id}: 包围盒 ${g.width}×${g.height}×${g.depth} m 不像民居（应在 0.5…30 m）",
                g.maxDim in 0.5f..30f
            )
            // halfW/halfD 是占地半尺寸，会直接喂给 Occlusion 的 AABB（expandM 默认 0）做遮挡判定与相机防穿墙。
            // 实测有多栋的建筑几何比声明占地大：bld_00/03/04（宅院）16.10×15.07 m，声明 14×12 或 13×11 m ——
            // 宽出最多 2.10 m，深出最多 4.07 m；bld_15 门楼 16.20 m 宽 vs 声明 13 m，宽出 3.20 m。
            // 这里不把“超出”写成失败（是否该把院墙算进占地由主画面负责人定），只锁住“不许再恶化”。
            assertTrue(
                "bld_${b.id}: 几何宽度 ${g.width} m 比声明占地 ${b.halfW * 2f} m 宽出 ${g.width - b.halfW * 2f} m（>5 m，已远超已知院墙/出檐量级）",
                g.width - b.halfW * 2f <= 5f
            )
            assertTrue(
                "bld_${b.id}: 几何深度 ${g.depth} m 比声明占地 ${b.halfD * 2f} m 深出 ${g.depth - b.halfD * 2f} m（>5 m）",
                g.depth - b.halfD * 2f <= 5f
            )
            assertTrue(
                "bld_${b.id}: 几何高度 ${g.height} m 比声明 ${b.heightM} m 高出 ${g.height - b.heightM} m（>1.5 m）",
                g.height - b.heightM <= 1.5f
            )
            assertTrue("bld_${b.id}: 几何宽度 ${g.width} m 太小", g.width > 1f)
            assertTrue("bld_${b.id}: 几何深度 ${g.depth} m 太小", g.depth > 1f)
        }
    }

    @Test
    fun winterIsActuallyADifferentSeason() {
        val summer = VillageMesh.buildVillageParts(SEED, false)
        val winter = VillageMesh.buildVillageParts(SEED, true)
        assertFalse("冬夏基础层字节完全相同，说明季节开关没生效", summer.base.contentEquals(winter.base))
        assertEquals("冬夏户数应一致", summer.layout.houses, winter.layout.houses)
        assertTrue("冬夏树数应一致", summer.layout.trees == winter.layout.trees)
    }

    @Test
    fun layoutStaysWithinDocumentedVillageScale() {
        val parts = VillageMesh.buildVillageParts(SEED, false)
        val layout = parts.layout
        assertTrue("户数 ${layout.houses} 不在 1…60 的村落尺度", layout.houses in 1..60)
        assertTrue("摊位 ${layout.stalls} 不在 0…40", layout.stalls in 0..40)
        assertTrue("树木 ${layout.trees} 不在 1…200", layout.trees in 1..200)
        assertTrue("整村字节 ${layout.bytes} 异常", layout.bytes > 1_000_000)
        assertTrue(
            "布局三角数 ${layout.triangles} 小于建筑三角数之和，统计口径坏了",
            layout.triangles > parts.buildings.sumOf { it.triangles }
        )
    }

    private companion object {
        const val SEED = 12345
    }

    // ---------------------------------------------------------------- 极简 GLB 读取

    /**
     * 只解析本工程 `VillageMesh.toGlb()` 产出的 GLB v2：单个 mesh、POSITION/NORMAL 为 float32 VEC3、
     * indices 可选。不处理 node 变换（不含变换）与 COLOR_0。
     */
    private class GlbFile(bytes: ByteArray) {
        val positions: FloatArray
        val normals: FloatArray
        val indices: IntArray?

        init {
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val magic = buf.getInt(0)
            require(magic == 0x46546C67) { "不是 GLB（magic 0x${Integer.toHexString(magic)}）" }
            val version = buf.getInt(4)
            require(version == 2) { "GLB 版本 $version != 2" }
            val declared = buf.getInt(8)
            require(declared == bytes.size) { "GLB 头部声明长度 $declared 与实际 ${bytes.size} 不符" }

            var offset = 12
            var jsonText: String? = null
            var binStart = -1
            var binLength = -1
            while (offset + 8 <= bytes.size) {
                val chunkLength = buf.getInt(offset)
                val chunkType = buf.getInt(offset + 4)
                val dataStart = offset + 8
                if (chunkType == 0x4E4F534A) { // "JSON"
                    jsonText = String(bytes, dataStart, chunkLength, Charsets.UTF_8)
                } else if (chunkType == 0x004E4942) { // "BIN"
                    binStart = dataStart
                    binLength = chunkLength
                }
                offset = dataStart + chunkLength
            }
            require(jsonText != null) { "GLB 缺 JSON 块" }
            require(binStart >= 0) { "GLB 缺 BIN 块" }

            val root = JsonParser(jsonText!!).parseObject()
            val meshes = root["meshes"] as List<*>
            require(meshes.size == 1) { "预期单 mesh，实得 ${meshes.size}" }
            val primitives = (meshes[0] as Map<*, *>)["primitives"] as List<*>
            require(primitives.size == 1) { "预期单 primitive，实得 ${primitives.size}" }
            val prim = primitives[0] as Map<*, *>
            val attrs = prim["attributes"] as Map<*, *>

            positions = readVec3(root, (attrs["POSITION"] as Number).toInt(), buf, bytes, binStart)
            normals = readVec3(root, (attrs["NORMAL"] as Number).toInt(), buf, bytes, binStart)
            val indicesAccessor = (prim["indices"] as Number?)?.toInt()
            indices = if (indicesAccessor == null) null else readIndices(root, indicesAccessor, buf, bytes, binStart)
            require(binLength > 0) { "BIN 块为空" }
        }

        private fun accessor(root: Map<String, Any?>, index: Int): Map<*, *> {
            val list = root["accessors"] as List<*>
            require(index in list.indices) { "accessor $index 越界（共 ${list.size}）" }
            return list[index] as Map<*, *>
        }

        private fun bufferView(root: Map<String, Any?>, index: Int): Map<*, *> {
            val list = root["bufferViews"] as List<*>
            require(index in list.indices) { "bufferView $index 越界（共 ${list.size}）" }
            return list[index] as Map<*, *>
        }

        private fun readVec3(root: Map<String, Any?>, accessorIndex: Int, buf: ByteBuffer,
                             bytes: ByteArray, binStart: Int): FloatArray {
            val acc = accessor(root, accessorIndex)
            require((acc["type"] as String) == "VEC3") { "accessor $accessorIndex 不是 VEC3" }
            require((acc["componentType"] as Number).toInt() == 5126) { "accessor $accessorIndex 不是 float32" }
            val count = (acc["count"] as Number).toInt()
            val bv = bufferView(root, (acc["bufferView"] as Number).toInt())
            val bvOffset = (bv["byteOffset"] as Number).toInt()
            val accOffset = (acc["byteOffset"] as Number?)?.toInt() ?: 0
            val stride = (bv["byteStride"] as Number?)?.toInt() ?: 12
            val out = FloatArray(count * 3)
            var base = binStart + bvOffset + accOffset
            for (i in 0 until count) {
                out[i * 3] = buf.getFloat(base)
                out[i * 3 + 1] = buf.getFloat(base + 4)
                out[i * 3 + 2] = buf.getFloat(base + 8)
                base += stride
            }
            require(base - accOffset - bvOffset - binStart <= bytes.size) { "accessor $accessorIndex 读取越界" }
            return out
        }

        private fun readIndices(root: Map<String, Any?>, accessorIndex: Int, buf: ByteBuffer,
                                bytes: ByteArray, binStart: Int): IntArray {
            val acc = accessor(root, accessorIndex)
            require((acc["type"] as String) == "SCALAR") { "indices accessor 不是 SCALAR" }
            val count = (acc["count"] as Number).toInt()
            val bv = bufferView(root, (acc["bufferView"] as Number).toInt())
            val bvOffset = (bv["byteOffset"] as Number).toInt()
            val accOffset = (acc["byteOffset"] as Number?)?.toInt() ?: 0
            val comp = (acc["componentType"] as Number).toInt()
            val size = when (comp) {
                5121 -> 1; 5123 -> 2; 5125 -> 4
                else -> throw AssertionError("不支持的索引类型 $comp")
            }
            val stride = (bv["byteStride"] as Number?)?.toInt() ?: size
            val out = IntArray(count)
            var base = binStart + bvOffset + accOffset
            for (i in 0 until count) {
                out[i] = when (comp) {
                    5121 -> buf.get(base).toInt() and 0xFF
                    5123 -> buf.getShort(base).toInt() and 0xFFFF
                    else -> buf.getInt(base)
                }
                base += stride
            }
            require(base - accOffset - bvOffset - binStart <= bytes.size) { "indices accessor 读取越界" }
            return out
        }
    }

    /** 极简 JSON 解析器：只覆盖 glTF 用到的 object/array/string/number/bool/null。 */
    private class JsonParser(private val s: String) {
        private var i = 0

        fun parseObject(): Map<String, Any?> {
            skipWs()
            require(peek() == '{') { "JSON 顶层不是 object" }
            @Suppress("UNCHECKED_CAST")
            return parseValue() as Map<String, Any?>
        }

        private fun peek(): Char = s[i]

        private fun skipWs() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        private fun parseValue(): Any? {
            skipWs()
            return when (val ch = s[i]) {
                '{' -> parseMap()
                '[' -> parseList()
                '"' -> parseString()
                't' -> { i += 4; true }
                'f' -> { i += 5; false }
                'n' -> { i += 4; null }
                else -> parseNumber(ch)
            }
        }

        private fun parseMap(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            i++ // {
            skipWs()
            if (peek() == '}') { i++; return m }
            while (true) {
                skipWs()
                val key = parseString()
                skipWs()
                require(peek() == ':') { "JSON 缺少冒号" }
                i++
                m[key] = parseValue()
                skipWs()
                when (peek()) {
                    ',' -> { i++ }
                    '}' -> { i++; return m }
                    else -> throw AssertionError("JSON object 里出现 '${peek()}'")
                }
            }
        }

        private fun parseList(): List<Any?> {
            val list = ArrayList<Any?>()
            i++ // [
            skipWs()
            if (peek() == ']') { i++; return list }
            while (true) {
                list.add(parseValue())
                skipWs()
                when (peek()) {
                    ',' -> { i++ }
                    ']' -> { i++; return list }
                    else -> throw AssertionError("JSON array 里出现 '${peek()}'")
                }
            }
        }

        private fun parseString(): String {
            require(peek() == '"') { "JSON 字符串应以引号开头" }
            i++
            val sb = StringBuilder()
            while (true) {
                val ch = s[i++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        when (val esc = s[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'n' -> sb.append('\n')
                            't' -> sb.append('\t')
                            'r' -> sb.append('\r')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'u' -> { sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
        }

        private fun parseNumber(first: Char): Double {
            val start = i
            i++
            while (i < s.length) {
                val ch = s[i]
                if (ch.isDigit() || ch == '.' || ch == '-' || ch == '+' || ch == 'e' || ch == 'E') i++ else break
            }
            return s.substring(start, i).toDouble()
        }
    }
}
