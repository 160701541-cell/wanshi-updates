package com.wanshi.game.ui

import com.wanshi.game.text.CardContext
import com.wanshi.game.text.EventOption
import com.wanshi.game.text.EventTier
import com.wanshi.game.text.Horizon
import com.wanshi.game.text.PenaltyZones
import com.wanshi.game.text.SelfLedger
import com.wanshi.game.text.TextCards
import com.wanshi.game.text.TextEventRegistry
import com.wanshi.game.text.TextLedger
import com.wanshi.game.text.TextNpcGen
import com.wanshi.game.text.TextPopulationWorld
import com.wanshi.game.text.TextWorld
import com.wanshi.game.text.TextPlace as WorldPlace

/**
 * 《万世》纯文字版 22 页真数据组装层（batch4 B路）。
 *
 * 宿主（A 路 MainActivity）只填 TextHostState 的引擎独有真值，
 * 本层从文字层真数据组装整页 TextUiState：
 * - TextWorld：17 详细地点/旅途边/具名势力/百州百国/秘境程序化接口
 * - TextNpcGen：具名核心 19/关键 NPC 20,000 分配口径
 * - TextPopulation：统计层人口/粮产赋税（国名与生成国同名才合并，不张冠李戴）
 * - TextLedger：好感档/业障恶名伤势档/PenaltyZones 惩罚区判定
 * - TextEvents/TextCards：机会牌抽 3/情境选项/任务模板口径
 * 铁律：匹配不到不画不导并明示；占位势力（named=false）只报计数不冒充正式名；
 * 指令只用已核实词汇（询问X：/去X/买X/卖X/搏斗/游斗/逃跑/突破/打听消息/休息等，
 * 见 TextEvents 文件头核实清单），未核实语法（数量拼后缀等）不拼。
 * 纯 Kotlin 无 Compose 依赖，可本地 kotlinc 定向编译真跑（verify-b4）。
 * 生成世界/统计人口按「引擎种子+引擎国名」缓存，宿主每帧重组装
 * 不重复生成；种子来自 GameState.worldSeed（老档迁移固定种子
 * 20261229、新档随机，见 WorldSeed），国名以 dynastyName 覆盖
 * 玩家所在国（batch6 分片4 对齐）。
 */
object TextDataAssembly {

    // ------------------------------------------------------------ 缓存
    private class WorldCache(
        val seed: Long,
        /** 引擎国名真值（dynastyName 经宿主 countryName 传入）。 */
        val countryName: String,
        val generated: TextWorld.GeneratedWorld,
        val population: TextPopulationWorld
    ) {
        /** 关键 NPC 分配口径缓存（详细区/百州分片），避免每帧重算权重。 */
        val allocationTargets: Pair<Int, Int> by lazy {
            val allocation = TextNpcGen.allocation(generated)
            val detailed = allocation
                .filter { TextWorld.placeById.containsKey(it.shardId) }
                .sumOf { it.target }
            detailed to (allocation.sumOf { it.target } - detailed)
        }
        val populationSummary: List<String> by lazy { population.summaryLines(3) }
    }

    @Volatile
    private var cache: WorldCache? = null

    /**
     * 实际生成种子：宿主给引擎种子（GameState.worldSeed 经
     * WorldSeed.effectiveSeed）；宿主未给（0，老宿主/老档未迁移）
     * 时落固定老种子，世界与迁移前写死版逐字一致，不生成 0 号世界。
     */
    private fun effectiveSeed(host: TextHostState): Long =
        if (host.worldSeed == 0L) TextWorld.LEGACY_WORLD_SEED
        else host.worldSeed

    private fun world(host: TextHostState): WorldCache {
        val seed = effectiveSeed(host)
        // 缓存键=种子+引擎国名：朝代更替（国名变、种子不变）也要
        // 重生成覆盖国名，不能吃旧缓存的种子国名。
        cache?.let {
            if (it.seed == seed && it.countryName == host.countryName) {
                return it
            }
        }
        val built = WorldCache(
            seed,
            host.countryName,
            TextWorld.generateWorld(seed, host.countryName),
            TextPopulationWorld(seed)
        )
        cache = built
        return built
    }

    /** 测试/换种子时清缓存（生产靠种子键自动失效）。 */
    fun clearCache() {
        cache = null
    }

    private fun horizon(host: TextHostState): Horizon =
        Horizon(host.realmTier.coerceAtLeast(0), host.identityRank.coerceAtLeast(0))

    private fun selfLedger(host: TextHostState): SelfLedger? = host.self?.let {
        SelfLedger(
            it.karma.coerceIn(0, 100),
            it.notoriety.coerceIn(0, 100),
            it.injury.coerceIn(0, 100),
            it.wanted
        )
    }

    // ------------------------------------------------------------ 总入口

