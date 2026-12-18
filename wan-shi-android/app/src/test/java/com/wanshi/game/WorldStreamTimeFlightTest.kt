package com.wanshi.game

import org.junit.Assert.*
import org.junit.Test

/** v0.4.1 验收：活动空间/预加载/不淘汰/时间加速/赶路快进/落地判定。 */
class WorldStreamTimeFlightTest {
    @Test fun chunkAndPreload() {
        assertEquals(WorldStream.ChunkCoord(0, 0), WorldStream.chunkOf(10.0, 10.0))
        assertEquals(WorldStream.ChunkCoord(-1, 2), WorldStream.chunkOf(-5.0, 300.0))
        // 策划加载半径 220+速度*22：步行约246m，御剑28m/s约836m
        assertEquals(245.7, WorldStream.preloadRadiusM(1.17), 0.1)
        assertEquals(836.0, WorldStream.preloadRadiusM(28.0), 0.1)
        assertEquals(WorldStream.Lod.FULL, WorldStream.lodFor(50.0, 1.17))
        assertEquals(WorldStream.Lod.SILHOUETTE, WorldStream.lodFor(230.0, 1.17))
        assertEquals(WorldStream.Lod.NONE, WorldStream.lodFor(900.0, 1.17))
        // 高速预取集合大于步行，且向前探
        val walk = WorldStream.prefetchSet(0.0, 0.0, 1.17, 0.0)
        val fly = WorldStream.prefetchSet(0.0, 0.0, 28.0, 0.0)
        assertTrue(fly.size > walk.size * 4)
        assertTrue(fly.any { it.cx >= 5 }) // 前方区块已预取
        println("STREAM walkChunks=${walk.size} flyChunks=${fly.size}")
    }

    @Test fun deltaNeverEvicted() {
        val store = WorldStream.DeltaStore()
        store.record("7:0,0", "house_12", "roof=burned")
        store.record("7:3,-2", "bridge_1", "hp=40")
        val encoded = store.encode()
        val restored = WorldStream.DeltaStore().apply { decode(encoded) }
        assertEquals("burned", restored.changes("7:0,0")["house_12"]?.substringAfter("="))
        assertEquals(2, restored.visitedChunks.size)
        assertTrue(store.sizeBytes() < 200)
        // 内存缓存淘汰不影响磁盘 delta
        val mem = WorldStream.MemoryCache<String>(2)
        mem.put("a", "1"); mem.put("b", "2"); mem.put("c", "3")
        assertEquals(2, mem.size); assertNull(mem.get("a"))
        assertEquals(2, store.visitedChunks.size)
    }

    @Test fun generatedBuildingIdentityAndChunkDeltaSurviveRoundTrip() {
        val seed = ProceduralWorldData.WorldSeed(20261218)
        val plan = ProceduralWorldData.generateL1Village(seed)
        val building = plan.buildings.first()
        val chunk = WorldStream.chunkOf(building.center.xMeters, building.center.zMeters)
            .key(seed.value)
        val store = WorldStream.DeltaStore()
        store.record(chunk, building.id, "state=destroyed")

        val restored = WorldStream.DeltaStore().apply { decode(store.encode()) }
        assertEquals("state=destroyed", restored.changes(chunk)[building.id])
        assertEquals(chunk, restored.visitedChunks.single())
    }

    @Test fun deltaCodecPreservesArbitraryTextAndMigratesLegacy() {
        val store = WorldStream.DeltaStore()
        val chunk = "世界|1,2"
        val entity = "房屋;甲=乙\t\n"
        val change = "状态=烧毁|屋顶;备注\t换行\n第二行"
        store.record(chunk, entity, change)
        val encoded = store.encode()
        assertTrue(encoded.startsWith("wsd1\n"))
        val restored = WorldStream.DeltaStore().apply { decode(encoded) }
        assertEquals(change, restored.changes(chunk)[entity])
        assertEquals(encoded, restored.encode())

        val legacy = WorldStream.DeltaStore().apply {
            decode("7:0,0|house_12=roof=burned;bridge_1=hp:40")
        }
        assertEquals("roof=burned", legacy.changes("7:0,0")["house_12"])
        assertEquals("hp:40", legacy.changes("7:0,0")["bridge_1"])
        assertTrue(legacy.encode().startsWith("wsd1\n"))
    }

