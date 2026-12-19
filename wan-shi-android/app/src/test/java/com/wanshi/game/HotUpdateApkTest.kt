package com.wanshi.game
import org.junit.Assert.*
import org.junit.Test
class HotUpdateApkTest {
 @Test fun parseAndCompare() {
  val sha="a".repeat(64)
  val u=HotUpdate.parseApkUpdate("""{"apk":{"version_code":2,"version_name":"0.2","url":"https://example.com/w.apk","sha256":"$sha","size":123}}""")
  assertNotNull(u); assertTrue(HotUpdate.apkUpdateAvailable(u!!,1)); assertFalse(HotUpdate.apkUpdateAvailable(u,2))
 }
 @Test fun rejectsHttp() { assertNull(HotUpdate.parseApkUpdate("""{"apk":{"version_code":2,"url":"http://x/w.apk","sha256":"${"a".repeat(64)}"}}""")) }
 @Test fun publicKeyConfigured() { assertTrue(HotUpdate.RELEASE_PUBLIC_KEY_B64.isNotBlank()) }

 @Test fun autoPromptLogic() {
  val sha="b".repeat(64)
  val u=HotUpdate.parseApkUpdate("""{"release_notes":["自动检测更新","修图标"],"apk":{"version_code":33,"version_name":"0.4.11","url":"https://example.com/w.apk","sha256":"$sha","size":999}}""")!!
  assertEquals(listOf("自动检测更新","修图标"), u.notes)
  assertTrue(HotUpdate.shouldPromptAutoUpdate(u, current=32, nowMs=1000))
  assertFalse(HotUpdate.shouldPromptAutoUpdate(u, current=33, nowMs=1000)) // 已是新版不弹
  assertFalse(HotUpdate.shouldPromptAutoUpdate(u, current=32, dismissedVersion=33, nowMs=1000)) // 跳过此版本
  assertTrue(HotUpdate.shouldPromptAutoUpdate(u.copy(versionCode=34), current=32, dismissedVersion=33, nowMs=1000)) // 下一版照常弹
  assertFalse(HotUpdate.shouldPromptAutoUpdate(u, current=32, snoozedVersion=33, snoozeUntilMs=2000, nowMs=1000)) // 稍后冷却内
  assertTrue(HotUpdate.shouldPromptAutoUpdate(u, current=32, snoozedVersion=33, snoozeUntilMs=2000, nowMs=3000)) // 冷却过后
 }