    /** 宿主真值 + 文字层真数据 -> 22 页整页状态。 */
    fun assemble(host: TextHostState): TextUiState {
        val drawnCards = opportunityCards(host)
        val cards = drawnCards.ifEmpty { host.opportunityCardsFallback }
        val present = presentPeople(host)
        val quests = quests(host)
        val places = places(host, quests)
        // batch6 分片5：结构化战斗快照优先，旧 combat 透传兜底，
        // 两者皆无为 null（P15 空状态+搏斗入口保留）。
        val combatInfo: TextCombatInfo? = host.combatSnapshot?.let {
            TextCreateCombat.buildCombatInfo(it, host.realmText)
        } ?: host.combat
        // batch6 分片5：宿主 createInfo 全权覆盖；未给时从 origins
        // 11 身份+天赋抽选+种子姓名池组装真模板，origins 亦空则
        // null（P04 空状态兜底保留）。
        val createInfo: TextCreateInfo? =
            host.createInfo ?: TextCreateCombat.buildCreateInfo(host)
        return TextUiState(
            playerName = host.playerName,
            locationName = host.locationName,
            countyName = host.countyName,
            prefectureName = host.prefectureName,
            provinceName = host.provinceName,
            countryName = host.countryName,
            dateText = host.dateText,
            hourText = host.hourText.ifBlank {
                if (host.hour in 0..23) {
                host.hour.toString().padStart(2, '0') + "时"
                } else ""
            },
            weatherText = host.weatherText,
            seasonText = host.seasonText,
            realmText = host.realmText,
            silverText = host.silverText,
            staminaText = host.staminaText,
            healthText = host.healthText,
            narrativeBrief = host.narrativeBrief,
            narrative = host.narrative,
            narrativeDetail = host.narrativeDetail,
            narrativeNovel = host.narrativeNovel,
            streamNarrative = host.streamNarrative,
            objectiveText = host.objectiveText,
            opportunityCards = cards,
            contextOptions = contextOptions(host, cards),
            places = places,
            equippedText = host.equippedText,
            items = items(host),
            family = host.family.map { enrichPerson(it) },
            relations = host.relations.map { enrichPerson(it) },
            ledger = ledger(host),
            journal = host.journal,
            latestResult = host.latestResult,
            hourValue = host.hour,
            offline = host.offline,
            narrativeParas = narrativeParas(host),
            presentPeople = present,
            menaces = menaces(host) + host.extraMenaces,
            channel = if (host.offline) TextChannel.OFFLINE else host.channel,
            dialogueNpc = host.dialogueNpc?.let { enrichPerson(it) },
            dialogueLines = host.dialogueLines,
            dialogueTopics = dialogueTopics(host),
            quests = quests,
            worldJournal = worldJournal(host),
            factions = factions(host),
            nation = nation(host),
            cultivation = cultivation(host),
            combat = combatInfo,
            shopName = host.shopName,
            shopKeeperText = shopKeeperText(host),
            shopItems = shopItems(host),
            caravanRoutes = caravanRoutes(host),
            punishment = host.punishment ?: punishment(host),
            origins = host.origins,
            worldGen = host.worldGen ?: worldGenInfo(host),
            saveSlots = saveSlots(host),
            death = host.death,
            capacityText = host.capacityText,
            capacityProgress = host.capacityProgress,
            versionText = host.versionText,
            updateText = host.updateText,
            hasSave = host.hasSave,
            showTitle = host.showTitle,
            pageState = host.pageState,
            nations = nations(host),
            secretRealms = secretRealms(host),
            factionNoteText = factionNoteText(),
            createInfo = createInfo,
            settingsCaps = host.settingsCaps,
            bugReportCommand = host.bugReportCommand
        )
    }

    // ------------------------------------------------------------ P05 主屏

    /**
     * 机会牌真抽：TextCards 按地点/时辰/天气/隐患/关系标签加权，
     * 种子=世界种子⊕天⊕时辰⊕地点（同存档同时辰复现）。
     * 牌面指令=模板第一个可解析的真指令选项；占位符缺目标时牌禁用明示，
     * 不发半截指令。时辰未给（hour<0）不抽牌，页面走空状态。
     */
    /** 手牌缓存：同种子/天/时辰/地点/标签只抽一次（牌面与情境选项共用）。 */
    @Volatile
    private var handCache: Pair<Int, List<com.wanshi.game.text.OpportunityCard>>? = null

    private fun drawHand(host: TextHostState): List<com.wanshi.game.text.OpportunityCard> {
        if (host.hour !in 0..23 || host.locationName.isBlank()) return emptyList()
        val key = listOf(
            effectiveSeed(host), host.day, host.hour, host.locationName,
            host.weatherText, host.seasonText,
            host.hazardTags, host.relationTags, host.extraCardTags
        ).hashCode()
        handCache?.let { if (it.first == key) return it.second }
        val ctx = cardContext(host)
        val seed = TextCards.seedFor(effectiveSeed(host), host.day, host.hour, host.locationName)
        val hand = try {
            TextCards.draw(ctx, seed)
        } catch (e: IllegalArgumentException) {
            emptyList()
        }
        handCache = key to hand
        return hand
    }

    fun opportunityCards(host: TextHostState): List<TextOption> {
        val hand = drawHand(host)
        if (hand.isEmpty()) return emptyList()
        val params = cardParams(host)
        return hand.map { card ->
            val template = card.template
            val resolved = template.options.firstNotNullOfOrNull { opt ->
                opt.resolve(params)?.let { opt to it }
            }
            val kind = when {
                template.category.contains("极端") || template.category.contains("犯罪") ||
                    template.triggerTags.any { it.startsWith("隐患:") } -> "隐患"
                template.tier == EventTier.GRAND -> "大势"
                template.category.contains("主线") || template.category.contains("支线") ||
                    template.category.contains("调查") -> "机缘"
                else -> "日常"
            }
            val detail = listOf(
                template.category,
                template.tier.label,
                if (card.matchedTags.isNotEmpty()) {
                    "因：" + card.matchedTags.joinToString("、")
                } else ""
            ).filter { it.isNotBlank() }.joinToString(" · ")
            if (resolved != null) {
                TextOption(
                    label = template.title,
                    detail = detail,
                    command = resolved.second,
                    consequence = resolved.first.label,
                    kind = kind
                )
            } else {
                val reason = template.options.firstOrNull { !it.isOpen }
                    ?.unavailableReason?.removePrefix("未开放：")
                    ?: "缺少目标参数，未发送指令"
                TextOption(
                    label = template.title,
                    detail = detail,
                    command = "",
                    enabled = false,
                    disabledReason = reason,
                    kind = kind
                )
            }
        }
    }

