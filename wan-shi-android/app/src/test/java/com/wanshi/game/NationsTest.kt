package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.22 国家制度差异与政宗关系。 */
class NationsTest {
    @Test fun nationsDifferInRegimeAndRelation() {
        val state = GameState()
        val nations = Nations.nations(state)
        assertEquals(5, nations.size)
        assertTrue(nations.map { it.def.regime }.distinct().size >= 4)
        assertTrue(nations.map { it.sectRelation }.distinct().size >= 4)
        // 匪患差异：西凉重、东海轻。
        val xiliang = nations.first { it.def.id == "xiliang" }
        val donghai = nations.first { it.def.id == "donghai" }
        assertTrue(xiliang.banditry > donghai.banditry)
        assertTrue(donghai.prosperity > xiliang.prosperity)
    }

    @Test fun regionalEffectsOnPriceAndRoadRisk() {
        val state = GameState()
        assertTrue(Nations.pricePercent(state, "东海渔港") >
            Nations.pricePercent(state, "北境边塞"))
        assertTrue(Nations.roadRiskDelta(state, "北境边塞") >
            Nations.roadRiskDelta(state, "柳溪镇"))
        assertTrue(Nations.cultivatorStatus(state, "南疆药谷")
            .contains("修士治国"))
    }

    @Test fun sectRelationEvolvesWithFortune() {
        val state = GameState()
        Nations.ensure(state)
        state.nationalFortune = 20
        // 找一个 seed%720==0 的日期触发大晟（index 0）演化。
        var evolved = false
        for (day in 1..800) {
            state.year = 1286 + day / 360
            state.month = day / 30 % 12 + 1
            state.day = day % 28 + 1
            Nations.settleDay(state)
            val dasheng = Nations.nations(state)
                .first { it.def.id == "dasheng" }
            if (dasheng.sectRelation == "傀儡朝廷") {
                evolved = true
                break
            }
        }
        assertTrue(evolved)
    }

    @Test fun horizonGatesNationSummary() {
        val mortal = GameState()
        assertTrue(Nations.summary(mortal).contains("只知本朝"))
        val cultivator = GameState(cultivation = 60)
        cultivator.realmBreakthroughs = 1
        assertTrue(Nations.summary(cultivator).contains("东海商盟"))
    }

    @Test fun dynastyRenameReflectsInNation() {
        val state = GameState()
        state.dynastyName = "大雍"
        assertEquals("大雍", Nations.nations(state)
            .first { it.def.id == "dasheng" }.displayName)
    }

    @Test fun saveRoundTripAndOldSaveDefaults() {
        val state = GameState()
        Nations.ensure(state)
        state.nationStates[0] = "dasheng~11~22~33~44~傀儡朝廷"
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        val dasheng = Nations.nations(restored)
            .first { it.def.id == "dasheng" }
        assertEquals(11, dasheng.prosperity)
        assertEquals("傀儡朝廷", dasheng.sectRelation)
        val old = SaveCodec.decode(mapOf("name" to "旧档人")).state
        assertEquals(5, Nations.nations(old).size)
    }
}
