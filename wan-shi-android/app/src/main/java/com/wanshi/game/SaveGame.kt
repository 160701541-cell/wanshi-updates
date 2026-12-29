package com.wanshi.game

/**
 * Versioned save codec and migration (P0 save reliability).
 *
 * Pure Kotlin: no Android or org.json types, so the full round-trip,
 * legacy migration and corruption behaviour run in JVM unit tests.
 * MainActivity only moves strings between SharedPreferences and this codec.
 *
 * Schema history:
 * - v1 (legacy, implicit): scattered SharedPreferences fields; journal,
 *   inventory, market maps and people stored as JSON strings; family,
 *   childhood, NPC memories and fired events in their own codecs.
 *   No schemaVersion key was written.
 * - v2 (current): explicit [CURRENT_SCHEMA_VERSION]; collection fields use
 *   a length-prefixed "v2:" encoding that survives arbitrary special
 *   characters. Legacy JSON blocks are still read and migrated in place.
 *
 * Migration rules:
 * - Every field falls back independently; one corrupt block never resets
 *   the character, assets, journal, market or main-quest progress.
 * - Migration never grants items or rewards. An existing save without an
 *   inventory key restores an empty bag instead of re-issuing starting
 *   items, and re-running decode/encode is idempotent.
 * - A save from a newer schema still loads its known fields, and unknown
 *   keys are handed back in [Result.unknownFields] so the caller can
 *   preserve them on the next save instead of silently dropping them.
 */
object SaveCodec {
    const val CURRENT_SCHEMA_VERSION = 2
    const val LEGACY_SCHEMA_VERSION = 1

    data class Result(
        val state: GameState,
        /** Schema the data came from; 0 means a brand-new game. */
        val sourceVersion: Int,
        val unknownVersion: Boolean,
        val warnings: List<String>,
        val unknownFields: Map<String, String>
    )

    private val knownKeys = setOf(
        "schemaVersion", "saveInitialized", "name", "age", "background",
        "family", "childhood", "relationshipEvents", "relationships",
        "year", "month", "day", "hour", "minute", "location", "silver",
        "health", "stamina", "hunger", "literacy", "herbalism", "cultivation",
        "mainQuestStage", "mainQuestChoice", "journal", "inventory",
        "equippedWeapon", "equippedTool", "equippedClothing",
        "marketStock", "marketPrices", "specialtyMarketStock", "people",
        "npcDebts", "npcFavorDays", "dialogueContexts", "npcKnowledge",
        "questClues", "questNpcKnowledge", "questFailure", "investigationLog",
        "alertLevel", "alertLocation",
        "injuryLevel", "combatWins", "combatLosses", "lastCombatResult",
        "combatDays", "echoesApplied", "townSecurity", "factionStanding",
        "travelLog", "lastTravelMode",
        "skills", "skillGainDay", "skillGainToday",
        "siteStock", "siteStockDay", "playerIllness",
        "exploredTeleportIds", "lastTeleportGameMinute",
        "clockAnchorRealMs", "clockAnchorGameMinutes", "gameMode",
        "lifeNumber", "pastLifeSummary", "karmaMarks", "dead", "deathSummary",
        "realmBreakthroughs", "breakthroughAttempts", "lastBreakthroughDay",
        "sectInvitation", "masterId", "betrayedMasterId", "masterLessonDay",
        "masterTaskDay", "masterShelterDay", "sectId", "sectContribution",
        "sectTaskDay", "sectActivityDay",
        "examRank", "examYear", "examBanUntilYear",
        "taxDebt", "taxYear", "willHeir",
        "rootTested", "rootTestDay", "techniques", "activeTechnique",
        "techniqueLessonDay",
        "martialPower", "martialBreakthroughs", "martialAttempts",
        "bodyPower", "bodyBreakthroughs", "bodyAttempts",
        "martialSectId", "jianghuReputation", "martialSectTaskDay",
        "hazardFamine", "hazardCult", "hazardForest", "hazardWar",
        "hazardSectWar", "hazardCoup", "disasterMitigation",
        "lastDisasterDay", "warUntilDay",
        "diplomacyScores", "diplomacyStatus", "envoyDay",
        "loanSilver", "loanDay", "properties", "rentUntilDay",
        "rentCollectDay", "guildMember", "hireDay", "priceIndexHistory",
        "relationshipSettleDay", "marketShortagePermille",
        "cultivationPath", "karma", "karmicDebt", "lastFortuneDay",
        "beastHerds", "petBeast", "petBond", "beastHuntDay",
        "fiveSectId", "fiveSectContribution", "fiveSectTaskDay",
        "sideDoors", "sideDoorDay",
        "customFactions", "playerFactionId", "dynastyName",
        "dynastyFoundedYear", "nationalFortune",
        "territories", "territoryDay", "nationStates",
        "spouseName", "children", "childYear",
        "furnaceTier", "pillToxicity", "alchemyDay", "alchemyAttempts",
        "artifactTier", "artifactNurture", "nurtureDay",
        "secretRealms", "secretRealmDay",
        "formationPreset", "guardCount", "alertStance", "armyUnits",
        "grainStock", "ancientVillage", "warLog", "captiveUntilDay", "maimed",
        "inheritancePoints", "achievements", "talents",
        "adDrawCredits", "adRewardDay", "adRewardCount",
        "populationPool", "emergentNpcs", "populationDay",
        "notoriety", "reputation", "bountyOrders", "sideQuests", "bountyHunterDay", "blackMarketDay",
        "businessTier", "businessType", "businessReputation", "employees",
        "businessDay", "eventCooldowns",
        "courtRank", "merit", "fief", "courtDay", "fiefDay",
        "gender", "powerPath", "rebelCities", "policies", "policyDay",
        "sectRank", "immortalLaws", "researchLevels", "researchProgress",
        "researchDay", "mineStates", "plantStates", "bossStates",
        "worldCountries", "resourceDay", "medicalConditions", "disability",
        "medicalCareDay", "deathCauseStats", "npcTraits", "karmaLedger",
        "karmaSettleDay", "employeeLoyalty", "rebirthPath",
        "pastLifeMemories", "memoryAwakening", "soulRejection",
        "identityRegistered", "languageFamiliarity", "hostIdentity",
        "rebirthSettleDay", "knownRealms", "probeStrikes",
        "villageFund", "sectFund", "courtTreasury", "villagePost",
        "postSinceDay", "payArrears", "saveChecksum"
    )