    private fun cardContext(host: TextHostState): CardContext = CardContext(
        location = host.locationName,
        region = host.provinceName,
        hour = host.hour.coerceIn(0, 23),
        weather = host.weatherText.ifBlank { "晴" },
        season = host.seasonText,
        hazardTags = host.hazardTags,
        relationTags = host.relationTags,
        extraTags = host.extraCardTags,
        day = host.day,
        detailedLayer = true
    )

    /** 占位符真目标：在场第一人/邻近地点/行囊第一物，缺则不填。 */
    private fun cardParams(host: TextHostState): Map<String, String> = buildMap {
        presentPeople(host).firstOrNull()?.let { put("target", it.name) }
        neighborPlaceName(host.locationName)?.let { put("location", it) }
        host.items.firstOrNull { it.count > 0 }?.let { put("item", it.name) }
    }

    private fun neighborPlaceName(locationName: String): String? {
        val place = TextWorld.placeByName[locationName] ?: return null
        val edge = TextWorld.neighbors(place.id)
            .minByOrNull { it.walkMinutes } ?: return null
        val otherId = if (edge.fromId == place.id) edge.toId else edge.fromId
        return TextWorld.placeById[otherId]?.name
    }

    /**
     * 情境选项 ≤6：宿主覆盖优先；否则按首张机会牌模板选项+通用选项生成，
     * 占位符用真目标解析，未开放选项禁用明示。「下一时辰」宿主给了
     * 推进指令才置首位（未核实指令不编造）。
     */
    fun contextOptions(
        host: TextHostState,
        cards: List<TextOption> = opportunityCards(host)
    ): List<TextOption> {
        val base = if (host.contextOptions.isNotEmpty()) {
            host.contextOptions
        } else if (host.hour in 0..23 && host.locationName.isNotBlank()) {
            val ctx = cardContext(host)
            val hand = drawHand(host)
            val params = cardParams(host)
            val first = hand.firstOrNull()
            if (first == null) emptyList() else {
                TextCards.optionsFor(first, ctx).map { opt ->
                    eventOptionToTextOption(opt, params)
                }
            }
        } else emptyList()
        val withNext = if (host.nextHourCommand.isNotBlank()) {
            listOf(
                TextOption("下一时辰", "时辰推进，世界照常运转", host.nextHourCommand)
            ) + base.filter { it.command != host.nextHourCommand }
        } else base
        return withNext.take(6)
    }

    private fun eventOptionToTextOption(
        opt: EventOption,
        params: Map<String, String>
    ): TextOption {
        val resolved = opt.resolve(params)
        return if (resolved != null) {
            TextOption(opt.label, "", resolved)
        } else {
            TextOption(
                label = opt.label,
                detail = "",
                command = "",
                enabled = false,
                disabledReason = opt.unavailableReason?.removePrefix("未开放：")
                    ?: "缺少目标参数，未发送指令"
            )
        }
    }

    /**
     * 叙事段：宿主给了分段直接用；否则场景段+最新结果事件段组装，
     * 不另编叙事文案。
     */
    fun narrativeParas(host: TextHostState): List<TextNarrativePara> {
        if (host.narrativeParas.isNotEmpty()) return host.narrativeParas
        val paras = mutableListOf<TextNarrativePara>()
        host.narrative.split("\n\n").filter { it.isNotBlank() }.forEach {
            paras += TextNarrativePara("场景", it.trim())
        }
        if (host.latestResult.isNotBlank() &&
            !host.narrative.contains(host.latestResult)
        ) {
            paras += TextNarrativePara("事件", host.latestResult)
        }
        return paras
    }

    /**
     * 在场人物条：宿主在场名单优先，其次关系名单中在场者，
     * 再其次具名核心 19 中登记于当前地点者（引擎人物登记接口）。
     * 生成关键 NPC 不冒充在场熟人（点开对话引擎不认识）。
     */
    fun presentPeople(host: TextHostState): List<TextPerson> {
        if (host.presentPeople.isNotEmpty()) {
            return host.presentPeople.map { enrichPerson(it) }
        }
        val fromRelations = host.relations.filter { it.present }
        if (fromRelations.isNotEmpty()) return fromRelations.map { enrichPerson(it) }
        return TextNpcGen.NAMED_19
            .filter { it.location == host.locationName }
            .map { ref ->
                TextPerson(
                    name = ref.name,
                    relationLabel = ref.occupation,
                    detail = "登记于" + ref.location,
                    command = "询问" + ref.name + "：近况",
                    present = true,
                    id = ref.id,
                    occupation = ref.occupation,
                    locationName = ref.location
                )
            }
    }

    /** menaces 量表：恶名/伤势/业障真值+惩罚阈值（TextLedger 口径）。 */
    fun menaces(host: TextHostState): List<TextMenace> {
        val self = selfLedger(host) ?: return emptyList()
        return listOf(
            TextMenace("恶名", self.notoriety, PenaltyZones.PRISON_NOTORIETY),
            TextMenace("伤势", self.injury, PenaltyZones.RECOVERY_INJURY),
            TextMenace("业障", self.karma, PenaltyZones.INNER_DEMON_KARMA)
        )
    }

