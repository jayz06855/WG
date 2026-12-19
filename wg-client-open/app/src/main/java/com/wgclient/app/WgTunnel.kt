package com.wgclient.app

import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedReader
import java.io.StringReader

class WgTunnel(private val name: String) : Tunnel {
    override fun getName(): String = name
    override fun onStateChange(newState: Tunnel.State) {
        VpnController.onTunnelState(newState)
    }
}

/**
 * WireGuard 隧道控制器。
 *
 * 使用官方 com.wireguard.android:tunnel，不需要自己编译 so。
 * 同一时刻只维护一条隧道。
 */
object VpnController {

    private const val TUNNEL_NAME = "wgclient"

    private var backend: GoBackend? = null
    private var tunnel: WgTunnel? = null

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private fun backendOf(ctx: Context): GoBackend =
        backend ?: GoBackend(ctx.applicationContext).also { backend = it }

    private fun tunnelOf(): WgTunnel =
        tunnel ?: WgTunnel(TUNNEL_NAME).also { tunnel = it }

    fun onTunnelState(state: Tunnel.State) {
        _connected.value = state == Tunnel.State.UP
    }

    /** 系统还没给 VPN 授权时返回授权 Intent，已授权返回 null */
    fun permissionIntent(ctx: Context): Intent? = VpnService.prepare(ctx)

    fun connect(ctx: Context, configText: String): Boolean {
        return try {
            val cfg = Config.parse(BufferedReader(StringReader(configText)))
            backendOf(ctx).setState(tunnelOf(), Tunnel.State.UP, cfg)
            _connected.value = true
            _message.value = null
            true
        } catch (t: Throwable) {
            _message.value = describe(t)
            _connected.value = false
            false
        }
    }

    fun disconnect(ctx: Context) {
        try {
            backendOf(ctx).setState(tunnelOf(), Tunnel.State.DOWN, null)
        } catch (_: Throwable) {
        }
        _connected.value = false
    }

    /** 把 BackendException 的 reason 与 cause 链拼成人看得懂的一行 */
    private fun describe(t: Throwable): String {
        val sb = StringBuilder()
        var c: Throwable? = t
        var depth = 0
        while (c != null && depth < 5) {
            if (sb.isNotEmpty()) sb.append(" | ")
            sb.append(c.javaClass.simpleName)
            c.message?.let { if (it.isNotBlank()) sb.append(": ").append(it) }
            if (c is com.wireguard.android.backend.BackendException) {
                sb.append(" [").append(c.reason.name).append("]")
                val fmt = c.format
                if (fmt != null && fmt.isNotEmpty()) sb.append(" ").append(fmt.joinToString(","))
            }
            c = c.cause
            depth++
        }
        return sb.toString()
    }

    fun refresh(ctx: Context) {
        _connected.value = try {
            backendOf(ctx).getState(tunnelOf()) == Tunnel.State.UP
        } catch (_: Throwable) {
            false
        }
    }
}
