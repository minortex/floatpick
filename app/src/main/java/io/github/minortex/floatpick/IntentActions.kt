package io.github.minortex.floatpick

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/**
 * 剪贴板条和取词 Activity 共用的系统动作。
 *
 * 从无障碍服务 / 悬浮窗启动时补 [Intent.FLAG_ACTIVITY_NEW_TASK]，
 * 从 Activity 自己启动时则保持在当前任务里。
 */

fun Context.toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

private fun Context.startExternal(intent: Intent): Boolean {
    if (this !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return runCatching { startActivity(intent); true }.getOrDefault(false)
}

/** 用系统搜索打开一段文字。 */
fun Context.webSearch(text: String) {
    startExternal(Intent(Intent.ACTION_WEB_SEARCH).apply { putExtra("query", text) })
}

/** 分享一段文字。 */
fun Context.shareText(text: String) {
    startExternal(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }, null))
}

/** 把图片写到 cache/share，换成可复制 / 分享 / 搜图的 content:// URI。 */
fun Context.imageUri(bmp: Bitmap): Uri? = runCatching {
    val dir = File(cacheDir, "share").apply { mkdirs() }
    // 顺手清掉旧文件，避免 cache 越堆越多（保留最近 8 张，正在分享的那张不受影响）。
    dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(8)?.forEach { it.delete() }
    val f = File(dir, "floatpick_${System.currentTimeMillis()}.png")
    FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
}.getOrNull()

/** 分享图片本身。 */
fun Context.shareImage(bmp: Bitmap) {
    val uri = imageUri(bmp)
    if (uri == null) {
        toast("分享图片失败")
        return
    }
    startExternal(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }, null).apply { addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) })
}

/**
 * 以图搜图：优先交给 Google 应用（Lens 识图），
 * 没有 Google 应用时退回系统分享面板，让淘宝 / 百度等识图应用接手。
 */
fun Context.searchImage(bmp: Bitmap) {
    val uri = imageUri(bmp)
    if (uri == null) {
        toast("搜图失败")
        return
    }
    val lens = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        setPackage("com.google.android.googlequicksearchbox")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    if (startExternal(lens)) return
    startExternal(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }, "选择识图应用").apply { addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) })
}