    // ------------------------------------------------------------ P06-P09 人物/行囊

    /** 人物 enrich：关系档由好感真值推档、仇家由旧怨判定、势力由地点登记。 */
    fun enrichPerson(person: TextPerson): TextPerson {
        var out = person
        if (out.relationTier.isBlank() && out.favor != null) {
            out = out.copy(relationTier = TextLedger.favorTier(out.favor))
        }
        if (!out.isFoe && (out.grudge ?: 0) >= 50) {
            out = out.copy(isFoe = true)
        }
        if (out.factionName.isBlank() && out.locationName.isNotBlank()) {
            TextWorld.placeByName[out.locationName]?.let { place ->
                if (place.dataReady) out = out.copy(factionName = place.faction)
            }
        }
        return out
    }

    /**
     * 对话快捷话题：宿主覆盖优先；否则只给已核实指令
     * （问近况/打听消息/探望亲属），交易/示好/威胁无核实指令不摆。
     */
    fun dialogueTopics(host: TextHostState): List<TextOption> {
        if (host.dialogueTopics.isNotEmpty()) return host.dialogueTopics
        val npc = host.dialogueNpc ?: return emptyList()
        return buildList {
            add(TextOption("问近况", "", "询问" + npc.name + "：近况"))
            add(TextOption("打听消息", "", "打听消息"))
            if (npc.isFamily) add(TextOption("探望", "", "探望" + npc.relationLabel))
        }
    }

    /** 行囊：出售指令只在宿主确认「卖<物>」真接线时补，不冒充。 */
    fun items(host: TextHostState): List<TextItem> = host.items.map { item ->
        if (host.bagSellWired && item.sellCommand.isBlank() && !item.keyItem) {
            item.copy(sellCommand = "卖" + item.name)
        } else item
    }

    /** 账本：宿主账本行 + 自身账三行（业障/恶名/伤势明码带档位明细）。 */
    fun ledger(host: TextHostState): List<TextLedgerLine> {
        val self = selfLedger(host) ?: return host.ledger
        val labels = host.ledger.map { it.label }.toSet()
        val selfLines = listOf(
            TextLedgerLine(
                "业障", self.karma.toString(),
                detail = TextLedger.karmaTier(self.karma) +
                    "（到顶绝慧无法突破，须天地灵宝抵消）"
            ),
            TextLedgerLine(
                "恶名", self.notoriety.toString(),
                detail = TextLedger.notorietyTier(self.notoriety) +
                    if (self.wanted) " · 官府通缉中" else ""
            ),
            TextLedgerLine(
                "伤势", self.injury.toString(),
                detail = TextLedger.injuryTier(self.injury)
            )
        ).filter { it.label !in labels }
        return host.ledger + selfLines
    }

    // ------------------------------------------------------------ P10 舆图

    /**
     * 舆图地点四层：
     * tier0/1=17 详细地点（距离/路况由旅途边最短路真算，物价档真值，
     * 眼界门槛 locked 只显传闻）；tier2=眼界内州；tier3=眼界内国。
     * 宿主给了地点则以宿主为准并补 tier2/3 与世界层 enrich。
     * 前往指令只给眼界内详细地点（「去<地点>」已核实），州/国不假导。
     */
    fun places(host: TextHostState, quests: List<TextQuest> = quests(host)): List<TextPlace> {
        val questPlaces = host.questPlaceNames +
            quests.map { it.placeName }.filter { it.isNotBlank() }
        val detailed = if (host.places.isNotEmpty()) {
            host.places.map { enrichPlace(host, it, questPlaces) }
        } else {
            detailedPlaces(host, questPlaces)
        }
        val hasTier2 = detailed.any { it.tier == 2 }
        val hasTier3 = detailed.any { it.tier == 3 }
        return detailed +
            (if (hasTier2) emptyList() else provincePlaces(host)) +
            (if (hasTier3) emptyList() else countryPlaces(host))
    }

    private fun detailedPlaces(
        host: TextHostState,
        questPlaces: Set<String>
    ): List<TextPlace> {
        val horizon = horizon(host)
        val current = TextWorld.placeByName[host.locationName]
        val routes = current?.let { shortestRoutes(it.id) } ?: emptyMap()
        return TextWorld.PLACES.map { place ->
            val isCurrent = place.name == host.locationName
            val locked = !TextWorld.canAccess(place, horizon)
            val route = routes[place.id]
            TextPlace(
                name = place.name,
                detail = placeDetail(place),
                estimate = when {
                    isCurrent -> ""
                    route != null -> "步行约" + route.minutes + "分钟" +
                        if (route.estimated) "（估算）" else ""
                    else -> ""
                },
                command = if (!isCurrent && !locked) "去" + place.name else "",
                isCurrent = isCurrent,
                tier = if (place.tier.rank <= 2) 0 else 1,
                locked = locked,
                rumor = when {
                    locked -> "眼界未及，只闻其名" +
                        if (place.minRealmTier > 0) "（境界档" + place.minRealmTier + "可达）" else ""
                    !place.dataReady -> place.note
                    else -> ""
                },
                distanceText = when {
                    isCurrent -> "在此"
                    route != null -> "约" + route.minutes + "分钟"
                    else -> ""
                },
                roadText = route?.let { "路况：" + roadLabel(it.minRoadQuality) } ?: "",
                priceText = "物价档：" + priceTierLabel(place.priceTier),
                nationName = if (place.tier.rank >= 3) host.countryName else "",
                factionName = if (place.dataReady) place.faction else "",
                hasQuest = place.name in questPlaces && !locked
            )
        }.sortedWith(compareBy({ it.tier }, { !it.isCurrent }, { it.locked }))
    }

