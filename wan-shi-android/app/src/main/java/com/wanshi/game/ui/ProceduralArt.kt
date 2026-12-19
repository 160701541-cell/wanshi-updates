package com.wanshi.game.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.*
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
import androidx.compose.ui.input.pointer.pointerInput
import com.wanshi.game.Crowd
import com.wanshi.game.Ecology
import com.wanshi.game.Relationships
import com.wanshi.game.GameState
import com.wanshi.game.SceneDynamics
import com.wanshi.game.Seasons
import com.wanshi.game.Weather
import com.wanshi.game.WorldGen
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 全程序化渲染（用户拍板）：场景建筑、小人、图标、头像全部代码
 * 绘制，统一色板/材质/光影模型（ART_BIBLE.md），AI 图不入游戏。
 * 动态一致性由同一套参数保证：昼夜光影、天气粒子、季节色调、
 * 骨骼动作全部随时间连续变化，不是静止插图。
 */
object Palette {
    val Ink = Color(0xFF101613)
    val Gold = Color(0xFFD8B878)
    val Pale = Color(0xFFF0E6D2)
    val Jade = Color(0xFF356B5B)
    val Vermilion = Color(0xFF9B5140)
    val Skin = Color(0xFFE8C39A)
    val RoofTile = Color(0xFF3A4550)
    val WallWarm = Color(0xFFD8C8A8)
    val WallCool = Color(0xFFB8B4A4)
    val Wood = Color(0xFF6A4A32)
}

fun argb(v: Long): Color = Color(v)

/** 帧时钟：动画开时逐帧推进秒数，关时静止（省电/无障碍）。 */
@Composable
fun rememberFrameTime(enabled: Boolean): Float {
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(enabled) {
        if (!enabled) { t = 0f; return@LaunchedEffect }
        var start = -1L
        while (true) {
            withFrameMillis { frame ->
                if (start < 0) start = frame
                t = (frame - start) / 1000f
            }
        }
    }
    return t
}

private fun DrawScope.line(a: Offset, b: Offset, color: Color, width: Float) =
    drawLine(color, a, b, strokeWidth = width, cap = StrokeCap.Round)

private fun DrawScope.poly(points: List<Offset>, color: Color) {
    val path = Path()
    points.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
    path.close()
    drawPath(path, color)
}

/**
 * 程序化骨骼小人：真走真动。步态摆臂屈膝、劳作弯腰挥臂、交谈
 * 手势点头、休息坐姿、病卧平躺、老年佝偻拄杖、妇人抱婴。
 * 服饰/发型/年龄/体型由 agent 决定，同一小人恒定外观。
 */
