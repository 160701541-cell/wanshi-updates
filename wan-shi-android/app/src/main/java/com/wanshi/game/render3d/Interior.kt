package com.wanshi.game.render3d

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 室内无缝进出 (施工线26): 推门走进不换场景。
 * 根因: VillageMesh.house() 墙体是整块实心 box, 门只是贴在墙面的装饰,
 * 屋内无空间、无门洞、无碰撞开口 -> 玩家进不去。
 * 本模块纯逻辑无 Android 依赖:
 *  - 墙体分段: 南墙留门洞 (宽1.06m 高1.92m 与现有槅扇门同尺寸), 其余三面整墙
 *  - 碰撞: 墙段 AABB (房屋局部坐标), 门洞处放行; 门关时门洞封堵, 推门开启
 *  - 室内判定: 局部坐标在墙内 -> 屋顶/南墙淡出 (复用 BuildingPart faded), 室内光照档
 *  - 家具按贫富生成清单 (床/桌/灶/柜), 位置避开门洞通道
 */
object Interior {
    const val DOOR_W = 1.06f
    const val DOOR_H = 1.92f
    const val WALL_T = 0.24f          // 墙厚 m
    const val FLOOR_Y = 0.36f         // 与 house() 台基顶一致
    const val OPEN_RADIUS_M = 1.6f    // 走到门前自动推门距离
    const val PLAYER_R = 0.32f

    data class HouseSpec(val cx: Float, val cz: Float, val yaw: Float,
                         val w: Float, val d: Float, val wallH: Float, val wealth: Int)

    /** 房屋局部坐标: lx 横向, lz 纵向 (南为 +), 与 VillageMesh.house L() 同约定。 */
    fun toLocal(s: HouseSpec, wx: Float, wz: Float): Pair<Float, Float> {
        val dx = wx - s.cx; val dz = wz - s.cz
        val co = cos(s.yaw); val si = sin(s.yaw)
        return (dx * co - dz * si) to (dx * si + dz * co)
    }
    fun toWorld(s: HouseSpec, lx: Float, lz: Float): Pair<Float, Float> {
        val co = cos(s.yaw); val si = sin(s.yaw)
        return (s.cx + lx * co + lz * si) to (s.cz - lx * si + lz * co)
    }

    fun isInside(s: HouseSpec, wx: Float, wz: Float): Boolean {
        val (lx, lz) = toLocal(s, wx, wz)
        return abs(lx) < s.w / 2 - WALL_T && abs(lz) < s.d / 2 - WALL_T
    }

    /** 门洞中心世界坐标 (南墙中央)。 */
    fun doorWorld(s: HouseSpec): Pair<Float, Float> = toWorld(s, 0f, s.d / 2)

    /** 门状态: 玩家/NPC 在门前 OPEN_RADIUS 内自动开, 离开 2.5m 外关 (迟滞防抖)。 */
    fun doorOpen(s: HouseSpec, wx: Float, wz: Float, wasOpen: Boolean): Boolean {
        val (dx, dz) = doorWorld(s)
        val dist2 = (wx - dx) * (wx - dx) + (wz - dz) * (wz - dz)
        return if (wasOpen) dist2 < 2.5f * 2.5f else dist2 < OPEN_RADIUS_M * OPEN_RADIUS_M
    }

    /**
     * 碰撞解算: 给定目标世界坐标, 推出墙外 (门洞+门开时放行)。
     * 返回修正后坐标; 通道内 (|lx|<DOOR_W/2-PLAYER_R 且 lz 在南墙带) 不阻挡。
     */
    fun collide(s: HouseSpec, wx: Float, wz: Float, doorIsOpen: Boolean): Pair<Float, Float> {
        val (lx, lz) = toLocal(s, wx, wz)
        val hw = s.w / 2; val hd = s.d / 2
        if (abs(lx) > hw + PLAYER_R || abs(lz) > hd + PLAYER_R) return wx to wz
        val inDoorway = doorIsOpen && abs(lx) < DOOR_W / 2 - PLAYER_R * 0.4f &&
            lz > hd - WALL_T - PLAYER_R && lz < hd + PLAYER_R
        if (inDoorway) return wx to wz
        // 墙带内: 沿穿透最浅轴推出 (内侧推回室内, 外侧推回室外, 不瞬移穿墙)
        val penX = hw + PLAYER_R - abs(lx)
        val penZ = hd + PLAYER_R - abs(lz)
        val inside = abs(lx) < hw - WALL_T && abs(lz) < hd - WALL_T
        if (inside) return wx to wz  // 已在室内自由走 (家具碰撞另算)
        val (nlx, nlz) = if (penX < penZ)
            (if (lx >= 0) hw + PLAYER_R else -hw - PLAYER_R) to lz
        else lx to (if (lz >= 0) hd + PLAYER_R else -hd - PLAYER_R)
        return toWorld(s, nlx, nlz)
    }

