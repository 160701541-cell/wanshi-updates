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

    @Test fun totalPopulationOverflowOrNegativeNeverWraps() {
        // 脏档两地区各15亿:旧Int sum回绕为负,天下人口显负数;
        // 非基础地区负人口亦抵正。负钳0 Long求和,正常恒等。
        val normal = GameState()
        assertEquals(114600L, PopulationPool.totalPopulation(normal))
        val s = GameState()
        s.populationPool.clear()
        s.populationPool["临江府"] = 1_500_000_000
        s.populationPool["青河县"] = 1_500_000_000
        s.populationPool["脏区"] = -10
        // ensure补其余6基础地区共31600,脏区负值钳0。
        assertEquals(3_000_031_600L, PopulationPool.totalPopulation(s))
        assertTrue(PopulationPool.summary(s).contains("3000031600"))
    }

    @Test fun settleDayPopulationOverflowSaturatesNeverCollapses() {
        // 脏档满额区:旧pop+净增回绕为负、coerceAtLeast(50)整区
        // 一夜塌成50;Long增减饱和MAX。涌现至多再-1。
        val s = GameState()
        PopulationPool.ensure(s)
        s.populationPool["临江府"] = Int.MAX_VALUE
        PopulationPool.settleDay(s)
        assertTrue((s.populationPool["临江府"] ?: 0) > 2_000_000_000)
        // 凋零回池+1:非基础脏区满额旧回绕Int.MIN、新饱和MAX
        // (非灾荒三命运均回池)。
        val s2 = GameState()
        PopulationPool.ensure(s2)
        val today = Relationships.absoluteDay(s2)
        s2.populationPool["脏区"] = Int.MAX_VALUE
        s2.emergentNpcs += PopulationPool.EmergentRecord(
            "emergent_dirty", "江临渊", "修士", "脏区", today - 400, 1
        ).encode()
        PopulationPool.settleDay(s2)
        assertEquals(Int.MAX_VALUE, s2.populationPool["脏区"])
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

    @Test fun populationPickRegionOverflowNotAlwaysFirst() {
        // 脏档两区各15亿:旧Int sumOf回绕、roll恒0恒落人口1的首区;
        // 新Long加权只落两大区之一。populationDay倒退90天使涌现必发。
        val s = GameState()
        PopulationPool.ensure(s)
        for (region in PopulationPool.BASE_POPULATION.keys) {
            s.populationPool[region] = 1
        }
        s.populationPool["青河县"] = 1_500_000_000
        s.populationPool["临江府"] = 1_500_000_000
        s.populationDay = Relationships.absoluteDay(s) - 90
        val messages = PopulationPool.settleDay(s)
        assertTrue(messages.any { it.contains("人物涌现") })
        val record = PopulationPool.records(s).single()
        assertTrue(record.region == "青河县" || record.region == "临江府")
    }

    @Test fun supplySaturatesAtMaxNotWrap() {
        // 脏档粗粮饼MAX兑换干粮包仍MAX不回绕为负,否则继承点
        // 已扣不可退;正常值照增,广告干粮第二写点同饱和。
        val saturated = GameState(inheritancePoints = 30)
        saturated.inventory["粗粮饼"] = Int.MAX_VALUE
        assertTrue(StartPools.redeemPack(saturated, "food").contains("已兑换"))
        assertEquals(Int.MAX_VALUE, saturated.inventory["粗粮饼"])
        assertEquals(10, saturated.inheritancePoints)
        val nearMax = GameState(inheritancePoints = 30)
        nearMax.inventory["粗粮饼"] = Int.MAX_VALUE - 3
        StartPools.redeemPack(nearMax, "food")
        assertEquals(Int.MAX_VALUE, nearMax.inventory["粗粮饼"])
        val normal = GameState(inheritancePoints = 30)
        normal.inventory["粗粮饼"] = 5
        StartPools.redeemPack(normal, "food")
        assertEquals(15, normal.inventory["粗粮饼"])
        val ad = GameState()
        ad.inventory["粗粮饼"] = Int.MAX_VALUE
        assertTrue(StartPools.grantAdReward(
            ad, StartPools.AdReward.SUPPLY, 100).contains("干粮包"))
        assertEquals(Int.MAX_VALUE, ad.inventory["粗粮饼"])
    }

    @Test fun adInheritancePointsSaturateAtMaxNotWrap() {
        // 脏档继承点MAX看广告加20仍MAX不回绕为负,名额照耗;
        // 正常照增,文本继承点+20与现有值一致。
        fun grant(points: Int): GameState {
            val s = GameState(inheritancePoints = points)
            val msg = StartPools.grantAdReward(
                s, StartPools.AdReward.INHERITANCE_POINTS, 100)
            assertTrue(msg, msg.contains("继承点+20"))
            assertEquals(1, s.adRewardCount)
            return s
        }
        assertEquals(Int.MAX_VALUE, grant(Int.MAX_VALUE).inheritancePoints)
        assertEquals(Int.MAX_VALUE, grant(Int.MAX_VALUE - 19).inheritancePoints)
        assertEquals(Int.MAX_VALUE, grant(Int.MAX_VALUE - 20).inheritancePoints)
        assertEquals(50, grant(30).inheritancePoints)
        assertEquals(20, grant(0).inheritancePoints)
    }

    @Test fun adDrawCreditsSaturateAtMaxNotWrap() {
        // 脏档抽取次数MAX看广告加1仍MAX不回绕为负,名额照耗;
        // 正常照增,文本抽取次数+1与现有值一致。
        fun grant(credits: Int): GameState {
            val s = GameState(adDrawCredits = credits)
            val msg = StartPools.grantAdReward(
                s, StartPools.AdReward.DRAW_CREDIT, 100)
            assertTrue(msg, msg.contains("抽取次数+1"))
            assertEquals(1, s.adRewardCount)
            return s
        }
        assertEquals(Int.MAX_VALUE, grant(Int.MAX_VALUE).adDrawCredits)
        assertEquals(Int.MAX_VALUE, grant(Int.MAX_VALUE - 1).adDrawCredits)
        assertEquals(4, grant(3).adDrawCredits)
        assertEquals(1, grant(0).adDrawCredits)
    }

    @Test fun achievementPointsSaturateAtMaxNotWrap() {
        // 脏档继承点MAX解锁初入人间(+10)仍MAX不回绕为负,成就照记;
        // MAX-5饱和MAX、MAX-10恰满、正常照增,重复检查不重复发点。
        fun unlock(points: Int): GameState {
            val s = GameState(inheritancePoints = points)
            val newly = StartPools.checkAchievements(s)
            assertTrue(newly.any { it.id == "first_steps" })
            assertTrue(s.achievements.contains("first_steps"))
            assertTrue(StartPools.checkAchievements(s).isEmpty())
            return s
        }
        assertEquals(Int.MAX_VALUE, unlock(Int.MAX_VALUE).inheritancePoints)
        assertEquals(Int.MAX_VALUE, unlock(Int.MAX_VALUE - 5).inheritancePoints)
        assertEquals(Int.MAX_VALUE, unlock(Int.MAX_VALUE - 10).inheritancePoints)
        assertEquals(40, unlock(30).inheritancePoints)
        assertEquals(10, unlock(0).inheritancePoints)
    }

    @Test fun carryPointsSaturateAtMaxNotWrap() {
        // 脏档旧余额MAX跨世结算(+15)仍MAX不回绕为负,成就照带;
        // MAX-20经成就+10后结算饱和、MAX-25恰满、正常照加。
        fun carry(points: Int): Pair<Int, GameState> {
            val prev = GameState(inheritancePoints = points)
            val fresh = GameState()
            val gained = StartPools.carryToNextLife(prev, fresh)
            assertEquals(15, gained)
            assertTrue(fresh.achievements.contains("first_steps"))
            return gained to fresh
        }
        assertEquals(Int.MAX_VALUE, carry(Int.MAX_VALUE).second.inheritancePoints)
        assertEquals(Int.MAX_VALUE, carry(Int.MAX_VALUE - 20).second.inheritancePoints)
        assertEquals(Int.MAX_VALUE, carry(Int.MAX_VALUE - 25).second.inheritancePoints)
        assertEquals(55, carry(30).second.inheritancePoints)
        assertEquals(25, carry(0).second.inheritancePoints)
    }
}
