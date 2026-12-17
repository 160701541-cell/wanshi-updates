package com.wanshi.game.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.wanshi.game.Grades
import com.wanshi.game.SceneDynamics
import kotlin.math.sin

/**
 * 程序化精致物品图标（全程序化拍板）：57 分类按字形族绘制，
 * 统一色板/材质/光影（左上高光、底部投影、品阶双环辉光脉动）。
 * 同类恒定外观，品阶越高辉光越强，棱彩流光、太初金辉。
 */
object IconGlyphs {
    /** 分类 -> 字形族。覆盖 ItemCatalog 全部 57 分类。 */
    fun glyphFor(category: String): String = when (category) {
        "丹药", "药品" -> "pill"
        "丹炉" -> "furnace"
        "兵器" -> "sword"
        "护具" -> "armor"
        "典籍", "功法" -> "book"
        "符箓", "符文法器" -> "talisman"
        "灵石", "矿料", "金属", "饰品材料", "法器材料" -> "crystal"
        "法器", "灵器", "傀儡" -> "artifact"
        "灵药", "药材" -> "herb"
        "灵材", "修行材料", "材料", "原料", "工具材料" -> "material"
        "修行用品", "卜算用品", "蛊物" -> "orb"
        "食物", "食材" -> "bowl"
        "粮食", "干货" -> "grain"
        "肉类" -> "meat"
        "水产" -> "fish"
        "蔬菜" -> "veg"
        "水果" -> "fruit"
        "饮品", "油料", "香料", "调料" -> "jar"
        "木材", "建材", "燃料" -> "logs"
        "布料", "织物" -> "cloth"
        "衣物" -> "robe"
        "家具", "器具", "日用品", "照明用品" -> "furniture"
        "农具", "工具" -> "tool"
        "文具" -> "brush"
        "妆饰", "饰品" -> "jewel"
        "牲畜" -> "beast"
        "票据", "货币" -> "coin"
        else -> "pouch"
    }
}

@Composable
fun ProceduralIcon(
    category: String, grade: String, tSec: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier) {
        val s = size.minDimension
        val gradeIndex = Grades.indexOf(grade)
        val glow = SceneDynamics.glowPulse(gradeIndex, tSec)
        val glowColor = argb(SceneDynamics.glowColorAt(gradeIndex, tSec))
        // 底盘：深青径向渐变 + 品阶辉光
        drawRoundRect(
            Brush.radialGradient(
                listOf(Color(0xFF2E4A42), Color(0xFF101A16)),
                center = Offset(s * 0.38f, s * 0.34f), radius = s * 0.75f
            ),
            cornerRadius = CornerRadius(s * 0.16f)
        )
        if (glow > 0.02f) {
            drawRoundRect(glowColor.copy(alpha = glow * 0.35f),
                cornerRadius = CornerRadius(s * 0.16f))
        }
        drawGlyph(IconGlyphs.glyphFor(category), s)
        // 品阶双环 + 底部宝石
        drawRoundRect(glowColor.copy(alpha = 0.35f + glow * 0.65f),
            topLeft = Offset(s * 0.03f, s * 0.03f),
            size = Size(s * 0.94f, s * 0.94f),
            cornerRadius = CornerRadius(s * 0.14f),
            style = Stroke(width = s * (0.025f + glow * 0.02f)))
        drawCircle(glowColor.copy(alpha = 0.5f + glow * 0.5f),
            s * (0.035f + glow * 0.015f), Offset(s * 0.5f, s * 0.93f))
    }
}

private fun DrawScope.gline(a: Offset, b: Offset, c: Color, w: Float) =
    drawLine(c, a, b, strokeWidth = w, cap = StrokeCap.Round)

private fun DrawScope.gpoly(pts: List<Offset>, c: Color) {
    val p = Path()
    pts.forEachIndexed { i, o -> if (i == 0) p.moveTo(o.x, o.y) else p.lineTo(o.x, o.y) }
    p.close(); drawPath(p, c)
}

