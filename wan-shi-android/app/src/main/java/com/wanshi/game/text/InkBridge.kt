package com.wanshi.game.text

import com.bladecoder.ink.runtime.Story

/**
 * 《万世》ink 接入桥（batch4 C路，2026-12-29）。
 *
 * 定案（hidden_files/ink-eval.md）：ink 替叙事/事件分支/对话固定脚本层，
 * 不替引擎账本。运行时 blade-ink（com.bladecoder.ink:blade-ink:1.3.3，
 * Maven Central 最新版，2026-11-16 发布，Apache-2.0；API 以 1.3.1 jar
 * javap 实证：Story(String)/canContinue/Continue()/getCurrentChoices/
 * chooseChoiceIndex/getCurrentTags/getGlobalTags/getVariablesState.get|set/
 * bindExternalFunction(name, ExternalFunction{call(Object...)})/
 * observeVariable(name, VariableObserver{call(name,value)})/
 * getState().toJson()|loadJson()）。
 *
 * 分工铁律：ink 脚本只说话、分支、提议；好感/旧怨/信任/银两/业障等数值
 * 一律引擎账本结算。脚本经 EXTERNAL 调引擎查询/申请变更，引擎校验后落账；
 * 脚本改 ink 变量只触发观察回调提议，不直接写账本。
 *
 * 手搓层保留兜底与退役路径：
 *  1) 现状：TextEvents/TextCards/TextNpcReply 离线模板为兜底，ink 任一
 *     异常/空拍/未编译分片缺失时 [InkFallback] 回落手搓层，不白屏不卡死。
 *  2) 迁移：事件模板逐个转 ink knot（assets/ink/events.ink 起步），
 *     转一个验一个（变量桥+外部函数+存档往返），手搓模板标 deprecated。
 *  3) 退役门：ink 事件覆盖率 ≥ 核心模板且连续两版真机无回落触发后，
 *     TextEvents/TextCards 只留注册表壳；自由对话仍走 GLM，ink 不替。
 *  4) 内容热更新：ink 编译产物为纯 JSON 分片，走既有 manifest 通道下发，
 *     校验和失败用旧分片；MOD 事件同格式，外部函数白名单校验（见下）。
 */

// ================= 端口层（可 mock，本地测试不依赖真 story） =================

data class InkChoice(val index: Int, val text: String, val tags: List<String> = emptyList())

/** 一拍：推进到选项/结束为止的正文行 + 选项 + 行内 tags 解析结果。 */
data class InkBeat(
    val lines: List<String>,
    val choices: List<InkChoice>,
    /** #mood:warm / #scene:market / #sfx:bell 等，键→值（无冒号值为空串）。 */
    val tags: Map<String, String>,
    val ended: Boolean,
) {
    val text: String get() = lines.joinToString("\n")
    val isEmpty: Boolean get() = lines.all { it.isBlank() } && choices.isEmpty()
}

/**
 * ink 运行时端口。生产实现 [BladeInkStory]，测试用 mock 实现同一接口，
 * 桥接逻辑（变量双向/外部函数/tags/存档）不绑死 blade-ink 细节。
 * 变量值域：Int/Float/Boolean/String（ink 原生四型，复杂账本走外部函数查引擎）。
 */
interface InkStoryPort {
    fun canContinue(): Boolean
    /** 推进一行；无内容返回空串。对应 blade-ink Story.Continue()。 */
    fun continueLine(): String
    fun choices(): List<InkChoice>
    fun choose(index: Int)
    fun choosePath(path: String)
    fun getVar(name: String): Any?
    fun setVar(name: String, value: Any)
    fun observeVar(name: String, observer: (String, Any?) -> Unit)
    fun bindExternal(name: String, fn: (List<Any?>) -> Any?)
    fun currentTags(): List<String>
    fun globalTags(): List<String>
    fun saveStateJson(): String
    fun loadStateJson(json: String)
}

/** blade-ink 生产适配：编译后 .ink.json 文本构造，.ink 源须先经 inklecate 编译。 */
class BladeInkStory(storyJson: String) : InkStoryPort {
    private val story = Story(storyJson)
    override fun canContinue(): Boolean = story.canContinue()
    override fun continueLine(): String = if (story.canContinue()) story.Continue() else ""
    override fun choices(): List<InkChoice> =
        story.currentChoices.map { InkChoice(it.index, it.text, it.tags ?: emptyList()) }
    override fun choose(index: Int) = story.chooseChoiceIndex(index)
    override fun choosePath(path: String) = story.choosePathString(path)
    override fun getVar(name: String): Any? = story.variablesState.get(name)
    override fun setVar(name: String, value: Any) = story.variablesState.set(name, value)
    override fun observeVar(name: String, observer: (String, Any?) -> Unit) =
        story.observeVariable(name, Story.VariableObserver { n, v -> observer(n, v) })
    override fun bindExternal(name: String, fn: (List<Any?>) -> Any?) =
        story.bindExternalFunction(name, Story.ExternalFunction<Any?> { args -> fn(args.toList()) })
    override fun currentTags(): List<String> = story.currentTags ?: emptyList()
    override fun globalTags(): List<String> = story.globalTags ?: emptyList()
    override fun saveStateJson(): String = story.state.toJson()
    override fun loadStateJson(json: String) = story.state.loadJson(json)
}