    fun encode(state: GameState): Map<String, String> {
        Relationships.ensure(state)
        DialogueContexts.ensure(state)
        FactGate.ensure(state)
        QuestGraph.ensure(state)
        // 主体存档稳定（MASTER_PLAN §4）：纪事体积上限统一收口。
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
        val fields = linkedMapOf(
        "schemaVersion" to CURRENT_SCHEMA_VERSION.toString(),
        "saveInitialized" to "1",
        "name" to state.name,
        "age" to state.age.toString(),
        "background" to state.background,
        "family" to LifeBackgrounds.encodeFamily(state.family),
        "childhood" to LifeBackgrounds.encodeChildhood(state.childhood),
        "relationshipEvents" to RelationshipEvents.encode(state.relationshipEvents),
        "year" to state.year.toString(),
        "month" to state.month.toString(),
        "day" to state.day.toString(),
        "hour" to state.hour.toString(),
        "minute" to state.minute.toString(),
        "location" to state.location,
        "silver" to state.silver.toString(),
        "health" to state.health.toString(),
        "stamina" to state.stamina.toString(),
        "hunger" to state.hunger.toString(),
        "literacy" to state.literacy.toString(),
        "herbalism" to state.herbalism.toString(),
        "cultivation" to state.cultivation.toString(),
        "mainQuestStage" to state.mainQuestStage.toString(),
        "mainQuestChoice" to state.mainQuestChoice,
        "equippedWeapon" to state.equippedWeapon,
        "equippedTool" to state.equippedTool,
        "equippedClothing" to state.equippedClothing,
        "journal" to encodeFields(state.journal),
        "inventory" to encodeMap(state.inventory),
        "marketStock" to encodeMap(state.marketStock),
        "marketPrices" to encodeMap(state.marketPrices),
        "specialtyMarketStock" to encodeMap(state.specialtyMarketStock),
        "people" to encodeFields(state.people.flatMap { person ->
            listOf(
                person.id, person.mood.toString(), person.fatigue.toString(),
                person.affinity.toString(), person.location, person.lastMemory,
                NpcMemories.encode(person.memories), person.activity,
                person.wealth.toString(), person.goal
            )
        }),
        "relationships" to Relationships.encode(state.relationships),
        "npcDebts" to encodeMap(state.npcDebts),
        "npcFavorDays" to encodeFields(
            state.npcFavorDays.entries.sortedBy { it.key }
                .flatMap { listOf(it.key, it.value.toString()) }
        ),
        "dialogueContexts" to DialogueContexts.encode(state.dialogueContexts),
        "npcKnowledge" to FactGate.encode(state.npcKnowledge),
        "questClues" to QuestGraph.encodeClues(state.questClues),
        "questNpcKnowledge" to QuestGraph.encodeNpcKnowledge(state.questNpcKnowledge),
        "questFailure" to state.questFailure,
        )
        fields.putAll(linkedMapOf(
        "investigationLog" to Investigation.encodeLog(state.investigationLog),
        "alertLevel" to state.alertLevel.toString(),
        "alertLocation" to state.alertLocation,
        "injuryLevel" to state.injuryLevel.toString(),
        "combatWins" to state.combatWins.toString(),
        "combatLosses" to state.combatLosses.toString(),
        "lastCombatResult" to state.lastCombatResult,
        "combatDays" to Investigation.encodeLog(state.combatDays),
        "echoesApplied" to encodeFields(state.echoesApplied),
        "townSecurity" to state.townSecurity.toString(),
        "factionStanding" to encodeMap(state.factionStanding),
        "travelLog" to Investigation.encodeLog(state.travelLog),
        "lastTravelMode" to state.lastTravelMode,
        "skills" to encodeMap(state.skills),
        "skillGainDay" to Investigation.encodeLog(state.skillGainDay),
        "skillGainToday" to encodeMap(state.skillGainToday),
        "siteStock" to encodeMap(state.siteStock),
        "siteStockDay" to state.siteStockDay.toString(),
        "exploredTeleportIds" to encodeFields(state.exploredTeleportIds),
        "lastTeleportGameMinute" to state.lastTeleportGameMinute.toString(),
        "playerIllness" to state.playerIllness.toString(),
        "clockAnchorRealMs" to state.clockAnchorRealMs.toString(),
        "clockAnchorGameMinutes" to state.clockAnchorGameMinutes.toString(),
        "gameMode" to state.gameMode,
        "lifeNumber" to state.lifeNumber.toString(),
        "pastLifeSummary" to state.pastLifeSummary,
        "karmaMarks" to encodeFields(state.karmaMarks),
        "dead" to if (state.dead) "1" else "0",
        "deathSummary" to state.deathSummary,
        "realmBreakthroughs" to state.realmBreakthroughs.toString(),
        "breakthroughAttempts" to state.breakthroughAttempts.toString(),
        "lastBreakthroughDay" to state.lastBreakthroughDay.toString(),
        "sectInvitation" to if (state.sectInvitation) "1" else "0",
        "masterId" to state.masterId,
        "betrayedMasterId" to state.betrayedMasterId,
        "masterLessonDay" to state.masterLessonDay.toString(),
        "masterTaskDay" to state.masterTaskDay.toString(),
        "masterShelterDay" to state.masterShelterDay.toString(),
        "sectId" to state.sectId,
        "sectContribution" to state.sectContribution.toString(),
        "sectTaskDay" to state.sectTaskDay.toString(),
        "sectActivityDay" to state.sectActivityDay.toString(),
        ))
        fields.putAll(linkedMapOf(
        "examRank" to state.examRank.toString(),
        "examYear" to state.examYear.toString(),
        "examBanUntilYear" to state.examBanUntilYear.toString(),
        "taxDebt" to state.taxDebt.toString(),
        "taxYear" to state.taxYear.toString(),
        "willHeir" to state.willHeir,
        "rootTested" to if (state.rootTested) "1" else "0",
        "rootTestDay" to state.rootTestDay.toString(),
        "techniques" to encodeFields(state.techniques),
        "activeTechnique" to state.activeTechnique,
        "techniqueLessonDay" to state.techniqueLessonDay.toString(),
        "martialPower" to state.martialPower.toString(),
        "martialBreakthroughs" to state.martialBreakthroughs.toString(),
        "martialAttempts" to state.martialAttempts.toString(),
        "bodyPower" to state.bodyPower.toString(),
        "bodyBreakthroughs" to state.bodyBreakthroughs.toString(),
        "bodyAttempts" to state.bodyAttempts.toString(),
        "martialSectId" to state.martialSectId,
        "jianghuReputation" to state.jianghuReputation.toString(),
        "martialSectTaskDay" to state.martialSectTaskDay.toString(),
        "hazardFamine" to state.hazardFamine.toString(),
        "hazardCult" to state.hazardCult.toString(),
        "hazardForest" to state.hazardForest.toString(),
        "hazardWar" to state.hazardWar.toString(),
        "hazardSectWar" to state.hazardSectWar.toString(),
        "hazardCoup" to state.hazardCoup.toString(),
        "disasterMitigation" to state.disasterMitigation.toString(),
        "lastDisasterDay" to state.lastDisasterDay.toString(),
        "warUntilDay" to state.warUntilDay.toString(),
        "diplomacyScores" to encodeMap(state.diplomacyScores),
        "diplomacyStatus" to encodeStringMap(state.diplomacyStatus),
        "envoyDay" to state.envoyDay.toString(),
        "loanSilver" to state.loanSilver.toString(),
        "loanDay" to state.loanDay.toString(),
        "properties" to encodeFields(state.properties),
        "rentUntilDay" to state.rentUntilDay.toString(),
        "rentCollectDay" to state.rentCollectDay.toString(),
        "guildMember" to if (state.guildMember) "1" else "0",
        "hireDay" to state.hireDay.toString(),
        "priceIndexHistory" to encodeFields(
            state.priceIndexHistory.map { it.toString() }),
        // D24/E29 新字段：旧存档缺失时解码回退默认，不崩不丢旧进度。
        "relationshipSettleDay" to state.relationshipSettleDay.toString(),
        "marketShortagePermille" to encodeMap(state.marketShortagePermille),
        ))
        fields.putAll(linkedMapOf(
        "cultivationPath" to state.cultivationPath,
        "karma" to state.karma.toString(),
        "karmicDebt" to state.karmicDebt.toString(),
        "villageFund" to state.villageFund.toString(),
        "sectFund" to state.sectFund.toString(),
        "courtTreasury" to state.courtTreasury.toString(),
        "villagePost" to state.villagePost,
        "postSinceDay" to state.postSinceDay.toString(),
        "payArrears" to encodeMap(state.payArrears),
        "lastFortuneDay" to state.lastFortuneDay.toString(),
        "beastHerds" to encodeMap(state.beastHerds),
        "petBeast" to state.petBeast,
        "petBond" to state.petBond.toString(),
        "beastHuntDay" to state.beastHuntDay.toString(),
        "fiveSectId" to state.fiveSectId,
        "fiveSectContribution" to state.fiveSectContribution.toString(),
        "fiveSectTaskDay" to state.fiveSectTaskDay.toString(),
        "sideDoors" to encodeMap(state.sideDoors),
        "sideDoorDay" to state.sideDoorDay.toString(),
        "customFactions" to encodeFields(state.customFactions),
        "playerFactionId" to state.playerFactionId,
        "dynastyName" to state.dynastyName,
        "dynastyFoundedYear" to state.dynastyFoundedYear.toString(),
        "nationalFortune" to state.nationalFortune.toString(),
        "territories" to encodeFields(state.territories),
        "territoryDay" to state.territoryDay.toString(),
        "nationStates" to encodeFields(state.nationStates),
        "spouseName" to state.spouseName,
        "children" to encodeFields(state.children),
        "childYear" to state.childYear.toString(),
        "furnaceTier" to state.furnaceTier.toString(),
        "pillToxicity" to state.pillToxicity.toString(),
        "alchemyDay" to state.alchemyDay.toString(),
        "alchemyAttempts" to state.alchemyAttempts.toString(),
        "artifactTier" to state.artifactTier.toString(),
        "artifactNurture" to state.artifactNurture.toString(),
        "nurtureDay" to state.nurtureDay.toString(),
        "secretRealms" to encodeFields(state.secretRealms),
        "secretRealmDay" to state.secretRealmDay.toString(),
        "formationPreset" to state.formationPreset,
        "guardCount" to state.guardCount.toString(),
        "alertStance" to state.alertStance.toString(),
        "armyUnits" to encodeFields(state.armyUnits),
        "grainStock" to state.grainStock.toString(),
        "ancientVillage" to state.ancientVillage,
        "warLog" to encodeFields(state.warLog),
        ))
        fields.putAll(linkedMapOf(
        "captiveUntilDay" to state.captiveUntilDay.toString(),
        "maimed" to state.maimed.toString(),
        "inheritancePoints" to state.inheritancePoints.toString(),
        "achievements" to encodeFields(state.achievements),
        "talents" to encodeFields(state.talents),
        "adDrawCredits" to state.adDrawCredits.toString(),
        "adRewardDay" to state.adRewardDay.toString(),
        "adRewardCount" to state.adRewardCount.toString(),
        "populationPool" to encodeMap(state.populationPool),
        "emergentNpcs" to encodeFields(state.emergentNpcs),
        "populationDay" to state.populationDay.toString(),
        "notoriety" to state.notoriety.toString(),
        "reputation" to state.reputation.toString(),
        "bountyOrders" to encodeFields(state.bountyOrders),
        "sideQuests" to encodeFields(state.sideQuests),
        "bountyHunterDay" to state.bountyHunterDay.toString(),
        "blackMarketDay" to state.blackMarketDay.toString(),
        "businessTier" to state.businessTier.toString(),
        "businessType" to state.businessType,
        "businessReputation" to state.businessReputation.toString(),
        "employees" to state.employees.toString(),
        "businessDay" to state.businessDay.toString(),
        "courtRank" to state.courtRank.toString(),
        "merit" to state.merit.toString(),
        "fief" to state.fief,
        "courtDay" to state.courtDay.toString(),
        "fiefDay" to state.fiefDay.toString(),
        "gender" to state.gender,
        "powerPath" to state.powerPath,
        "rebelCities" to state.rebelCities.toString(),
        "policies" to encodeFields(state.policies),
        "policyDay" to state.policyDay.toString(),
        "sectRank" to state.sectRank.toString(),
        "immortalLaws" to encodeFields(state.immortalLaws),
        "researchLevels" to encodeMap(state.researchLevels),
        "researchProgress" to encodeMap(state.researchProgress),
        "researchDay" to state.researchDay.toString(),
        "mineStates" to encodeFields(state.mineStates),
        "plantStates" to encodeFields(state.plantStates),
        "bossStates" to encodeFields(state.bossStates),
        ))
        fields.putAll(linkedMapOf(
        "worldCountries" to encodeFields(state.worldCountries),
        "resourceDay" to state.resourceDay.toString(),
        "medicalConditions" to encodeFields(state.medicalConditions),
        "disability" to state.disability.toString(),
        "medicalCareDay" to state.medicalCareDay.toString(),
        "deathCauseStats" to encodeMap(state.deathCauseStats),
        "npcTraits" to encodeFields(
            state.npcTraits.entries.sortedBy { it.key }
                .flatMap { listOf(it.key, it.value) }),
        "karmaLedger" to encodeFields(state.karmaLedger),
        "karmaSettleDay" to state.karmaSettleDay.toString(),
        "employeeLoyalty" to state.employeeLoyalty.toString(),
        "rebirthPath" to state.rebirthPath,
        "pastLifeMemories" to encodeFields(state.pastLifeMemories),
        "memoryAwakening" to state.memoryAwakening.toString(),
        "soulRejection" to state.soulRejection.toString(),
        "identityRegistered" to if (state.identityRegistered) "1" else "0",
        "languageFamiliarity" to state.languageFamiliarity.toString(),
        "hostIdentity" to state.hostIdentity,
        "rebirthSettleDay" to state.rebirthSettleDay.toString(),
        "knownRealms" to encodeFields(
            state.knownRealms.entries.sortedBy { it.key }
                .flatMap { listOf(it.key, it.value) }),
        "probeStrikes" to encodeFields(
            state.probeStrikes.entries.sortedBy { it.key }
                .flatMap { listOf(it.key, it.value) }),
        "eventCooldowns" to encodeFields(
            state.eventCooldowns.entries.sortedBy { it.key }
                .flatMap { listOf(it.key, it.value.toString()) })
        ))
        fields["saveChecksum"] = checksum(fields)
        return fields
    }