fun DrawScope.drawLittlePerson(
    cx: Float, groundY: Float, heightPx: Float,
    agent: Crowd.Agent, tSec: Float, facing: Float,
    shadowAlpha: Float = 0.3f
) {
    val pose = Crowd.pose(agent, tSec)
    val genes = WorldGen.genes(agent.seed, agent.stage)
    val h = heightPx * agent.stage.heightScale * genes.heightScale
    val w = agent.bodyWidth * genes.bodyWidth
    // fix-1404/L27: 礼服色唯一口径 CeremonyColors, 与真3D/Iso 同值 (HEAD 无 cloth 分档段)
    val ceremonyRobe = com.wanshi.game.cloth.CeremonyColors.robeArgb(agent.eventTag)
    val robeBase = if (ceremonyRobe != null) argb(ceremonyRobe)
        else argb(agent.role.robeArgb)
    val robe = Color(
        (robeBase.red * genes.robeShade).coerceIn(0f, 1f),
        (robeBase.green * genes.robeShade).coerceIn(0f, 1f),
        (robeBase.blue * genes.robeShade).coerceIn(0f, 1f))
    val trim = argb(com.wanshi.game.cloth.CeremonyColors.trimArgb(agent.eventTag)
        ?: agent.role.trimArgb)
    // 影子
    drawOval(Color.Black.copy(alpha = shadowAlpha),
        topLeft = Offset(cx - h * 0.22f * w, groundY - h * 0.03f),
        size = Size(h * 0.44f * w, h * 0.07f))

    if (agent.action == Crowd.CrowdAction.LIE) {
        // 病卧：平躺 + 薄被 + 呼吸起伏，看得见的病。
        val breathe = pose.bob * h
        drawRoundRect(Color(0xFF8A7A5A),
            topLeft = Offset(cx - h * 0.42f, groundY - h * 0.16f),
            size = Size(h * 0.84f, h * 0.15f), cornerRadius = CornerRadius(h * 0.06f))
        drawRoundRect(Color(0xFF5A6A72),
            topLeft = Offset(cx - h * 0.30f, groundY - h * 0.20f - breathe),
            size = Size(h * 0.62f, h * 0.13f), cornerRadius = CornerRadius(h * 0.06f))
        drawCircle(Palette.Skin, h * 0.085f, Offset(cx - h * 0.40f, groundY - h * 0.14f))
        drawArc(argb(agent.stage.hairArgb), 90f, 180f, true,
            topLeft = Offset(cx - h * 0.485f, groundY - h * 0.225f),
            size = Size(h * 0.17f, h * 0.17f))
        return
    }

    val bob = pose.bob * h
    val hipY = groundY - h * 0.46f - bob + pose.hipDrop * h * 0.32f
    val hip = Offset(cx, hipY)
    val shoulder = Offset(
        cx + facing * pose.torsoLean * h * 0.30f,
        hipY - h * 0.30f + pose.torsoLean * h * 0.10f
    )
    val headC = Offset(
        shoulder.x + facing * (0.03f + pose.headNod) * h,
        shoulder.y - h * 0.145f
    )
    val headR = h * 0.088f
    val legColor = robe.copy(alpha = 0.82f)

    fun limb(root: Offset, swing: Float, bend: Float, len1: Float, len2: Float,
             color: Color, width: Float): Offset {
        val mid = Offset(
            root.x + sin(swing.toDouble()).toFloat() * len1 * facing,
            root.y + cos(swing.toDouble()).toFloat() * len1
        )
        val endSwing = swing - bend
        val end = Offset(
            mid.x + sin(endSwing.toDouble()).toFloat() * len2 * facing,
            mid.y + cos(endSwing.toDouble()).toFloat() * len2
        )
        line(root, mid, color, width)
        line(mid, end, color, width * 0.85f)
        return end
    }

    // 腿（袍摆之下可见，行走屈膝）
    val footL = limb(Offset(cx - h * 0.055f * w, hipY), pose.legSwingL, pose.kneeL,
        h * 0.24f, h * 0.22f, legColor, h * 0.075f * w)
    val footR = limb(Offset(cx + h * 0.055f * w, hipY), pose.legSwingR, pose.kneeR,
        h * 0.24f, h * 0.22f, legColor, h * 0.075f * w)
    drawCircle(Color(0xFF2A2A2A), h * 0.035f, footL)
    drawCircle(Color(0xFF2A2A2A), h * 0.035f, footR)

    // 袍身（梯形袍摆 + 衣襟 + 腰带）
    val hemY = groundY - h * 0.17f - bob + pose.hipDrop * h * 0.2f
    val hemHalf = h * 0.17f * w * (if (agent.role == Crowd.Role.WOMAN) 1.25f else 1f)
    poly(listOf(
        Offset(shoulder.x - h * 0.11f * w, shoulder.y),
        Offset(shoulder.x + h * 0.11f * w, shoulder.y),
        Offset(cx + hemHalf, hemY),
        Offset(cx - hemHalf, hemY)
    ), robe)
    line(Offset(shoulder.x, shoulder.y + h * 0.02f),
        Offset(cx + facing * h * 0.03f, hipY), trim, h * 0.022f)
    line(Offset(cx - h * 0.12f * w, hipY - h * 0.03f),
        Offset(cx + h * 0.12f * w, hipY - h * 0.03f), trim, h * 0.045f)

    // 手臂（宽袖 + 手）
    val handL = limb(Offset(shoulder.x - h * 0.10f * w, shoulder.y + h * 0.02f),
        pose.armSwingL, pose.elbowL, h * 0.19f, h * 0.17f, robe, h * 0.085f * w)
    val handR = limb(Offset(shoulder.x + h * 0.10f * w, shoulder.y + h * 0.02f),
        pose.armSwingR, pose.elbowR, h * 0.19f, h * 0.17f, robe, h * 0.085f * w)
    drawCircle(Palette.Skin, h * 0.034f, handL)
    drawCircle(Palette.Skin, h * 0.034f, handR)

    // 老者拄杖
    if (agent.stage == Crowd.LifeStage.OLD) {
        line(handR, Offset(handR.x + facing * h * 0.05f, groundY),
            Palette.Wood, h * 0.028f)
    }
    // 妇人抱婴（襁褓 + 小头）
    if (agent.hasBaby) {
        val bundle = Offset(shoulder.x + facing * h * 0.10f, shoulder.y + h * 0.20f)
        drawOval(Color(0xFFF0D9D0), topLeft = Offset(bundle.x - h * 0.09f, bundle.y - h * 0.06f),
            size = Size(h * 0.18f, h * 0.13f))
        drawCircle(Palette.Skin, h * 0.042f,
            Offset(bundle.x + facing * h * 0.05f, bundle.y - h * 0.055f))
    }
    // 头 + 发型/帽饰（身份区分）
    drawOval(argb(genes.skinArgb), topLeft = Offset(headC.x - headR * genes.faceWidth, headC.y - headR), size = Size(headR * 2 * genes.faceWidth, headR * 2))
    val hair = argb(agent.stage.hairArgb)
    when (agent.role.hat) {
        "斗笠" -> {
            drawOval(Color(0xFFC9A85A), topLeft = Offset(headC.x - headR * 1.9f, headC.y - headR * 0.75f),
                size = Size(headR * 3.8f, headR * 0.75f))
            drawArc(Color(0xFFB8984A), 180f, 180f, true,
                topLeft = Offset(headC.x - headR * 0.8f, headC.y - headR * 1.15f),
                size = Size(headR * 1.6f, headR * 1.1f))
        }
        "光头" -> drawArc(hair.copy(alpha = 0.25f), 180f, 180f, true,
            topLeft = Offset(headC.x - headR, headC.y - headR), size = Size(headR * 2, headR * 2))
        "官帽" -> {
            drawRect(Color(0xFF2A2A32), topLeft = Offset(headC.x - headR * 0.95f, headC.y - headR * 1.5f),
                size = Size(headR * 1.9f, headR * 0.85f))
            line(Offset(headC.x - headR * 1.7f, headC.y - headR * 1.1f),
                Offset(headC.x + headR * 1.7f, headC.y - headR * 1.1f), Color(0xFF2A2A32), headR * 0.32f)
        }
        "儒巾", "幞头" -> drawArc(Color(0xFF3A4550), 180f, 180f, true,
            topLeft = Offset(headC.x - headR * 1.02f, headC.y - headR * 1.25f),
            size = Size(headR * 2.04f, headR * 1.7f))
        "总角" -> {
            drawArc(hair, 180f, 180f, true, topLeft = Offset(headC.x - headR, headC.y - headR),
                size = Size(headR * 2, headR * 2))
            drawCircle(hair, headR * 0.42f, Offset(headC.x - headR * 0.85f, headC.y - headR * 0.8f))
            drawCircle(hair, headR * 0.42f, Offset(headC.x + headR * 0.85f, headC.y - headR * 0.8f))
        }
        else -> { // 发髻/道髻/束发/白发
            drawArc(hair, 180f, 180f, true, topLeft = Offset(headC.x - headR, headC.y - headR),
                size = Size(headR * 2, headR * 2))
            drawCircle(hair, headR * 0.45f, Offset(headC.x, headC.y - headR * 1.05f))
            if (agent.role == Crowd.Role.CULTIVATOR) {
                line(Offset(headC.x, headC.y - headR * 1.05f),
                    Offset(headC.x + headR * 0.9f, headC.y - headR * 1.5f),
                    Palette.Gold, headR * 0.16f)
            }
        }
    }
    // 眼（朝向侧）
    drawCircle(Color(0xFF2A2A2A), headR * 0.11f,
        Offset(headC.x + facing * headR * 0.42f * genes.eyeSpacing, headC.y + headR * 0.08f))
    if (genes.beard) {
        drawArc(argb(genes.hairArgb), 15f, 150f, true,
            topLeft = Offset(headC.x - headR * 0.8f, headC.y - headR * 0.2f),
            size = Size(headR * 1.6f, headR * 1.7f))
    }
}