private fun DrawScope.drawGlyph(glyph: String, s: Float) {
    fun o(x: Float, y: Float) = Offset(s * x, s * y)
    // 地面投影
    drawOval(Color.Black.copy(alpha = 0.35f),
        topLeft = o(0.24f, 0.80f), size = Size(s * 0.52f, s * 0.09f))
    when (glyph) {
        "pill" -> {
            drawRoundRect(Color(0xFF7AB8A8), topLeft = o(0.36f, 0.34f),
                size = Size(s * 0.28f, s * 0.48f), cornerRadius = CornerRadius(s * 0.09f))
            drawRect(Color(0xFF8A5A32), topLeft = o(0.42f, 0.24f), size = Size(s * 0.16f, s * 0.12f))
            drawCircle(Color(0xFFF0D98A), s * 0.085f, o(0.5f, 0.56f))
            drawCircle(Color.White.copy(alpha = 0.75f), s * 0.028f, o(0.47f, 0.53f))
            gline(o(0.40f, 0.40f), o(0.40f, 0.74f), Color.White.copy(alpha = 0.35f), s * 0.03f)
        }
        "furnace" -> {
            drawOval(Color(0xFF8A6A4A), topLeft = o(0.26f, 0.34f), size = Size(s * 0.48f, s * 0.42f))
            drawOval(Color(0xFF3A2E22), topLeft = o(0.34f, 0.30f), size = Size(s * 0.32f, s * 0.13f))
            drawCircle(Color(0xFFFF9A40), s * 0.07f, o(0.5f, 0.58f))
            drawCircle(Color(0xFFFFD76A), s * 0.038f, o(0.5f, 0.58f))
            for (x in listOf(0.32f, 0.5f, 0.68f)) {
                gline(o(x, 0.74f), o(x - 0.03f, 0.84f), Color(0xFF6A4E34), s * 0.045f)
            }
        }
        "sword" -> {
            gpoly(listOf(o(0.62f, 0.14f), o(0.70f, 0.22f), o(0.42f, 0.62f), o(0.34f, 0.54f)),
                Color(0xFFD8E4EC))
            gline(o(0.66f, 0.18f), o(0.38f, 0.58f), Color.White.copy(alpha = 0.8f), s * 0.02f)
            gline(o(0.30f, 0.60f), o(0.46f, 0.72f), Palette.Gold, s * 0.055f)
            gline(o(0.38f, 0.66f), o(0.24f, 0.84f), Color(0xFF5A3A2A), s * 0.06f)
            drawCircle(Palette.Vermilion, s * 0.045f, o(0.22f, 0.87f))
        }
        "armor" -> {
            gpoly(listOf(o(0.34f, 0.24f), o(0.66f, 0.24f), o(0.74f, 0.44f),
                o(0.68f, 0.80f), o(0.32f, 0.80f), o(0.26f, 0.44f)), Color(0xFF7A5A42))
            for (r in 0 until 3) {
                gline(o(0.32f, 0.42f + r * 0.13f), o(0.68f, 0.42f + r * 0.13f),
                    Color(0xFF5A4030), s * 0.025f)
            }
            drawCircle(Palette.Gold, s * 0.055f, o(0.5f, 0.5f))
        }
        "book" -> {
            drawRoundRect(Color(0xFF4A5A6A), topLeft = o(0.28f, 0.22f),
                size = Size(s * 0.44f, s * 0.58f), cornerRadius = CornerRadius(s * 0.04f))
            drawRect(Color(0xFFF0E6D2), topLeft = o(0.36f, 0.28f), size = Size(s * 0.30f, s * 0.46f))
            for (r in 0 until 4) {
                gline(o(0.41f, 0.37f + r * 0.10f), o(0.61f, 0.37f + r * 0.10f),
                    Color(0xFF8A94A4), s * 0.022f)
            }
            gline(o(0.32f, 0.22f), o(0.32f, 0.80f), Palette.Gold, s * 0.03f)
        }
        "talisman" -> {
            drawRect(Color(0xFFF0D98A), topLeft = o(0.36f, 0.16f), size = Size(s * 0.28f, s * 0.68f))
            gline(o(0.42f, 0.28f), o(0.58f, 0.28f), Color(0xFFC0392B), s * 0.035f)
            gline(o(0.50f, 0.24f), o(0.50f, 0.52f), Color(0xFFC0392B), s * 0.035f)
            gline(o(0.42f, 0.44f), o(0.58f, 0.58f), Color(0xFFC0392B), s * 0.03f)
            gline(o(0.58f, 0.44f), o(0.42f, 0.58f), Color(0xFFC0392B), s * 0.03f)
            drawRect(Color(0xFFC0392B), topLeft = o(0.44f, 0.66f), size = Size(s * 0.12f, s * 0.12f))
        }
        "crystal" -> {
            gpoly(listOf(o(0.5f, 0.16f), o(0.68f, 0.44f), o(0.58f, 0.80f), o(0.42f, 0.80f), o(0.32f, 0.44f)),
                Color(0xFF7AC8D8))
            gpoly(listOf(o(0.5f, 0.16f), o(0.58f, 0.44f), o(0.5f, 0.80f), o(0.42f, 0.44f)),
                Color(0xFFBFE8F2))
            gline(o(0.5f, 0.20f), o(0.5f, 0.76f), Color.White.copy(alpha = 0.85f), s * 0.025f)
        }
        "artifact" -> {
            drawCircle(Color(0xFF8A6AC8), s * 0.20f, o(0.5f, 0.44f))
            drawCircle(Color(0xFFC9A8FF), s * 0.12f, o(0.5f, 0.44f))
            drawCircle(Color.White.copy(alpha = 0.85f), s * 0.04f, o(0.44f, 0.38f))
            gpoly(listOf(o(0.36f, 0.66f), o(0.64f, 0.66f), o(0.58f, 0.82f), o(0.42f, 0.82f)),
                Palette.Gold)
        }
        "herb" -> {
            gline(o(0.5f, 0.82f), o(0.5f, 0.36f), Color(0xFF4A8A4A), s * 0.04f)
            for ((x, y, dir) in listOf(
                Triple(0.5f, 0.62f, -1f), Triple(0.5f, 0.52f, 1f), Triple(0.5f, 0.42f, -1f))) {
                drawOval(Color(0xFF6AB86A),
                    topLeft = Offset(s * (x + dir * 0.02f - if (dir < 0) 0.20f else 0f), s * (y - 0.06f)),
                    size = Size(s * 0.20f, s * 0.11f))
            }
            drawCircle(Color(0xFFF2C4D4), s * 0.06f, o(0.5f, 0.28f))
            drawCircle(Color(0xFFF0D98A), s * 0.028f, o(0.5f, 0.28f))
        }
        "material" -> {
            gpoly(listOf(o(0.30f, 0.66f), o(0.44f, 0.38f), o(0.64f, 0.42f), o(0.72f, 0.68f), o(0.52f, 0.80f)),
                Color(0xFF9A8A72))
            gpoly(listOf(o(0.44f, 0.38f), o(0.56f, 0.56f), o(0.52f, 0.80f), o(0.30f, 0.66f)),
                Color(0xFFB8A888))
            drawCircle(Color(0xFF7AC8D8), s * 0.05f, o(0.58f, 0.52f))
        }
        "orb" -> {
            drawCircle(Brush.radialGradient(listOf(Color(0xFFBFE8F2), Color(0xFF3A6A8A)),
                center = o(0.42f, 0.38f), radius = s * 0.34f), s * 0.24f, o(0.5f, 0.46f))
            drawCircle(Color.White.copy(alpha = 0.8f), s * 0.05f, o(0.42f, 0.38f))
            gpoly(listOf(o(0.34f, 0.72f), o(0.66f, 0.72f), o(0.58f, 0.84f), o(0.42f, 0.84f)),
                Palette.Wood)
        }
        "bowl" -> {
            drawArc(Color(0xFF4A7A9A), 0f, 180f, true, topLeft = o(0.22f, 0.36f),
                size = Size(s * 0.56f, s * 0.44f))
            drawOval(Color.White, topLeft = o(0.26f, 0.34f), size = Size(s * 0.48f, s * 0.14f))
            gline(o(0.62f, 0.30f), o(0.84f, 0.16f), Palette.Wood, s * 0.035f)
            gline(o(0.66f, 0.36f), o(0.88f, 0.24f), Palette.Wood, s * 0.035f)
            for (x in listOf(0.42f, 0.54f)) {
                gline(o(x, 0.30f), o(x + 0.03f, 0.20f),
                    Color.White.copy(alpha = 0.55f), s * 0.025f)
            }
        }
        "grain" -> {
            gpoly(listOf(o(0.36f, 0.34f), o(0.64f, 0.34f), o(0.72f, 0.80f), o(0.28f, 0.80f)),
                Color(0xFFC9A85A))
            drawRect(Color(0xFF8A6A34), topLeft = o(0.38f, 0.26f), size = Size(s * 0.24f, s * 0.10f))
            for (i in 0 until 5) {
                drawCircle(Color(0xFFF0D98A), s * 0.035f,
                    o(0.40f + (i % 3) * 0.10f, 0.52f + (i / 3) * 0.14f))
            }
        }
        "meat" -> {
            drawOval(Color(0xFFB85A4A), topLeft = o(0.26f, 0.32f), size = Size(s * 0.44f, s * 0.34f))
            drawOval(Color(0xFFD88A72), topLeft = o(0.34f, 0.38f), size = Size(s * 0.26f, s * 0.18f))
            gline(o(0.66f, 0.58f), o(0.80f, 0.74f), Color(0xFFF0E6D2), s * 0.07f)
            drawCircle(Color(0xFFF0E6D2), s * 0.055f, o(0.82f, 0.76f))
        }
        "fish" -> {
            gpoly(listOf(o(0.18f, 0.52f), o(0.44f, 0.34f), o(0.72f, 0.44f),
                o(0.84f, 0.30f), o(0.84f, 0.70f), o(0.72f, 0.60f), o(0.44f, 0.70f)),
                Color(0xFF6AA8C8))
            drawCircle(Color(0xFF1E2A32), s * 0.035f, o(0.32f, 0.48f))
            gline(o(0.46f, 0.40f), o(0.46f, 0.64f), Color.White.copy(alpha = 0.5f), s * 0.025f)
        }
        "veg" -> {
            drawOval(Color(0xFF7AB87A), topLeft = o(0.30f, 0.38f), size = Size(s * 0.40f, s * 0.42f))
            drawOval(Color(0xFFA8D8A0), topLeft = o(0.38f, 0.44f), size = Size(s * 0.24f, s * 0.28f))
            gpoly(listOf(o(0.5f, 0.40f), o(0.40f, 0.20f), o(0.52f, 0.28f), o(0.62f, 0.18f)),
                Color(0xFF4A8A4A))
        }
        "fruit" -> {
            drawCircle(Color(0xFFC94A4A), s * 0.22f, o(0.5f, 0.58f))
            drawCircle(Color.White.copy(alpha = 0.55f), s * 0.06f, o(0.42f, 0.50f))
            gline(o(0.5f, 0.38f), o(0.54f, 0.24f), Palette.Wood, s * 0.035f)
            drawOval(Color(0xFF6AB86A), topLeft = o(0.54f, 0.20f), size = Size(s * 0.18f, s * 0.10f))
        }
        "jar" -> {
            drawRoundRect(Color(0xFF8A5A6A), topLeft = o(0.34f, 0.36f),
                size = Size(s * 0.32f, s * 0.46f), cornerRadius = CornerRadius(s * 0.10f))
            drawRect(Color(0xFF6A4252), topLeft = o(0.42f, 0.24f), size = Size(s * 0.16f, s * 0.14f))
            drawRect(Color(0xFFF0E6D2), topLeft = o(0.42f, 0.52f), size = Size(s * 0.16f, s * 0.18f))
            gline(o(0.40f, 0.42f), o(0.40f, 0.74f), Color.White.copy(alpha = 0.35f), s * 0.03f)
        }
        "logs" -> {
            for ((x, y) in listOf(0.30f to 0.58f, 0.52f to 0.58f, 0.41f to 0.40f)) {
                drawCircle(Color(0xFFC9A878), s * 0.13f, o(x + 0.09f, y + 0.09f))
                drawCircle(Color(0xFF8A6A44), s * 0.13f, o(x + 0.09f, y + 0.09f),
                    style = Stroke(width = s * 0.035f))
                drawCircle(Color(0xFFA8845A), s * 0.05f, o(x + 0.09f, y + 0.09f))
            }
        }
        "cloth" -> {
            drawRoundRect(Color(0xFF7A9AB8), topLeft = o(0.26f, 0.30f),
                size = Size(s * 0.48f, s * 0.16f), cornerRadius = CornerRadius(s * 0.08f))
            drawRoundRect(Color(0xFFB87A8A), topLeft = o(0.26f, 0.48f),
                size = Size(s * 0.48f, s * 0.16f), cornerRadius = CornerRadius(s * 0.08f))
            drawRoundRect(Color(0xFF7AB87A), topLeft = o(0.26f, 0.66f),
                size = Size(s * 0.48f, s * 0.14f), cornerRadius = CornerRadius(s * 0.07f))
        }
        "robe" -> {
            gpoly(listOf(o(0.40f, 0.22f), o(0.60f, 0.22f), o(0.78f, 0.40f),
                o(0.66f, 0.48f), o(0.68f, 0.82f), o(0.32f, 0.82f),
                o(0.34f, 0.48f), o(0.22f, 0.40f)), Color(0xFF5A7A8A))
            gline(o(0.5f, 0.24f), o(0.5f, 0.80f), Palette.Gold, s * 0.025f)
            gline(o(0.34f, 0.56f), o(0.66f, 0.56f), Palette.Vermilion, s * 0.05f)
        }
        "furniture" -> {
            drawRect(Palette.Wood, topLeft = o(0.24f, 0.46f), size = Size(s * 0.52f, s * 0.07f))
            for (x in listOf(0.28f, 0.68f)) {
                drawRect(Palette.Wood, topLeft = o(x, 0.53f), size = Size(s * 0.05f, s * 0.30f))
            }
            drawRect(Color(0xFFC0392B), topLeft = o(0.44f, 0.30f), size = Size(s * 0.12f, s * 0.16f))
            drawCircle(Color(0xFFFFD76A), s * 0.035f, o(0.5f, 0.38f))
        }
        "tool" -> {
            gline(o(0.34f, 0.82f), o(0.62f, 0.36f), Palette.Wood, s * 0.06f)
            gpoly(listOf(o(0.56f, 0.22f), o(0.80f, 0.30f), o(0.68f, 0.46f), o(0.48f, 0.36f)),
                Color(0xFF9AA4AE))
        }
        "brush" -> {
            gline(o(0.62f, 0.16f), o(0.42f, 0.58f), Color(0xFF8A5A32), s * 0.055f)
            gpoly(listOf(o(0.42f, 0.58f), o(0.34f, 0.82f), o(0.52f, 0.68f)), Color(0xFF2A2A32))
            gline(o(0.24f, 0.86f), o(0.72f, 0.86f), Color(0xFF3A3A42), s * 0.03f)
        }
        "jewel" -> {
            gpoly(listOf(o(0.34f, 0.30f), o(0.66f, 0.30f), o(0.78f, 0.48f),
                o(0.5f, 0.82f), o(0.22f, 0.48f)), Color(0xFF7AC8D8))
            gpoly(listOf(o(0.34f, 0.30f), o(0.5f, 0.48f), o(0.22f, 0.48f)), Color(0xFFBFE8F2))
            gline(o(0.34f, 0.30f), o(0.66f, 0.30f), Color.White.copy(alpha = 0.8f), s * 0.025f)
        }
        "beast" -> {
            drawOval(Color(0xFFB89A72), topLeft = o(0.24f, 0.42f), size = Size(s * 0.46f, s * 0.28f))
            drawCircle(Color(0xFFB89A72), s * 0.11f, o(0.72f, 0.42f))
            gpoly(listOf(o(0.66f, 0.34f), o(0.62f, 0.22f), o(0.72f, 0.30f)), Color(0xFF9A7E5A))
            for (x in listOf(0.32f, 0.58f)) {
                gline(o(x, 0.66f), o(x, 0.84f), Color(0xFF9A7E5A), s * 0.05f)
            }
            drawCircle(Color(0xFF2A2A2A), s * 0.025f, o(0.75f, 0.40f))
        }
        "coin" -> {
            drawCircle(Color(0xFFD8A84A), s * 0.26f, o(0.5f, 0.5f))
            drawCircle(Color(0xFFF0D98A), s * 0.21f, o(0.5f, 0.5f))
            drawRect(Color(0xFF8A6A24), topLeft = o(0.43f, 0.43f), size = Size(s * 0.14f, s * 0.14f))
        }
        else -> { // pouch
            gpoly(listOf(o(0.38f, 0.36f), o(0.62f, 0.36f), o(0.74f, 0.66f),
                o(0.62f, 0.84f), o(0.38f, 0.84f), o(0.26f, 0.66f)), Color(0xFF8A6A4A))
            gline(o(0.38f, 0.36f), o(0.62f, 0.36f), Palette.Gold, s * 0.05f)
            drawCircle(Palette.Gold, s * 0.05f, o(0.5f, 0.60f))
        }
    }
    // 统一左上高光
    drawCircle(Color.White.copy(alpha = 0.10f), s * 0.30f, o(0.30f, 0.26f))
}
