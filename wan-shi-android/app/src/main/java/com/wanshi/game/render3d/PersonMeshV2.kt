package com.wanshi.game.render3d

/**
 * 人物分部件网格 V2 (2026-12-20 用户判定人物一个模子像僵尸后施工):
 * 与 VillageMesh.buildPersonParts 同签名同契约 (躯干/左臂/右臂/左腿/
 * 右腿 5 部件, 原点=腰/肩/髋枢轴, 控制器逐帧摆动零改动), 形体升级:
 * 1) 四肢两段化: 上臂+前臂带肘弯折、 大腿+小腿带膝弯折+布鞋翘头,
 *    袖筒喇叭口/裤脚收口, 不再整根直筒盒摆动 (僵尸感主因)。
 * 2) 躯干分层: 内衫交领/外袍开襟双层/腰带结/下摆滚边/肩部圆润,
 *    脖颈+耳朵+嘴+腮红(女)补齐, 头不再球上插五官贴片。
 * 3) 个体差异化 (variantSeed 确定性): 衣纹四式 (素面/横条/补丁/滚边
 *    双色)、配饰 (荷包/腰牌/汗巾/背篓/扁担绳/簪式/耳坠)、袍长袖宽
 *    微差, 同身份两人一眼可辨; 身份件保留 (围裙/背剑/飘带/绑腿)。
 * 纯 Kotlin 无 Android 依赖。接线: 控制器 syncActors 一行改调本文件
 * (串行窗口接线, 未接线前不算进包)。骨骼 GLB 路线评估见
 * hidden_files/char-animal-1429/cc0-skeletal-eval.md: gltfio Animator
 * 可用但无古装 CC0 人物, 本 V2 为骨架资产到位前的程序化升级。
 */
object PersonMeshV2 {

    private fun c(hex: Int): FloatArray = WanshiPalette.linear(hex)
    private fun shade(a: FloatArray, f: Float) =
        floatArrayOf((a[0] * f).coerceAtMost(1f), (a[1] * f).coerceAtMost(1f),
            (a[2] * f).coerceAtMost(1f))
    private fun hash01(seed: Int, k: Int): Float {
        var h = seed * 374761393 + k * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
    }