    private fun enrichPlace(
        host: TextHostState,
        place: TextPlace,
        questPlaces: Set<String>
    ): TextPlace {
        val world = TextWorld.placeByName[place.name] ?: return place.copy(
            hasQuest = place.hasQuest || (place.name in questPlaces && !place.locked)
        )
        val locked = place.locked || !TextWorld.canAccess(world, horizon(host))
        return place.copy(
            locked = locked,
            command = if (locked) "" else place.command,
            priceText = place.priceText.ifBlank { "物价档：" + priceTierLabel(world.priceTier) },
            factionName = place.factionName.ifBlank {
                if (world.dataReady) world.faction else ""
            },
            rumor = place.rumor.ifBlank {
                when {
                    locked -> "眼界未及，只闻其名"
                    !world.dataReady -> world.note
                    else -> ""
                }
            },
            hasQuest = place.hasQuest || (place.name in questPlaces && !locked)
        )
    }

    private fun placeDetail(place: WorldPlace): String = buildList {
        add(place.tier.label)
        if (place.statPopulation != null) add("人口约" + place.statPopulation)
        if (place.dataReady) add(place.faction)
        add("关键人物约" + place.keyNpcTarget)
    }.joinToString(" · ")

    private fun provincePlaces(host: TextHostState): List<TextPlace> {
        val generated = world(host).generated
        val visible = horizon(host).visibleProvinces
        return generated.provinces.take(visible).map { prov ->
            TextPlace(
                name = prov.name,
                detail = prov.geography + " · " + prov.climate + " · 特产" + prov.specialty,
                tier = 2,
                locked = false,
                rumor = "无主之地约" + prov.unclaimedPercent + "%",
                priceText = "统计人口约" + formatPopulation(prov.statPopulation),
                nationName = generated.countriesIn(prov.index)
                    .maxByOrNull { it.power }?.name ?: ""
            )
        }
    }

    private fun countryPlaces(host: TextHostState): List<TextPlace> {
        val generated = world(host).generated
        val visible = horizon(host).visibleCountries
        return generated.countries
            .sortedByDescending { it.power }
            .take(visible)
            .map { country ->
                TextPlace(
                    name = country.name,
                    detail = country.tier + " · " + country.regime +
                        " · 与修仙：" + country.sectRelation,
                    tier = 3,
                    locked = false,
                    rumor = "繁荣" + country.prosperity + " · 治安" + country.security,
                    nationName = country.name
                )
            }
    }

    private data class RouteInfo(
        val minutes: Int,
        val minRoadQuality: Int,
        val estimated: Boolean
    )

