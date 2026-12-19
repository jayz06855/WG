package com.wgclient.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 卡密服务端 API 客户端。
 * 服务端地址来自 Prefs.serverUrl，不在包里写死。
 *
 * 接口约定见 README.md：
 *   POST /api/redeem
 *   POST /api/check
 *   GET  /api/notice
 */
object Api {

    data class Result(
        val ok: Boolean,
        val error: String = "",
        val expiresAt: Long = 0L,
        val daysLeft: Long = 0L,
        val config: String = "",
    )

    fun redeem(baseUrl: String, code: String, deviceId: String): Result =
        post(
            baseUrl,
            "/api/redeem",
            JSONObject().put("code", code).put("device_id", deviceId)
        )

    fun check(baseUrl: String, code: String, deviceId: String): Result =
        post(
            baseUrl,
            "/api/check",
            JSONObject().put("code", code).put("device_id", deviceId)
        )

    data class Notice(
        val ok: Boolean = false,
        val announceEnabled: Boolean = false,
        val announcement: String = "",
        val updateEnabled: Boolean = false,
        val versionCode: Int = 0,
        val versionName: String = "",
        val updateNote: String = "",
        val updateUrl: String = "",
    )

    fun notice(baseUrl: String): Notice {
        if (baseUrl.isBlank()) return Notice()
        val conn = (URL(join(baseUrl, "/api/notice")).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 15000
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            val json = JSONObject(text.ifBlank { "{}" })
            Notice(
                ok = json.optBoolean("ok", false),
                announceEnabled = json.optBoolean("announce_enabled", false),
                announcement = json.optString("announcement", ""),
                updateEnabled = json.optBoolean("update_enabled", false),
                versionCode = json.optInt("version_code", 0),
                versionName = json.optString("version_name", ""),
                updateNote = json.optString("update_note", ""),
                updateUrl = json.optString("update_url", ""),
            )
        } catch (e: Exception) {
            Notice()
        } finally {
            conn.disconnect()
        }
    }

    private fun post(baseUrl: String, path: String, body: JSONObject): Result {
        if (baseUrl.isBlank()) return Result(false, "未配置服务端地址")
        val conn = (URL(join(baseUrl, path)).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 15000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            val json = JSONObject(text.ifBlank { "{}" })
            Result(
                ok = json.optBoolean("ok", false),
                error = json.optString("error", ""),
                expiresAt = json.optLong("expires_at", 0L),
                daysLeft = json.optLong("days_left", 0L),
                config = json.optString("config", ""),
            )
        } catch (e: Exception) {
            Result(false, "网络错误：${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn.disconnect()
        }
    }

    private fun join(baseUrl: String, path: String): String =
        baseUrl.trimEnd('/') + path
}