    /** 存档校验和：覆盖全部字段，损坏/篡改可检出（旧档无此字段不误报）。 */
    fun checksum(fields: Map<String, String>): String {
        var h = 2166136261L
        for ((k, v) in fields.toSortedMap()) {
            if (k == "saveChecksum") continue
            for (c in k + "=" + v + ";") { h = h xor c.code.toLong(); h *= 16777619L }
        }
        return (h and 0x7fffffffffffffffL).toString(16)
    }

    /**
     * 校验存档 checksum（SaveGuard 快速路径）：
     * 无 checksum（旧档）返回 null 交调用方走核心键/decode 判据；
     * 有则只对 knownKeys 范围复算（外来键 loop/hud 前缀不污染），
     * 相符 true、不符 false。
     */
    fun verifyChecksum(save: Map<String, String?>): Boolean? {
        val present = save.filterValues { it != null }.mapValues { it.value!! }
        val savedChecksum = present["saveChecksum"] ?: return null
        val scoped = present.filterKeys { it in knownKeys }
        return savedChecksum == checksum(scoped)
    }

    // VerifyError 修复: decode 原为 ~700 行单方法含局部函数, ART verifier 拒绝
    // SaveCodec 类 (invocation expected 1 argument registers)。助手提为 object 方法,
    // 主体拆 lambda 段 (独立类), 单方法寄存器降到安全区。encode 同理分块。
    private fun intField(
        present: Map<String, String>, warnings: MutableList<String>,
        key: String, default: Int, range: IntRange? = null
    ): Int {
        val text = present[key] ?: return default
        val value = text.toIntOrNull()
        if (value == null) {
            warnings.add("$key unreadable; using default $default")
            return default
        }
        val clamped = if (range == null) value else value.coerceIn(range)
        if (clamped != value) warnings.add("$key clamped from $value to $clamped")
        return clamped
    }

    private fun stringField(present: Map<String, String>, key: String, default: String): String {
        val text = present[key]
        return if (text.isNullOrBlank()) default else text
    }

    private fun restoreMarket(
        present: Map<String, String>, warnings: MutableList<String>, sourceVersion: Int,
        key: String, target: MutableMap<String, Int>
    ) {
        if (!present.containsKey(key)) return
        val decoded = decodeIntMap(present[key])
        if (decoded == null) {
            warnings.add("$key unreadable; keeping default market state")
            return
        }
        if (sourceVersion >= CURRENT_SCHEMA_VERSION) target.clear()
        target.putAll(decoded)
    }

    private fun restoreEquipped(
        present: Map<String, String>, state: GameState, key: String, slot: String
    ): String {
        val name = present[key] ?: ""
        val spec = ItemUse.specFor(name)
        return if (spec != null && spec.slot == slot &&
            (state.inventory[name] ?: 0) > 0) name else ""
    }

    private fun hazard(present: Map<String, String>, key: String): Int =
        (present[key]?.toIntOrNull() ?: 0).coerceIn(0, 100)

