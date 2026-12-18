package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * P4 Kotlin 消费 settlement.py：内嵌真实 settlement.py 输出（seed=1, 8户, plain）
 * 加边界/篡改用例验证解析、质检、坐标映射和 VillageMesh 对齐。
 */
class SettlementBlueprintTest {

    private fun realSample(): String = REAL_SAMPLE_8

    companion object {
        private val REAL_SAMPLE_8 = """{
 "seed": 1,
 "terrain": "plain",
 "households": 8,
 "population": 32,
 "roads": [
  {
   "id": "main_street",
   "pts": [
    [
     -90,
     0
    ],
    [
     90,
     0
    ]
   ],
   "width": 7
  },
  {
   "id": "avenue",
   "pts": [
    [
     0,
     0
    ],
    [
     0,
     -64
    ]
   ],
   "width": 6
  },
  {
   "id": "north_lane",
   "pts": [
    [
     0,
     0
    ],
    [
     0,
     34
    ]
   ],
   "width": 4
  }
 ],
 "public": [
  {
   "kind": "ancestral_hall",
   "x": 0,
   "y": 42,
   "w": 22,
   "d": 14
  },
  {
   "kind": "plaza",
   "x": 0,
   "y": 26,
   "w": 30,
   "d": 16
  },
  {
   "kind": "well",
   "x": 14,
   "y": 6,
   "w": 3,
   "d": 3
  },
  {
   "kind": "market",
   "x": -26,
   "y": -10,
   "w": 34,
   "d": 14
  },
  {
   "kind": "paifang",
   "x": 0,
   "y": -56,
   "w": 10,
   "d": 2
  },
  {
   "kind": "bridge",
   "x": 0,
   "y": -70,
   "w": 8,
   "d": 16
  }
 ],
 "production": [
  {
   "kind": "fields",
   "x": 55,
   "y": -48,
   "w": 70,
   "d": 26
  },
  {
   "kind": "fields",
   "x": -60,
   "y": -48,
   "w": 60,
   "d": 24
  },
  {
   "kind": "mill",
   "x": 18,
   "y": -60,
   "w": 8,
   "d": 7
  },
  {
   "kind": "kiln",
   "x": -78,
   "y": 30,
   "w": 9,
   "d": 8
  }
 ],
 "water": {
  "river_y": -70,
  "width": 12,
  "flow": "west_east"
 },
 "plots": [
  {
   "id": "H01",
   "x": 20.69,
   "y": 17.55,
   "facing": 180,
   "side": 1,
   "ground_h": 1.75,
   "entrance": [
    20.69,
    12.0
   ],
   "population": 4,
   "income_taels": 61.7,
   "building": {
    "tier": "mid",
    "front_w": 9.38,
    "depth": 7.09,
    "floor_h": 3.13,
    "roof_slope": 30.1,
    "ridge_h": 5.18,
    "door_w": 0.99,
    "door_h": 2.13,
    "roof_mat": "tile",
    "wall_mat": "plaster",
    "yards": 1,
    "parts": [
     "platform",
     "walls",
     "roof",
     "ridge",
     "eaves",
     "door",
     "windows",
     "columns",
     "courtyard",
     "gate",
     "side_rooms"
    ],
    "tris": 4947
   }
  },
  {
   "id": "H02",
   "x": -21.04,
   "y": 18.7,
   "facing": 180,
   "side": -1,
   "ground_h": 1.77,
   "entrance": [
    -21.04,
    12.0
   ],
   "population": 4,
   "income_taels": 21.5,
   "building": {
    "tier": "mid",
    "front_w": 10.07,
    "depth": 9.41,
    "floor_h": 3.04,
    "roof_slope": 25.4,
    "ridge_h": 5.27,
    "door_w": 0.99,
    "door_h": 2.0,
    "roof_mat": "tile",
    "wall_mat": "plaster",
    "yards": 1,
    "parts": [
     "platform",
     "walls",
     "roof",
     "ridge",
     "eaves",
     "door",
     "windows",
     "columns",
     "courtyard",
     "gate",
     "side_rooms"
    ],
    "tris": 6020
   }
  },
  {
   "id": "H03",
   "x": 33.19,
   "y": -19.73,
   "facing": 180,
   "side": 1,
   "ground_h": 1.01,
   "entrance": [
    33.19,
    -25.17
   ],
   "population": 3,
   "income_taels": 17.2,
   "building": {
    "tier": "poor",
    "front_w": 7.62,
    "depth": 6.88,
    "floor_h": 2.71,
    "roof_slope": 27.0,
    "ridge_h": 4.46,
    "door_w": 0.99,
    "door_h": 2.03,
    "roof_mat": "thatch",
    "wall_mat": "rammed",
    "yards": 1,
    "parts": [
     "platform",
     "walls",
     "roof",
     "ridge",
     "eaves",
     "door",
     "windows",
     "columns",
     "courtyard",
     "gate",
     "side_rooms"
    ],
    "tris": 4412
   }
  },
  {
   "id": "H04",
   "x": -34.48,
   "y": -28.58,
   "facing": 180,
   "side": -1,
   "ground_h": 0.83,
   "entrance": [
    -34.48,
    -33.63
   ],
   "population": 3,
   "income_taels": 13.0,
   "building": {
    "tier": "poor",
    "front_w": 8.82,
    "depth": 6.11,
    "floor_h": 2.7,
    "roof_slope": 33.5,
    "ridge_h": 4.72,
    "door_w": 0.99,
    "door_h": 2.13,
    "roof_mat": "thatch",
    "wall_mat": "rammed",
    "yards": 1,
    "parts": [
     "platform",
     "walls",
     "roof",
     "ridge",
     "eaves",
     "door",
     "windows",
     "columns",
     "courtyard",
     "gate",
     "side_rooms"
    ],
    "tris": 4467
   }
  },
  {
   "id": "H05",
   "x": 45.38,
   "y": -22.38,
   "facing": 180,
   "side": 1,
   "ground_h": 0.95,
   "entrance": [
    45.38,
    -27.8
   ],
   "population": 5,
   "income_taels": 12.0,
   "building": {
    "tier": "poor",
    "front_w": 8.75,
    "depth": 6.84,
    "floor_h": 2.63,
    "roof_slope": 32.8,
    "ridge_h": 4.83,
    "door_w": 0.99,
    "door_h": 2.12,
    "roof_mat": "thatch",
    "wall_mat": "rammed",
    "yards": 1,
    "parts": [
     "platform",
     "walls",
     "roof",
     "ridge",
     "eaves",
     "door",
     "windows",
     "columns",
     "courtyard",
     "gate",
     "side_rooms"
    ],
    "tris": 4694
   }
  },
  {
   "id": "H06",
   "x": -46.97,
   "y": -25.91,
   "facing": 180,
   "side": -1,
   "ground_h": 0.88,
   "entrance": [
    -46.97,
    -31.12
   ],
   "population": 4,
   "income_taels": 11.4,
   "building": {
    "tier": "poor",
    "front_w": 8.16,
    "depth": 6.42,
    "floor_h": 2.88,
    "roof_slope": 29.9,
    "ridge_h": 4.73,
    "door_w": 0.99,
    "door_h": 2.15,
    "roof_mat": "thatch",
    "wall_mat": "rammed",
    "yards": 1,
    "parts": [
     "platform",
     "walls",
     "roof",
     "ridge",
     "eaves",
     "door",
     "windows",
     "columns",
     "courtyard",
     "gate",
     "side_rooms"
    ],
    "tris": 4410
   }
  },
  {
   "id": "H07",
   "x": 58.21,
   "y": -23.8,
   "facing": 180,
   "side": 1,
   "ground_h": 0.92,
   "entrance": [
    58.21,
    -28.8
   ],
   "population": 5,
   "income_taels": 17.6,
   "building": {
    "tier": "poor",
    "front_w": 8.92,
    "depth": 6.0,
    "floor_h": 2.88,
    "roof_slope": 29.5,
    "ridge_h": 4.58,
    "door_w": 0.99,
    "door_h": 2.16,
    "roof_mat": "thatch",
    "wall_mat": "rammed",
    "yards": 1,
    "parts": [
     "platform",
     "walls",
     "roof",
     "ridge",
     "eaves",
     "door",
     "windows",
     "columns",
     "courtyard",
     "gate",
     "side_rooms"
    ],
    "tris": 4453
   }
  },
  {
   "id": "H08",
   "x": -58.67,
   "y": -22.42,
   "facing": 180,
   "side": -1,
   "ground_h": 0.95,
   "entrance": [
    -58.67,
    -27.1
   ],
   "population": 4,
   "income_taels": 16.0,
   "building": {
    "tier": "poor",
    "front_w": 7.24,
    "depth": 5.35,
    "floor_h": 2.76,
    "roof_slope": 33.8,
    "ridge_h": 4.55,
    "door_w": 0.99,
    "door_h": 2.1,
    "roof_mat": "thatch",
    "wall_mat": "rammed",
    "yards": 1,
    "parts": [
     "platform",
     "walls",
     "roof",
     "ridge",
     "eaves",
     "door",
     "windows",
     "columns",
     "courtyard",
     "gate",
     "side_rooms"
    ],
    "tris": 3891
   }
  }
 ],
 "vegetation": [
  {
   "kind": "tree",
   "x": -74.49,
   "y": -60.52,
   "h": 6.35
  },
  {
   "kind": "tree",
   "x": -36.38,
   "y": -59.69,
   "h": 4.84
  },
  {
   "kind": "tree",
   "x": -51.88,
   "y": -58.32,
   "h": 6.02
  },
  {
   "kind": "tree",
   "x": -29.67,
   "y": -58.36,
   "h": 5.92
  },
  {
   "kind": "tree",
   "x": 67.82,
   "y": 53.32,
   "h": 6.13
  },
  {
   "kind": "shrub",
   "x": -84.34,
   "y": -61.2,
   "h": 6.42
  },
  {
   "kind": "bamboo",
   "x": -27.21,
   "y": -59.51,
   "h": 6.29
  },
  {
   "kind": "bamboo",
   "x": -89.68,
   "y": 26.5,
   "h": 4.16
  },
  {
   "kind": "tree",
   "x": 84.28,
   "y": -10.22,
   "h": 5.34
  },
  {
   "kind": "bamboo",
   "x": 5.2,
   "y": -29.27,
   "h": 6.48
  },
  {
   "kind": "tree",
   "x": -73.3,
   "y": -27.01,
   "h": 5.27
  },
  {
   "kind": "tree",
   "x": 43.73,
   "y": 54.14,
   "h": 4.09
  },
  {
   "kind": "shrub",
   "x": -67.17,
   "y": -59.18,
   "h": 6.72
  },
  {
   "kind": "tree",
   "x": -53.09,
   "y": 54.1,
   "h": 5.97
  },
  {
   "kind": "tree",
   "x": 14.41,
   "y": -17.81,
   "h": 8.84
  },
  {
   "kind": "tree",
   "x": 71.35,
   "y": -10.53,
   "h": 6.08
  }
 ],
 "npc_activity": [
  {
   "home": "H01",
   "activity": "well",
   "path": [
    [
     20.69,
     12.0
    ],
    [
     20.69,
     0
    ],
    [
     0,
     0
    ]
   ]
  },
  {
   "home": "H02",
   "activity": "market",
   "path": [
    [
     -21.04,
     12.0
    ],
    [
     -21.04,
     0
    ],
    [
     0,
     0
    ]
   ]
  },
  {
   "home": "H03",
   "activity": "farm",
   "path": [
    [
     33.19,
     -25.17
    ],
    [
     33.19,
     0
    ],
    [
     0,
     0
    ]
   ]
  },
  {
   "home": "H04",
   "activity": "workshop",
   "path": [
    [
     -34.48,
     -33.63
    ],
    [
     -34.48,
     0
    ],
    [
     0,
     0
    ]
   ]
  },
  {
   "home": "H05",
   "activity": "farm",
   "path": [
    [
     45.38,
     -27.8
    ],
    [
     45.38,
     0
    ],
    [
     0,
     0
    ]
   ]
  },
  {
   "home": "H06",
   "activity": "workshop",
   "path": [
    [
     -46.97,
     -31.12
    ],
    [
     -46.97,
     0
    ],
    [
     0,
     0
    ]
   ]
  },
  {
   "home": "H07",
   "activity": "market",
   "path": [
    [
     58.21,
     -28.8
    ],
    [
     58.21,
     0
    ],
    [
     0,
     0
    ]
   ]
  },
  {
   "home": "H08",
   "activity": "workshop",
   "path": [
    [
     -58.67,
     -27.1
    ],
    [
     -58.67,
     0
    ],
    [
     0,
     0
    ]
   ]
  }
 ]
}"""
    }