enum class SceneKind { CITY, TOWN, MARKET, SECT, FIELD, WATER, MOUNTAIN, VILLAGE }

fun sceneKindOf(location: String): SceneKind = when {
    location.contains("坊市") || location.contains("古观") || location.contains("宗") -> SceneKind.SECT
    location.contains("集市") -> SceneKind.MARKET
    location.contains("临江府") || location.contains("县") || location.contains("京") -> SceneKind.CITY
    location.contains("镇") -> SceneKind.TOWN
    location.contains("村") -> SceneKind.VILLAGE
    location.contains("渔港") || location.contains("溪") || location.contains("江") -> SceneKind.WATER
    location.contains("田地") || location.contains("田") -> SceneKind.FIELD
    location.contains("山") || location.contains("林") -> SceneKind.MOUNTAIN
    else -> SceneKind.TOWN
}

/**
 * 程序化场景：天空/日月/云/远山/建筑群/街道/水面/田野随地点种子
 * 生成，昼夜光影与天气粒子连续变化。建筑窗火入夜渐亮、灯笼摇曳。
 */
@Composable
fun ProceduralSceneFlat(
    state: GameState, tSec: Float, modifier: Modifier = Modifier,
    crowdTier: Int = 3, highlightSeed: Int? = null,
    onCrowdTap: (Crowd.Agent) -> Unit = {}
) {
    val agents = remember(state.location, state.year, state.month, state.day, state.hour, crowdTier) {
        Crowd.agents(state, crowdTier)
    }
    Canvas(modifier.pointerInput(agents) {
        detectTapGestures { tap ->
            val nx = tap.x / size.width; val ny = tap.y / size.height
            val hit = agents.minByOrNull { a ->
                val p = Crowd.posAt(a, tSec)
                val dx = p.x - nx; val dy = p.y - ny
                dx * dx + dy * dy
            }
            if (hit != null) {
                val p = Crowd.posAt(hit, tSec)
                val dx = p.x - nx; val dy = p.y - ny
                if (dx * dx + dy * dy < 0.012f) onCrowdTap(hit)
            }
        }
    }) {
        val w = size.width; val h = size.height
        val fracHour = SceneDynamics.fractionalHour(state.hour, state.minute, tSec)
        val light = SceneDynamics.lightAt(fracHour)
        val weather = Weather.of(state)
        val season = Seasons.of(state).season
        val kind = sceneKindOf(state.location)
        val seedBase = state.location.hashCode()
        fun hash(k: Int) = SceneDynamics.hash01(seedBase + k * 104729)

        // 天空：昼夜渐变
        val skyTop = argb(SceneDynamics.lerpArgb(0xFF7AB0D8, 0xFF0A1428,
            (light.tintAlpha * 1.9f).coerceIn(0f, 1f)))
        val skyBot = argb(SceneDynamics.lerpArgb(0xFFF0DCC0, 0xFF2A3448,
            (light.tintAlpha * 1.7f).coerceIn(0f, 1f)))
        drawRect(Brush.verticalGradient(listOf(skyTop, skyBot)), size = size)
        // 星光
        if (light.stars > 0.05f) {
            for (i in 0 until 60) {
                val tw = 0.5f + 0.5f * sin((tSec * 2.2f + i * 1.7f).toDouble()).toFloat()
                drawCircle(Color.White.copy(alpha = light.stars * tw * 0.8f),
                    1.4f + hash(i) * 1.6f,
                    Offset(hash(i + 100) * w, hash(i + 200) * h * 0.4f))
            }
        }
        // 日/月光晕 + 本体（东升西落）
        val sunY = h * (0.34f - light.sunGlow * 0.20f)
        val sunC = Offset(light.sunX * w, sunY)
        val glowColor = if (light.sunWarmth > 0.4f) Color(0xFFFFB060) else Color(0xFFFFE8B0)
        drawCircle(glowColor.copy(alpha = 0.20f * light.sunGlow), h * 0.30f, sunC)
        drawCircle(glowColor.copy(alpha = 0.35f * light.sunGlow), h * 0.17f, sunC)
        if (light.stars > 0.5f) {
            drawCircle(Color(0xFFF4F0E0), h * 0.045f, sunC)
            drawCircle(skyTop, h * 0.04f, Offset(sunC.x + h * 0.025f, sunC.y - h * 0.012f))
        } else {
            drawCircle(Color(0xFFFFE0A0).copy(alpha = 0.55f + 0.45f * light.sunGlow),
                h * 0.05f, sunC)
        }
        // 云（横漂）
        for (i in 0 until 5) {
            val cx = SceneDynamics.mistX(seedBase + i * 17, tSec * 3f) * w
            val cy = h * (0.07f + hash(i + 300) * 0.16f)
            val cw = w * (0.16f + hash(i + 400) * 0.14f)
            val cloudAlpha = 0.35f - light.tintAlpha * 0.35f
            for (j in 0 until 3) {
                drawOval(Color.White.copy(alpha = cloudAlpha.coerceAtLeast(0.06f)),
                    topLeft = Offset(cx + j * cw * 0.28f - cw / 2, cy + j * 3f),
                    size = Size(cw * 0.55f, h * 0.045f))
            }
        }
        // 远山两层（种子山脊，雪顶/季节色）
        fun ridge(baseY: Float, amp: Float, color: Color, snow: Boolean) {
            val pts = mutableListOf(Offset(0f, baseY))
            for (i in 0..10) {
                val x = w * i / 10f
                val peak = baseY - amp * (0.35f + hash(i * 7 + baseY.toInt()) * 0.85f)
                pts += Offset(x, peak)
            }
            pts += Offset(w, baseY)
            poly(pts, color)
            if (snow) {
                for (i in 1..9) {
                    val p = pts[i]
                    poly(listOf(
                        Offset(p.x - w * 0.022f, p.y + amp * 0.16f), p,
                        Offset(p.x + w * 0.022f, p.y + amp * 0.16f)
                    ), Color.White.copy(alpha = 0.85f))
                }
            }
        }
        val winter = season == Seasons.Season.WINTER || weather == Weather.Kind.SNOW
        ridge(h * 0.52f, h * 0.20f,
            argb(SceneDynamics.lerpArgb(0xFF8AA8A0, 0xFF1E2A38, light.tintAlpha * 1.6f)), winter)
        ridge(h * 0.60f, h * 0.15f,
            argb(SceneDynamics.lerpArgb(0xFF5A7A68, 0xFF16202A, light.tintAlpha * 1.6f)), false)

        // 地面/街道
        val groundY = h * 0.60f
        drawRect(Brush.verticalGradient(listOf(
            argb(SceneDynamics.lerpArgb(0xFF9A8A6E, 0xFF2A2E33, light.tintAlpha * 1.5f)),
            argb(SceneDynamics.lerpArgb(0xFF6E6048, 0xFF14181C, light.tintAlpha * 1.5f))
        ), startY = groundY, endY = h), topLeft = Offset(0f, groundY), size = Size(w, h - groundY))
        if (winter) drawRect(Color.White.copy(alpha = 0.28f),
            topLeft = Offset(0f, groundY), size = Size(w, h - groundY))
        if (kind == SceneKind.FIELD) {
            // 田垄透视线 + 作物行（季节色）
            val crop = when (season) {
                Seasons.Season.SPRING -> Color(0xFF7AB87A)
                Seasons.Season.SUMMER -> Color(0xFF4A8A4A)
                Seasons.Season.AUTUMN -> Color(0xFFD8A84A)
                Seasons.Season.WINTER -> Color(0xFFB8B4A4)
            }
            for (i in 0..8) {
                val xTop = w * (0.08f + i * 0.105f)
                line(Offset(xTop, groundY + h * 0.03f),
                    Offset(w * 0.5f + (xTop - w * 0.5f) * 1.9f, h),
                    crop.copy(alpha = 0.55f), 3f)
            }
        }

        // 建筑群（种子生成：宽高/墙色/屋顶/窗火/灯笼）
        val buildingCount = when (kind) {
            SceneKind.CITY -> 7; SceneKind.MARKET, SceneKind.TOWN -> 6
            SceneKind.SECT -> 4; SceneKind.VILLAGE, SceneKind.WATER -> 5
            SceneKind.FIELD -> 3; SceneKind.MOUNTAIN -> 2
        }
        // 建筑参数化生成：户型/层数/材质/新旧/贫富种子决定。
        val genBuildings = WorldGen.buildings(state.location,
            WorldGen.worldSeed(state.name + state.lifeNumber),
            Crowd.prosperity(state.location, 12, false), buildingCount)
        for ((i, gen) in genBuildings.withIndex()) {
            val bw = w * gen.width
            val bh = h * gen.height * (if (kind == SceneKind.CITY) 1.15f else 1f)
            val bx = w * gen.x + gen.lean * w
            val by = groundY + h * 0.035f
            val wallDim = argb(SceneDynamics.lerpArgb(gen.wallArgb,
                0xFF3A3E46, light.tintAlpha * 1.45f))
                .copy(alpha = 1f - gen.wear * 0.18f)
            drawRect(wallDim, topLeft = Offset(bx, by - bh), size = Size(bw, bh))
            // 木柱
            for (c in 0..2) {
                drawRect(Palette.Wood.copy(alpha = 0.85f),
                    topLeft = Offset(bx + bw * (0.08f + c * 0.42f), by - bh),
                    size = Size(bw * 0.045f, bh))
            }
            // 屋顶（瓦面梯形 + 屋脊 + 翘檐）
            val roofH = bh * 0.34f
            val roof = argb(SceneDynamics.lerpArgb(gen.roofArgb, 0xFF141A20,
                light.tintAlpha * 1.4f))
            poly(listOf(
                Offset(bx - bw * 0.10f, by - bh),
                Offset(bx + bw * 0.16f, by - bh - roofH),
                Offset(bx + bw * 0.84f, by - bh - roofH),
                Offset(bx + bw * 1.10f, by - bh)
            ), roof)
            if (winter) poly(listOf(
                Offset(bx + bw * 0.16f, by - bh - roofH),
                Offset(bx + bw * 0.84f, by - bh - roofH),
                Offset(bx + bw * 0.92f, by - bh - roofH * 0.72f),
                Offset(bx + bw * 0.08f, by - bh - roofH * 0.72f)
            ), Color.White.copy(alpha = 0.75f))
            line(Offset(bx + bw * 0.16f, by - bh - roofH),
                Offset(bx + bw * 0.84f, by - bh - roofH), Palette.Gold.copy(alpha = 0.5f), 2.5f)
            // 门 + 窗（夜里窗火摇曳）
            drawRect(Palette.Wood, topLeft = Offset(bx + bw * 0.42f, by - bh * 0.52f),
                size = Size(bw * 0.17f, bh * 0.52f))
            for (win in 0 until 2) {
                val wx = bx + bw * (0.14f + win * 0.58f)
                val wy = by - bh * 0.78f
                val lit = light.lantern * (0.7f + 0.3f * hash(i * 3 + win + 800))
                val flick = SceneDynamics.lanternFlicker(i * 2 + win, tSec)
                drawRect(
                    if (lit > 0.08f) Color(0xFFFFC060).copy(alpha = (0.25f + lit * 0.75f * flick).coerceIn(0f, 1f))
                    else Color(0xFF2A3440),
                    topLeft = Offset(wx, wy), size = Size(bw * 0.16f, bh * 0.20f))
                line(Offset(wx + bw * 0.08f, wy), Offset(wx + bw * 0.08f, wy + bh * 0.20f),
                    Palette.Wood, 1.6f)
            }
            // 灯笼（摇摆 + 光晕）
            if (kind != SceneKind.FIELD && kind != SceneKind.MOUNTAIN) {
                val sway = sin((tSec * 1.6f + i * 2.1f).toDouble()).toFloat() * bw * 0.03f
                val lx = bx + bw * 0.5f + sway
                val ly = by - bh * 0.62f
                line(Offset(bx + bw * 0.5f, by - bh), Offset(lx, ly - bh * 0.07f),
                    Color(0xFF2A2A2A), 1.6f)
                val flick = SceneDynamics.lanternFlicker(i, tSec)
                if (light.lantern > 0.05f) {
                    drawCircle(Color(0xFFFFA040).copy(alpha = 0.22f * light.lantern * flick),
                        bh * 0.20f, Offset(lx, ly))
                }
                drawOval(Color(0xFFC0392B).copy(alpha = 0.55f + 0.45f * light.lantern),
                    topLeft = Offset(lx - bw * 0.055f, ly - bh * 0.07f),
                    size = Size(bw * 0.11f, bh * 0.14f))
            }
            if (gen.hasSignboard) {
                drawRect(Color(0xFF1E2A24),
                    topLeft = Offset(bx + bw * 0.30f, by - bh * 0.92f),
                    size = Size(bw * 0.40f, bh * 0.14f))
                line(Offset(bx + bw * 0.36f, by - bh * 0.85f),
                    Offset(bx + bw * 0.64f, by - bh * 0.85f),
                    Palette.Gold.copy(alpha = 0.8f), 2f)
            }
            if (gen.wear > 0.55f) {
                line(Offset(bx + bw * 0.2f, by - bh * 0.7f),
                    Offset(bx + bw * 0.32f, by - bh * 0.3f),
                    Color.Black.copy(alpha = 0.35f), 1.6f)
            }
        }

        // 宗门牌坊 / 集市摊棚 / 水面 / 树木
        if (kind == SceneKind.SECT) {
            val gx = w * 0.5f; val gy = groundY + h * 0.04f
            for (s in listOf(-1f, 1f)) {
                drawRect(Palette.Vermilion,
                    topLeft = Offset(gx + s * w * 0.16f - w * 0.014f, gy - h * 0.30f),
                    size = Size(w * 0.028f, h * 0.30f))
            }
            drawRect(Palette.Wood, topLeft = Offset(gx - w * 0.21f, gy - h * 0.325f),
                size = Size(w * 0.42f, h * 0.028f))
            drawRect(Color(0xFF1E2A24), topLeft = Offset(gx - w * 0.075f, gy - h * 0.315f),
                size = Size(w * 0.15f, h * 0.055f))
            poly(listOf(
                Offset(gx - w * 0.24f, gy - h * 0.325f), Offset(gx - w * 0.10f, gy - h * 0.385f),
                Offset(gx + w * 0.10f, gy - h * 0.385f), Offset(gx + w * 0.24f, gy - h * 0.325f)
            ), Palette.RoofTile)
        }
        if (kind == SceneKind.MARKET) {
            for (i in 0 until 4) {
                val sx = w * (0.06f + i * 0.24f); val sy = groundY + h * 0.10f
                poly(listOf(
                    Offset(sx, sy), Offset(sx + w * 0.09f, sy - h * 0.055f),
                    Offset(sx + w * 0.18f, sy)
                ), if (i % 2 == 0) Palette.Vermilion else Palette.Jade)
                drawRect(Palette.Wood, topLeft = Offset(sx + w * 0.02f, sy),
                    size = Size(w * 0.14f, h * 0.045f))
            }
        }
        if (kind == SceneKind.WATER) {
            val wy = h * 0.86f
            drawRect(Brush.verticalGradient(listOf(
                Color(0xFF3A6A8A).copy(alpha = 0.85f), Color(0xFF1E3A4E).copy(alpha = 0.95f)
            ), startY = wy, endY = h), topLeft = Offset(0f, wy), size = Size(w, h - wy))
            val phase = SceneDynamics.waterPhase(tSec)
            for (i in 0 until 26) {
                val yy = wy + hash(i + 1000) * (h - wy) * 0.9f
                val xx = SceneDynamics.frac(hash(i + 1100) + phase * (0.4f + hash(i + 1200))) * w
                line(Offset(xx, yy), Offset(xx + w * 0.035f, yy),
                    Color(0xFFBFE0F0).copy(alpha = 0.35f + 0.3f * light.sunGlow), 2f)
            }
            // 灯火倒影
            if (light.lantern > 0.1f) {
                for (i in 0 until 6) {
                    val xx = w * (0.1f + i * 0.16f) +
                        sin((tSec * 2.4f + i).toDouble()).toFloat() * 4f
                    line(Offset(xx, wy + 4f), Offset(xx, h - 6f),
                        Color(0xFFFFA040).copy(alpha = 0.28f * light.lantern), 3.5f)
                }
            }
        }
        // 树（摇曳、季节色、雪冠）
        val treeColor = when (season) {
            Seasons.Season.SPRING -> Color(0xFF6AA86A)
            Seasons.Season.SUMMER -> Color(0xFF3E7A4A)
            Seasons.Season.AUTUMN -> Color(0xFFC97A3A)
            Seasons.Season.WINTER -> Color(0xFF5A6A62)
        }
        // 生态涌现的林木（年龄/寿命决定高度，枯立木灰败），非摆放
        val flora = Ecology.plants(state.location,
            WorldGen.worldSeed(state.name + state.lifeNumber),
            Relationships.absoluteDay(state), maxPlants = 26)
        for ((i, plant) in flora.withIndex()) {
            val tx = w * (plant.x / 18f)
            val ty = h * (0.56f + plant.y / 18f * 0.16f)
            val th = h * (0.03f + plant.height * 0.055f)
            val sway = sin((tSec * 1.1f + i * 1.9f).toDouble()).toFloat() * th * 0.03f
            line(Offset(tx, ty), Offset(tx + sway * 0.4f, ty - th * 0.55f), Palette.Wood, th * 0.07f)
            for (j in 0 until 4) {
                drawCircle((if (plant.stage == Ecology.Stage.DEAD) Color(0xFF8A8078) else treeColor).copy(alpha = 0.88f), th * (0.20f + hash(i + j + 1600) * 0.10f),
                    Offset(tx + sway + (hash(i * 4 + j + 1700) - 0.5f) * th * 0.55f,
                        ty - th * (0.62f + hash(i * 4 + j + 1800) * 0.30f)))
            }
            if (winter) drawCircle(Color.White.copy(alpha = 0.65f), th * 0.20f,
                Offset(tx + sway, ty - th * 0.88f))
        }

        // 送葬日角落墓碑（死亡看得见）
        val day = Seasons.absoluteDay(state.year, state.month, state.day)
        if (Crowd.dayEvent(state.location, day) == Crowd.DayEvent.FUNERAL) {
            val tx = w * 0.90f; val ty = h * 0.72f
            drawRoundRect(Color(0xFF8A8E94), topLeft = Offset(tx, ty - h * 0.075f),
                size = Size(w * 0.035f, h * 0.075f),
                cornerRadius = CornerRadius(w * 0.016f, w * 0.016f))
            drawRect(Color(0xFF6A6E74), topLeft = Offset(tx - w * 0.008f, ty - h * 0.012f),
                size = Size(w * 0.051f, h * 0.012f))
        }

        // 小人群（按纵深排序绘制，近大远小）
        val sorted = agents.map { it to Crowd.posAt(it, tSec) }.sortedBy { it.second.y }
        for ((agent, pos) in sorted) {
            val personH = h * (0.10f + (pos.y - 0.58f) * 0.30f)
            if (highlightSeed == agent.seed) {
                val pulse = 0.6f + 0.4f * sin((tSec * 4.0).toDouble()).toFloat()
                drawOval(Palette.Gold.copy(alpha = 0.75f * pulse),
                    topLeft = Offset(pos.x * w - personH * 0.34f, pos.y * h - personH * 0.05f),
                    size = Size(personH * 0.68f, personH * 0.14f),
                    style = Stroke(width = 3f))
                line(Offset(pos.x * w, pos.y * h - personH * 1.25f),
                    Offset(pos.x * w, pos.y * h - personH * 1.02f),
                    Palette.Gold, 3.5f)
            }
            drawLittlePerson(pos.x * w, pos.y * h, personH, agent, tSec, pos.facing,
                shadowAlpha = 0.12f + light.sunGlow * 0.22f)
        }

        // 季节色罩 + 昼夜色罩（统一光影模型）
        val (seasonTint, seasonAlpha) = SceneDynamics.seasonTint(season)
        drawRect(argb(seasonTint).copy(alpha = seasonAlpha), size = size)
        drawRect(argb(light.tintArgb).copy(alpha = light.tintAlpha * 0.55f), size = size)

        // 天气粒子（雨雪雾花瓣落叶萤火）
        val spec = SceneDynamics.particleSpec(weather, season, fracHour)
        when (spec.kind) {
            SceneDynamics.ParticleKind.RAIN -> {
                for (i in 0 until spec.count) {
                    val (px, py) = SceneDynamics.particlePos(i, tSec, spec.speed)
                    line(Offset(px * w, py * h),
                        Offset(px * w - 5f, py * h + h * 0.035f),
                        Color(0xFFBFD8E8).copy(alpha = spec.alpha), spec.size)
                }
            }
            SceneDynamics.ParticleKind.SNOW -> {
                for (i in 0 until spec.count) {
                    val (px, py) = SceneDynamics.particlePos(i, tSec, spec.speed)
                    drawCircle(Color.White.copy(alpha = spec.alpha),
                        spec.size * (0.6f + SceneDynamics.hash01(i + 50)),
                        Offset(px * w, py * h))
                }
            }
            SceneDynamics.ParticleKind.FOG -> {
                for (i in 0 until spec.count) {
                    val fx = SceneDynamics.mistX(seedBase + i * 31, tSec)
                    val fy = h * (0.30f + SceneDynamics.hash01(i + 60) * 0.5f)
                    drawOval(Color(0xFFE4E8E2).copy(alpha = spec.alpha),
                        topLeft = Offset(fx * w - w * 0.35f, fy),
                        size = Size(w * 0.7f, h * 0.10f))
                }
            }
            SceneDynamics.ParticleKind.PETAL, SceneDynamics.ParticleKind.LEAF -> {
                val color = if (spec.kind == SceneDynamics.ParticleKind.PETAL)
                    Color(0xFFF2C4D4) else Color(0xFFD89A4A)
                for (i in 0 until spec.count) {
                    val (px, py) = SceneDynamics.particlePos(i, tSec, spec.speed)
                    val rot = sin((tSec * 3f + i).toDouble()).toFloat()
                    drawOval(color.copy(alpha = spec.alpha),
                        topLeft = Offset(px * w, py * h),
                        size = Size(spec.size * (1.4f + rot * 0.6f), spec.size * 0.8f))
                }
            }
            SceneDynamics.ParticleKind.FIREFLY -> {
                for (i in 0 until spec.count) {
                    val (px, py) = SceneDynamics.particlePos(i, tSec, spec.speed)
                    val blink = 0.3f + 0.7f * (0.5f +
                        0.5f * sin((tSec * 2.6f + i * 2.3f).toDouble()).toFloat())
                    drawCircle(Color(0xFFE8F090).copy(alpha = spec.alpha * blink),
                        spec.size, Offset(px * w, py * h * 0.75f + h * 0.2f))
                }
            }
            SceneDynamics.ParticleKind.NONE -> {}
        }
    }
}

