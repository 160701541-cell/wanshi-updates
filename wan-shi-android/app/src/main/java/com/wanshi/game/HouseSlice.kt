package com.wanshi.game

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 民居垂直切片 (house_minju_slice) 碰撞/门窗/室内判定纯逻辑。
 * 尺寸与 Blender 工程 build_house.py 同源: 面宽7.2m 进深5.4m 墙高3.0m
 * 台基0.45m 脊高5.25m 门洞1.2x2.1m(前墙中央) 窗1.2x1.1m。
 * 局部坐标: 原点=房屋中心地面, 前墙 z=-2.7, 门洞 x∈[-0.6,0.6]。
 * 墙体分段留真实门窗洞: 碰撞 AABB 只覆盖实体墙段, 门洞可通行进室内,
 * 窗下墙(高0.9m)阻挡、窗洞本身不作通行口。
 */
object HouseSlice {
    const val WIDTH = 7.2f
    const val DEPTH = 5.4f
    const val WALL_H = 3.0f
    const val FOUNDATION_H = 0.45f
    const val RIDGE_H = 5.25f
    const val DOOR_W = 1.2f
    const val DOOR_H = 2.1f
    const val ASSET_PATH = "models/house.glb"

    data class Aabb(val name: String, val minX: Float, val maxX: Float,
                    val minZ: Float, val maxZ: Float, val heightM: Float)

    /** 实体墙段碰撞盒 (门洞/窗洞不含在内)。 */
    val colliders: List<Aabb> = buildList {
        val hw = WIDTH / 2; val hd = DEPTH / 2; val t = 0.09f
        // 前墙 z=-hd: 段 [-3.6,-2.8][-1.6,-0.6][0.6,1.6][2.8,3.6] + 窗下墙
        for ((a, b) in listOf(-hw to -2.8f, -1.6f to -0.6f, 0.6f to 1.6f, 2.8f to hw))
            add(Aabb("wall_front", a, b, -hd - t, -hd + t, WALL_H))
        // 后墙 z=+hd: 无门, 段 [-3.6,-2.8][-1.6,1.6][2.8,3.6]
        for ((a, b) in listOf(-hw to -2.8f, -1.6f to 1.6f, 2.8f to hw))
            add(Aabb("wall_back", a, b, hd - t, hd + t, WALL_H))
        // 窗下墙 (前后各2, 高0.9m): 阻挡翻窗
        for (cx in listOf(-2.2f, 2.2f)) for (z in listOf(-hd, hd))
            add(Aabb("wall_below_window", cx - 0.6f, cx + 0.6f, z - t, z + t, 0.9f))
        // 侧墙 x=±hw: 窗洞 z∈[-0.55,0.55] 下墙高0.95
        for (x in listOf(-hw, hw)) {
            add(Aabb("wall_side", x - t, x + t, -hd, -0.55f, WALL_H))
            add(Aabb("wall_side", x - t, x + t, 0.55f, hd, WALL_H))
            add(Aabb("wall_side_below_window", x - t, x + t, -0.55f, 0.55f, 0.95f))
        }
        // 室内家具 (Kenney CC0 占地近似, 与 GLB 摆放同位)
        add(Aabb("furniture_bed", -3.4f, -1.6f, 1.1f, 2.3f, 0.75f))
        add(Aabb("furniture_table", -0.3f, 1.1f, -0.1f, 0.9f, 0.8f))
        add(Aabb("furniture_wardrobe", 2.5f, 3.5f, 1.6f, 2.4f, 1.9f))
        add(Aabb("furniture_stove", -3.5f, -2.5f, -2.3f, -1.3f, 1.0f))
    }

    /** 点是否在室内 (墙内净空, 不含墙厚)。 */
    fun isIndoors(localX: Float, localZ: Float): Boolean =
        abs(localX) < WIDTH / 2 - 0.18f && abs(localZ) < DEPTH / 2 - 0.18f

    /** 门洞通行判定: 前墙门洞范围内且门开启。 */
    fun canPassDoor(localX: Float, doorOpen: Boolean): Boolean =
        doorOpen && abs(localX) <= DOOR_W / 2 - 0.25f

    /** 门窗交互距离: 站在门前/窗前 1.6m 内可交互。 */
    fun nearDoor(localX: Float, localZ: Float): Boolean =
        abs(localX) <= 1.0f && localZ in -4.3f..-1.1f

    fun nearWindow(localX: Float, localZ: Float): Boolean =
        (abs(abs(localX) - 2.2f) <= 0.9f && abs(abs(localZ) - DEPTH / 2) <= 1.2f) ||
            (abs(abs(localX) - WIDTH / 2) <= 1.2f && abs(localZ) <= 0.9f)

    /**
     * 圆形角色 (半径 r) 与墙体 AABB 碰撞推出: 返回修正后局部坐标。
     * 门关闭时门洞加临时碰撞盒; 开启时可穿门洞进室内。
     */
    fun resolveCollision(localX: Float, localZ: Float, radius: Float = 0.32f,
                         doorOpen: Boolean = true): Pair<Float, Float> {
        var x = localX; var z = localZ
        val boxes = if (doorOpen) colliders else colliders + Aabb(
            "door_closed", -DOOR_W / 2, DOOR_W / 2,
            -DEPTH / 2 - 0.09f, -DEPTH / 2 + 0.09f, DOOR_H)
        repeat(2) {
            for (b in boxes) {
                val cx = min(max(x, b.minX), b.maxX)
                val cz = min(max(z, b.minZ), b.maxZ)
                val dx = x - cx; val dz = z - cz
                val d2 = dx * dx + dz * dz
                if (d2 >= radius * radius) continue
                if (d2 > 1e-8f) {
                    val d = kotlin.math.sqrt(d2)
                    x = cx + dx / d * radius; z = cz + dz / d * radius
                } else {
                    // 圆心在盒内: 沿最小穿透轴推出
                    val left = x - b.minX; val right = b.maxX - x
                    val near = z - b.minZ; val far = b.maxZ - z
                    when (minOf(left, right, near, far)) {
                        left -> x = b.minX - radius
                        right -> x = b.maxX + radius
                        near -> z = b.minZ - radius
                        else -> z = b.maxZ + radius
                    }
                }
            }
        }
        return x to z
    }
}