    @Test
    fun parsesRealSettlementSampleAndPassesConsumerValidation() {
        val bp = SettlementBlueprint.parse(realSample())
        assertEquals(1, bp.seed)
        assertEquals("plain", bp.terrain)
        assertEquals(8, bp.households)
        assertEquals(8, bp.plots.size)
        assertEquals(bp.plots.sumOf { it.population }, bp.population)
        assertEquals(3, bp.roads.size)
        assertEquals("main_street", bp.roads[0].id)
        assertEquals(7.0, bp.roads[0].widthM, 1e-9)
        assertEquals(6, bp.publicFacilities.size)
        assertEquals("ancestral_hall", bp.publicFacilities[0].kind)
        assertEquals(4, bp.productionFacilities.size)
        assertEquals(-70.0, bp.water.riverYM, 1e-9)
        assertEquals(12.0, bp.water.widthM, 1e-9)
        assertEquals("west_east", bp.water.flow)
        assertEquals(16, bp.vegetation.size)
        assertEquals(8, bp.npcActivities.size)
        assertEquals(bp.plots.map { it.id }.toSet(), bp.npcActivities.map { it.homeId }.toSet())
        assertTrue("真实样本不应有质检错误: ${SettlementBlueprint.validate(bp)}", SettlementBlueprint.validate(bp).isEmpty())
    }