// ================= 引擎账本桥（EXTERNAL 白名单） =================

/**
 * 引擎账本端口：ink 只能经此查询/申请，落账与钳制全在引擎侧。
 * 实现由宿主接 TextLedger/WorldEngine，本文件不持有数值真相。
 */
interface InkLedger {
    fun favor(npcName: String): Int
    fun grudge(npcName: String): Int
    fun trust(npcName: String): Int
    fun playerSilver(): Int
    fun playerRealmTier(): Int
    fun karma(): Int
    /** 申请扣银两：余额不足返回 false 且不扣（脚本据此走穷分支）。 */
    fun spendSilver(amount: Int, reason: String): Boolean
    /** 申请关系变化：引擎按上限/业障/事件规则校验钳制，返回落账后好感。 */
    fun applyRelationDelta(npcName: String, favor: Int, grudge: Int, trust: Int, reason: String): Int
}

object InkExternals {
    /**
     * EXTERNAL 白名单：脚本/MOD 只能调这些引擎函数。未在表内者拒绝绑定，
     * 防热更新分片/MOD 借外部函数越权改账（ink-eval 热更新安全口径）。
     * 签名须与 assets/ink 下 .ink 脚本中 EXTERNAL 声明一致。
     */
    val WHITELIST: Map<String, String> = linkedMapOf(
        "ledger_favor" to "ledger_favor(npc_name)->int 好感查询",
        "ledger_grudge" to "ledger_grudge(npc_name)->int 旧怨查询",
        "ledger_trust" to "ledger_trust(npc_name)->int 信任查询",
        "player_silver" to "player_silver()->int 玩家银两",
        "player_realm_tier" to "player_realm_tier()->int 境界档0..6",
        "player_karma" to "player_karma()->int 业障",
        "spend_silver" to "spend_silver(amount,reason)->bool 引擎扣款校验",
        "apply_relation" to "apply_relation(npc_name,favor,grudge,trust,reason)->int 引擎落账钳制",
    )

    fun isWhitelisted(name: String): Boolean = name in WHITELIST

    /** 绑定全部白名单外部函数到账本；返回实际绑定名（供日志/验收计数）。 */
    fun bindLedger(port: InkStoryPort, ledger: InkLedger): List<String> {
        val bound = mutableListOf<String>()
        fun bind(name: String, fn: (List<Any?>) -> Any?) {
            require(isWhitelisted(name)) { "EXTERNAL 不在白名单，拒绝绑定：$name" }
            port.bindExternal(name, fn); bound += name
        }
        bind("ledger_favor") { ledger.favor(it.str(0)) }
        bind("ledger_grudge") { ledger.grudge(it.str(0)) }
        bind("ledger_trust") { ledger.trust(it.str(0)) }
        bind("player_silver") { ledger.playerSilver() }
        bind("player_realm_tier") { ledger.playerRealmTier() }
        bind("player_karma") { ledger.karma() }
        bind("spend_silver") { ledger.spendSilver(it.int(0), it.str(1)) }
        bind("apply_relation") {
            ledger.applyRelationDelta(it.str(0), it.int(1), it.int(2), it.int(3), it.str(4))
        }
        return bound
    }

    // ink 数值到 Kotlin 的宽容强制：Int/Float/Double/String 数字串都认，坏值归零不崩脚本
    private fun List<Any?>.int(i: Int): Int = when (val v = getOrNull(i)) {
        is Int -> v; is Number -> v.toInt(); is String -> v.toIntOrNull() ?: 0; else -> 0
    }
    private fun List<Any?>.str(i: Int): String = getOrNull(i)?.toString().orEmpty()
}

// ================= 会话：推进/选项/变量双向/tags/存档 =================

