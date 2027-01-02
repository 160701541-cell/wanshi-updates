package com.wanshi.game.mudclient

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.wanshi.game.BugReport
import java.io.File
import java.util.zip.ZipInputStream

/**
 * 本地单机服务端（2026-12-31 用户拍板：默认本地启动单机，
 * 等游戏基本完善再接服务器；服务器地址设置保留为可选）。
 *
 * 真炎黄不仿制：APK 内置 FluffOS driver（arm64，jniLibs/libdriver.so，
 * 依赖 extractNativeLibs=true 落盘到 nativeLibraryDir 才能 exec，
 * targetSdk>=29 禁止 exec 应用数据目录文件）+ mudlib.zip（真 mudlib
 * 精简包，无玩家存档）。首次/升级解压到 filesDir/mudlib，存档落
 * filesDir/mudlib/data/user|login，卸载才丢，覆盖安装保留。
 * 驱动只监听 127.0.0.1:8888（config.ini mud ip 已锁本地）。
 * 前台服务保活：进程被杀系统按 START_STICKY 拉起，驱动退出看门狗重启。
 */
class LocalMudService : Service() {

    @Volatile private var driverProcess: Process? = null
    @Volatile private var stopping = false
    private var watchdog: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        BugReport.installCrashCapture(this)
        startForegroundWithNotification()
        stopping = false
        watchdog = Thread({ runDriverLoop() }, "local-mud-watchdog").apply {
            isDaemon = true
            start()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int =
        START_STICKY

    override fun onDestroy() {
        stopping = true
        runCatching { driverProcess?.destroy() }
        driverProcess = null
        super.onDestroy()
    }

    private fun startForegroundWithNotification() {
        val channelId = "local-mud"
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(
            NotificationChannel(channelId, "万世单机", NotificationManager.IMPORTANCE_LOW)
        )
        val notification: Notification = Notification.Builder(this, channelId)
            .setContentTitle("万世江湖 · 单机运行中")
            .setContentText("本地世界在本机运行，关掉游戏即停")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
    }

    private fun mudlibDir(): File = File(filesDir, "mudlib")

    /** 解压 mudlib.zip（版本变化才解），保留玩家存档与世界状态账。 */
    private fun ensureMudlib() {
        val dir = mudlibDir()
        val version = runCatching {
            packageManager.getPackageInfo(packageName, 0).longVersionCode
        }.getOrDefault(0L)
        val marker = File(dir, ".mudlib-version")
        if (marker.exists() && marker.readText().trim() == version.toString() &&
            File(dir, "config.ini").exists()) return
        // 升级保留：玩家存档 + 世界状态 .o（家族/国账/帮派等），
        // 种子账 npc2w/e2c_dict 用新包覆盖。
        val preserved = mutableMapOf<String, ByteArray>()
        listOf("data/user", "data/login").forEach { rel ->
            File(dir, rel).walkTopDown().filter { it.isFile }.forEach { f ->
                preserved[f.relativeTo(dir).path] = f.readBytes()
            }
        }
        File(dir, "data").listFiles()
            ?.filter { it.isFile && it.name.endsWith(".o") &&
                it.name != "npc2w.o" && it.name != "e2c_dict.o" }
            ?.forEach { preserved["data/" + it.name] = it.readBytes() }
        dir.mkdirs()
        assets.open("mudlib.zip").use { input ->
            ZipInputStream(input).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val out = File(dir, entry.name)
                    // 防 zip 路径穿越
                    if (!out.canonicalPath.startsWith(dir.canonicalPath)) {
                        throw SecurityException("bad zip entry " + entry.name)
                    }
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { zip.copyTo(it) }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }
        preserved.forEach { (rel, bytes) ->
            val f = File(dir, rel)
            f.parentFile?.mkdirs()
            f.writeBytes(bytes)
        }
        File(dir, "data/user").mkdirs()
        File(dir, "data/login").mkdirs()
        File(dir, "log").mkdirs()
        marker.writeText(version.toString())
        BugReport.recordBreadcrumb(this, "local-mudlib-extracted v$version")
    }

    private fun runDriverLoop() {
        var restarts = 0
        while (!stopping) {
            try {
                ensureMudlib()
                val driver = File(applicationInfo.nativeLibraryDir, "libdriver.so")
                val logFile = File(filesDir, "driver.log")
                BugReport.recordBreadcrumb(this, "local-driver-start")
                val proc = ProcessBuilder(driver.absolutePath, "config.ini")
                    .directory(mudlibDir())
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.appendTo(logFile))
                    .start()
                driverProcess = proc
                val code = proc.waitFor()
                BugReport.recordBreadcrumb(this, "local-driver-exit $code")
                if (stopping) break
                // 看门狗：异常退出 2 秒后重启，连续崩 10 次停手防耗电死循环
                if (++restarts > 10) break
                Thread.sleep(2_000)
            } catch (e: Throwable) {
                BugReport.recordBreadcrumb(this,
                    "local-driver-error ${e.javaClass.simpleName}")
                if (stopping || ++restarts > 10) break
                runCatching { Thread.sleep(2_000) }
            }
        }
    }
}