    /** 旅途边 Dijkstra：分钟/最差路况/是否含估算边，全部真边数据。 */
    private fun shortestRoutes(startId: String): Map<String, RouteInfo> {
        val best = mutableMapOf(startId to RouteInfo(0, 4, false))
        val queue = ArrayDeque<String>()
        queue.add(startId)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            val curInfo = best.getValue(cur)
            for (edge in TextWorld.neighbors(cur)) {
                val next = if (edge.fromId == cur) edge.toId else edge.fromId
                val candidate = RouteInfo(
                    minutes = curInfo.minutes + edge.walkMinutes,
                    minRoadQuality = minOf(curInfo.minRoadQuality, edge.roadQuality),
                    estimated = curInfo.estimated || edge.estimated
                )
                val existing = best[next]
                if (existing == null || candidate.minutes < existing.minutes) {
                    best[next] = candidate
                    queue.add(next)
                }
            }
        }
        return best
    }

    private fun roadLabel(quality: Int): String = when (quality) {
        1 -> "险"; 2 -> "差"; 3 -> "平"; else -> "官道"
    }

    private fun priceTierLabel(tier: Int): String = when (tier) {
        1 -> "廉"; 2 -> "平"; 3 -> "贵"; else -> "极贵"
    }

    private fun formatPopulation(pop: Long): String = when {
        pop >= 100_000_000L -> (pop / 100_000_000L).toString() + "亿余"
        pop >= 10_000L -> (pop / 10_000L).toString() + "万余"
        else -> pop.toString()
    }

    // ------------------------------------------------------------ P11/P22 纪事任务

    /**
     * 任务：宿主任务账本优先；为空但有当前目标时，以目标组一条主线
     * （目标地点真值才填 placeName，不假导）。
     */
    fun quests(host: TextHostState): List<TextQuest> {
        if (host.quests.isNotEmpty()) return host.quests
        if (host.objectiveText.isBlank()) return emptyList()
        return listOf(
            TextQuest(
                title = "当前目标",
                detail = host.objectiveText,
                nextStep = host.objectiveText,
                placeName = host.objectivePlaceName,
                kind = "主线"
            )
        )
    }

    /**
     * 天下纪事：宿主天下行 + 隐患征兆/爆发（潜伏不露）+ 到期回响 +
     * 统计层天下摘要（TextPopulation 真数字）。不拿事件模板标题冒充新闻。
     */
    fun worldJournal(host: TextHostState): List<String> {
        val lines = mutableListOf<String>()
        lines += host.worldJournal
        host.hazardLines.forEach { raw ->
            val parts = raw.split("|")
            if (parts.size >= 3 && parts[1] != "潜伏") {
                lines += "【隐患·" + parts[1] + "】" + parts[0] + "（" + parts[2] + "）"
            }
        }
        lines += host.echoLines
        lines += world(host).populationSummary
            .filterNot { it.contains("关键NPC") }
        val (detailedTarget, farTarget) = world(host).allocationTargets
        lines += "关键 NPC " + TextNpcGen.KEY_NPC_TOTAL + "（具名核心" +
            TextNpcGen.NAMED_CORE + " · 首批详细区" + detailedTarget +
            " · 百州分片" + farTarget + "）"
        val generated = world(host).generated
        lines += "百州" + generated.provinces.size + " · 百国" + generated.countries.size +
            " · 无主之地均值约" + (generated.unclaimedRatio * 100).toInt() + "%" +
            " · 眼界内可见州" + horizon(host).visibleProvinces +
            "、国" + horizon(host).visibleCountries
        return lines
    }

    // ------------------------------------------------------------ P12/P13 势力国势

    /**
     * 势力：只列具名势力（named=true）；占位宗门/门派/旁门只在注脚报计数，
     * 不冒充正式名。宿主势力按名合并覆盖（关系/成员/行动指令以宿主为准）。
     */
    fun factions(host: TextHostState): List<TextFaction> {
        val hostByName = host.factions.associateBy { it.name }
        val named = TextWorld.FACTIONS.filter { it.named }.map { faction ->
            hostByName[faction.name] ?: TextFaction(
                name = faction.name,
                kind = factionKindLabel(faction.kind),
                detail = faction.note
            )
        }
        val extra = host.factions.filter { hf ->
            TextWorld.FACTIONS.none { it.named && it.name == hf.name }
        }
        return named + extra
    }

    fun factionNoteText(): String {
        val unnamed = TextWorld.FACTIONS.count { !it.named }
        val namedCount = TextWorld.FACTIONS.count { it.named }
        return "开局具名势力" + namedCount + "个；另有宗门/门派/旁门占位" + unnamed +
            "个待设定补名（门派国家自发诞生更替，演化层生成后在此列出），不冒充正式名。"
    }

    private fun factionKindLabel(kind: TextWorld.FactionKind): String = when (kind) {
        TextWorld.FactionKind.SECT -> "宗门"
        TextWorld.FactionKind.SCHOOL -> "门派"
        TextWorld.FactionKind.SIDE_DOOR -> "旁门"
        TextWorld.FactionKind.RELIGION -> "宗教"
        TextWorld.FactionKind.CULT -> "邪教"
        TextWorld.FactionKind.IMPERIAL -> "皇权"
        TextWorld.FactionKind.JIANGHU -> "江湖"
        TextWorld.FactionKind.OTHER -> "势力"
    }

    /** 秘境入口：程序化接口真层数/门槛，未具名不编造名，入口指令宿主给。 */
    fun secretRealms(host: TextHostState): List<TextSecretRealm> {
        val realms = TextWorld.proceduralRealms(effectiveSeed(host), horizon(host))
        val secretTotalLayers = realms
            .filter { it.scale == TextWorld.RealmScale.SECRET_REALM }
            .sumOf { it.layers }
        return realms.mapIndexed { idx, realm ->
            val title = when (realm.scale) {
                TextWorld.RealmScale.SECRET_REALM ->
                    "未具名秘境 · " + realm.layers + "层"
                TextWorld.RealmScale.SMALL_WORLD -> "小千世界 · " + realm.layers + "层"
                TextWorld.RealmScale.GREAT_WORLD -> "大千世界 · " + realm.layers + "层"
                TextWorld.RealmScale.PLANET -> "其他星球"
            }
            TextSecretRealm(
                title = title,
                detail = "眼界门槛境界档" + realm.minRealmTier +
                    if (realm.scale == TextWorld.RealmScale.SECRET_REALM) {
                        " · 六座秘境共" + secretTotalLayers + "层"
                    } else "",
                entryCommand = host.secretRealmEntryCommands[realm.id] ?: ""
            )
        }
    }

    /**
     * 当前国势：宿主覆盖优先；否则取生成盘的玩家所在国——其国名
     * 已被引擎 dynastyName（宿主 countryName）覆盖（见
     * TextWorld.generateWorld 对齐规则），按稳定 id 认国不靠按名
     * 猜，朝代更替后也不落空。繁荣/治安/匪患/政宗关系/层级数取
     * 生成国真值，人口取所在州统计层，粮产赋税只在统计单位同名
     * 时合并（不同名不张冠李戴，留空不显示）。
     * 宿主未给国名返回 null，页面空状态明示。
     */
    fun nation(host: TextHostState): TextNation? {
        host.nation?.let { return it }
        if (host.countryName.isBlank()) return null
        val generated = world(host).generated
        val country = generated.playerCountry
            ?.takeIf { it.name == host.countryName }
            ?: generated.countries.firstOrNull { it.name == host.countryName }
            ?: return null
        return countryToNation(host, country, host.nationEvents)
    }

    /** 眼界内诸国（P13 列表）：按国力排序，数量由眼界决定。 */
    fun nations(host: TextHostState): List<TextNation> {
        val generated = world(host).generated
        return generated.countries
            .sortedByDescending { it.power }
            .take(horizon(host).visibleCountries)
            .map { countryToNation(host, it, emptyList()) }
    }

    private fun countryToNation(
        host: TextHostState,
        country: TextWorld.Country,
        events: List<String>
    ): TextNation {
        val generated = world(host).generated
        val province = generated.provinces.getOrNull(country.provinceIndex)
        val popUnit = world(host).population.units
            .firstOrNull { it.name == country.name }
        return TextNation(
            name = country.name,
            populationText = when {
                popUnit != null -> formatPopulation(popUnit.population) +
                    "（统计层）"
                province != null -> "所在" + province.name + "统计人口约" +
                    formatPopulation(province.statPopulation)
                else -> ""
            },
            grainTaxText = popUnit?.let {
                "年粮产" + formatPopulation(it.grainOutputShi) + "石 · 年赋税" +
                    formatPopulation(it.taxSilverLiang) + "两"
            } ?: "",
            prosperityText = country.prosperity.toString() + "（" + country.tier + "）",
            safetyText = country.security.toString(),
            banditText = country.banditry.toString(),
            cultivationRelationText = country.sectRelation,
            rulerText = country.regime + " · 府" + country.prefectures +
                " 县" + country.counties + " 镇" + country.towns +
                " 村" + country.villages,
            recentEvents = events
        )
    }

    // ------------------------------------------------------------ P14/P21 修炼惩罚

    /**
     * 修炼面板：宿主境界/层/进度/功法 + 业障档（自身账）；
     * 突破指令宿主未给时用已核实「突破」（引擎判定条件并反馈）。
     * 宿主未给修炼数据但有境界文案时，只组境界+业障，不编造层进度。
     */
    fun cultivation(host: TextHostState): TextCultivationInfo? {
        val self = selfLedger(host)
        val karmaText = self?.let {
            it.karma.toString() + "（" + TextLedger.karmaTier(it.karma) + "）"
        } ?: ""
        val info = host.cultivation
        if (info == null) {
            if (host.realmText.isBlank() && karmaText.isBlank()) return null
            return TextCultivationInfo(
                realmText = host.realmText,
                karmaText = karmaText
            )
        }
        return info.copy(
            realmText = info.realmText.ifBlank { host.realmText },
            karmaText = info.karmaText.ifBlank { karmaText },
            breakthroughCommand = info.breakthroughCommand.ifBlank { "突破" },
            breakthroughText = info.breakthroughText.ifBlank {
                "第" + info.layer + "/" + info.layerMax +
                    "层，圆满后尝试突破由引擎判定；业障到顶绝慧不可突破"
            }
        )
    }

    /**
     * 惩罚区：PenaltyZones 真判定（恶名≥80/通缉入大牢、伤势≥70养伤、
     * 业障≥80心魔），可叠加时首区为主、其余在 detail 明示；
     * 行动选项=区内允许的真指令。未触发返回 null 走空状态。
     */
    fun punishment(host: TextHostState): TextPunishmentInfo? {
        val self = selfLedger(host) ?: return null
        val zones = PenaltyZones.evaluate(self)
        if (zones.isEmpty()) return null
        val first = zones.first()
        val value = when (first.zone) {
            com.wanshi.game.text.PenaltyZone.PRISON -> self.notoriety
            com.wanshi.game.text.PenaltyZone.RECOVERY -> self.injury
            com.wanshi.game.text.PenaltyZone.INNER_DEMON -> self.karma
        }
        val detail = buildList {
            add(first.reason)
            add("脱离：" + first.exitCondition)
            if (zones.size > 1) {
                add("同时身处：" + zones.drop(1).joinToString("、") {
                    it.zone.label + "（" + it.reason + "）"
                })
            }
        }.joinToString("\n")
        val allowed = zones.flatMap { it.allowedCommands }.distinct()
        return TextPunishmentInfo(
            kind = first.zone.label,
            title = first.zone.label,
            detail = detail,
            remainingText = "量表 " + value + "/100",
            progress = (value / 100f).coerceIn(0f, 1f),
            options = allowed.map { cmd -> TextOption(cmd, "惩罚区内可做", cmd) }
        )
    }

    // ------------------------------------------------------------ P16/P17 商店商队

    /**
     * 店主行：宿主覆盖优先；否则具名核心中登记于当前地点的商贩
     * （真登记，不编造东家信誉/关系）。
     */
    fun shopKeeperText(host: TextHostState): String {
        if (host.shopKeeperText.isNotBlank()) return host.shopKeeperText
        val keeper = TextNpcGen.NAMED_19.firstOrNull {
            it.location == host.locationName && it.occupation.contains("商")
        } ?: return ""
        return "东家：" + keeper.name + "（" + keeper.occupation + "）· " + keeper.location
    }

    /**
     * 货架：价格/库存/涨跌只有引擎经济知道，宿主给真值；
     * 买卖指令只在宿主确认「买<物>」/「卖<物>」真接线时补。
     */
    fun shopItems(host: TextHostState): List<TextShopItem> = host.shopItems.map { item ->
        if (!host.shopTradeWired) item else item.copy(
            buyCommand = item.buyCommand.ifBlank { "买" + item.name },
            sellCommand = item.sellCommand.ifBlank { "卖" + item.name }
        )
    }

    /**
     * 商队路线：旅途边中 caravanRoute=true 的真边，当前地点出发优先；
     * 距离/路况/物价档差全真值。组队出发 batch6 已真接线
     * （CaravanParty）：当前地点为路线端点时组装层直接填真指令
     * 「商队组队出发<终点>」，宿主 caravanConfirmCommands 覆盖优先；
     * 不在端点则 confirmCommand 空、提案明示先到起点组队。
     * 自行前往走「去<地点>」与组队分开，不冒充商队结算。
     */
    fun caravanRoutes(host: TextHostState): List<TextCaravanRoute> {
        val currentId = TextWorld.placeByName[host.locationName]?.id
        return TextWorld.EDGES.filter { it.caravanRoute }
            .sortedWith(
                compareBy(
                    { edge -> edge.fromId != currentId && edge.toId != currentId },
                    { edge -> edge.walkMinutes }
                )
            )
            .map { edge ->
                // 当前地点为端点时以当前地点为起点展示
                val flip = currentId != null && edge.toId == currentId
                val from = TextWorld.placeById[if (flip) edge.toId else edge.fromId]
                val to = TextWorld.placeById[if (flip) edge.fromId else edge.toId]
                if (from == null || to == null) null else {
                    val key = from.name + "->" + to.name
                    val atEndpoint = host.locationName == from.name ||
                        host.locationName == to.name
                    val confirm = host.caravanConfirmCommands[key]
                        ?: host.caravanConfirmCommands[to.name + "->" + from.name]
                        ?: if (atEndpoint) "商队组队出发" + to.name else ""
                    val caravanDays = maxOf(1, (edge.walkMinutes + 599) / 600)
                    TextCaravanRoute(
                        fromName = from.name,
                        toName = to.name,
                        distanceText = "步行约" + edge.walkMinutes + "分钟" +
                            (if (edge.estimated) "（估算）" else "") +
                            "·商队约" + caravanDays + "天",
                        roadText = "路况：" + roadLabel(edge.roadQuality),
                        priceGapText = "物价档 " + priceTierLabel(from.priceTier) +
                            "→" + priceTierLabel(to.priceTier),
                        proposalText = when {
                            confirm.isBlank() ->
                                "组队须在路线端点出发：先到" + from.name + "或" +
                                    to.name + "招募队友再组队；也可自行前往探路"
                            host.caravanPartyText.isNotBlank() ->
                                host.caravanPartyText +
                                    "；确认即出发，途中劫匪/天气/货损真结算，抵达分账解散"
                            else ->
                                "先「招募商队队友<在场人名>」组队（好感/定金门槛），" +
                                    "再确认出发（默认投身家一半进货，可自由输入" +
                                    "「商队组队出发" + to.name + "投50两」指定）；" +
                                    "途中劫匪/天气/货损真结算，抵达分账解散"
                        },
                        confirmCommand = confirm,
                        travelCommand = if (to.name == host.locationName) "" else "去" + to.name
                    )
                }
            }
            .filterNotNull()
    }

    // ------------------------------------------------------------ P03/P19 世界生成/存档

    /**
     * 世界生成摘要：生成真跑后的真计数（百州/百国/无主比/统计人口/
     * 关键 NPC 分配/具名势力），进度为已完成态，不假动画。
     */
    fun worldGenInfo(host: TextHostState): TextWorldGenInfo {
        val generated = world(host).generated
        val population = world(host).population
        val (detailedTarget, farTarget) = world(host).allocationTargets
        return TextWorldGenInfo(
            seedText = effectiveSeed(host).toString(),
            stageText = "已生成",
            progress = 1f,
            summaryLines = listOf(
                "百州" + generated.provinces.size + " · 百国" + generated.countries.size +
                    " · 无主之地均值约" + (generated.unclaimedRatio * 100).toInt() + "%",
                "总人口统计层约" + formatPopulation(population.totalPopulation()) +
                    "（国家" + population.nations.size + " · 无主区" +
                    population.unownedRegions.size + "片）",
                "关键 NPC " + TextNpcGen.KEY_NPC_TOTAL + "（具名核心" +
                    TextNpcGen.NAMED_CORE + " · 首批详细区" + detailedTarget +
                    " · 百州分片" + farTarget + "）",
                "具名势力" + TextWorld.FACTIONS.count { it.named } +
                    " · 秘境六座共23层",
                if (host.locationName.isNotBlank()) {
                    "出生地：" + host.locationName +
                        if (host.countryName.isNotBlank()) "（" + host.countryName + "）" else ""
                } else "出生地待宿主填入"
            ),
            done = true
        )
    }

    /**
     * 存档槽：宿主槽位优先；为空但有存档时以当前人生真状态组一槽
     * （自动存档），读/删指令宿主未给则禁用明示，不冒充可读档。
     */
    fun saveSlots(host: TextHostState): List<TextSaveSlot> {
        if (host.saveSlots.isNotEmpty()) return host.saveSlots
        if (!host.hasSave) return emptyList()
        val detail = listOf(
            host.dateText,
            host.locationName,
            host.realmText
        ).filter { it.isNotBlank() }.joinToString(" · ")
        return listOf(
            TextSaveSlot(
                title = host.playerName.ifBlank { "当前人生" } + "（自动存档）",
                detail = detail
            )
        )
    }

    // ------------------------------------------------------------ 口径自检

    /** 事件模板口径（纪事/机会牌说明用，真计数不冒充）。 */
    fun eventTemplateSummary(): String =
        "事件模板核心" + TextEventRegistry.core.size + " + 扩展" +
            TextEventRegistry.extension.size + " = " + TextEventRegistry.all.size +
            "，百州大势框架" + TextEventRegistry.grandFramework.size + "单独计数"
}
