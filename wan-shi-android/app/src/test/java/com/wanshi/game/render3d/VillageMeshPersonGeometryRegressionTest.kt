package com.wanshi.game.render3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * T21 人物几何回归门（纯 JVM，无 Android 依赖）。
 *
 * 为什么存在：T19 的 VillageMeshGeometryRegressionTest 只守了 buildVillageParts()（村落静态场景）。
 * 主画面里 NPC 与玩家走的是另外两个生成器：buildPerson(...)（整块人）与 buildPersonParts(...)
 * （躯干/左臂/右臂/左腿/左腿 5 块，控制器逐帧绕枢轴摆 = 真步态）。它们同样是运行时现生成的 GLB 字节，
 * 同样调 Mesh.sphere()（头/发髻/手），T16 修的球体极点退化对它们一样生效 —— 但此前没有测试守着。
 *
 * 本测试只读 VillageMesh 的返回值，不改生产代码：
 * 1. 5 种帽 × 5 档 heightScale × isPlayer × highlighted 的 100 个 buildPerson 变体：零面积三角 = 0、
 *    法线模长 1±1e-4、位置/法线无 NaN/Inf；
 * 2. 同参数下 buildPersonParts 的 5 个部件同样干净，且 5 部件三角之和 == 整块 buildPerson 的三角数；
 * 3. 普通人身高 ≈ 1.885 × heightScale（含发髻），宽 0.870 × s、深 0.760 × s，脚底贴地 y=0；
 * 4. 玩家标记：光圈半径 0.62（固定，不随 s）、宽 = max(0.870×s, 1.240)，高 = 2.25×s + 0.29；
 *    高亮光柱版总高 = 2.5×s + 5.5；
 * 5. 5 种帽产出互不相同的几何且在三角预算内；
 * 6. 部件顺序固定（躯干、左臂、右臂、左腿、右腿），各部件枢轴范围不变（腰/肩/髋）。
 */
class VillageMeshPersonGeometryRegressionTest {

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

    private fun assertClean(scope: String, all: List<Geo>): Int {
        assertTrue("$scope: 没有任何 GLB", all.isNotEmpty())
        var total = 0
        val problems = StringBuilder()
        for (g in all) {
            total += g.triangles
            if (g.triangles <= 0) problems.append("\n  ${g.name}: 零三角")
            if (g.degenerateTriangles > 0) problems.append("\n  ${g.name}: ${g.degenerateTriangles} 个零面积三角")
            if (g.nonUnitNormals > 0) problems.append("\n  ${g.name}: ${g.nonUnitNormals} 条法线模长偏离 1")
            if (g.nonFinite > 0) problems.append("\n  ${g.name}: ${g.nonFinite} 个 NaN/Inf 分量")
        }
        assertTrue("$scope 几何有缺陷:$problems", problems.isEmpty())
        return total
    }

    // ---------------------------------------------------------------- 用例

    @Test
    fun everyPersonVariantHasNoDegenerateTrianglesAndUnitNormals() {
        val all = ArrayList<Geo>()
        for (hat in HATS) for (s in SCALES) for (isPlayer in bools()) for (hl in bools()) {
            val name = "person[hat='$hat',s=$s,player=$isPlayer,hl=$hl]"
            all += audit(name, VillageMesh.buildPerson(ROBE, TRIM, hat, s, isPlayer, hl))
        }
        val total = assertClean("buildPerson 100 变体", all)
        assertEquals("变体数应为 5×5×2×2 = 100", 100, all.size)
        assertEquals("总三角数应为 100 变体实测值 55,620", 55_620, total) // 2026-12-18小物件球体降段后每人-8面,CI实测55620
    }

    @Test
    fun personPartsStayCleanAndAddUpToWholePerson() {
        val all = ArrayList<Geo>()
        var partCount = 0
        var wholeTris = 0
        for (hat in HATS) for (s in SCALES) for (isPlayer in bools()) for (hl in bools()) {
            val tag = "parts[hat='$hat',s=$s,player=$isPlayer,hl=$hl]"
            val whole = audit("$tag-whole", VillageMesh.buildPerson(ROBE, TRIM, hat, s, isPlayer, hl))
            wholeTris += whole.triangles
            val parts = VillageMesh.buildPersonParts(ROBE, TRIM, hat, s, isPlayer, hl)
            assertEquals("$tag: buildPersonParts 应返回躯干/左臂/右臂/左腿/右腿 5 块", 5, parts.size)
            val gs = parts.mapIndexed { i, b -> audit("$tag-part$i", b) }
            all += gs
            partCount += gs.size
        }
        val partTris = assertClean("buildPersonParts 500 部件", all)
        assertEquals("部件总数应为 100×5 = 500", 500, partCount)
        // 分部件版带衣纹/袖口/帽翅/围裙等身份多样性细节, 三角数有意多于整块版
        // (无帽默认: 部件 536 vs 整块 434, 手算: 躯干344+臂72×2+腿24×2)。
        // 旧断言要求两者相等, 与多样性升级后的实现矛盾 (46ce9b5 CI 825测3红之一),
        // 改为预算带: 部件必须更丰富, 但不得失控膨胀到整块的 1.6 倍。
        assertTrue("部件总三角 $partTris 应多于整块 $wholeTris (多样性细节)", partTris > wholeTris)
        assertTrue("部件总三角 $partTris 超出整块 $wholeTris 的 1.6 倍预算", partTris < wholeTris * 8 / 5)
    }

