package io.github.minortex.floatpick

import android.content.Context
import android.net.Uri
import android.os.Build
import io.github.minortex.floatpick.ocr.OcrHardware
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 把 App 的全部设置（SharedPreferences "floatpick"）连同机型 / HTP 架构信息
 * 导出成一个 JSON 配置文件，也可以再导入回来。
 *
 * 设计目标：
 * - 导出内容要完整：设置项 + 设备/架构诊断信息，方便备份和排查「装错版本」。
 * - 导入要保守：只覆盖文件里出现过的键，不认识 / 类型不匹配的键直接跳过，
 *   绝不因为一个坏字段把整份配置丢掉。
 *
 * 文件格式（schema=1）：
 * {
 *   "app": "floatpick",
 *   "schema": 1,
 *   "exportedAt": "2026-10-05T21:40:00+0800",
 *   "device": { "sdk", "model", "htpArch", "deviceArch", "support", "identifiers" },
 *   "prefs":  { "<key>": <bool|int|float|string|string[]> }
 * }
 */
object ConfigIO {

    const val MIME = "application/json"
    private const val APP_TAG = "floatpick"
    private const val SCHEMA = 1

    /** SAF 创建文件时的建议文件名。 */
    fun suggestedFileName(): String {
        val ts = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        return "floatpick-config-$ts.json"
    }

    /** 导出到 SAF 选定的 uri，返回写入字节数。 */
    fun exportTo(ctx: Context, uri: Uri): Int {
        val bytes = buildJson(ctx).toString(2).toByteArray(Charsets.UTF_8)
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
            ?: error("无法打开输出文件")
        return bytes.size
    }

    /** 从 SAF 选定的 uri 导入，返回实际应用的键数量。 */
    fun importFrom(ctx: Context, uri: Uri): Int {
        val text = ctx.contentResolver.openInputStream(uri)?.use {
            it.readBytes().toString(Charsets.UTF_8)
        } ?: error("无法读取文件")
        return importJson(ctx, text)
    }

    private fun buildJson(ctx: Context): JSONObject {
        val info = OcrHardware.info()
        val device = JSONObject()
            .put("sdk", Build.VERSION.SDK_INT)
            .put("model", Build.MODEL)
            .put("htpArch", info.htpArch)
            .put("deviceArch", info.deviceArch ?: JSONObject.NULL)
            .put("support", OcrHardware.support().name)
            .put("identifiers", JSONArray(info.identifiers))

        val prefs = JSONObject()
        for ((key, value) in Prefs.get(ctx).all) {
            prefs.put(key, toJson(value))
        }

        return JSONObject()
            .put("app", APP_TAG)
            .put("schema", SCHEMA)
            .put("exportedAt", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date()))
            .put("device", device)
            .put("prefs", prefs)
    }

    private fun importJson(ctx: Context, text: String): Int {
        val root = JSONObject(text)
        val prefs = root.optJSONObject("prefs") ?: error("文件里没有 prefs 段")
        val editor = Prefs.get(ctx).edit()
        var applied = 0
        for (key in prefs.keys()) {
            when (val v = prefs.get(key)) {
                is Boolean -> { editor.putBoolean(key, v); applied++ }
                is Int -> { editor.putInt(key, v); applied++ }
                is Long -> { editor.putLong(key, v); applied++ }
                is Double -> { editor.putFloat(key, v.toFloat()); applied++ }
                is String -> { editor.putString(key, v); applied++ }
                is JSONArray -> { editor.putStringSet(key, v.toStringSet()); applied++ }
            }
        }
        editor.apply()
        return applied
    }

    private fun toJson(value: Any?): Any = when (value) {
        null -> JSONObject.NULL
        is Set<*> -> JSONArray(value.map { it.toString() })
        else -> value
    }

    private fun JSONArray.toStringSet(): Set<String> =
        (0 until length()).map { getString(it) }.toSet()
}
