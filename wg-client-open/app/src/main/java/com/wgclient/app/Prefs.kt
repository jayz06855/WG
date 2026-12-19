package com.wgclient.app

import android.content.Context
import android.net.Uri
import android.provider.Settings

class Prefs(context: Context) {

    private val appContext = context.applicationContext
    private val sp = appContext.getSharedPreferences("wgclient_prefs", Context.MODE_PRIVATE)

    /** 服务端基地址，由使用者在界面里自行配置 */
    var serverUrl: String
        get() = sp.getString("server_url", "") ?: ""
        private set(value) {
            sp.edit().putString("server_url", value).apply()
        }

    var code: String
        get() = sp.getString("code", "") ?: ""
        set(v) = sp.edit().putString("code", v).apply()

    var expireAt: Long
        get() = sp.getLong("expire_at", 0L)
        set(v) = sp.edit().putLong("expire_at", v).apply()

    /** 服务端下发的 WireGuard 配置 */
    var config: String
        get() = sp.getString("config", "") ?: ""
        set(v) = sp.edit().putString("config", v).apply()

    /** 设备指纹，首次生成后固定 */
    val deviceId: String
        get() {
            var d = sp.getString("device_id", "") ?: ""
            if (d.isEmpty()) {
                d = try {
                    Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID) ?: ""
                } catch (e: Exception) {
                    ""
                }
                if (d.isEmpty()) d = java.util.UUID.randomUUID().toString()
                sp.edit().putString("device_id", d).apply()
            }
            return d
        }

    /** 卡密是否还在有效期内 */
    fun isActive(): Boolean = expireAt * 1000L > System.currentTimeMillis()

    fun daysLeft(): Long =
        ((expireAt * 1000L - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0)

    fun save(rawCode: String, expires: Long, cfg: String) {
        code = rawCode
        expireAt = expires
        config = cfg
    }

    /** 切换服务端后清掉旧服务端的授权和配置，避免串用 */
    fun saveServer(url: String) {
        val changed = url != serverUrl
        serverUrl = url
        if (changed) clearLicense()
    }

    fun clearLicense() {
        sp.edit().remove("code").remove("expire_at").remove("config").apply()
    }

    fun clear() {
        sp.edit().clear().apply()
    }
}

/** 服务端地址格式校验与规范化 */
object ServerUrl {
    fun normalize(raw: String): String? {
        val s = raw.trim().trimEnd('/')
        if (s.isEmpty()) return null
        return try {
            val uri = Uri.parse(s)
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") return null
            if (uri.host.isNullOrBlank()) return null
            s
        } catch (e: Exception) {
            null
        }
    }
}