 @Test fun parseTightenedExtremes() {
  fun apk(code: String, sha: String, size: String, url: String = "https://example.com/w.apk") =
   HotUpdate.parseApkUpdate("{\"apk\":{\"version_code\":$code,\"url\":\"$url\",\"sha256\":\"$sha\",\"size\":$size}}")
  val sha = "a".repeat(64)
  assertNotNull(apk("55", sha, "42515489"))
  assertNull(apk("55", "A".repeat(64), "100")) // 大写 sha: 原仅验长度放行后永远装不上
  assertNull(apk("55", "g".repeat(64), "100")) // 非十六进制
  assertNull(apk("55", sha.drop(1), "100")) // 63 位
  assertNull(apk("0", sha, "100")); assertNull(apk("-1", sha, "100"))
  assertNull(apk("55", sha, "0")); assertNull(apk("55", sha, "-5"))
  assertNull(HotUpdate.parseApkUpdate("{\"apk\":{\"version_code\":55,\"url\":\"https://e.com/w.apk\",\"sha256\":\"$sha\"}}")) // size 缺失
  assertNull(apk("55", sha, "100", "https:///w.apk")) // host 空
  assertNull(HotUpdate.parseApkUpdate("{}")) // 缺 apk 段
  assertNull(HotUpdate.parseApkUpdate("")) // 空 manifest
 }
 @Test fun promptCooldownSameVersionOnly() {
  val u = HotUpdate.ApkUpdate(55, "0.4.33", "https://e.com/w.apk", "a".repeat(64), 100)
  val t0 = 1_000_000L
  // 点弹窗外关闭后同版 6h 内不重弹, 冷却过后弹, 新版不受挡
  assertFalse(HotUpdate.shouldPromptAutoUpdate(u, current = 54, nowMs = t0 + 1000,
   lastPromptedVersion = 55, lastPromptedAtMs = t0))
  assertTrue(HotUpdate.shouldPromptAutoUpdate(u, current = 54,
   nowMs = t0 + HotUpdate.PROMPT_COOLDOWN_MS, lastPromptedVersion = 55, lastPromptedAtMs = t0))
  assertTrue(HotUpdate.shouldPromptAutoUpdate(u.copy(versionCode = 56), current = 54,
   nowMs = t0 + 1000, lastPromptedVersion = 55, lastPromptedAtMs = t0))
  // 时钟回拨 (now<last) 不误挡
  assertTrue(HotUpdate.shouldPromptAutoUpdate(u, current = 54, nowMs = t0 - 1000,
   lastPromptedVersion = 55, lastPromptedAtMs = t0))
 }
 @Test fun resumeRecheckGate() {
  assertTrue(HotUpdate.shouldRecheckOnResume(0, 1000, false, false)) // 首次
  assertFalse(HotUpdate.shouldRecheckOnResume(1000, 1000 + 59_999, false, false)) // 60s 内防刷
  assertTrue(HotUpdate.shouldRecheckOnResume(1000, 1000 + 60_000, false, false))
  assertFalse(HotUpdate.shouldRecheckOnResume(0, 9_999_999, true, false)) // 下载中切后台回来不查
  assertFalse(HotUpdate.shouldRecheckOnResume(0, 9_999_999, false, true)) // 弹窗已开不覆盖
 }
 @Test fun downloadPlanMatrix() {
  val size = 42_515_489L
  assertEquals(HotUpdate.DownloadPlan.REUSE_LOCAL, HotUpdate.planDownload(size, 0, size))
  assertEquals(HotUpdate.DownloadPlan.VERIFY_PART, HotUpdate.planDownload(0, size, size))
  assertEquals(HotUpdate.DownloadPlan.RESUME_PART, HotUpdate.planDownload(0, size - 1, size))
  assertEquals(HotUpdate.DownloadPlan.RESUME_PART, HotUpdate.planDownload(0, 1, size))
  assertEquals(HotUpdate.DownloadPlan.RESTART, HotUpdate.planDownload(0, 0, size))
  assertEquals(HotUpdate.DownloadPlan.RESTART, HotUpdate.planDownload(0, size + 1, size)) // 超长删重下
  assertEquals(HotUpdate.DownloadPlan.RESTART, HotUpdate.planDownload(10, 10, 0)) // size 未知无门
  assertEquals("bytes=${size - 1}-", HotUpdate.resumeRangeHeader(size - 1, size))
  assertNull(HotUpdate.resumeRangeHeader(0, size))
  assertNull(HotUpdate.resumeRangeHeader(size, size))
 }
 @Test fun installReceiptReconcile() {
  val launched = HotUpdate.INSTALL_STAGE_INSTALLER_LAUNCHED
  val awaiting = HotUpdate.INSTALL_STAGE_AWAITING_PERMISSION
  assertEquals(HotUpdate.InstallReceipt.NONE,
   HotUpdate.reconcileInstallReceipt(0, launched, current = 54))
  assertEquals(HotUpdate.InstallReceipt.INSTALLED,
   HotUpdate.reconcileInstallReceipt(55, launched, current = 55)) // 覆盖装成功
  assertEquals(HotUpdate.InstallReceipt.INSTALLED,
   HotUpdate.reconcileInstallReceipt(55, launched, current = 56)) // 跳版装上
  assertEquals(HotUpdate.InstallReceipt.CANCELLED_OR_FAILED,
   HotUpdate.reconcileInstallReceipt(55, launched, current = 54)) // 取消/签名不一致/空间不足
  assertEquals(HotUpdate.InstallReceipt.AWAITING_PERMISSION,
   HotUpdate.reconcileInstallReceipt(55, awaiting, current = 54)) // 等授权不判失败, 回前台续装
 }
 @Test fun signatureValueExtract() {
  assertEquals("abc", HotUpdate.signatureValue(
   "{\"packages\":[],\"signature\":{\"key_id\":\"k\",\"value\":\"abc\"},\"apk\":{}}"))
  assertEquals("", HotUpdate.signatureValue("{\"apk\":{}}"))
  assertEquals("", HotUpdate.signatureValue(""))
 }
}
