package com.wanshi.game.ui

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 视野死角处理 (2026-12-17 用户追加): 镜头防穿墙自动拉近抬高、
 * 遮挡建筑半透明判定、目标标记透视投影。纯逻辑可单测, 控制器只执行。
 */
object Occlusion {

    data class Aabb(val id: Int, val cx: Float, val cz: Float,
                    val halfW: Float, val halfD: Float, val heightM: Float)

    /** 线段与 AABB(地面到 heightM) 相交参数 t(0..1), 不交回 null。Slab 法。 */
    fun segmentHitT(x0: Double, y0: Double, z0: Double,
                    x1: Double, y1: Double, z1: Double,
                    b: Aabb, expandM: Float = 0f): Double? {
        val minX = b.cx - b.halfW - expandM; val maxX = b.cx + b.halfW + expandM
        val minZ = b.cz - b.halfD - expandM; val maxZ = b.cz + b.halfD + expandM
        val minY = 0.0; val maxY = b.heightM + expandM
        var tNear = 0.0; var tFar = 1.0
        fun slab(o: Double, d: Double, lo: Double, hi: Double): Boolean {
            if (abs(d) < 1e-9) return o in lo..hi
            var t1 = (lo - o) / d; var t2 = (hi - o) / d
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tNear = max(tNear, t1); tFar = min(tFar, t2)
            return tNear <= tFar
        }
        if (!slab(x0, x1 - x0, minX.toDouble(), maxX.toDouble())) return null
        if (!slab(y0, y1 - y0, minY, maxY.toDouble())) return null
        if (!slab(z0, z1 - z0, minZ.toDouble(), maxZ.toDouble())) return null
        return tNear
    }

    /**
     * 相机防穿墙: 期望机位在建筑内/视线穿建筑时, 沿注视点->相机拉近到墙前,
     * 不钻墙、不陡抬(camera-third 抬高封顶注视点+2.2m, 挡视线靠半透明)。
     */
    fun resolveCamera(rig: ThirdPersonCamera.Rig, buildings: List<Aabb>): ThirdPersonCamera.Rig {
        var bestT: Double? = null; var bestB: Aabb? = null
        for (b in buildings) {
            // 注视点在玩家前方, 从注视点向相机查; t 太小说明建筑贴玩家, 交给半透明处理
            val t = segmentHitT(rig.lookX, rig.lookY, rig.lookZ,
                rig.camX, rig.camY, rig.camZ, b, expandM = 0.9f) ?: continue
            if (t < 0.12) continue
            if (bestT == null || t < bestT) { bestT = t; bestB = b }
        }
        val tHit = bestT ?: return rig
        val b = bestB ?: return rig
        val dx = rig.camX - rig.lookX; val dy = rig.camY - rig.lookY; val dz = rig.camZ - rig.lookZ
        val fullLen = sqrt(dx * dx + dz * dz).coerceAtLeast(0.001)
        // 仰望看天(pitchDeg<0)时只沿视线拉近、不抬高: 旧逻辑把镜头抬到檐口上方,
        // 一抬头就被碰撞顶回俯视,头顶天空永远看不见。最小距离也放宽防贴脸跳变。
        val lookingUp = rig.pitchDeg < 0f
        val minDist = if (lookingUp) 1.6 else 3.4
        val minT = (minDist / fullLen).coerceAtMost(0.9)
        // camera-fix-1047: minDist 防贴脸不得越过墙面入射点 tHit——旧 max(tHit-0.07,minT)
        // 在默认7.5m/16°下 minT=0.472>tHit=0.305, 把相机顶进屋内(camZ=0.80>墙面0.5,
        // camY=2.4249<屋高6.5, CI OcclusionTest 红实证); 抬高封顶+2.2 后靠抬高出屋已不成立,
        // 必须停在扩展墙面之前, minDist 只在墙外范围内生效。
        val t = max(tHit - 0.07, min(minT, tHit))
        val camX = rig.lookX + dx * t
        val camZ = rig.lookZ + dz * t
        // camera-third-0956: 拉近后只许小幅抬高(<=注视点+2.2m)防钻墙,
        // 旧+6.0m把16-22deg机位顶成陡俯(#240前景大屋占下半屏根因A);
        // 实在挡视线靠已有 occluderIds 半透明, 不靠抬相机。
        val camY = if (lookingUp) max(rig.lookY + dy * t, 0.45)
        else min(max(rig.lookY + dy * t, 0.45), rig.lookY + 2.2)
        return rig.copy(camX = camX, camY = camY, camZ = camZ)
    }

    /** 挡在玩家与相机之间的建筑 id 集: 这些整栋半透明。 */
    fun occluderIds(playerX: Float, playerZ: Float, playerAltM: Float,
                    rig: ThirdPersonCamera.Rig, buildings: List<Aabb>): Set<Int> {
        val out = HashSet<Int>()
        for (b in buildings) {
            // 玩家就在该建筑占地内时不淡化自己所在建筑(院内看房是正常画面)
            if (abs(playerX - b.cx) < b.halfW && abs(playerZ - b.cz) < b.halfD) continue
            var t = segmentHitT(playerX.toDouble(), playerAltM + 1.5, playerZ.toDouble(),
                rig.camX, rig.camY, rig.camZ, b, expandM = 1.4f)
            if (t != null && t <= 0.0) {
                // 起笔落在扩展边距内但玩家实际在屋外: 退回真实 AABB 重算入射 t。
                t = segmentHitT(playerX.toDouble(), playerAltM + 1.5, playerZ.toDouble(),
                    rig.camX, rig.camY, rig.camZ, b)
            }
            if (t != null && t in 0.03..0.97) out.add(b.id)
        }
        return out
    }

    /**
     * 世界点 -> 屏幕归一化坐标(0..1), 目标标记透视用: HUD 层绘制, 建筑挡不住。
     * 在相机后方回 null; 超出画面时钳到边缘(调用方画边缘指示)。
     */
    fun project(wx: Double, wy: Double, wz: Double,
                rig: ThirdPersonCamera.Rig, aspect: Double): Pair<Float, Float>? {
        var fx = rig.lookX - rig.camX; var fy = rig.lookY - rig.camY; var fz = rig.lookZ - rig.camZ
        val fl = sqrt(fx * fx + fy * fy + fz * fz); if (fl == 0.0) return null
        fx /= fl; fy /= fl; fz /= fl
        var rx = -fz; val ry = 0.0; var rz = fx
        val rl = sqrt(rx * rx + rz * rz); if (rl == 0.0) return null
        rx /= rl; rz /= rl
        val ux = ry * fz - rz * fy; val uy = rz * fx - rx * fz; val uz = rx * fy - ry * fx
        val px = wx - rig.camX; val py = wy - rig.camY; val pz = wz - rig.camZ
        val depth = px * fx + py * fy + pz * fz
        if (depth <= 0.1) return null
        val tanHalf = tan(Math.toRadians(ThirdPersonCamera.FOV_DEG / 2))
        val ndcX = (px * rx + py * ry + pz * rz) / (depth * tanHalf * aspect)
        val ndcY = (px * ux + py * uy + pz * uz) / (depth * tanHalf)
        val sx = ((ndcX + 1) / 2).toFloat().coerceIn(0.03f, 0.97f)
        val sy = ((1 - ndcY) / 2).toFloat().coerceIn(0.06f, 0.94f)
        return sx to sy
    }
}