    @Test
    fun flagsPlotEntranceBeyondRoadSpan() {
        val bp = SettlementBlueprint.parse(realSample())
        val bad = bp.plots.first().copy(xM = 120.0, entranceXM = 120.0)
        val broken = bp.copy(plots = listOf(bad) + bp.plots.drop(1))
        val errors = SettlementBlueprint.validate(broken).filter { it.contains("未临街") }
        assertEquals(1, errors.size)
        assertTrue(errors[0].startsWith(bad.id + " "))
        // 真实 15 户样本本地扫测已检出 H11/H13/H14/H15 四户越界（见 P4 报告），该逻辑同一路径。
    }

    @Test
    fun mapsTiersMaterialsAndDoorDirectionToVillageMeshCodes() {
        val bp = SettlementBlueprint.parse(realSample())
        val layout = SettlementBlueprint.layout(bp)
        assertEquals(bp.plots.size, layout.houses.size)
        bp.plots.forEach { p ->
            val h = layout.houses.first { it.id == p.id }
            assertEquals(0.0, h.yawRad, 1e-9) // facing=180 门朝南 → yaw 0
            when (p.building.tier) {
                "rich" -> { assertEquals(3, h.wealthCode); assertEquals(1, h.roofTypeCode); assertEquals(1, h.wallMaterialCode) }
                "mid" -> assertEquals(2, h.wealthCode)
                "poor" -> { assertEquals(1, h.wealthCode); assertEquals(0, h.roofTypeCode); assertEquals(0, h.wallMaterialCode) }
                "destitute" -> { assertEquals(0, h.wealthCode); assertEquals(0, h.roofTypeCode); assertEquals(0, h.wallMaterialCode) }
                else -> fail("未知家境 ${p.building.tier}")
            }
        }
    }

