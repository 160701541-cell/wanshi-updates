package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OriginsPoolsTest {

    @Test fun nineOriginsWithDifficultyAndContactSurface() {
        assertEquals(11, Origins.ALL.size)
        assertTrue(Origins.ALL.all { it.difficulty in 1..5 })
        assertTrue(Origins.ALL.all { it.contactSurface.isNotBlank() })
        // 身份决定难度：宗门/官宦优渥顺遂，落魄旁支绝境。
        assertTrue(Origins.defOf("宗门弟子")!!.difficulty <
            Origins.defOf("落魄修士旁支")!!.difficulty)
        assertTrue(Origins.defOf("农户人家")!!.difficulty >
            Origins.defOf("商贾世家")!!.difficulty)
    }

    @Test fun originAppliesLocationResourcesAndSystems() {
        val sect = GameState(background = "宗门弟子")
        Origins.applyTo(sect)
        assertEquals("修仙坊市", sect.location)
        assertEquals("qingyun", sect.sectId)
        assertTrue(Cultivation.realmIndex(sect) >= 1)

        val official = GameState(background = "官宦之家")
        Origins.applyTo(official)
        assertEquals("青河县", official.location)
        assertEquals(1, official.examRank)

        val merchant = GameState(background = "商贾世家")
        Origins.applyTo(merchant)
        assertEquals("临江府", merchant.location)
        assertTrue(merchant.guildMember)
        assertEquals(300, merchant.silver)

        val jianghu = GameState(background = "江湖门派子弟")
        Origins.applyTo(jianghu)
        assertEquals("wudang", jianghu.martialSectId)
    }

    @Test fun interfaceFollowsIdentityAndLaterConverges() {
        val farmer = GameState(background = "农户人家")
        Origins.applyTo(farmer)
        assertEquals(Origins.World.FARM, Origins.currentWorld(farmer))
        assertTrue(Origins.primaryActions(farmer).any { it.title.contains("田地") })
        assertTrue(Origins.focusLines(farmer).any { it.contains("田地") || it.contains("时令") || it.contains("天气") || it.contains("集市") })

        // 农民拜入宗门后界面转修行（后期汇通）。
        farmer.sectId = "qingyun"
        assertEquals(Origins.World.CULTIVATE, Origins.currentWorld(farmer))
        assertTrue(Origins.primaryActions(farmer).any { it.title == "修炼" })

        val scholar = GameState(background = "读书人家")
        Origins.applyTo(scholar)
        assertEquals(Origins.World.SCHOLAR, Origins.currentWorld(scholar))
        scholar.examRank = 2
        assertEquals(Origins.World.COURT, Origins.currentWorld(scholar))
    }

    @Test fun gatewaysVisibleAndAchievable() {
        val farmer = GameState(background = "农户人家")
        Origins.applyTo(farmer)
        val gates = Origins.gateways(farmer)
        assertTrue(gates.any { it.title == "修仙之路" && !it.met })
        assertTrue(gates.any { it.title == "科举仕途" })
        farmer.rootTested = true
        assertTrue(Origins.gateways(farmer).first { it.title == "修仙之路" }.met)
        farmer.sectId = "sanxiu"
        assertTrue(Origins.gateways(farmer).none { it.title == "修仙之路" })
    }

    @Test fun identityPoolRarityDrawAndChooseCost() {
        assertEquals(StartPools.Rarity.PRISMATIC, StartPools.rarityOf("宗门弟子"))
        assertEquals(0, StartPools.chooseCost("农户人家"))
        assertTrue(StartPools.chooseCost("宗门弟子") > StartPools.chooseCost("读书人家"))
        // 抽取确定性且落在池内；普通身份占比最高。
        val draws = (1L..200L).map { StartPools.drawIdentity(it * 97) }
        assertTrue(draws.all { Origins.defOf(it) != null })
        assertEquals(StartPools.drawIdentity(42), StartPools.drawIdentity(42))
        val common = draws.count {
            StartPools.rarityOf(it) == StartPools.Rarity.COMMON
        }
        val prismatic = draws.count { it == "宗门弟子" }
        assertTrue(common > prismatic)
        // 无继承点不能指定稀有身份。
        val poor = GameState(inheritancePoints = 0)
        assertFalse(StartPools.payChooseIdentity(poor, "宗门弟子"))
        val rich = GameState(inheritancePoints = 500)
        assertTrue(StartPools.payChooseIdentity(rich, "宗门弟子"))
        assertEquals(100, rich.inheritancePoints)
    }

    @Test fun talentPoolDrawAndApplyPositiveNegative() {
        val drawn = StartPools.drawTalents(12345, 3)
        assertEquals(3, drawn.size)
        assertEquals(3, drawn.map { it.id }.toSet().size)
        assertTrue(StartPools.TALENTS.any { !it.positive })

        val s = GameState(background = "农户人家")
        Origins.applyTo(s)
        val silverBefore = s.silver
        StartPools.applyTalents(s, listOf("memory", "spendthrift"))
        assertEquals(8 + 15, s.literacy)
        assertEquals(silverBefore / 2, s.silver)
        assertEquals(listOf("memory", "spendthrift"), s.talents)
    }

    @Test fun achievementsAndInheritanceCarryAcrossLives() {
        val prev = GameState(age = 85, cultivation = 400, examRank = 2)
        prev.sectId = "qingyun"
        val newly = StartPools.checkAchievements(prev)
        assertTrue(newly.any { it.id == "foundation" })
        assertTrue(prev.inheritancePoints > 0)
        // 重复检查不重复发点。
        val points = prev.inheritancePoints
        assertTrue(StartPools.checkAchievements(prev).isEmpty())
        assertEquals(points, prev.inheritancePoints)

        val fresh = GameState(background = "农户人家")
        val gained = StartPools.carryToNextLife(prev, fresh)
        assertTrue(gained > 0)
        assertEquals(prev.inheritancePoints + gained, fresh.inheritancePoints)
        assertTrue(fresh.achievements.contains("foundation"))
    }

    @Test fun supplyPackAndAdRewardConservation() {
        val s = GameState(inheritancePoints = 30)
        val msg = StartPools.redeemPack(s, "food")
        assertTrue(msg.contains("已兑换"))
        assertEquals(10, s.inheritancePoints)
        assertEquals(2 + 10, s.inventory["粗粮饼"])
        // 点数不足不扣不发。
        val fail = StartPools.redeemPack(s, "spirit")
        assertTrue(fail.contains("不足"))
        assertEquals(10, s.inheritancePoints)

        val ad = StartPools.grantAdReward(s, StartPools.AdReward.DRAW_CREDIT, 100)
        assertTrue(ad.contains("抽取次数+1"))
        assertEquals(1, s.adDrawCredits)
        repeat(StartPools.AD_DAILY_LIMIT) {
            StartPools.grantAdReward(s, StartPools.AdReward.INHERITANCE_POINTS, 100)
        }
        assertTrue(StartPools.grantAdReward(
            s, StartPools.AdReward.DRAW_CREDIT, 100).contains("上限"))
    }

    @Test fun populationPoolSettlesAndEmerges() {
        val s = GameState()
        PopulationPool.ensure(s)
        assertTrue(PopulationPool.totalPopulation(s) > 100000)
        val before = PopulationPool.totalPopulation(s)
        s.day = 2
        PopulationPool.settleDay(s)
        assertTrue(PopulationPool.totalPopulation(s) != before ||
            s.populationDay > 0)
        // 同日重复结算不重复。
        val popAfter = PopulationPool.totalPopulation(s)
        assertTrue(PopulationPool.settleDay(s).isEmpty())
        assertEquals(popAfter, PopulationPool.totalPopulation(s))
    }

    @Test fun emergentFigureLifecycleAndChronicle() {
        val s = GameState()
        PopulationPool.ensure(s)
        // 手工放入一位涌现人物，命运 1 年。
        val today = Relationships.absoluteDay(s)
        s.people += PersonState("emergent_test", "江临渊", "修士", location = "柳溪镇")
        s.emergentNpcs += PopulationPool.EmergentRecord(
            "emergent_test", "江临渊", "修行天才", "柳溪镇", today, 1
        ).encode()
        // 凡人只知本地人物。
        assertTrue(PopulationPool.chronicleOfFigures(s)
            .any { it.contains("江临渊") })
        // 一年后凋零，移出 NPC 系统回数字池。
        s.year += 2
        val messages = PopulationPool.settleDay(s)
        assertTrue(messages.any { it.contains("人物凋零") && it.contains("江临渊") })
        assertTrue(s.people.none { it.id == "emergent_test" })
        assertTrue(PopulationPool.records(s).none { it.id == "emergent_test" })
    }

    @Test fun saveRoundTripPoolsAndPopulation() {
        val s = GameState(
            background = "宗门弟子", inheritancePoints = 260,
            adDrawCredits = 3
        )
        Origins.applyTo(s)
        s.achievements += "qi"
        s.talents += "memory"
        PopulationPool.ensure(s)
        s.emergentNpcs += PopulationPool.EmergentRecord(
            "emergent_x", "白听雪", "一代名医", "南疆药谷", 10, 30
        ).encode()
        val decoded = SaveCodec.decode(SaveCodec.encode(s)).state
        assertEquals("宗门弟子", decoded.background)
        assertEquals(260, decoded.inheritancePoints)
        assertEquals(listOf("qi"), decoded.achievements)
        assertEquals(listOf("memory"), decoded.talents)
        assertEquals(3, decoded.adDrawCredits)
        assertEquals(s.populationPool["临江府"], decoded.populationPool["临江府"])
        assertEquals(1, PopulationPool.records(decoded).size)
        // 旧档无新字段：默认 0 点、无成就，不崩。
        val legacy = SaveCodec.decode(mapOf("name" to "旧人", "background" to "农户人家")).state
        assertEquals(0, legacy.inheritancePoints)
        assertTrue(legacy.achievements.isEmpty())
    }

    @Test fun newOriginFamiliesExist() {
        for (origin in listOf("宗门弟子", "官宦之家", "江湖门派子弟", "商贾世家")) {
            val bg = LifeBackgrounds.forOrigin(origin, "沈知远")
            assertTrue(bg.family.size >= 4)
            assertTrue(bg.childhood.size >= 3)
        }
        assertEquals(11, LifeBackgrounds.origins.size)
    }
}