    /**
     * building-0033: 点是否被墙体/家具阻挡 (供 VillageWalk.slideMove 的
     * blocked 谓词四向采样, 采样半径已含角色半径, 此处按点判)。
     * 此前 collide/isInside/doorOpen 零调用方, 墙体分段留洞只是几何,
     * 玩家仍可穿墙 (PathSpeed.isBlocked 只判地形格, 不含房屋墙段)。
     * 门洞: 门开 (近门自动开, doorOpen 同口径) 且 |lx|<DOOR_W/2 放行,
     * 无缝进出不换场景; 窗为墙面纸面无洞, 墙带整段阻挡防翻窗穿模。
     * 家具 AABB 同判, 室内不再穿床穿柜 (collide 旧注释"家具另算"补齐)。
     */
    fun isWallBlocked(s: HouseSpec, wx: Float, wz: Float): Boolean {
        val (lx, lz) = toLocal(s, wx, wz)
        val hw = s.w / 2; val hd = s.d / 2
        if (abs(lx) > hw || abs(lz) > hd) return false
        val inWallBand = abs(lx) > hw - WALL_T || abs(lz) > hd - WALL_T
        if (inWallBand) {
            val inDoorway = lz > hd - WALL_T && abs(lx) < DOOR_W / 2 &&
                doorOpen(s, wx, wz, false)
            return !inDoorway
        }
        return furniture(s).any { f ->
            abs(lx - f.lx) < f.sx / 2 && abs(lz - f.lz) < f.sz / 2
        }
    }

    /** 任一栋阻挡 (远栋先以中心距粗筛, 防每步全村求解)。 */
    fun anyHouseBlocked(specs: List<HouseSpec>, wx: Float, wz: Float): Boolean =
        specs.any { s ->
            val dx = wx - s.cx; val dz = wz - s.cz
            val r = maxOf(s.w, s.d) / 2 + 1f
            dx * dx + dz * dz < r * r && isWallBlocked(s, wx, wz)
        }

    /** 室内渲染档: 在屋内时屋顶+南墙淡出, 室内补暖光; 屋外全不透明。 */
    data class RenderMode(val roofAlpha: Float, val southWallAlpha: Float, val interiorLight: Float)
    fun renderMode(s: HouseSpec, wx: Float, wz: Float): RenderMode =
        if (isInside(s, wx, wz)) RenderMode(0.12f, 0.25f, 1.0f)
        else RenderMode(1f, 1f, 0.35f)

    data class Furniture(val kind: String, val lx: Float, val lz: Float,
                         val sx: Float, val sy: Float, val sz: Float)

    /** 家具按贫富: 赤贫草席+灶, 贫加床桌, 殷实加柜屏风, 富加书案博古架。避开门洞通道(|lx|<0.9,lz>0)。 */
    fun furniture(s: HouseSpec): List<Furniture> {
        val hw = s.w / 2 - 0.7f; val hd = s.d / 2 - 0.7f
        val list = mutableListOf(
            Furniture("灶台", -hw, -hd, 1.1f, 0.75f, 0.9f),
            Furniture("草席", hw, -hd, 1.9f, 0.12f, 1.0f),
        )
        if (s.wealth >= 1) list += listOf(
            Furniture("木床", hw, -hd + 0.2f, 2.0f, 0.55f, 1.1f),
            Furniture("方桌", -hw + 0.4f, 0.2f, 1.0f, 0.75f, 1.0f),
            Furniture("条凳", -hw + 0.4f, 1.0f, 1.2f, 0.45f, 0.35f),
        )
        if (s.wealth >= 2) list += listOf(
            Furniture("衣柜", -hw, -0.6f, 0.6f, 1.9f, 1.4f),
            Furniture("屏风", 1.6f, -0.4f, 1.6f, 1.7f, 0.08f),
            Furniture("水缸", hw, 0.6f, 0.7f, 0.8f, 0.7f),
        )
        if (s.wealth >= 3) list += listOf(
            Furniture("书案", hw - 0.3f, -0.8f, 1.6f, 0.8f, 0.7f),
            Furniture("博古架", 0f, -hd, 2.2f, 1.9f, 0.4f),
            Furniture("太师椅", -1.8f, 0.4f, 0.65f, 1.0f, 0.6f),
        )
        // fix-1404 补 line-interior patch.diff 漏掉的家具钳制(D2): AABB 整类钳进墙内
        // (赤贫草席2.35>2.1 / 贫户木床3.55>3.25 曾穿墙)。maxOf(0f,..) 防家具宽于
        // 屋内净宽时 coerceIn(min>max) 抛 IllegalArgumentException 闪退: 此时居中,
        // 仍出墙由 InteriorWiringTest 判红暴露, 不静默吞掉。
        return list.map { f ->
            val mx = maxOf(0f, s.w / 2 - f.sx / 2 - 0.05f)
            val mz = maxOf(0f, s.d / 2 - f.sz / 2 - 0.05f)
            f.copy(lx = f.lx.coerceIn(-mx, mx), lz = f.lz.coerceIn(-mz, mz))
        }
    }
}
