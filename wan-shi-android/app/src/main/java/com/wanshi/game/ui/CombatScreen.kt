package com.wanshi.game.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wanshi.game.Combat
import com.wanshi.game.CombatMoves
import com.wanshi.game.GameState
import com.wanshi.game.ItemUse

/**
 * 战斗页（batch2b-D 补修审计致命10 残余）：
 * 1. 招式入口：CombatMoves.available 真列表，点招式发招式名指令
 *    （Combat.isCombatCommand/parse 含招式名即选招，引擎真结算）；
 *    按开战距离二次过滤，够不着的招式不冒充可用并明示原因。
 * 2. 道具栏读行囊药品（ItemUse.specFor slot=medicine），战中发
 *    「用药搏斗:<物品名>」，非交战时发「使用物品:<物品名>」。
 * 3. 无敌人给真出口（去山林/去临江府/去集市备药，均为引擎旅行指令），
 *    不再整屏全灰。
 * 4. 门禁同源：拒绝原因存在时对应按钮禁用且原因就地显示；
 *    逃跑/投降与引擎 perform 同源——只在无敌人/已死亡时禁用，
 *    体力不足/重伤/今日已战时仍可逃（那正是出路，不许堵死）。
 * 全部按钮走 HudTapGuard.safeOnClick 300ms 防连点重复结算。
 */