    @Test fun deltaDecodeRejectsUnknownVersionsAndCorruptionWithoutLosingLoadedState() {
        val store = WorldStream.DeltaStore()
        store.record("7:0,0", "house_12", "state=standing")
        assertEquals(WorldStream.DeltaStore.DecodeResult.INVALID, store.decode("wsd2\\nabc"))
        assertEquals("state=standing", store.changes("7:0,0")["house_12"])

        val malformed = "wsd1\\nnot-base64!\\tYmFk\\tY2hhbmdl"
        assertEquals(WorldStream.DeltaStore.DecodeResult.INVALID, store.decode(malformed))
        assertEquals("state=standing", store.changes("7:0,0")["house_12"])
        assertEquals(WorldStream.DeltaStore.DecodeResult.INVALID, store.decode("wsd1\\nonly-two-fields"))
        assertEquals("state=standing", store.changes("7:0,0")["house_12"])
    }

    @Test fun deltaDecodeIsTransactionalAndLegacyResultIsExplicit() {
        val store = WorldStream.DeltaStore()
        store.record("keep", "entity", "unchanged")
        assertEquals(
            WorldStream.DeltaStore.DecodeResult.LEGACY_V0,
            store.decode("7:0,0|house=state:destroyed")
        )
        assertTrue(store.changes("keep").isEmpty())
        assertEquals("state:destroyed", store.changes("7:0,0")["house"])
        assertEquals(WorldStream.DeltaStore.DecodeResult.EMPTY, store.decode(""))
        assertTrue(store.visitedChunks.isEmpty())
    }

    @Test fun deltaRecordOverwriteAndTombstoneAreStableAcrossChunkBoundaries() {
        val store = WorldStream.DeltaStore()
        val left = WorldStream.chunkOf(-0.001, 0.0).key(9)
        val right = WorldStream.chunkOf(0.0, 0.0).key(9)
        assertNotEquals(left, right)
        store.record(left, "shared-entity", "state=updated")
        store.record(left, "shared-entity", "state=destroyed")
        store.record(right, "other-entity", "state=destroyed")
        val restored = WorldStream.DeltaStore()
        assertEquals(WorldStream.DeltaStore.DecodeResult.V1, restored.decode(store.encode()))
        assertEquals("state=destroyed", restored.changes(left)["shared-entity"])
        assertEquals("state=destroyed", restored.changes(right)["other-entity"])
        assertEquals(2, restored.visitedChunks.size)
        assertEquals(store.encode(), restored.encode())
    }

    @Test fun timeAndFastTravel() {
        assertEquals(listOf(0, 1, 2, 4, 8, 16), TimeFlight.TIME_SCALES)
        // 村到县 12km 步行 1.17m/s：游戏约2.85h，现实封顶25s
        val ft = TimeFlight.fastTravel(12000.0, 1.17)
        assertEquals(10256.0, ft.gameSeconds, 5.0)
        assertTrue(ft.realSeconds <= 25.0)
        assertTrue(ft.compression > 400)
        println("TRAVEL 12km gameH=${ft.gameSeconds / 3600} realS=${ft.realSeconds} x=${ft.compression}")
        // 马车更快，费用按里程
        assertTrue(TimeFlight.carriage(12000.0).gameSeconds < ft.gameSeconds / 4)
        assertEquals(360, TimeFlight.carriageFeeWen(12000.0))
        // 等待到指定时辰
        assertEquals(180, TimeFlight.waitMinutes(22, 0, 1))
        assertEquals(60, TimeFlight.waitMinutes(6, 0, 7))
    }

    @Test fun landingAndFall() {
        assertEquals(TimeFlight.LandVerdict.OK,
            TimeFlight.landing(PathSpeed.Terrain.GRASS, false, false))
        assertEquals(TimeFlight.LandVerdict.WATER,
            TimeFlight.landing(PathSpeed.Terrain.SHALLOW, false, false))
        assertEquals(TimeFlight.LandVerdict.BLOCKED,
            TimeFlight.landing(PathSpeed.Terrain.GRASS, true, false))
        assertEquals(TimeFlight.LandVerdict.NO_FLY_ZONE,
            TimeFlight.landing(PathSpeed.Terrain.GRASS, false, true))
        assertEquals(0, TimeFlight.fallDamage(5.0, 0))
        assertTrue(TimeFlight.fallDamage(15.0, 0) > 50)
        assertEquals(0, TimeFlight.fallDamage(15.0, 3)) // 结丹体魄
        assertEquals(28.0, TimeFlight.cruiseMs(2), 0.01) // 筑基御剑
        assertEquals(0.0, TimeFlight.cruiseMs(0), 0.01) // 凡人不能飞
    }
}
