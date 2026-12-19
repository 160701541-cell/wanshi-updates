package com.wanshi.game

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 闪退核实入口：上次异常退出（Java/native/ANR/OOM）后重进游戏第一时间弹窗，
 * 一键复制精确 bug 码+堆栈+渲染诊断，用户粘贴发回来即可定位，不再靠猜。
 *
 * 旧版在组合期主线程同步读 ApplicationExitInfo trace（可达 MB 级）+ prefs，
 * 首帧即卡甚至 ANR；现改 IO 线程异步加载，弹窗晚一帧但不堵启动。
 * 横屏低高度下正文限高 300dp 可滚，复制按钮 ≥56dp 常驻可见。
 */
@Composable
fun CrashGate() {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<BugReport.PendingCrash?>(null) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        pending = withContext(Dispatchers.IO) {
            runCatching { BugReport.pendingCrash(context) }.getOrNull()
        }
        // 先读 pending (保留启动循环 streak 证据) 再记 app-ready 闭合本次启动。
        BugReport.recordAppReady(context)
    }
    val p = pending ?: return
    AlertDialog(
        onDismissRequest = { BugReport.markCrashSeen(context, p.exitTs); pending = null },
        title = { Text("上次闪退了 · ${p.code}") },
        text = {
            Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                Text(if (copied) "bug码已复制，粘贴发回来即可定位。" else "点下面按钮一键复制，粘贴发回来即可定位。")
                SelectionContainer { Text(p.text) }
            }
        },
        confirmButton = {
            Button(
                onClick = { BugReport.copyPendingCrash(context, p); copied = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            ) { Text(if (copied) "已复制，可再点一次" else "一键复制bug码") }
        },
        dismissButton = {
            TextButton(
                onClick = { BugReport.markCrashSeen(context, p.exitTs); pending = null },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("关闭")
            }
        }
    )
}

/**
 * 存档异常入口（land-1542/L1-reanchor）：主档损坏（checksum/坏值钳制/
 * 回退备份槽）后本次进游戏第一时间弹窗给 WS-SAVE 码一键复制。
 * 与 CrashGate 同口径：IO 线程异步读、横屏限高可滚、复制按钮 ≥56dp。
 * 旧档缺键不触发（recordSaveWarning 已 reportable 过滤）；
 * 关闭/复制后 markSaveSeen 记指纹，旋转重组/重进同损坏不再弹。
 */
@Composable
fun SaveGate() {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<BugReport.PendingSave?>(null) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        pending = withContext(Dispatchers.IO) {
            runCatching { BugReport.pendingSave(context) }.getOrNull()
        }
    }
    val p = pending ?: return
    AlertDialog(
        onDismissRequest = { BugReport.markSaveSeen(context); pending = null },
        title = { Text("存档异常 · ${p.code}") },
        text = {
            Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                Text(if (copied) "bug码已复制，粘贴发回来即可定位。"
                    else "已按备份/钳制继续游戏。点下面按钮一键复制，粘贴发回来即可定位。")
                SelectionContainer { Text(p.text) }
            }
        },
        confirmButton = {
            Button(
                onClick = { BugReport.copyPendingSave(context, p); copied = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            ) { Text(if (copied) "已复制，可再点一次" else "一键复制bug码") }
        },
        dismissButton = {
            TextButton(
                onClick = { BugReport.markSaveSeen(context); pending = null },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("关闭")
            }
        }
    )
}