@Composable
fun CombatScreen(state: GameState, latestResult: String, onAction: (String) -> Unit) {
    val gold = Color(0xFFD8B878)
    val parchment = Color(0xFFF0E6D2)
    val muted = Color(0xFF9AA79D)
    val warn = Color(0xFFE0A878)
    val ok = Color(0xFF9FC49A)
    val panel = Color(0xFF17231F)

    val foe = Combat.foeAt(state)
    val weapon = Combat.bestWeapon(state)
    val armour = Combat.armourValue(state)
    val rejection = Combat.rejection(state, foe)
    val recent = state.journal.filter {
        it.contains("战斗·") || it.contains("交手") || it.contains("搏斗")
    }.take(8)

    // ---- 门禁同源：原因算一次，按钮 enabled 与原因文案共用 ----
    val fightBlockedReason: String? = when {
        state.dead -> "你已死亡，须先完成轮回，战斗行动不可用。"
        foe == null -> "此处无可交战目标。先去山林找野兽、或去临江府寻货仓护卫（见上方出口）。"
        else -> rejection
    }
    val escapeBlockedReason: String? = when {
        state.dead -> "你已死亡，须先完成轮回。"
        foe == null -> "无追兵，无需逃跑或投降。"
        else -> null
    }
    val travelBlockedReason: String? =
        if (state.dead) "你已死亡，须先完成轮回，不能出行。" else null

    // ---- 招式：available 以引擎同源武器（bestWeapon）与开战距离核 ----
    val openingDistance = if (Combat.isRanged(weapon.first)) 3 else 1
    val playerMoves = CombatMoves.all.filter {
        it.category != "兽类" && it.category != "军伍"
    }
    val availableMoves = CombatMoves.available(state, weapon.first)
    val usableMoves = availableMoves.filter {
        CombatMoves.rejection(state, it, weapon.first, openingDistance) == null
    }
    val distanceBlockedMoves = availableMoves.filter { it !in usableMoves }
    val lockedMoves = playerMoves.filter { it !in availableMoves }
    val defaultMove = CombatMoves.defaultFor(state, weapon.first)

    // ---- 道具：行囊里真有的药品（与行囊页同源规格） ----
    val medicines = state.inventory.entries
        .filter { it.value > 0 }
        .mapNotNull { entry ->
            val spec = ItemUse.specFor(entry.key)
            if (spec?.slot == "medicine") Triple(entry.key, entry.value, spec)
            else null
        }
        .sortedByDescending { it.third.healthDelta }
    val medicineBlockedReason: String? = when {
        state.dead -> "你已死亡，须先完成轮回，不能用药。"
        state.health >= 100 && state.injuryLevel <= 0 ->
            "气血充盈、无伤无痛，用不上药品，先留着。"
        else -> null
    }
    // 能真交手时战中用药（用药+交手一并结算）；否则退为单纯服药。
    val combatMedicine = foe != null && fightBlockedReason == null

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("战斗", style = MaterialTheme.typography.headlineMedium, color = parchment)
                Text("临场判断 · 招式 · 道具 · 装备 · 体力 · 伤势 · 战斗纪事", color = muted,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = panel)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("当前遭遇", color = gold, style = MaterialTheme.typography.labelMedium)
                    if (foe == null) {
                        Text("此处暂未发现可交战目标", color = parchment, style = MaterialTheme.typography.titleLarge)
                        Text("当前地点：${state.location}。战斗对象由世界地点与事件决定，不会凭空生成敌人。" +
                            "想打就去有敌人的地方，想备战先去集市补药。", color = muted,
                            style = MaterialTheme.typography.bodySmall)
                        Button(
                            onClick = { HudTapGuard.safeOnClick("战斗-去山林", 300L) { onAction("去山林") } },
                            enabled = travelBlockedReason == null,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) { Text("去山林 · 寻野兽交手") }
                        OutlinedButton(
                            onClick = { HudTapGuard.safeOnClick("战斗-去临江府", 300L) { onAction("去临江府") } },
                            enabled = travelBlockedReason == null,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) { Text("去临江府 · 寻货仓护卫（警戒风险）") }
                        OutlinedButton(
                            onClick = { HudTapGuard.safeOnClick("战斗-去集市", 300L) { onAction("去集市") } },
                            enabled = travelBlockedReason == null && state.location != "集市",
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) { Text("去集市 · 备药整装") }
                        when {
                            travelBlockedReason != null ->
                                Text(travelBlockedReason, color = warn, style = MaterialTheme.typography.bodySmall)
                            state.location == "集市" ->
                                Text("你已在集市，可在行囊/集市买卖里备药，再去山林或临江府。",
                                    color = muted, style = MaterialTheme.typography.bodySmall)
                        }
                        Text("回主画面用页头「回世界」或底栏「世界」；下方招式与道具为战备预览，药品可直接服用。",
                            color = muted, style = MaterialTheme.typography.labelSmall)
                    } else {
                        Text(foe.label, color = parchment, style = MaterialTheme.typography.headlineSmall)
                        Text("敌方体魄与战力信息", color = muted, style = MaterialTheme.typography.labelSmall)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Stat("体魄", foe.hp.toString(), gold)
                            Stat("攻击", foe.attack.toString(), parchment)
                            Stat("防御", foe.defence.toString(), parchment)
                            Stat("身法", foe.speed.toString(), parchment)
                        }
                        HorizontalDivider(color = Color(0xFF405047))
                        Text("交战地点 · ${state.location} · 开战距离 $openingDistance", color = muted,
                            style = MaterialTheme.typography.bodySmall)
                        if (fightBlockedReason != null) {
                            Text(fightBlockedReason, color = warn, style = MaterialTheme.typography.bodySmall)
                        } else {
                            Text("可以交手。正面交手将使「${defaultMove.name}」，也可从下方招式列表点选。",
                                color = ok, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = panel)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("自身状态", color = gold, style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Stat("气血", "${state.health}/100", parchment)
                        Stat("体力", "${state.stamina}/100", parchment)
                        Stat("伤势", Combat.injuryLabel(state.injuryLevel),
                            if (state.injuryLevel > 0) warn else ok)
                    }
                    Meter("气血", state.health, Color(0xFFC87969))
                    Meter("体力", state.stamina, Color(0xFF91B79A))
                    HorizontalDivider(color = Color(0xFF405047))
                    Text("战力估算", color = muted, style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Stat("攻击", Combat.playerAttack(state).toString(), gold)
                        Stat("防御", Combat.playerDefence(state).toString(), parchment)
                        Stat("身法", Combat.playerSpeed(state).toString(), parchment)
                        Stat("命中", "${Combat.playerAccuracy(state)}", parchment)
                    }
                    Text("装备 · ${weapon.first}（攻击+${weapon.second}） · 护具防御+$armour" +
                        " · 普攻招式「${defaultMove.name}」",
                        color = muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = panel)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("行动选择", color = gold, style = MaterialTheme.typography.titleMedium)
                    Text("每次行动都由同一套世界引擎结算，消耗时间、体力并留下战斗记录。",
                        color = muted, style = MaterialTheme.typography.bodySmall)
                    Button(
                        onClick = { HudTapGuard.safeOnClick("战斗-搏斗", 300L) { onAction("搏斗") } },
                        enabled = fightBlockedReason == null,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text("正面交手 · 使「${defaultMove.name}」") }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { HudTapGuard.safeOnClick("战斗-强攻", 300L) { onAction("强攻") } },
                            enabled = fightBlockedReason == null,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("强攻") }
                        OutlinedButton(
                            onClick = { HudTapGuard.safeOnClick("战斗-游斗", 300L) { onAction("游斗") } },
                            enabled = fightBlockedReason == null,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("游斗") }
                    }
                    Text("强攻：命中+${Combat.AGGRESSIVE_HIT_BONUS}、伤害+${Combat.AGGRESSIVE_DAMAGE_BONUS}、" +
                        "闪避-${Combat.AGGRESSIVE_EVASION_PENALTY}。游斗：周旋拉扯，命中-${Combat.SKIRMISH_HIT_PENALTY}、" +
                        "闪避+${Combat.SKIRMISH_EVASION_BONUS}，打得慢但挨打少。自由行动输入「游斗 招式名」可组合。",
                        color = muted, style = MaterialTheme.typography.labelSmall)
                    if (fightBlockedReason != null) {
                        Text("交手不可用：$fightBlockedReason", color = warn,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    HorizontalDivider(color = Color(0xFF405047))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { HudTapGuard.safeOnClick("战斗-逃跑", 300L) { onAction("逃跑") } },
                            enabled = escapeBlockedReason == null,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("尝试逃脱") }
                        OutlinedButton(
                            onClick = { HudTapGuard.safeOnClick("战斗-投降", 300L) { onAction("投降") } },
                            enabled = escapeBlockedReason == null,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("投降求生") }
                    }
                    Text(
                        escapeBlockedReason
                            ?: "逃跑与投降不受正面交战体力门槛限制；结果可能造成伤势、罚银或区域警戒变化。",
                        color = if (escapeBlockedReason != null) warn else muted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = panel)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("招式", color = gold, style = MaterialTheme.typography.titleMedium)
                    Text("可用 ${usableMoves.size} 招 / 玩家招式共 ${playerMoves.size} 招" +
                        "（现持${weapon.first}，开战距离 $openingDistance）。点招式即以该招交手，体力另扣。",
                        color = muted, style = MaterialTheme.typography.bodySmall)
                    if (usableMoves.isEmpty()) {
                        Text(
                            when {
                                availableMoves.isEmpty() ->
                                    "暂无可用招式：体力 ${state.stamina} 不足以出招" +
                                        "（最省的招式也要体力 ${Combat.MIN_STAMINA + 2}），先休息或吃点东西恢复体力。"
                                else ->
                                    "暂无可用招式：现持远程武器开战距离 $openingDistance，" +
                                        "已解锁的近身招式够不着对方；换近战武器，或修习五行法术等远程招式。"
                            },
                            color = warn, style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (fightBlockedReason != null && usableMoves.isNotEmpty()) {
                        Text("招式暂不可点：$fightBlockedReason", color = warn,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    usableMoves.groupBy { it.category }.forEach { (category, moves) ->
                        Text(category, color = muted, style = MaterialTheme.typography.labelMedium)
                        moves.forEach { move ->
                            OutlinedButton(
                                onClick = {
                                    HudTapGuard.safeOnClick("战斗-招式-${move.id}", 300L) {
                                        onAction(move.name)
                                    }
                                },
                                enabled = fightBlockedReason == null,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(move.name, color = parchment)
                                    Text(moveEffectText(move), color = muted,
                                        style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                    if (distanceBlockedMoves.isNotEmpty()) {
                        Text("距离够不着 ${distanceBlockedMoves.size} 招（" +
                            distanceBlockedMoves.take(4).joinToString("、") { it.name } +
                            (if (distanceBlockedMoves.size > 4) "等" else "") +
                            "）：开战距离 $openingDistance 超出其出手范围。",
                            color = muted, style = MaterialTheme.typography.labelSmall)
                    }
                    if (lockedMoves.isNotEmpty()) {
                        val example = lockedMoves.first()
                        val why = CombatMoves.rejection(state, example, weapon.first, openingDistance)
                        Text("未解锁/暂不可用 ${lockedMoves.size} 招（武器不合、修为未到或体力不足）。" +
                            (if (why != null) "例：$why" else ""),
                            color = muted, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = panel)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("道具 · 药品", color = gold, style = MaterialTheme.typography.titleMedium)
                    if (medicines.isEmpty()) {
                        Text("行囊里没有可用药品（药品/灵药/药材类）。去集市或医馆备药，战中才能敷药疗伤。",
                            color = warn, style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(
                            onClick = { HudTapGuard.safeOnClick("战斗-备药去集市", 300L) { onAction("去集市") } },
                            enabled = travelBlockedReason == null && state.location != "集市",
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) { Text("去集市备药") }
                        when {
                            travelBlockedReason != null ->
                                Text(travelBlockedReason, color = warn, style = MaterialTheme.typography.bodySmall)
                            state.location == "集市" ->
                                Text("你已在集市，去行囊页集市买卖里买药。",
                                    color = muted, style = MaterialTheme.typography.bodySmall)
                        }
                    } else {
                        Text(
                            if (combatMedicine) "战中用药：先敷药回血，再以普攻招式交手，一并结算。"
                            else "当前不能交手时点药品为单纯服药疗伤，不触发战斗。",
                            color = muted, style = MaterialTheme.typography.bodySmall
                        )
                        medicines.forEach { (name, qty, spec) ->
                            val heal = if (combatMedicine && name == "常见草药") 8
                                else spec.healthDelta
                            OutlinedButton(
                                onClick = {
                                    HudTapGuard.safeOnClick("战斗-用药-$name", 300L) {
                                        onAction(
                                            if (combatMedicine) "用药搏斗:$name"
                                            else "使用物品:$name"
                                        )
                                    }
                                },
                                enabled = medicineBlockedReason == null,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        (if (combatMedicine) "战中用药 · " else "服药 · ") +
                                            "$name ×$qty",
                                        color = parchment
                                    )
                                    Text(
                                        "气血+$heal" +
                                            if (spec.injuryDelta < 0) " · 伤势减轻" else "",
                                        color = muted, style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                        if (medicineBlockedReason != null) {
                            Text(medicineBlockedReason, color = warn,
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2922))) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("最新战况", color = gold, style = MaterialTheme.typography.titleMedium)
                    Text(latestResult, color = parchment, style = MaterialTheme.typography.bodyMedium)
                    Text("累计战绩 · 胜 ${state.combatWins} · 败 ${state.combatLosses}",
                        color = muted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("战斗纪事", color = parchment, style = MaterialTheme.typography.titleLarge)
                if (recent.isEmpty()) {
                    Text("尚无战斗记录。战斗结束后，结果会自动写入纪事。", color = muted,
                        style = MaterialTheme.typography.bodySmall)
                } else recent.forEach { entry ->
                    Row(Modifier.fillMaxWidth().background(panel, RoundedCornerShape(10.dp)).padding(11.dp),
                        verticalAlignment = Alignment.Top) {
                        Text("·", color = gold, modifier = Modifier.padding(end = 7.dp))
                        Text(entry, color = parchment, style = MaterialTheme.typography.bodySmall,
                            maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** 招式效果摘要：只写非零项，数值与 CombatMoves 目录同源。 */
private fun moveEffectText(move: CombatMoves.Move): String {
    val parts = mutableListOf("体力${move.staminaCost}")
    if (move.damageBonus != 0) parts += "伤害+${move.damageBonus}"
    if (move.hitBonus != 0) parts += "命中+${move.hitBonus}"
    if (move.guardBonus != 0) parts += "护持+${move.guardBonus}"
    if (move.heal != 0) parts += "治疗${move.heal}"
    if (move.controlChance != 0) parts += "控制${move.controlChance}%"
    if (move.maxRange > 1) parts += "距离${move.minRange}-${move.maxRange}"
    return parts.joinToString(" · ")
}

@Composable
private fun Stat(label: String, value: String, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = Color(0xFF9AA79D), style = MaterialTheme.typography.labelSmall)
        Text(value, color = color, style = MaterialTheme.typography.titleSmall, fontFamily = FontFamily.Serif)
    }
}

@Composable
private fun Meter(label: String, value: Int, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Color(0xFF9AA79D), style = MaterialTheme.typography.labelSmall)
            Text("$value%", color = Color(0xFFF0E6D2), style = MaterialTheme.typography.labelSmall)
        }
        LinearProgressIndicator(progress = { value.coerceIn(0, 100) / 100f },
            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
            color = color, trackColor = Color(0xFF344139))
    }
}