    @Test
    fun fitsInsideVillageMeshWorldAndKeepsProportions() {
        val bp = SettlementBlueprint.parse(realSample())
        val identity = SettlementBlueprint.layout(bp)
        assertEquals(1.0, identity.scale, 0.0) // 默认真实米制，不偷缩
        assertTrue("真实米制应报告超出旧 150×126m 世界", SettlementBlueprint.alignmentReport(bp, identity).any { it.contains("超出 VillageMesh 世界") })
        val layout = SettlementBlueprint.layoutFitted(bp)
        assertTrue("缩放应 <=1 且 >0: ${layout.scale}", layout.scale > 0.0 && layout.scale <= 1.0 + 1e-9)
        val halfW = SettlementBlueprint.VILLAGE_WORLD_WIDTH_M / 2.0
        val halfD = SettlementBlueprint.VILLAGE_WORLD_DEPTH_M / 2.0
        layout.houses.forEach { h ->
            assertTrue("住宅 X 越界 ${h.worldX}", h.worldX - h.halfWidthM >= -halfW - 1e-6 && h.worldX + h.halfWidthM <= halfW + 1e-6)
            assertTrue("住宅 Z 越界 ${h.worldZ}", h.worldZ - h.halfDepthM >= -halfD - 1e-6 && h.worldZ + h.halfDepthM <= halfD + 1e-6)
        }
        layout.publicBuildings.forEach { b ->
            assertTrue("公共建筑 X 越界 ${b.kind}", b.worldX - b.halfWidthM >= -halfW - 1e-6 && b.worldX + b.halfWidthM <= halfW + 1e-6)
            assertTrue("公共建筑 Z 越界 ${b.kind}", b.worldZ - b.halfDepthM >= -halfD - 1e-6 && b.worldZ + b.halfDepthM <= halfD + 1e-6)
        }
        val m = layout.transform
        val zAtRiver = m.worldZ(bp.water.riverYM)
        assertTrue("河在 y 负方向，映射后 z 应大于主街 z", zAtRiver > m.worldZ(0.0))
        val p0 = bp.plots[0]
        val h0 = layout.houses[0]
        assertEquals(p0.building.frontWidthM * layout.scale / 2.0, h0.halfWidthM, 1e-9)
        assertEquals(p0.building.ridgeHeightM * layout.scale, h0.heightM, 1e-9)
        assertEquals(bp.vegetation.size, layout.vegetation.size)
        assertEquals(3, layout.roads.size)
        assertEquals(8, layout.npcRoutes.size)
    }