    fun decode(raw: Map<String, String?>): Result {
        val warnings = mutableListOf<String>()
        val present = raw.filterValues { it != null }.mapValues { it.value!! }
        val hasSave = present.keys.any { it in knownKeys && it != "schemaVersion" }
        val declaredVersion = present["schemaVersion"]?.toIntOrNull()
        if (present.containsKey("schemaVersion") && declaredVersion == null) {
            warnings.add("schemaVersion unreadable; treating save as legacy")
        }
        val sourceVersion = declaredVersion ?: if (hasSave) LEGACY_SCHEMA_VERSION else 0
        val unknownVersion = sourceVersion > CURRENT_SCHEMA_VERSION || sourceVersion < 0
        if (unknownVersion) {
            warnings.add("unknown schema version $sourceVersion; loading known fields only")
        }
        val unknownFields = present.filterKeys { it !in knownKeys }
        // 校验集收窄到编解码字段：同 prefs 的 loop*/hud* 等非编解码键
        // 不得污染校验和，否则每次启动必 mismatch、损坏回退永不触发。
        val scoped = present.filterKeys { it in knownKeys }
        val savedChecksum = present["saveChecksum"]
        if (sourceVersion == CURRENT_SCHEMA_VERSION && savedChecksum == null) {
            warnings.add("save checksum missing; save may be corrupted")
        } else if (savedChecksum != null && savedChecksum != checksum(scoped)) {
            warnings.add("save checksum mismatch; save may be corrupted")
        }

        val state = GameState(
            name = stringField(present, "name", "沈知远"),
            age = intField(present, warnings, "age", 16, 0..150),
            background = stringField(present, "background", "柳溪镇普通人家"),
            year = intField(present, warnings, "year", 1286),
            month = intField(present, warnings, "month", 1, 1..12),
            day = intField(present, warnings, "day", 1, 1..31),
            hour = intField(present, warnings, "hour", 7, 0..23),
            minute = intField(present, warnings, "minute", 0, 0..59),
            location = stringField(present, "location", "柳溪镇"),
            silver = intField(present, warnings, "silver", 30),
            health = intField(present, warnings, "health", 90, 0..100),
            stamina = intField(present, warnings, "stamina", 85, 0..100),
            hunger = intField(present, warnings, "hunger", 15, 0..100),
            literacy = intField(present, warnings, "literacy", 10, 0..100000),
            herbalism = intField(present, warnings, "herbalism", 0, 0..100000),
            cultivation = intField(present, warnings, "cultivation", 0, 0..100000),
            mainQuestStage = intField(present, warnings, "mainQuestStage", 1, 1..100000),
            mainQuestChoice = present["mainQuestChoice"] ?: ""
        )

        val decodePart1: () -> Unit = {
        // Family/childhood: old saves lack the keys and keep the household
        // derived from origin + name; corrupt data decodes empty, same path.
        val savedFamily = LifeBackgrounds.decodeFamily(present["family"])
        if (savedFamily.isNotEmpty()) {
            state.family.clear()
            state.family.addAll(savedFamily)
        }
        val savedChildhood = LifeBackgrounds.decodeChildhood(present["childhood"])
        if (savedChildhood.isNotEmpty()) {
            state.childhood.clear()
            state.childhood.addAll(savedChildhood)
        }
        LifeBackgrounds.ensure(state)

        state.relationshipEvents.clear()
        state.relationshipEvents.addAll(RelationshipEvents.decode(present["relationshipEvents"]))

        // Journal: exact restore when present (even when empty); an existing
        // save without the key must not regain the new-game intro entry.
        if (present.containsKey("journal")) {
            val journal = decodeStringList(present["journal"])
            if (journal == null) warnings.add("journal unreadable; keeping default journal")
            else {
                state.journal.clear()
                state.journal.addAll(journal)
            }
        } else if (hasSave) {
            state.journal.clear()
        }

        // Inventory: exact restore when present so an emptied bag stays
        // empty; an existing save without the key gets no starting items
        // re-issued by migration.
        if (present.containsKey("inventory")) {
            val inventory = decodeIntMap(present["inventory"])
            if (inventory == null) warnings.add("inventory unreadable; keeping default inventory")
            else {
                state.inventory.clear()
                state.inventory.putAll(inventory)
            }
        } else if (hasSave) {
            state.inventory.clear()
        }

        // Market maps: legacy saves merge over catalogue defaults (items
        // added later still appear); v2 saves restore exactly.
        state.equippedWeapon = restoreEquipped(present, state, "equippedWeapon", "weapon")
        state.equippedTool = restoreEquipped(present, state, "equippedTool", "tool")
        state.equippedClothing = restoreEquipped(present, state, "equippedClothing", "clothing")

        restoreMarket(present, warnings, sourceVersion, "marketStock", state.marketStock)
        restoreMarket(present, warnings, sourceVersion, "marketPrices", state.marketPrices)
        restoreMarket(present, warnings, sourceVersion, "specialtyMarketStock", state.specialtyMarketStock)

        if (present.containsKey("people")) {
            val people = decodePeople(present["people"])
            if (people == null) warnings.add("people unreadable; keeping default people")
            else {
                for (saved in people) {
                    val person = state.people.firstOrNull { it.id == saved.id } ?: continue
                    person.mood = saved.mood
                    person.fatigue = saved.fatigue
                    person.affinity = saved.affinity
                    person.location = saved.location
                    person.lastMemory = saved.lastMemory
                    person.memories.clear()
                    person.memories.addAll(NpcMemories.restore(saved.memoriesEncoded, saved.lastMemory))
                    person.activity = saved.activity
                    person.wealth = saved.wealth
                    person.goal = saved.goal
                }
            }
        }

        // P1.1 relationships: absent in old saves -> derive from legacy
        // affinity without losing progress; corrupt data falls back the
        // same way instead of wiping relationships.
        val savedRelationships = Relationships.decode(present["relationships"])
        if (present.containsKey("relationships") && savedRelationships.isEmpty() &&
            present["relationships"]?.let { it.isNotBlank() && it != "v1" } == true
        ) {
            warnings.add("relationships unreadable; deriving from legacy affinity")
        }
        state.relationships.clear()
        state.relationships.putAll(savedRelationships)
        Relationships.ensure(state)
        // ensure() already synced closeness to the legacy affinity mirror
        // when they differed; re-apply mirrors so thresholds/UI agree.
        state.people.forEach { person ->
            state.relationships[person.id]?.let { person.affinity = it.closeness }
        }
        state.family.forEach { member ->
            state.relationships[Relationships.familyId(member)]?.let {
                member.affinity = it.closeness.coerceIn(0, 100)
            }
        }

        }
        decodePart1()
        val decodePart2: () -> Unit = {
        // P1.4 credit debts and daily favor gates: absent in old saves
        // (no debt, no favor used); corrupt blocks fall back to empty
        // without touching the rest of the save.
        if (present.containsKey("npcDebts")) {
            val debts = decodeIntMap(present["npcDebts"])
            if (debts == null) warnings.add("npcDebts unreadable; clearing credit debts")
            else {
                state.npcDebts.clear()
                debts.filterValues { it > 0 }.forEach { (id, amount) ->
                    state.npcDebts[id] = amount.coerceAtMost(100000)
                }
            }
        }
        if (present.containsKey("npcFavorDays")) {
            val fields = decodeFields(present["npcFavorDays"] ?: "")
            if (fields == null || fields.size % 2 != 0) {
                warnings.add("npcFavorDays unreadable; clearing favor gates")
            } else {
                state.npcFavorDays.clear()
                var i = 0
                while (i < fields.size) {
                    val day = fields[i + 1].toLongOrNull()
                    if (fields[i].isNotBlank() && day != null) {
                        state.npcFavorDays[fields[i]] = day
                    }
                    i += 2
                }
            }
        }

        // P2.1 dialogue contexts: absent in old saves -> derived from
        // long-term memories per NPC; corrupt data falls back the same
        // way instead of wiping conversation state.
        val savedContexts = DialogueContexts.decode(present["dialogueContexts"])
        if (present.containsKey("dialogueContexts") && savedContexts.isEmpty() &&
            present["dialogueContexts"]?.let { it.isNotBlank() && it != "v1" && it != "v2" } == true
        ) {
            warnings.add("dialogueContexts unreadable; deriving from NPC memories")
        }
        state.dialogueContexts.clear()
        state.dialogueContexts.putAll(savedContexts)
        DialogueContexts.ensure(state)

        // P2.3 NPC knowledge/rumours: absent in old saves -> seeded from
        // occupation and P2.1 known facts; corrupt data falls back the
        // same way instead of making NPCs omniscient or amnesiac.
        val savedKnowledge = FactGate.decode(present["npcKnowledge"])
        if (present.containsKey("npcKnowledge") && savedKnowledge.isEmpty() &&
            present["npcKnowledge"]?.let { it.isNotBlank() && it != "v1" } == true
        ) {
            warnings.add("npcKnowledge unreadable; deriving from occupation")
        }
        state.npcKnowledge.clear()
        state.npcKnowledge.putAll(savedKnowledge)
        FactGate.ensure(state)

        // P3.2 quest graph: absent in old saves -> clues and NPC
        // knowledge derived from the stage already reached, so main
        // quest progress is never lost; corrupt blocks fall back the
        // same way.
        val savedClues = QuestGraph.decodeClues(present["questClues"])
        if (present.containsKey("questClues") && savedClues.isEmpty() &&
            present["questClues"]?.let { it.isNotBlank() && it != "v1" } == true
        ) {
            warnings.add("questClues unreadable; deriving from quest stage")
        }
        state.questClues.clear()
        state.questClues.addAll(savedClues)
        val savedQuestKnowledge = QuestGraph.decodeNpcKnowledge(
            present["questNpcKnowledge"]
        )
        if (present.containsKey("questNpcKnowledge") &&
            savedQuestKnowledge.isEmpty() &&
            present["questNpcKnowledge"]?.let { it.isNotBlank() && it != "v1" } == true
        ) {
            warnings.add("questNpcKnowledge unreadable; deriving from quest stage")
        }
        state.questNpcKnowledge.clear()
        state.questNpcKnowledge.putAll(savedQuestKnowledge)
        state.questFailure = present["questFailure"] ?: ""
        QuestGraph.ensure(state)

        // P3.3 investigation cooldown log: absent in old saves -> empty
        // (no cooldown owed); corrupt data likewise resets only the
        // cooldown, never clues or quest progress.
        val savedInvestigationLog = Investigation.decodeLog(present["investigationLog"])
        if (present.containsKey("investigationLog") && savedInvestigationLog.isEmpty() &&
            present["investigationLog"]?.let { it.isNotBlank() && it != "v1" } == true
        ) {
            warnings.add("investigationLog unreadable; resetting investigation cooldown")
        }
        state.investigationLog.clear()
        state.investigationLog.putAll(savedInvestigationLog)

        // P3.4 stealth alert: absent in old saves -> no alert owed;
        // corrupt values clamp to a safe range instead of locking the
        // player out of stealth forever.
        state.alertLevel = (present["alertLevel"]?.toIntOrNull() ?: 0).coerceIn(0, 100)
        state.alertLocation = if (state.alertLevel > 0) present["alertLocation"] ?: "" else ""

        // P3.5 combat state: absent in old saves -> uninjured, no record.
        state.injuryLevel = (present["injuryLevel"]?.toIntOrNull() ?: 0).coerceIn(0, 3)
        state.combatWins = (present["combatWins"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.combatLosses = (present["combatLosses"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.lastCombatResult = present["lastCombatResult"] ?: ""
        state.combatDays.clear()
        state.combatDays.putAll(Investigation.decodeLog(present["combatDays"]))

        // P3.6 echoes: absent in old saves -> derive pending echoes
        // from recorded choices once, below.
        state.echoesApplied.clear()
        decodeStringList(present["echoesApplied"])?.let {
            state.echoesApplied.addAll(it)
        }
        state.townSecurity =
            (present["townSecurity"]?.toIntOrNull() ?: 50).coerceIn(0, 100)
        state.factionStanding.clear()
        decodeIntMap(present["factionStanding"])?.let {
            state.factionStanding.putAll(it)
        }
        }
        decodePart2()
        val decodePart3: () -> Unit = {
        // P4.2 travel state: absent in old saves -> no cooldown owed.
        state.travelLog.clear()
        state.travelLog.putAll(Investigation.decodeLog(present["travelLog"]))
        state.lastTravelMode = present["lastTravelMode"] ?: ""
        // P4.3 proficiency: absent in old saves -> derive from the
        // attributes and origin actually restored above (the GameState
        // constructor seeded from defaults, so clear before deriving);
        // corrupt blocks fall back the same way, never to mastery.
        val savedSkills = decodeIntMap(present["skills"])
        if (present.containsKey("skills") && savedSkills == null) {
            warnings.add("skills unreadable; deriving from attributes and origin")
        }
        state.skills.clear()
        if (savedSkills != null) state.skills.putAll(savedSkills)
        Skills.ensure(state)
        state.skillGainDay.clear()
        state.skillGainDay.putAll(Investigation.decodeLog(present["skillGainDay"]))
        state.skillGainToday.clear()
        decodeIntMap(present["skillGainToday"])?.let {
            state.skillGainToday.putAll(it.filterValues { gain -> gain > 0 })
        }
        // P4.5 site capacity: absent in old saves -> full stock,
        // recovery settles from today; corrupt values clamped.
        state.siteStock.clear()
        decodeIntMap(present["siteStock"])?.let { saved ->
            state.siteStock.putAll(saved.mapValues { (key, value) ->
                value.coerceIn(0, SiteCapacity.maxOf(key.substringBefore("@")))
            })
        }
        state.siteStockDay = present["siteStockDay"]?.toLongOrNull() ?: -1
        decodeStringList(present["exploredTeleportIds"])?.let {
            state.exploredTeleportIds.addAll(it)
        }
        state.lastTeleportGameMinute =
            present["lastTeleportGameMinute"]?.toLongOrNull() ?: -1
        state.playerIllness =
            (present["playerIllness"]?.toIntOrNull() ?: 0).coerceIn(0, 2)
        // P5.1 world-clock anchor: absent in old saves -> unanchored,
        // WorldClock.ensureAnchor migrates from the restored date.
        state.clockAnchorRealMs =
            (present["clockAnchorRealMs"]?.toLongOrNull() ?: 0L).coerceAtLeast(0L)
        state.clockAnchorGameMinutes =
            present["clockAnchorGameMinutes"]?.toLongOrNull() ?: -1L
        // P5.1 play mode: old saves default to single-player.
        state.gameMode =
            if (present["gameMode"] == "online") "online" else "single"
        // P5.2 reincarnation: old saves are the first life.
        state.lifeNumber =
            (present["lifeNumber"]?.toIntOrNull() ?: 1).coerceIn(1, 100000)
        state.pastLifeSummary = present["pastLifeSummary"] ?: ""
        state.karmaMarks.clear()
        decodeStringList(present["karmaMarks"])?.let { state.karmaMarks.addAll(it) }
        state.dead = present["dead"] == "1"
        state.deathSummary = present["deathSummary"] ?: ""
        // P4.7 cultivation realm: old saves derive the realm from
        // accumulated cultivation so progress is never rolled back.
        state.realmBreakthroughs = present["realmBreakthroughs"]?.toIntOrNull()
            ?.coerceIn(0, Lifespan.REALMS.lastIndex)
            ?: Cultivation.derivedRealmIndex(state.cultivation)
        state.breakthroughAttempts =
            (present["breakthroughAttempts"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.lastBreakthroughDay =
            present["lastBreakthroughDay"]?.toLongOrNull() ?: -1L
        state.sectInvitation = present["sectInvitation"] == "1"
        // P4.8 mentorship & sect: old saves have no master/sect.
        state.masterId = present["masterId"]?.takeIf { id ->
            Sect.MASTERS.any { it.npcId == id }
        } ?: ""
        state.betrayedMasterId = present["betrayedMasterId"] ?: ""
        state.masterLessonDay = present["masterLessonDay"]?.toLongOrNull() ?: -1L
        state.masterTaskDay = present["masterTaskDay"]?.toLongOrNull() ?: -1L
        state.masterShelterDay = present["masterShelterDay"]?.toLongOrNull() ?: -1L
        state.sectId = present["sectId"]?.takeIf { id ->
            Sect.SECTS.any { it.id == id }
        } ?: ""
        state.sectContribution =
            (present["sectContribution"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.sectTaskDay = present["sectTaskDay"]?.toLongOrNull() ?: -1L
        state.sectActivityDay = present["sectActivityDay"]?.toLongOrNull() ?: -1L
        // P4.10 civics: old saves have no rank, no tax debt, no will.
        state.examRank = (present["examRank"]?.toIntOrNull() ?: 0).coerceIn(0, 3)
        state.examYear = present["examYear"]?.toIntOrNull() ?: -1
        state.examBanUntilYear = present["examBanUntilYear"]?.toIntOrNull() ?: -1
        state.taxDebt = (present["taxDebt"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.taxYear = present["taxYear"]?.toIntOrNull() ?: -1
        state.willHeir = present["willHeir"] ?: ""
        // P4.12 root test & techniques: old saves untested, none owned;
        // unknown technique ids are dropped, active must be owned.
        state.rootTested = present["rootTested"] == "1"
        state.rootTestDay = present["rootTestDay"]?.toLongOrNull() ?: -1L
        state.techniques.clear()
        decodeStringList(present["techniques"])?.let { ids ->
            state.techniques.addAll(ids.filter { Techniques.defOf(it) != null })
        }
        state.activeTechnique = present["activeTechnique"]
            ?.takeIf { it in state.techniques } ?: ""
        state.techniqueLessonDay =
            present["techniqueLessonDay"]?.toLongOrNull() ?: -1L
        // P4.13 martial/body tracks: old saves start untrained.
        state.martialPower =
            (present["martialPower"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.martialBreakthroughs = (present["martialBreakthroughs"]
            ?.toIntOrNull() ?: 0).coerceIn(0, Martial.MARTIAL_REALMS.lastIndex)
        state.martialAttempts =
            (present["martialAttempts"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.bodyPower =
            (present["bodyPower"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.bodyBreakthroughs = (present["bodyBreakthroughs"]
            ?.toIntOrNull() ?: 0).coerceIn(0, Martial.BODY_STAGES.lastIndex)
        state.bodyAttempts =
            (present["bodyAttempts"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        // P4.14 jianghu: old saves no sect, no hazards.
        state.martialSectId = present["martialSectId"]?.takeIf { id ->
            Jianghu.SECTS.any { it.id == id && it.id != "xuelian" }
        } ?: ""
        state.jianghuReputation =
            (present["jianghuReputation"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.martialSectTaskDay =
            present["martialSectTaskDay"]?.toLongOrNull() ?: -1L
        state.hazardFamine = hazard(present, "hazardFamine")
        state.hazardCult = hazard(present, "hazardCult")
        state.hazardForest = hazard(present, "hazardForest")
        state.hazardWar = hazard(present, "hazardWar")
        state.hazardSectWar = hazard(present, "hazardSectWar")
        state.hazardCoup = hazard(present, "hazardCoup")
        state.disasterMitigation =
            (present["disasterMitigation"]?.toIntOrNull() ?: 0).coerceIn(0, 80)
        state.lastDisasterDay = present["lastDisasterDay"]?.toLongOrNull() ?: -1L
        state.warUntilDay = present["warUntilDay"]?.toLongOrNull() ?: -1L
        // P4.15 diplomacy: old saves derive matrix from baselines.
        state.diplomacyScores.clear()
        decodeIntMap(present["diplomacyScores"])?.let {
            state.diplomacyScores.putAll(it)
        }
        state.diplomacyStatus.clear()
        decodeStringMap(present["diplomacyStatus"])?.let {
            state.diplomacyStatus.putAll(it)
        }
        state.envoyDay = present["envoyDay"]?.toLongOrNull() ?: -1L
        Diplomacy.ensure(state)
        // P4.16 economy: old saves no loan/property/guild.
        state.loanSilver =
            (present["loanSilver"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.loanDay = present["loanDay"]?.toLongOrNull() ?: -1L
        state.properties.clear()
        decodeStringList(present["properties"])?.let { list ->
            state.properties.addAll(list.filter { it == "田产" || it == "房产" })
        }
        state.rentUntilDay = present["rentUntilDay"]?.toLongOrNull() ?: -1L
        state.rentCollectDay = present["rentCollectDay"]?.toLongOrNull() ?: -1L
        state.guildMember = present["guildMember"] == "1"
        state.hireDay = present["hireDay"]?.toLongOrNull() ?: -1L
        state.priceIndexHistory.clear()
        decodeStringList(present["priceIndexHistory"])?.let { list ->
            state.priceIndexHistory.addAll(
                list.mapNotNull { it.toIntOrNull() }.takeLast(30))
        }
        state.relationshipSettleDay =
            present["relationshipSettleDay"]?.toLongOrNull() ?: -1L
        state.marketShortagePermille.clear()
        decodeIntMap(present["marketShortagePermille"])?.let { map ->
            state.marketShortagePermille.putAll(
                map.mapValues { it.value.coerceIn(0, 1000) })
        }
        }
        decodePart3()
        val decodePart4: () -> Unit = {
        // P4.17 paths: old saves walk the orthodox path.
        state.cultivationPath = present["cultivationPath"]?.takeIf { id ->
            Paths.PATHS.any { it.id == id }
        } ?: "zheng"
        state.karma = present["karma"]?.toIntOrNull() ?: 0
        state.karmicDebt = (present["karmicDebt"]?.toIntOrNull() ?: 0).coerceIn(0, Karma.CAP)
        // 职位单账：旧档默认池初值/空职/无欠薪。
        state.villageFund = (present["villageFund"]?.toIntOrNull() ?: 800).coerceAtLeast(0)
        state.sectFund = (present["sectFund"]?.toIntOrNull() ?: 5000).coerceAtLeast(0)
        state.courtTreasury =
            (present["courtTreasury"]?.toIntOrNull() ?: 50000).coerceAtLeast(0)
        state.villagePost = present["villagePost"]?.takeIf { post ->
            Professions.VILLAGE_POSTS.any { it.name == post }
        } ?: ""
        state.postSinceDay = present["postSinceDay"]?.toLongOrNull() ?: -1L
        state.payArrears.clear()
        decodeIntMap(present["payArrears"])?.let { map ->
            state.payArrears.putAll(map.filterValues { it > 0 })
        }
        state.lastFortuneDay = present["lastFortuneDay"]?.toLongOrNull() ?: -1L
        // P4.18 beasts: old saves derive herds at 2/3 capacity.
        state.beastHerds.clear()
        decodeIntMap(present["beastHerds"])?.let { state.beastHerds.putAll(it) }
        Beasts.ensure(state)
        state.petBeast = present["petBeast"] ?: ""
        state.petBond = (present["petBond"]?.toIntOrNull() ?: 0).coerceIn(0, 100)
        state.beastHuntDay = present["beastHuntDay"]?.toLongOrNull() ?: -1L
        // P4.19 five sects & side doors: old saves have none.
        state.fiveSectId = present["fiveSectId"]?.takeIf { id ->
            FiveSects.SECTS.any { it.id == id }
        } ?: ""
        state.fiveSectContribution =
            (present["fiveSectContribution"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.fiveSectTaskDay = present["fiveSectTaskDay"]?.toLongOrNull() ?: -1L
        state.sideDoors.clear()
        decodeIntMap(present["sideDoors"])?.let { map ->
            state.sideDoors.putAll(map.filterKeys { id ->
                FiveSects.SIDE_DOORS.any { it.id == id }
            })
        }
        state.sideDoorDay = present["sideDoorDay"]?.toLongOrNull() ?: -1L
        // P4.20 faction lifecycle & dynasty: old saves seed-only.
        state.customFactions.clear()
        decodeStringList(present["customFactions"])?.let { list ->
            state.customFactions.addAll(
                list.filter { FactionLifecycle.decode(it) != null })
        }
        state.playerFactionId = present["playerFactionId"] ?: ""
        state.dynastyName = present["dynastyName"]?.takeIf {
            it.isNotBlank()
        } ?: "大晟"
        state.dynastyFoundedYear =
            present["dynastyFoundedYear"]?.toIntOrNull() ?: 1200
        state.nationalFortune =
            (present["nationalFortune"]?.toIntOrNull() ?: 70).coerceIn(0, 100)
        // P4.21 territory: old saves hold no land.
        state.territories.clear()
        decodeStringList(present["territories"])?.let { list ->
            state.territories.addAll(
                list.filter { Territory.decode(it) != null })
        }
        state.territoryDay = present["territoryDay"]?.toLongOrNull() ?: -1L
        // P4.22 nations: old saves seed from definitions.
        state.nationStates.clear()
        decodeStringList(present["nationStates"])?.let { list ->
            state.nationStates.addAll(list.filter {
                Nations.SEEDS.any { seed -> it.startsWith(seed.id + "~") }
            })
        }
        Nations.ensure(state)
        // P4.23 spouse/children: old saves unmarried, no children.
        state.spouseName = present["spouseName"] ?: ""
        state.children.clear()
        decodeStringList(present["children"])?.let { state.children.addAll(it) }
        state.childYear = present["childYear"]?.toIntOrNull() ?: -1
        // P4.24 alchemy/artifacts: old saves no furnace/toxicity/artifact.
        state.furnaceTier =
            (present["furnaceTier"]?.toIntOrNull() ?: 0).coerceIn(0, 3)
        state.pillToxicity =
            (present["pillToxicity"]?.toIntOrNull() ?: 0).coerceIn(0, 100)
        state.alchemyDay = present["alchemyDay"]?.toLongOrNull() ?: -1L
        state.alchemyAttempts =
            (present["alchemyAttempts"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.artifactTier =
            (present["artifactTier"]?.toIntOrNull() ?: -1).coerceIn(-1, 4)
        state.artifactNurture =
            (present["artifactNurture"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.nurtureDay = present["nurtureDay"]?.toLongOrNull() ?: -1L
        // P4.25 secret realms: old saves no progress.
        state.secretRealms.clear()
        decodeStringList(present["secretRealms"])?.let { list ->
            state.secretRealms.addAll(list.filter { entry ->
                SecretRealms.REALMS.any { entry.startsWith(it.id + "~") }
            })
        }
        state.secretRealmDay =
            present["secretRealmDay"]?.toLongOrNull() ?: -1L
        // P4.26 war/ambush: old saves no preset or army.
        state.formationPreset = present["formationPreset"] ?: "均衡"
        state.guardCount = (present["guardCount"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.alertStance = (present["alertStance"]?.toIntOrNull() ?: 0).coerceIn(0, 1)
        state.armyUnits.clear()
        decodeStringList(present["armyUnits"])?.let { list ->
            state.armyUnits.addAll(list.filter { War.decodeUnit(it) != null })
        }
        state.grainStock = (present["grainStock"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.ancientVillage = present["ancientVillage"] ?: ""
        state.warLog.clear()
        decodeStringList(present["warLog"])?.let { state.warLog.addAll(it.takeLast(20)) }
        state.captiveUntilDay = present["captiveUntilDay"]?.toLongOrNull() ?: -1L
        state.maimed = (present["maimed"]?.toIntOrNull() ?: 0).coerceIn(0, 3)
        state.inheritancePoints =
            (present["inheritancePoints"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.achievements.clear()
        decodeStringList(present["achievements"])?.let { list ->
            state.achievements.addAll(
                list.filter { id -> StartPools.ACHIEVEMENTS.any { it.id == id } }
            )
        }
        state.talents.clear()
        decodeStringList(present["talents"])?.let { list ->
            state.talents.addAll(list.filter { StartPools.talentOf(it) != null })
        }
        state.adDrawCredits = (present["adDrawCredits"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.adRewardDay = present["adRewardDay"]?.toLongOrNull() ?: -1L
        state.adRewardCount = (present["adRewardCount"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.populationPool.clear()
        decodeIntMap(present["populationPool"])?.let { state.populationPool.putAll(it) }
        state.emergentNpcs.clear()
        decodeStringList(present["emergentNpcs"])?.let { state.emergentNpcs.addAll(it) }
        state.populationDay = present["populationDay"]?.toLongOrNull() ?: -1L
        state.notoriety = (present["notoriety"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.reputation = (present["reputation"]?.toIntOrNull() ?: 50).coerceIn(0, 100)
        state.bountyOrders.clear()
        decodeStringList(present["bountyOrders"])?.let { state.bountyOrders.addAll(it) }
        state.sideQuests.clear()
        decodeStringList(present["sideQuests"])?.let { state.sideQuests.addAll(it) }
        state.bountyHunterDay = present["bountyHunterDay"]?.toLongOrNull() ?: -1L
        state.blackMarketDay = present["blackMarketDay"]?.toLongOrNull() ?: -1L
        state.businessTier = (present["businessTier"]?.toIntOrNull() ?: 0).coerceIn(0, 4)
        state.businessType = present["businessType"] ?: ""
        state.businessReputation =
            (present["businessReputation"]?.toIntOrNull() ?: 50).coerceIn(0, 100)
        state.employees = (present["employees"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.businessDay = present["businessDay"]?.toLongOrNull() ?: -1L
        state.courtRank = (present["courtRank"]?.toIntOrNull() ?: 0).coerceIn(0, 8)
        state.merit = (present["merit"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.fief = present["fief"] ?: ""
        state.courtDay = present["courtDay"]?.toLongOrNull() ?: -1L
        state.fiefDay = present["fiefDay"]?.toLongOrNull() ?: -1L
        state.gender = present["gender"] ?: ""
        state.powerPath = present["powerPath"] ?: ""
        state.rebelCities = (present["rebelCities"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        state.policies.clear()
        decodeStringList(present["policies"])?.let { state.policies.addAll(it) }
        state.policyDay = present["policyDay"]?.toLongOrNull() ?: -1L
        state.sectRank = (present["sectRank"]?.toIntOrNull() ?: 0).coerceIn(0, 5)
        state.immortalLaws.clear()
        decodeStringList(present["immortalLaws"])?.let { state.immortalLaws.addAll(it) }
        decodeIntMap(present["researchLevels"])?.let { state.researchLevels.putAll(it) }
        decodeIntMap(present["researchProgress"])?.let { state.researchProgress.putAll(it) }
        state.researchDay = present["researchDay"]?.toLongOrNull() ?: -1L
        state.mineStates.clear()
        decodeStringList(present["mineStates"])?.let { state.mineStates.addAll(it) }
        state.plantStates.clear()
        decodeStringList(present["plantStates"])?.let { state.plantStates.addAll(it) }
        state.bossStates.clear()
        decodeStringList(present["bossStates"])?.let { state.bossStates.addAll(it) }
        state.worldCountries.clear()
        decodeStringList(present["worldCountries"])?.let { state.worldCountries.addAll(it) }
        state.resourceDay = present["resourceDay"]?.toLongOrNull() ?: -1L
        state.medicalConditions.clear()
        decodeStringList(present["medicalConditions"])?.let { list ->
            state.medicalConditions.addAll(list.filter { Medical.decode(it) != null })
        }
        state.disability = (present["disability"]?.toIntOrNull() ?: 0).coerceIn(0, 3)
        state.medicalCareDay = present["medicalCareDay"]?.toLongOrNull() ?: -1L
        state.deathCauseStats.clear()
        decodeIntMap(present["deathCauseStats"])?.let { state.deathCauseStats.putAll(it) }
        state.npcTraits.clear()
        decodeStringList(present["npcTraits"])?.let { list ->
            list.chunked(2).forEach { pair ->
                if (pair.size == 2 && HumanNature.Traits.decode(pair[1]) != null) {
                    state.npcTraits[pair[0]] = pair[1]
                }
            }
        }
        state.karmaLedger.clear()
        decodeStringList(present["karmaLedger"])?.let { list ->
            state.karmaLedger.addAll(
                list.filter { HumanNature.LedgerEntry.decode(it) != null })
        }
        state.karmaSettleDay = present["karmaSettleDay"]?.toLongOrNull() ?: -1L
        state.employeeLoyalty =
            (present["employeeLoyalty"]?.toIntOrNull() ?: 50).coerceIn(0, 100)
        }
        decodePart4()
        val decodePart5: () -> Unit = {
        // 转世重生：旧档默认新开局（无前世记忆、户籍在册、言语通）。
        state.rebirthPath = present["rebirthPath"]
            ?.takeIf { id -> Reincarnation.Path.values().any { it.id == id } }
            ?: "fresh"
        state.pastLifeMemories.clear()
        decodeStringList(present["pastLifeMemories"])?.let { list ->
            state.pastLifeMemories.addAll(list.filter { raw ->
                raw.split("|").size >= 4
            }.take(24))
        }
        state.memoryAwakening =
            (present["memoryAwakening"]?.toIntOrNull() ?: 0).coerceIn(0, 100)
        state.soulRejection =
            (present["soulRejection"]?.toIntOrNull() ?: 0).coerceIn(0, 100)
        state.identityRegistered = present["identityRegistered"] != "0"
        state.languageFamiliarity =
            (present["languageFamiliarity"]?.toIntOrNull() ?: 100).coerceIn(0, 100)
        state.hostIdentity = present["hostIdentity"] ?: ""
        state.rebirthSettleDay = present["rebirthSettleDay"]?.toLongOrNull() ?: -1L
        // 神识探查标记：旧档无此字段=境界未明，不推导、不直露。
        state.knownRealms.clear()
        decodeStringList(present["knownRealms"])?.let { list ->
            list.chunked(2).forEach { pair ->
                if (pair.size == 2 && pair[0].isNotBlank()) {
                    state.knownRealms[pair[0]] = pair[1]
                }
            }
        }
        state.probeStrikes.clear()
        decodeStringList(present["probeStrikes"])?.let { list ->
            list.chunked(2).forEach { pair ->
                if (pair.size == 2 && pair[0].isNotBlank()) {
                    state.probeStrikes[pair[0]] = pair[1]
                }
            }
        }
        if (state.rebirthPath == "body_cross") {
            // 身穿无亲无故：清掉读档早期派生的本地家人。
            state.family.clear()
            state.childhood.clear()
        }
        Medical.ensure(state)
        state.eventCooldowns.clear()
        decodeStringList(present["eventCooldowns"])?.let { list ->
            list.chunked(2).forEach { pair ->
                if (pair.size == 2) pair[1].toLongOrNull()?.let {
                    state.eventCooldowns[pair[0]] = it
                }
            }
        }
        Echoes.applyPending(state)

        }
        decodePart5()
        return Result(state, sourceVersion, unknownVersion, warnings, unknownFields)
    }

    // ---- v2 length-prefixed field encoding ----

    private fun encodeFields(fields: List<String>): String =
        fields.joinToString(separator = "", prefix = "v2:") { it.length.toString() + ":" + it }

    private fun encodeMap(map: Map<String, Int>): String =
        encodeFields(map.entries.sortedBy { it.key }.flatMap { listOf(it.key, it.value.toString()) })

    /** Returns null on malformed input so callers can fall back per field. */
    private fun decodeFields(encoded: String): List<String>? {
        if (!encoded.startsWith("v2:")) return null
        var index = 3
        val fields = mutableListOf<String>()
        while (index < encoded.length) {
            val colon = encoded.indexOf(':', index)
            if (colon < 0) return null
            val length = encoded.substring(index, colon).toIntOrNull() ?: return null
            if (length < 0 || colon + 1 + length > encoded.length) return null
            fields.add(encoded.substring(colon + 1, colon + 1 + length))
            index = colon + 1 + length
        }
        return fields
    }

    private fun decodeStringList(encoded: String?): List<String>? {
        if (encoded == null) return null
        if (encoded.startsWith("v2:")) return decodeFields(encoded)
        val parsed = MiniJson.parse(encoded) as? List<*> ?: return null
        return parsed.map { it?.toString() ?: "" }
    }

    private fun encodeStringMap(map: Map<String, String>): String =
        encodeFields(map.entries.sortedBy { it.key }
            .flatMap { listOf(it.key, it.value) })

    private fun decodeStringMap(encoded: String?): Map<String, String>? {
        if (encoded == null) return null
        if (!encoded.startsWith("v2:")) return null
        val fields = decodeFields(encoded) ?: return null
        if (fields.size % 2 != 0) return null
        val map = linkedMapOf<String, String>()
        var i = 0
        while (i < fields.size) {
            map[fields[i]] = fields[i + 1]
            i += 2
        }
        return map
    }

    private fun decodeIntMap(encoded: String?): Map<String, Int>? {
        if (encoded == null) return null
        if (encoded.startsWith("v2:")) {
            val fields = decodeFields(encoded) ?: return null
            if (fields.size % 2 != 0) return null
            val map = linkedMapOf<String, Int>()
            var i = 0
            while (i < fields.size) {
                map[fields[i]] = fields[i + 1].toIntOrNull() ?: return null
                i += 2
            }
            return map
        }
        val parsed = MiniJson.parse(encoded) as? Map<*, *> ?: return null
        val map = linkedMapOf<String, Int>()
        for ((key, value) in parsed) {
            val number = when (value) {
                is Number -> value.toInt()
                is String -> value.toIntOrNull() ?: return null
                else -> return null
            }
            map[key.toString()] = number
        }
        return map
    }

    private data class SavedPerson(
        val id: String, val mood: Int, val fatigue: Int, val affinity: Int,
        val location: String, val lastMemory: String, val memoriesEncoded: String,
        val activity: String, val wealth: Int, val goal: String
    )

    private fun decodePeople(encoded: String?): List<SavedPerson>? {
        if (encoded == null) return null
        if (encoded.startsWith("v2:")) {
            val fields = decodeFields(encoded) ?: return null
            if (fields.size % 10 != 0) return null
            val people = mutableListOf<SavedPerson>()
            var i = 0
            while (i < fields.size) {
                people.add(
                    SavedPerson(
                        id = fields[i],
                        mood = fields[i + 1].toIntOrNull() ?: return null,
                        fatigue = fields[i + 2].toIntOrNull() ?: return null,
                        affinity = fields[i + 3].toIntOrNull() ?: return null,
                        location = fields[i + 4],
                        lastMemory = fields[i + 5],
                        memoriesEncoded = fields[i + 6],
                        activity = fields[i + 7],
                        wealth = fields[i + 8].toIntOrNull() ?: return null,
                        goal = fields[i + 9]
                    )
                )
                i += 10
            }
            return people
        }
        val parsed = MiniJson.parse(encoded) as? List<*> ?: return null
        val people = mutableListOf<SavedPerson>()
        for (item in parsed) {
            val obj = item as? Map<*, *> ?: continue
            fun text(key: String, default: String): String = obj[key]?.toString() ?: default
            fun number(key: String, default: Int): Int = when (val v = obj[key]) {
                is Number -> v.toInt()
                is String -> v.toIntOrNull() ?: default
                else -> default
            }
            val id = text("id", "")
            if (id.isBlank()) continue
            people.add(
                SavedPerson(
                    id = id,
                    mood = number("mood", 60),
                    fatigue = number("fatigue", 10),
                    affinity = number("affinity", 0),
                    location = text("location", "柳溪镇"),
                    lastMemory = text("lastMemory", "尚未与你相识"),
                    memoriesEncoded = text("memories", ""),
                    activity = text("activity", "忙于自己的生活"),
                    wealth = number("wealth", 20),
                    goal = text("goal", "维持生计")
                )
            )
        }
        return people
    }
}

/**
 * Minimal JSON reader for legacy save blocks (flat objects, arrays, strings,
 * numbers). Returns null on any malformed input. Exists so legacy migration
 * stays in pure Kotlin instead of depending on Android's org.json.
 */
private object MiniJson {
    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.value()
        parser.skipWhitespace()
        return if (parser.atEnd()) value else null
    }

    private class Parser(private val text: String) {
        private var index = 0
        private var failed = false

        fun atEnd(): Boolean = !failed && index >= text.length

        fun skipWhitespace() {
            while (index < text.length && text[index].isWhitespace()) index++
        }

        fun value(): Any? {
            skipWhitespace()
            if (index >= text.length) {
                failed = true
                return null
            }
            return when (text[index]) {
                '{' -> obj()
                '[' -> array()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> number()
            }
        }

        private fun literal(word: String, result: Any?): Any? {
            if (!text.startsWith(word, index)) {
                failed = true
                return null
            }
            index += word.length
            return result
        }

        private fun number(): Any? {
            val start = index
            while (index < text.length && text[index] in "-+0123456789.eE") index++
            if (start == index) {
                failed = true
                return null
            }
            val parsed = text.substring(start, index).toDoubleOrNull()
            if (parsed == null) failed = true
            return parsed
        }

        private fun string(): String? {
            index++ // opening quote
            val out = StringBuilder()
            while (index < text.length) {
                val c = text[index++]
                when (c) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (index >= text.length) break
                        when (val esc = text[index++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (index + 4 > text.length) {
                                    failed = true
                                    return null
                                }
                                val code = text.substring(index, index + 4).toIntOrNull(16)
                                if (code == null) {
                                    failed = true
                                    return null
                                }
                                out.append(code.toChar())
                                index += 4
                            }
                            else -> {
                                failed = true
                                return null
                            }
                        }
                    }
                    else -> out.append(c)
                }
            }
            failed = true
            return null
        }

        private fun obj(): Map<String, Any?>? {
            index++ // {
            val map = linkedMapOf<String, Any?>()
            skipWhitespace()
            if (index < text.length && text[index] == '}') {
                index++
                return map
            }
            while (true) {
                skipWhitespace()
                if (index >= text.length || text[index] != '"') {
                    failed = true
                    return null
                }
                val key = string() ?: return null
                skipWhitespace()
                if (index >= text.length || text[index] != ':') {
                    failed = true
                    return null
                }
                index++
                map[key] = value()
                if (failed) return null
                skipWhitespace()
                if (index >= text.length) {
                    failed = true
                    return null
                }
                when (text[index]) {
                    ',' -> index++
                    '}' -> {
                        index++
                        return map
                    }
                    else -> {
                        failed = true
                        return null
                    }
                }
            }
        }

        private fun array(): List<Any?>? {
            index++ // [
            val list = mutableListOf<Any?>()
            skipWhitespace()
            if (index < text.length && text[index] == ']') {
                index++
                return list
            }
            while (true) {
                list.add(value())
                if (failed) return null
                skipWhitespace()
                if (index >= text.length) {
                    failed = true
                    return null
                }
                when (text[index]) {
                    ',' -> index++
                    ']' -> {
                        index++
                        return list
                    }
                    else -> {
                        failed = true
                        return null
                    }
                }
            }
        }
    }
}