    fun buildPersonParts(robeArgb: Long, trimArgb: Long, hat: String, heightScale: Float,
                         isPlayer: Boolean, highlighted: Boolean = false,
                         bodyWidth: Float = 1f, stoop: Float = 0f,
                         hairArgb: Long = 0xFF1E1E24, female: Boolean = false,
                         variantSeed: Int = 0, weapon: Boolean = false,
                         skinArgb: Long = 0xFFE8C39A, faceWidth: Float = 1f,
                         eyeSpacing: Float = 1f, noseSize: Float = 1f,
                         hairStyle: Int = 0, robeShade: Float = 1f,
                         beard: Boolean = false): List<ByteArray> {
        val robe = shade(c((robeArgb and 0xFFFFFF).toInt()), robeShade.coerceIn(0.82f, 1.18f))
        val trim = c((trimArgb and 0xFFFFFF).toInt())
        val hair = c((hairArgb and 0xFFFFFF).toInt())
        val skin = c((skinArgb and 0xFFFFFF).toInt())
        val s = heightScale; val w = bodyWidth.coerceIn(0.75f, 1.45f)
        val fw = faceWidth.coerceIn(0.85f, 1.20f)
        val leanZ = stoop * 0.34f * s
        val pattern = (hash01(variantSeed, 11) * 4).toInt().coerceIn(0, 3)
        val accessory = (hash01(variantSeed, 12) * 5).toInt().coerceIn(0, 4)
        val robeLenMul = 0.94f + hash01(variantSeed, 13) * 0.12f

        val torso = VillageMesh.Mesh(); torso.forceTile = PbrAtlas.CLOTH
        val robeLen = (when { female -> 0.92f; hat == "儒巾" || hat == "道髻" -> 0.9f
            hat == "斗笠" -> 0.72f; else -> 0.85f }) * robeLenMul
        // 外袍: 上窄下宽两段 (胸腰收、下摆散), 肩部圆球过渡
        torso.cylinder(0f, 0.45f * s - robeLen * s, leanZ * 0.4f,
            0.25f * s * w, (if (female) 0.45f else 0.39f) * s * w, robeLen * 0.62f * s, robe, 12)
        torso.cylinder(0f, 0.45f * s - robeLen * 0.38f * s, leanZ * 0.55f,
            0.24f * s * w, 0.26f * s * w, robeLen * 0.38f * s, shade(robe, 1.03f), 12)
        for (sd in listOf(-1f, 1f))
            torso.sphere(sd * 0.27f * s * w, 0.40f * s, leanZ * 0.7f,
                0.13f * s, shade(robe, 0.97f), 8, 6) // 肩
        // 内衫交领 (白/浅色 V 领) + 外袍开襟双边
        torso.box(-0.07f * s * w, 0.40f * s, 0.205f * s + leanZ * 0.8f,
            0.09f * s, 0.30f * s, 0.04f, c(0xF0E6D2))
        torso.box(0.07f * s * w, 0.40f * s, 0.205f * s + leanZ * 0.8f,
            0.09f * s, 0.30f * s, 0.04f, shade(c(0xF0E6D2), 0.92f))
        torso.box(-0.15f * s * w, 0.36f * s, 0.19f * s + leanZ * 0.8f,
            0.06f * s, 0.42f * s, 0.045f, trim)
        torso.box(0.15f * s * w, 0.36f * s, 0.19f * s + leanZ * 0.8f,
            0.06f * s, 0.42f * s, 0.045f, shade(trim, 0.85f))
        // 腰带 + 带结垂带
        torso.cylinder(0f, 0.05f * s, leanZ * 0.7f, 0.275f * s * w, 0.29f * s * w,
            0.12f * s, trim, 12)
        torso.box(0.10f * s * w, -0.08f * s, 0.24f * s * w, 0.07f * s, 0.26f * s,
            0.035f, shade(trim, 0.9f))
        // 下摆滚边
        torso.cylinder(0f, 0.45f * s - robeLen * s, leanZ * 0.4f,
            (if (female) 0.46f else 0.40f) * s * w, (if (female) 0.46f else 0.40f) * s * w,
            0.06f * s, shade(trim, 0.9f), 12)
        // 衣纹四式 (seed 派生)
        when (pattern) {
            1 -> for (k in 0 until 3) // 横条纹下摆
                torso.cylinder(0f, (0.45f - robeLen + 0.10f + k * 0.11f) * s, leanZ * 0.42f,
                    (0.40f - k * 0.035f) * s * w, (0.415f - k * 0.035f) * s * w,
                    0.035f * s, shade(trim, 0.75f), 12)
            2 -> { // 补丁 (贫户感, 位置随 seed)
                val px = (hash01(variantSeed, 21) - 0.5f) * 0.4f * s * w
                torso.box(px, -0.12f * s, 0.27f * s * w, 0.16f * s, 0.18f * s, 0.03f,
                    shade(robe, 1.25f))
                torso.box(-px * 0.7f, 0.22f * s, -0.25f * s * w, 0.14f * s, 0.15f * s,
                    0.03f, shade(robe, 0.78f))
            }
            3 -> for (sd in listOf(-1f, 1f)) // 双色滚边竖条
                torso.box(sd * 0.22f * s * w, 0.05f * s, 0.16f * s,
                    0.045f * s, 0.7f * s, 0.04f, shade(trim, 1.1f))
            else -> { /* 素面 */ }
        }
        // 配饰五式
        when (accessory) {
            0 -> torso.box(-0.26f * s * w, -0.02f * s, 0.16f * s, 0.11f * s, 0.14f * s,
                0.06f, c(0x9E3B32)) // 荷包
            1 -> torso.box(0.24f * s * w, -0.04f * s, 0.18f * s, 0.08f * s, 0.16f * s,
                0.03f, c(0xC8A878)) // 腰牌
            2 -> torso.box(0f, 0.44f * s, -0.27f * s * w, 0.34f * s, 0.42f * s, 0.16f * s,
                c(0xA68B64)) // 背篓
            3 -> torso.box(-0.28f * s * w, 0.30f * s, 0.05f * s, 0.05f * s, 0.34f * s,
                0.09f * s, c(0xE8E0D0)) // 肩搭汗巾
            else -> { /* 无配饰 */ }
        }
        if (hat == "幞头") torso.box(0f, 0.16f * s, 0.25f * s * w, 0.4f * s * w,
            0.48f * s, 0.05f, c(0xF0E6D2)) // 商贩围裙
        if (hat == "束发") torso.box(0f, 0.35f * s, -0.27f * s * w, 0.09f * s,
            0.85f * s, 0.05f, shade(trim, 0.8f)) // 江湖客背剑
        if (hat == "道髻") torso.box(0.16f * s * w, 0.05f * s, 0.2f * s, 0.08f * s,
            0.42f * s, 0.04f, trim) // 修士飘带

        // 脖颈 + 头 + 耳 + 五官 + 嘴
        val hy = 0.63f * s; val hz = leanZ
        torso.cylinder(0f, 0.44f * s, hz * 0.9f, 0.07f * s, 0.085f * s, 0.14f * s, skin, 8)
        torso.sphere(0f, hy, hz, 0.165f * s, skin, 11, 8, scaleX = fw, scaleY = 1.08f)
        torso.sphere(0f, hy - 0.10f * s, hz + 0.05f * s, 0.115f * s, skin, 9, 6,
            scaleX = fw * 0.92f) // 下颌
        for (sd in listOf(-1f, 1f))
            torso.sphere(sd * 0.16f * s * fw, hy - 0.01f * s, hz, 0.038f * s, skin, 6, 4) // 耳
        val eyeX = 0.059f * s * eyeSpacing.coerceIn(0.8f, 1.3f) * fw
        for (sd in floatArrayOf(-1f, 1f)) {
            torso.sphere(sd * eyeX, hy + 0.02f * s, hz + 0.148f * s, 0.017f * s,
                c(0x1E1E24), 6, 4)
            torso.box(sd * eyeX, hy + 0.058f * s, hz + 0.15f * s,
                0.048f * s, 0.011f * s, 0.012f * s, hair)
            if (female) torso.sphere(sd * 0.095f * s * fw, hy - 0.045f * s,
                hz + 0.125f * s, 0.032f * s, c(0xD88A7A), 6, 4, scaleY = 0.7f) // 腮红
        }
        torso.box(0f, hy - 0.035f * s, hz + 0.158f * s,
            0.030f * s * noseSize, 0.055f * s * noseSize, 0.035f * s, shade(skin, 0.9f))
        torso.box(0f, hy - 0.105f * s, hz + 0.135f * s, 0.055f * s, 0.014f * s,
            0.02f * s, c(0xA85A4E)) // 嘴
        if (beard && !female && hat != "白发" && hat != "光头")
            torso.box(0f, hy - 0.18f * s, hz + 0.10f * s, 0.15f * s * fw, 0.20f * s,
                0.07f * s, hair)
        when {
            hat == "光头" -> { }
            female || hat == "发髻" -> {
                torso.sphere(0f, hy + 0.06f * s, hz - 0.045f, 0.178f * s, hair, 11, 7,
                    scaleY = 0.95f, scaleX = fw)
                torso.sphere(0f, hy + 0.21f * s, hz - 0.08f, 0.10f * s, hair, 9, 6)
                torso.box(0.15f * s, hy + 0.23f * s, hz - 0.08f, 0.24f * s, 0.028f * s,
                    0.028f * s, c(0xC8A878)) // 簪
                if (accessory == 4) torso.sphere(0.20f * s, hy + 0.16f * s, hz - 0.08f,
                    0.035f * s, c(0x9E3B32), 6, 4) // 簪花
                torso.box(-0.175f * s, hy - 0.12f * s, hz - 0.05f, 0.07f * s, 0.34f * s,
                    0.09f * s, hair)
                torso.box(0.175f * s, hy - 0.12f * s, hz - 0.05f, 0.07f * s, 0.34f * s,
                    0.09f * s, hair)
            }
            hat == "总角" -> {
                torso.sphere(0f, hy + 0.07f * s, hz - 0.03f, 0.172f * s, hair, 11, 6, scaleX = fw)
                torso.sphere(-0.14f * s, hy + 0.19f * s, hz, 0.075f * s, hair, 8, 6)
                torso.sphere(0.14f * s, hy + 0.19f * s, hz, 0.075f * s, hair, 8, 6)
            }
            hat == "白发" -> {
                torso.sphere(0f, hy + 0.07f * s, hz - 0.03f, 0.178f * s, hair, 11, 7, scaleX = fw)
                torso.sphere(0f, hy + 0.21f * s, hz - 0.05f, 0.085f * s, hair, 8, 6)
                torso.box(0f, hy - 0.25f * s, hz + 0.13f * s, 0.16f * s, 0.34f * s,
                    0.07f * s, hair)
            }
            else -> when (hairStyle) {
                3 -> { }
                4 -> {
                    torso.sphere(0f, hy + 0.07f * s, hz - 0.03f, 0.172f * s, hair, 11, 6, scaleX = fw)
                    torso.sphere(-0.14f * s, hy + 0.19f * s, hz, 0.075f * s, hair, 8, 6)
                    torso.sphere(0.14f * s, hy + 0.19f * s, hz, 0.075f * s, hair, 8, 6)
                }
                2 -> {
                    torso.sphere(0f, hy + 0.06f * s, hz - 0.045f, 0.178f * s, hair, 11, 7,
                        scaleY = 0.95f, scaleX = fw)
                    torso.box(-0.175f * s, hy - 0.12f * s, hz - 0.05f, 0.07f * s,
                        0.34f * s, 0.09f * s, hair)
                    torso.box(0.175f * s, hy - 0.12f * s, hz - 0.05f, 0.07f * s,
                        0.34f * s, 0.09f * s, hair)
                }
                1 -> {
                    torso.sphere(0f, hy + 0.09f * s, hz - 0.03f, 0.172f * s, hair, 11, 6, scaleX = fw)
                    torso.sphere(0f, hy + 0.23f * s, hz - 0.05f, 0.085f * s, hair, 8, 6)
                    torso.box(0f, hy - 0.05f * s, hz - 0.20f * s, 0.09f * s, 0.5f * s,
                        0.07f * s, hair)
                }
                else -> {
                    torso.sphere(0f, hy + 0.09f * s, hz - 0.03f, 0.172f * s, hair, 11, 6, scaleX = fw)
                    torso.sphere(0f, hy + 0.23f * s, hz - 0.05f, 0.085f * s, hair, 8, 6)
                    if (hat == "道髻") torso.box(0f, hy + 0.25f * s, hz - 0.05f,
                        0.26f * s, 0.03f * s, 0.03f * s, c(0x5C4430))
                    if (hat == "束发") torso.box(0f, hy - 0.05f * s, hz - 0.20f * s,
                        0.09f * s, 0.5f * s, 0.07f * s, hair)
                }
            }
        }
        when (hat) {
            "斗笠" -> {
                torso.cone(0f, hy + 0.10f * s, hz, 0.35f * s, 0.17f * s, c(0xB09A68), 12)
                torso.cylinder(0f, hy + 0.10f * s, hz, 0.36f * s, 0.36f * s, 0.02f * s,
                    shade(c(0xB09A68), 0.85f), 12) // 笠沿
            }
            "官帽" -> {
                torso.box(0f, hy + 0.20f * s, hz, 0.34f * s, 0.2f * s, 0.3f * s, c(0x1E1E24))
                torso.box(-0.30f * s, hy + 0.16f * s, hz, 0.28f * s, 0.05f * s, 0.12f * s, c(0x1E1E24))
                torso.box(0.30f * s, hy + 0.16f * s, hz, 0.28f * s, 0.05f * s, 0.12f * s, c(0x1E1E24))
            }
            "儒巾" -> torso.box(0f, hy + 0.19f * s, hz, 0.28f * s, 0.17f * s, 0.28f * s,
                shade(robe, 0.7f))
            "幞头" -> {
                torso.box(0f, hy + 0.17f * s, hz, 0.3f * s, 0.15f * s, 0.3f * s, c(0x1E1E24))
                torso.box(-0.10f * s, hy + 0.02f * s, hz - 0.19f * s, 0.08f * s, 0.3f * s,
                    0.04f, c(0x1E1E24))
                torso.box(0.10f * s, hy + 0.02f * s, hz - 0.19f * s, 0.08f * s, 0.3f * s,
                    0.04f, c(0x1E1E24))
            }
        }
        if (isPlayer || highlighted) {
            val mark = if (isPlayer) c(0xC8A878) else c(0x9E3B32)
            torso.cylinder(0f, -0.93f, 0f, 0.62f, 0.62f, 0.06f, mark, 20)
            torso.cylinder(0f, -0.90f, 0f, 0.46f, 0.46f, 0.035f, shade(c(0x6FA843), 1.15f), 20)
            torso.box(0f, 1.30f * s, 0f, 0.3f, 0.42f, 0.3f, mark, 0.785f)
            torso.box(0f, 1.30f * s, 0f, 0.16f, 0.58f, 0.16f, shade(mark, 1.2f), 0.785f)
            if (highlighted) torso.cylinder(0f, 1.55f * s, 0f, 0.045f * s, 0.045f * s,
                5.5f, mark, 6)
        }

        fun arm(side: Float, withWeapon: Boolean = false): VillageMesh.Mesh {
            val m = VillageMesh.Mesh(); m.forceTile = PbrAtlas.CLOTH
            val sleeve = when (hat) { "道髻", "儒巾" -> 0.105f; "斗笠" -> 0.062f
                else -> 0.078f } * s * w
            // 上臂斜筒 (肩→肘微外张) + 袖筒喇叭 + 前臂前弯 + 手
            val elbowX = side * 0.05f * s; val elbowY = -0.34f * s; val elbowZ = 0.02f * s
            m.cylinderBetween(0f, 0.02f * s, 0f, elbowX, elbowY, elbowZ,
                sleeve, sleeve * 1.25f, shade(robe, 0.95f), 9)
            m.cylinderBetween(elbowX, elbowY, elbowZ, side * 0.06f * s, -0.42f * s, 0.05f * s,
                sleeve * 1.25f, sleeve * 0.8f, shade(robe, 0.9f), 9) // 袖口收
            m.cylinderBetween(side * 0.06f * s, -0.42f * s, 0.05f * s,
                side * 0.045f * s, -0.62f * s, 0.11f * s,
                0.042f * s, 0.036f * s, skin, 7) // 前臂
            m.sphere(side * 0.045f * s, -0.66f * s, 0.12f * s, 0.052f * s, skin, 7, 5,
                scaleY = 1.25f) // 手
            if (withWeapon) {
                m.box(side * 0.045f * s, -0.76f * s, 0.14f * s, 0.05f * s, 0.22f * s,
                    0.05f * s, c(0x5C4430))
                m.box(side * 0.045f * s, -0.88f * s, 0.14f * s, 0.20f * s, 0.04f * s,
                    0.07f * s, c(0xC8A878))
                m.box(side * 0.045f * s, -1.30f * s, 0.14f * s, 0.035f * s, 0.82f * s,
                    0.10f * s, c(0xC8D2DA))
            }
            return m
        }
        fun leg(): VillageMesh.Mesh {
            val m = VillageMesh.Mesh(); m.forceTile = PbrAtlas.CLOTH
            val pants = shade(robe, 0.8f)
            // 大腿→膝→小腿微弯 + 裤脚收口 + 布鞋翘头
            m.cylinderBetween(0f, 0.02f * s, 0f, 0f, -0.32f * s, 0.015f * s,
                0.095f * s * w, 0.075f * s * w, pants, 9)
            m.cylinderBetween(0f, -0.32f * s, 0.015f * s, 0f, -0.56f * s, -0.01f * s,
                0.07f * s * w, 0.052f * s * w, shade(pants, 0.94f), 9)
            if (hat == "斗笠") m.cylinder(0f, -0.52f * s, -0.01f * s, 0.062f * s,
                0.062f * s, 0.16f * s, c(0xF0E6D2), 8) // 绑腿
            m.box(0f, -0.60f * s, 0.07f * s, 0.11f * s, 0.07f * s, 0.27f * s, c(0x2E2A26))
            m.box(0f, -0.575f * s, 0.20f * s, 0.10f * s, 0.045f * s, 0.07f * s,
                c(0x2E2A26)) // 鞋翘头
            return m
        }
        return listOf(torso, arm(-1f), arm(1f, weapon), leg(), leg())
            .map { VillageMesh.toGlb(it, detail = false) }
    }
}
