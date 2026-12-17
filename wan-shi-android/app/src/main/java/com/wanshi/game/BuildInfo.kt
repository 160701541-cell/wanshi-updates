package com.wanshi.game

/**
 * P0.5 构建发布标识：把版本、构建类型与提交短号收敛为一处纯函数，
 * 供 App 内展示与文档对照。Debug 构建必须明确标注，不得冒充正式 Release。
 */
object BuildInfo {
    /** 提交短号：取前 7 位十六进制；未知/本地构建显示 local。 */
    fun shortCommit(commit: String?): String {
        val cleaned = commit?.trim()?.lowercase().orEmpty()
        if (cleaned.length < 7 || cleaned.any { it !in '0'..'9' && it !in 'a'..'f' }) return "local"
        return cleaned.take(7)
    }

    fun label(versionName: String, buildType: String, commit: String?): String {
        val version = versionName.trim().ifEmpty { "0.0.0" }
        val type = buildType.trim().lowercase().ifEmpty { "debug" }
        return "v$version · $type · ${shortCommit(commit)}"
    }

    /** 只有 release 构建才可称为正式版；其余一律是测试构建。 */
    fun releaseNote(buildType: String): String =
        if (buildType.trim().lowercase() == "release") "正式 Release"
        else "测试构建（Debug APK），不是正式 Release"
}