/** 程序化头像（种子恒定外观：肤色/发型/袍色）。 */
@Composable
fun ProceduralAvatar(seedText: String, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        val seed = seedText.hashCode()
        fun hash(k: Int) = SceneDynamics.hash01(seed + k * 7919)
        drawRect(Brush.verticalGradient(listOf(Color(0xFF2E5546), Color(0xFF16201C))))
        val robe = listOf(0xFF7A6A4A, 0xFF356B5B, 0xFF8A5A3A, 0xFF4A5A6A,
            0xFFB87A8A, 0xFFD8D2C0)[(hash(1) * 6).toInt().coerceIn(0, 5)]
        poly(listOf(
            Offset(s * 0.18f, s), Offset(s * 0.34f, s * 0.66f),
            Offset(s * 0.66f, s * 0.66f), Offset(s * 0.82f, s)
        ), argb(robe))
        line(Offset(s * 0.5f, s * 0.68f), Offset(s * 0.5f, s), Palette.Gold, s * 0.03f)
        drawCircle(Palette.Skin, s * 0.21f, Offset(s * 0.5f, s * 0.42f))
        val hair = if (hash(2) < 0.12f) Color(0xFFE8E8E8) else Color(0xFF1E1E24)
        drawArc(hair, 180f, 180f, true, topLeft = Offset(s * 0.29f, s * 0.21f),
            size = Size(s * 0.42f, s * 0.42f))
        drawCircle(hair, s * 0.09f, Offset(s * 0.5f, s * 0.20f))
        drawCircle(Color(0xFF2A2A2A), s * 0.022f, Offset(s * 0.43f, s * 0.44f))
        drawCircle(Color(0xFF2A2A2A), s * 0.022f, Offset(s * 0.57f, s * 0.44f))
        drawArc(Color(0xFF9B5140), 20f, 140f, false,
            topLeft = Offset(s * 0.42f, s * 0.46f), size = Size(s * 0.16f, s * 0.12f),
            style = Stroke(width = s * 0.018f))
    }
}