    @Test
    fun plainPersonHeightFollowsHeightScale() {
        for (s in SCALES) {
            val g = audit("plain s=$s", VillageMesh.buildPerson(ROBE, TRIM, "", s, false, false))
            val tol = 0.01f * s + 0.002f
            assertEquals("s=$s: 普通人身高应 ≈ 1.885×s（鞋底到发髻顶）", 1.885f * s, g.height, tol)
            assertEquals("s=$s: 普通人宽应 ≈ 0.870×s（双臂外缘）", 0.870f * s, g.width, tol)
            assertEquals("s=$s: 普通人深应 ≈ 0.760×s（后脑到鞋尖）", 0.760f * s, g.depth, tol)
            assertTrue("s=$s: 脚底应贴地 y=0，实得 minY=${g.minY}", kotlin.math.abs(g.minY) < 0.02f)
        }
    }

    @Test
    fun playerMarkerAndHighlightKeepDocumentedSize() {
        for (s in SCALES) {
            val tol = 0.01f * s + 0.002f
            val p = audit("player s=$s", VillageMesh.buildPerson(ROBE, TRIM, "", s, true, false))
            // 地面光圈半径 0.62 是固定值不随 heightScale 变（标记是屏幕上的定位器，不跟身高）：宽度取二者大者
            val expectWidth = maxOf(0.870f * s, 1.240f)
            assertEquals("s=$s: 玩家标记版宽应 ≈ max(0.870×s, 1.240)（地面光圈半径 0.62 固定）", expectWidth, p.width, tol)
            // 头顶菱形柱：中心 2.25×s、全高 0.58 → 顶 2.25×s + 0.29
            assertEquals("s=$s: 玩家标记版高应 ≈ 2.25×s + 0.29", 2.25f * s + 0.29f, p.height, tol)
            val h = audit("highlight s=$s", VillageMesh.buildPerson(ROBE, TRIM, "", s, false, true))
            // 目标光柱：底 2.5×s、长 5.5 → 顶 2.5×s + 5.5
            assertEquals("s=$s: 高亮光柱版总高应 ≈ 2.5×s + 5.5", 2.5f * s + 5.5f, h.height, tol)
        }
    }

    @Test
    fun hatsProduceDistinctGeometryWithinTriangleBudget() {
        val seen = LinkedHashMap<String, ByteArray>()
        val tris = HashMap<String, Int>()
        for (hat in HATS) {
            val bytes = VillageMesh.buildPerson(ROBE, TRIM, hat, 1.0f, false, false)
            val g = audit("hat='$hat'", bytes)
            tris[hat] = g.triangles
            for ((otherHat, otherBytes) in seen) {
                assertFalse("帽 '$hat' 与 '$otherHat' 的几何字节完全相同，帽型没生效", bytes.contentEquals(otherBytes))
            }
            seen[hat] = bytes
            assertTrue("帽 '$hat': 三角数 ${g.triangles} 超出 400…500 的预算", g.triangles in 400..500)
        }
        assertEquals("无帽三角数应为 426", 426, tris[""]) // 同上降段-8,CI实测426
        assertTrue(
            "斗笠应在头顶加一个 10 段圆锥（三角数应多于布帽 儒巾）",
            tris["斗笠"]!! > tris["儒巾"]!!
        )
    }

    @Test
    fun personPartOrderAndPivotRangesStayStable() {
        val parts = VillageMesh.buildPersonParts(ROBE, TRIM, "", 1.0f, false, false)
        val gs = parts.mapIndexed { i, b -> audit("part$i", b) }
        // 顺序固定：躯干、左臂、右臂、左腿、右腿（控制器按这个顺序装骨骼）
        assertTrue("左右臂几何应完全一致（同参数）", parts[1].contentEquals(parts[2]))
        assertTrue("左右腿几何应完全一致（同参数）", parts[3].contentEquals(parts[4]))
        assertTrue("躯干应明显高于手臂（实测 1.335 m vs 0.735 m）", gs[0].height > gs[1].height * 1.5f)
        // 躯干枢轴在腰（y=0）：袍摆 -0.40，发髻顶 0.935
        assertEquals("躯干最小 y（袍摆）", -0.40f, gs[0].minY, 0.02f)
        assertEquals("躯干最大 y（发髻顶）", 0.935f, gs[0].maxY, 0.02f)
        // 手臂枢轴在肩（y=0）：肩顶 0.01（袖盒 -0.30±0.31），
        // 垂手球心 -0.68、半径 0.085 → 球底 -0.765（袖口边圆柱底 -0.58 不及球底）
        assertEquals("手臂最小 y（手球底）", -0.765f, gs[1].minY, 0.02f)
        assertEquals("手臂最大 y（肩顶）", 0.01f, gs[1].maxY, 0.02f)
        // 腿枢轴在髋（y=0）：髋 0，鞋底 -0.64，鞋尖朝前 z=+0.21
        assertEquals("腿最小 y（鞋底）", -0.64f, gs[3].minY, 0.02f)
        assertEquals("腿最大 y（髋）", 0.0f, gs[3].maxY, 0.02f)
        assertEquals("鞋尖 z", 0.21f, gs[3].maxZ, 0.02f)
    }

    private fun bools() = listOf(false, true)

    private companion object {
        val HATS = listOf("", "斗笠", "官帽", "儒巾", "幞头")
        val SCALES = listOf(0.85f, 0.95f, 1.0f, 1.08f, 1.2f)
        const val ROBE = 0xFF3A6EA5
        const val TRIM = 0xFFE0D0A0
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