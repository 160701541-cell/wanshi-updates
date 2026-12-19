package com.wanshi.game

import com.wanshi.game.ui.HudTapGuard

import androidx.compose.ui.text.font.FontFamily

import androidx.compose.ui.graphics.Color

import androidx.compose.foundation.layout.Box

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** A small, original line-art icon set for the five primary destinations. */
@Composable
fun WanshiNavGlyph(tab: String, selected: Boolean, modifier: Modifier = Modifier) {
    val glyph = when (tab) {
        "LIFE" -> "界"; "WORLD" -> "图"; "PEOPLE" -> "亲"
        "BAG" -> "囊"; "SETTINGS" -> "设"; else -> "史"
    }
    val gold = Color(0xFFD8B878)
    Box(
        modifier = modifier.size(26.dp)
            .background(if (selected) Color(0xFF2E3B33) else Color.Transparent, CircleShape)
            .border(1.dp, if (selected) gold else Color(0xFF5A6B60), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(glyph, color = if (selected) gold else Color(0xFF9AA79D),
            style = MaterialTheme.typography.titleSmall, fontFamily = FontFamily.Serif)
    }
}

@Composable
fun WanshiMetricChip(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
            Text(value, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
        }
    }
}

/** Section heading hierarchy shared by life, world, people, inventory and journal. */
@Composable
fun WanshiSectionHeading(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.padding(vertical = 3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 游戏 HUD 资源胶囊：半透明底+金边，图标字+数字（UI_DESIGN §3）。 */
@Composable
fun ResourcePill(icon: String, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(Color(0xB3101613), androidx.compose.foundation.shape.RoundedCornerShape(50))
            .border(1.dp, Color(0xFF8A744A), androidx.compose.foundation.shape.RoundedCornerShape(50))
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(icon, color = Color(0xFFD8B878), style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Serif)
        Text(value, color = Color(0xFFF0E6D2), style = MaterialTheme.typography.labelMedium,
            maxLines = 1, softWrap = false)
    }
}

/** 行动宫格：圆形字牌+标题+副题，整块可点（UI_DESIGN §2/§3）。 */
@Composable
fun ActionTile(
    glyph: String, title: String, subtitle: String,
    modifier: Modifier = Modifier, onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(11.dp),
        color = Color(0xFF16201C),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF8A744A))
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                Modifier.size(40.dp)
                    .background(Color(0xFF2E3B33), CircleShape)
                    .border(1.dp, Color(0xFFD8B878), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(glyph, color = Color(0xFFD8B878),
                    style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Serif)
            }
            Column {
                Text(title, color = Color(0xFFF0E6D2), style = MaterialTheme.typography.titleSmall)
                Text(subtitle, color = Color(0xFF9AA79D), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/**
 * 固定尺寸横排行动按钮（真机验收修复）：默认 OutlinedButton 横向内边距
 * 24dp，四列并排时把中文挤成竖排椭圆。此组件固定 48dp 高、窄内边距、
 * 单行不换行，2~4 列并排都横排。
 */
@androidx.compose.runtime.Composable
fun WanshiActionButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    // 默认300ms防狂点；自由行动「执行」传0——每次都是打字后的明确指令，
    // 吞掉会丢玩家命令且让对话防刷计数涨不起来（a602091新增红根因）。
    debounceMs: Long = 300L,
    onClick: () -> Unit
) {
    androidx.compose.material3.OutlinedButton(
        // 批1a：一处覆盖全部调用方，隔离+防抖+回显
        onClick = { HudTapGuard.safeOnClick(text, debounceMs) { onClick() } },
        enabled = enabled,
        modifier = modifier.height(42.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF8A744A)),
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
            contentColor = Color(0xFFD8B878),
            disabledContentColor = Color(0xFF6B776E)
        )
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge,
            maxLines = 1, softWrap = false)
    }
}