    @Test
    fun normalizedCoordinatesMatchVillageMeshMapping() {
        val center = SettlementBlueprint.worldToNormalized(0.0, 0.0)
        assertEquals(0.5, center.nx, 1e-9)
        assertEquals(0.77, center.ny, 1e-9)
        val (wx, wz) = SettlementBlueprint.normalizedToWorld(center.nx, center.ny)
        assertEquals(0.0, wx, 1e-9)
        assertEquals(0.0, wz, 1e-9)
        val east = SettlementBlueprint.normalizedToWorld(1.0, 0.77)
        assertEquals(75.0, east.first, 1e-9) // x=1.0 → 村东界 +75m
        val south = SettlementBlueprint.normalizedToWorld(0.5, 1.27)
        assertEquals(63.0, south.second, 1e-9) // y=1.27 → 村南界 +63m
    }

    @Test
    fun consumerValidationRejectsTamperedBuildingParams() {
        val bp = SettlementBlueprint.parse(realSample())
        val first = bp.plots[0]
        val bad = first.copy(
            facingDeg = 0.0,
            incomeTaels = 9999.0,
            building = first.building.copy(
                floorHeightM = 4.2,
                doorHeightM = 1.5,
                roofSlopeDeg = 50.0,
                doorWidthM = 1.6,
                ridgeHeightM = 3.0
            )
        )
        val errors = SettlementBlueprint.validate(bp.copy(plots = listOf(bad) + bp.plots.drop(1)))
        assertTrue(errors.any { it.contains("层高") })
        assertTrue(errors.any { it.contains("门高") })
        assertTrue(errors.any { it.contains("坡度") })
        assertTrue(errors.any { it.contains("门宽") })
        assertTrue(errors.any { it.contains("朝向") })
        assertTrue(errors.any { it.contains("收入") })
        assertTrue(errors.any { it.contains("脊高") })
        val dup = bp.copy(plots = listOf(first, first) + bp.plots.drop(2))
        assertTrue(SettlementBlueprint.validate(dup).any { it.contains("重复地块 ID") })
    }

    @Test
    fun rejectsMalformedJsonWithUsefulPath() {
        assertParseFails("{\"seed\":1}", "roads")
        assertParseFails("{\"seed\":1,\"roads\":[],\"public\":[],\"production\":[],\"water\":{\"river_y\":0,\"width\":1,\"flow\":\"e\"},\"plots\":[{\"id\":\"H01\"}]}", "plots[0]")
        assertParseFails("{\"seed\":1,", "解析失败")
        assertParseFails("[]", "不是对象")
    }

    private fun assertParseFails(json: String, expectedFragment: String) {
        try {
            SettlementBlueprint.parse(json)
            fail("应拒绝非法 JSON")
        } catch (e: IllegalArgumentException) {
            assertTrue("错误信息应包含 '$expectedFragment'，实际: ${e.message}", e.message.orEmpty().contains(expectedFragment))
        }
    }
}
