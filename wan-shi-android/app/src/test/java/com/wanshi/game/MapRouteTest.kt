package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** map-land-1222: 舆图官道单一真值 + 已选路线高亮的数据门。 */
class MapRouteTest {

    private val mapNodes = setOf(
        "北境边塞", "临江府", "修仙坊市", "东海渔港", "青河县", "集市",
        "镇外田地", "柳溪镇", "山中古观", "溪边", "山林", "南疆药谷"
    )

    @Test
    fun roadPairsMatchTravelRoutesOnly() {
        val edges = Travel.roadPairs(mapNodes).toSet()
        // 真路必须画 (旧图漏画)
        assertTrue(("山林" to "青河县") in edges || ("青河县" to "山林") in edges)
        assertTrue(edges.any { it == ("南疆药谷" to "山林") || it == ("山林" to "南疆药谷") })
        assertTrue(edges.any { it == ("修仙坊市" to "山中古观") || it == ("山中古观" to "修仙坊市") })
        assertTrue(edges.any { it == ("柳溪镇" to "山林") || it == ("山林" to "柳溪镇") })
        // 假路不许画 (旧图手写 roadBy 画错)
        assertFalse(edges.any {
            it == ("山中古观" to "南疆药谷") || it == ("南疆药谷" to "山中古观")
        })
        assertFalse(edges.any {
            it == ("集市" to "山中古观") || it == ("山中古观" to "集市")
        })
        // 每条边两端都在图上且可直达
        edges.forEach { (a, b) ->
            assertTrue(a in mapNodes && b in mapNodes)
            assertTrue((Travel.baseMinutes(a, b) ?: 0) > 0)
        }
    }

    @Test
    fun shortestPathForRouteHighlight() {
        assertEquals(
            listOf("柳溪镇", "青河县", "临江府", "东海渔港"),
            Travel.shortestPath("柳溪镇", "东海渔港")
        )
        assertEquals(listOf("柳溪镇"), Travel.shortestPath("柳溪镇", "柳溪镇"))
        assertEquals(emptyList<String>(), Travel.shortestPath("柳溪镇", "不存在之地"))
        // 路径总时长与 baseMinutes 一致
        val path = Travel.shortestPath("集市", "南疆药谷")
        val total = path.zipWithNext().sumOf { (a, b) -> Travel.baseMinutes(a, b)!! }
        assertEquals(Travel.baseMinutes("集市", "南疆药谷"), total)
    }
}
