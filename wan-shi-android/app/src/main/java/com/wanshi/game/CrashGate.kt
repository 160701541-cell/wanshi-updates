package com.wanshi.game

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * 闪退核实入口：上次异常退出（Java/native/ANR/OOM）后重进游戏第一时间弹窗，
 * 一键复制精确 bug 码+堆栈，用户粘贴发回来即可定位，不再靠猜。
 */
@Composable
fun CrashGate() {
    val context = LocalContext.current
    var pending by remember { mutableStateOf(runCatching { BugReport.pendingCrash(context) }.getOrNull()) }
    var copied by remember { mutableStateOf(false) }
    val p = pending ?: return
    AlertDialog(
        onDismissRequest = { BugReport.markCrashSeen(context, p.exitTs); pending = null },
        title = { Text("上次闪退了 · ${p.code}") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(if (copied) "bug码已复制，粘贴发回来即可定位。" else "点下面按钮一键复制，粘贴发回来即可定位。")
                Text(p.text)
            }
        },
        confirmButton = {
            Button(
                onClick = { BugReport.copyPendingCrash(context, p); copied = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            ) { Text("一键复制bug码") }
        },
        dismissButton = {
            TextButton(onClick = { BugReport.markCrashSeen(context, p.exitTs); pending = null }) {
                Text("关闭")
            }
        }
    )
}