class InkSession(
    private val port: InkStoryPort,
    private val ledger: InkLedger? = null,
) {
    /** 脚本改变量的提议回调（变量名→新值）；宿主校验后才可落账，默认只记录。 */
    var onVariableProposal: ((String, Any?) -> Unit)? = null
    val variableProposals = mutableListOf<Pair<String, Any?>>()
    val boundExternals: List<String> =
        ledger?.let { InkExternals.bindLedger(port, it) } ?: emptyList()

    /** 引擎→ink：把账本/场景值注入 ink VAR（好感/银两/时辰/地名等槽位）。 */
    fun syncVars(vars: Map<String, Any>) = vars.forEach { (k, v) -> port.setVar(k, v) }

    fun getVar(name: String): Any? = port.getVar(name)

    /** ink→引擎观察：脚本赋值只登记提议，经回调交引擎校验，桥本身不落账。 */
    fun observe(vararg names: String) = names.forEach { name ->
        port.observeVar(name) { n, v ->
            variableProposals += n to v
            onVariableProposal?.invoke(n, v)
        }
    }

    /** 推进到下一个选项点或结束，收集正文行与全部 tags。 */
    fun advance(maxLines: Int = 200): InkBeat {
        val lines = mutableListOf<String>()
        val tags = LinkedHashMap<String, String>()
        var guard = 0
        while (port.canContinue() && guard++ < maxLines) {
            val line = port.continueLine().trimEnd('\n', '\r')
            port.currentTags().forEach { t ->
                val k = t.substringBefore(':').trim()
                tags[k] = t.substringAfter(':', "").trim()
            }
            if (line.isNotBlank()) lines += line
        }
        val choices = port.choices()
        return InkBeat(lines, choices, tags, ended = choices.isEmpty() && !port.canContinue())
    }

    fun choose(index: Int): InkBeat {
        val cs = port.choices()
        require(index in cs.indices) { "ink 选项下标越界：$index/${cs.size}" }
        port.choose(index)
        return advance()
    }

    fun jumpTo(knot: String): InkBeat {
        port.choosePath(knot)
        return advance()
    }

    fun globalTags(): Map<String, String> = port.globalTags().associate {
        it.substringBefore(':').trim() to it.substringAfter(':', "").trim()
    }

    // 存档：桥版本头 + blade-ink state JSON。版本头供迁移判定，
    // state 本体含变量/调用栈/访问计数（ink save format，宿主原样存入存档槽）。
    fun save(): String = SAVE_HEADER + "\n" + port.saveStateJson()

    fun load(saved: String) {
        val nl = saved.indexOf('\n')
        require(nl > 0 && saved.substring(0, nl) == SAVE_HEADER) {
            "ink 存档头不符（期望 $SAVE_HEADER），拒绝加载防坏档污染"
        }
        port.loadStateJson(saved.substring(nl + 1))
    }

    companion object { const val SAVE_HEADER = "INKBRIDGE1" }
}

// ================= 兜底与预写库分片注册 =================

object InkFallback {
    /**
     * ink 优先、手搓兜底：session 为空（分片未下发/未编译）或推进异常/空拍时
     * 回落手搓事件层产物。回落原因明示进日志口径，不静默装 ink 已生效。
     */
    fun beatOrFallback(session: InkSession?, fallback: () -> String): Pair<String, String> {
        if (session == null) return fallback() to "ink分片缺失·手搓兜底"
        return try {
            val beat = session.advance()
            if (beat.isEmpty) fallback() to "ink空拍·手搓兜底"
            else beat.text to "ink"
        } catch (e: Exception) {
            fallback() to "ink异常(${e.message})·手搓兜底"
        }
    }
}

/** 预写库分片（narrative-prewrite.md 8,471 条/约332万字口径，按类分片加载不整包进内存）。 */
data class PrewriteShard(
    val id: String, val assetPath: String, val category: String,
    val plannedEntries: Int, val plannedChars: Int,
)

object PrewriteLibrary {
    val SHARDS: List<PrewriteShard> = listOf(
        PrewriteShard("world_bible", "ink/world_bible.ink", "世界圣经(百州总纲/国/州/城/势力/人物模板)", 1_427, 1_063_600),
        PrewriteShard("scenes", "ink/scenes.ink", "场景描写(20地点类×6时辰×5天气×4季×2版)", 4_800, 1_680_000),
        PrewriteShard("events", "ink/events.ink", "事件叙事(106模板×3分支×2语气)", 636, 318_000),
        PrewriteShard("bridges", "ink/bridges.ink", "战斗/修炼/旅途/婚丧嫁娶桥段", 398, 141_500),
        PrewriteShard("dialogue", "ink/dialogue.ink", "NPC开场白/职业话术/流言闲谈", 1_210, 118_400),
    )
    val plannedEntries: Int get() = SHARDS.sumOf { it.plannedEntries }
    val plannedChars: Int get() = SHARDS.sumOf { it.plannedChars }
    /** 编译产物估算 10-20MB JSON（ink-eval），分片按州/系统懒加载，热更新下发 .ink.json。 */
    const val COMPILE_TOOL = "inklecate（.ink -> .ink.json，CI 编译步；转换脚本说明见 assets/ink/README-CONVERT.md）"
}
