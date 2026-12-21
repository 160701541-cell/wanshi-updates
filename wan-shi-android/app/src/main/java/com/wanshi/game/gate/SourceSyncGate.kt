package com.wanshi.game.gate

/**
 * SourceSyncGate stage（纯逻辑，未合入主源、未接 CI）
 * 队列1) 源码同步进 wanshi-updates、打包直编不再挂靠沧澜、CI 跑通出包。
 * 治整类：只搬打包还拉旧仓源码冒充搬完、整推冲掉新批次、CI 绿冒充出包、
 * 版本倒退/同版覆盖、签名漂移致用户被迫卸载、docs 连推取消 CI 冒充已验。
 */
object SourceSyncGate {
    enum class Verdict { PASS, REJECT }
    data class Result(val verdict: Verdict, val reasons: List<String>)

    enum class Job { UNIT_TEST, ASSEMBLE_DEBUG, ASSEMBLE_RELEASE, EMULATOR }
    enum class JobState { SUCCESS, FAILURE, CANCELLED, RUNNING, MISSING }

    data class Sync(
        val repo: String,                 // 必须 wanshi-updates
        val branch: String,               // 必须 main
        val headCommit: String,
        val dirtyFiles: Int,              // 工作树未提交数
        val dependencyRefs: List<String>, // 构建脚本/源码里引用的外部仓库标识
        val protectedRegressions: List<String>, // 选择性合并时被旧版覆盖的新文件
        val versionCode: Int,
        val versionName: String,
        val manifestVersionCode: Int,     // 线上 manifest 现行 code
        val manifestVersionName: String,
        val signingFingerprint: String,   // 本批 APK 签名指纹
        val fixedFingerprint: String,     // 固定签名指纹（用户手机已装版）
        val jobs: Map<Job, JobState>,
        val jobCommits: Map<Job, String>, // 各 CI job 实际跑的 commit
        val artifactSizeBytes: Long,
        val artifactSha256: String,
        val manifestCandidateSha256: String,
        val docsOnlyPush: Boolean,        // 本次推送是否只有文档
        val claimedCiVerified: Boolean,   // 是否宣称 CI 已验
    )

    private val forbiddenDeps = listOf("canglan-world", "project/wanshi-native-android")

    fun evaluate(s: Sync): Result {
        val r = mutableListOf<String>()
        if (s.repo != "160701541-cell/wanshi-updates") r += "WRONG_REPO"
        if (s.branch != "main") r += "WRONG_BRANCH"
        if (s.headCommit.isBlank()) r += "NO_HEAD_COMMIT"
        if (s.dirtyFiles < 0) r += "DIRTY_COUNT_INVALID"
        if (s.dirtyFiles > 0) r += "DIRTY_TREE_UNCOMMITTED"
        // 挂靠旧仓：任一引用命中即整批打回（不许只搬打包拉旧源码）
        for (ref in s.dependencyRefs) {
            if (forbiddenDeps.any { ref.contains(it) }) r += "OLD_REPO_DEPENDENCY:$ref"
        }
        // 选择性合并防覆盖：新批次文件被旧版冲掉具名打回
        for (f in s.protectedRegressions) r += "REGRESSION_OVERWRITE:$f"
        // 版本：必须严格递增，同版覆盖与倒退都拒绝
        if (s.versionCode <= 0 || s.manifestVersionCode <= 0) r += "VERSION_CODE_INVALID"
        else if (s.versionCode < s.manifestVersionCode) r += "VERSION_DOWNGRADE"
        else if (s.versionCode == s.manifestVersionCode) r += "VERSION_SAME_CODE_OVERWRITE"
        if (s.versionName.isBlank()) r += "VERSION_NAME_BLANK"
        if (s.versionName == s.manifestVersionName && s.versionCode != s.manifestVersionCode)
            r += "VERSION_NAME_NOT_BUMPED"
        // 签名漂移 = 用户被迫卸载，硬拒绝
        if (s.signingFingerprint.isBlank() || s.fixedFingerprint.isBlank()) r += "SIGNING_UNKNOWN"
        else if (!s.signingFingerprint.equals(s.fixedFingerprint, ignoreCase = true))
            r += "SIGNING_DRIFT"
        // CI 四 job 必须同 commit 全 SUCCESS，缺一/取消/在跑都不算跑通
        for (job in Job.values()) {
            when (s.jobs[job] ?: JobState.MISSING) {
                JobState.SUCCESS -> {}
                JobState.FAILURE -> r += "CI_FAILED:$job"
                JobState.CANCELLED -> r += "CI_CANCELLED:$job"
                JobState.RUNNING -> r += "CI_STILL_RUNNING:$job"
                JobState.MISSING -> r += "CI_MISSING:$job"
            }
            val c = s.jobCommits[job]
            if (c.isNullOrBlank()) r += "CI_COMMIT_UNKNOWN:$job"
            else if (c != s.headCommit) r += "CI_STALE_COMMIT:$job"
        }
        // 出包证据：artifact 真存在且 sha 与待发 manifest 一致
        if (s.artifactSizeBytes <= 0) r += "ARTIFACT_MISSING"
        if (s.artifactSha256.isBlank()) r += "ARTIFACT_SHA_BLANK"
        else if (!s.artifactSha256.equals(s.manifestCandidateSha256, ignoreCase = true))
            r += "ARTIFACT_SHA_MISMATCH_MANIFEST"
        // docs-only 连推会取消 CI，不许宣称已验
        if (s.docsOnlyPush && s.claimedCiVerified) r += "DOCS_ONLY_CLAIMED_CI_VERIFIED"
        return Result(if (r.isEmpty()) Verdict.PASS else Verdict.REJECT, r)
    }
}
