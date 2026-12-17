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
}