/** 场景入口：真等距 3D 低多边形（IsoScene），旧平面版保留为 Flat 备用。 */
@Composable
fun ProceduralScene(
    state: GameState, tSec: Float, modifier: Modifier = Modifier,
    crowdTier: Int = 3, highlightSeed: Int? = null,
    onCrowdTap: (Crowd.Agent) -> Unit = {},
    playerAgent: Crowd.Agent? = null, playerX: Float = 0.46f, playerY: Float = 0.86f,
    playerFacing: Float = 1f,
    onGroundTap: ((Float, Float) -> Unit)? = null,
    pathIso: List<Pair<Float, Float>> = emptyList(),
    playerSpeedMs: Float = 0f,
    camZoom: Float = 1f, camPanX: Float = 0f, camPanY: Float = 0f,
    camAzimuthDeg: Float = 0f, camPitch: Float = 0.5f,
    playerAltM: Float = 0f,
    onTransform: ((Float, Float, Float, Float) -> Unit)? = null,
    hudPanelOpen: Boolean = false
) = IsoProceduralScene(state, tSec, modifier, crowdTier, highlightSeed, onCrowdTap,
    playerAgent, playerX, playerY, playerFacing, onGroundTap, pathIso, playerSpeedMs,
    camZoom, camPanX, camPanY, camAzimuthDeg, camPitch, playerAltM, onTransform, hudPanelOpen)
