package com.wgclient.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs

    private lateinit var etServer: EditText
    private lateinit var btnSaveServer: Button
    private lateinit var tvStatus: TextView
    private lateinit var tvSub: TextView
    private lateinit var layoutRedeem: LinearLayout
    private lateinit var etCode: EditText
    private lateinit var btnRedeem: Button
    private lateinit var btnConnect: Button
    private lateinit var tvAnnounce: TextView

    private var updateDialog: AlertDialog? = null
    private var noticeLoading = false

    private val reqVpn = 1001

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)

        etServer = findViewById(R.id.etServer)
        btnSaveServer = findViewById(R.id.btnSaveServer)
        tvStatus = findViewById(R.id.tvStatus)
        tvSub = findViewById(R.id.tvSub)
        layoutRedeem = findViewById(R.id.layoutRedeem)
        etCode = findViewById(R.id.etCode)
        btnRedeem = findViewById(R.id.btnRedeem)
        btnConnect = findViewById(R.id.btnConnect)
        tvAnnounce = findViewById(R.id.tvAnnounce)

        etServer.setText(prefs.serverUrl)
        btnSaveServer.setOnClickListener { saveServer() }
        btnRedeem.setOnClickListener { redeem() }
        btnConnect.setOnClickListener { toggle() }

        observe()
        render()
    }

    override fun onResume() {
        super.onResume()
        VpnController.refresh(this)
        render()
        fetchNotice()
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    VpnController.connected.collect { up ->
                        if (!up) SpeedService.stop(this@MainActivity)
                        btnConnect.text =
                            if (up) getString(R.string.btn_disconnect)
                            else getString(R.string.btn_connect)
                        render()
                    }
                }
            }
        }
    }

    private fun saveServer() {
        val normalized = ServerUrl.normalize(etServer.text.toString())
        if (normalized == null) {
            toast(getString(R.string.toast_server_bad))
            return
        }
        val changed = normalized != prefs.serverUrl
        prefs.saveServer(normalized)
        etServer.setText(normalized)
        if (changed) {
            tvAnnounce.visibility = View.GONE
            updateDialog?.dismiss()
            updateDialog = null
            noticeLoading = false
            render()
            fetchNotice()
        }
        toast(getString(R.string.toast_server_saved))
    }

    private fun render() {
        val active = prefs.isActive()
        layoutRedeem.visibility = if (active) View.GONE else View.VISIBLE

        if (active) {
            tvStatus.text = getString(R.string.status_active)
            tvSub.text = getString(R.string.status_days_left, prefs.daysLeft().toString())
            btnConnect.isEnabled = true
        } else {
            tvStatus.text = getString(R.string.status_inactive)
            tvSub.text = if (prefs.serverUrl.isBlank()) {
                getString(R.string.status_hint_no_server)
            } else {
                getString(R.string.status_hint)
            }
            btnConnect.isEnabled = false
        }
    }

    /** 联网兑换：服务器校验卡密、绑定设备、下发专属配置 */
    private fun redeem() {
        val base = prefs.serverUrl
        if (base.isBlank()) {
            toast(getString(R.string.toast_need_server))
            return
        }
        val raw = etCode.text.toString().trim().uppercase()
        if (raw.isEmpty()) {
            toast(getString(R.string.toast_need_code))
            return
        }
        btnRedeem.isEnabled = false
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) { Api.redeem(base, raw, prefs.deviceId) }
            btnRedeem.isEnabled = true
            if (base != prefs.serverUrl) return@launch
            if (!r.ok) {
                toast(r.error.ifBlank { getString(R.string.toast_code_bad) })
                return@launch
            }
            prefs.save(raw, r.expiresAt, r.config)
            etCode.setText("")
            render()
            toast(getString(R.string.toast_redeemed, prefs.daysLeft().toString()))
        }
    }

    private fun toggle() {
        if (VpnController.connected.value) {
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { VpnController.disconnect(this@MainActivity) }
                SpeedService.stop(this@MainActivity)
                render()
            }
            return
        }
        if (!prefs.isActive()) {
            toast(getString(R.string.toast_expired))
            return
        }
        val base = prefs.serverUrl
        if (base.isBlank()) {
            toast(getString(R.string.toast_need_server))
            return
        }
        ensureNotificationPermission()
        btnConnect.isEnabled = false
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) { Api.check(base, prefs.code, prefs.deviceId) }
            if (base != prefs.serverUrl) {
                render()
                return@launch
            }
            if (!r.ok) {
                btnConnect.isEnabled = true
                if (r.error.contains("过期") || r.error.contains("吊销") || r.error.contains("不存在")) {
                    prefs.clearLicense()
                    render()
                }
                toast(r.error.ifBlank { getString(R.string.toast_code_bad) })
                return@launch
            }
            prefs.expireAt = r.expiresAt
            render()
            val perm = VpnController.permissionIntent(this@MainActivity)
            if (perm != null) {
                startActivityForResult(perm, reqVpn)
            } else {
                doConnect()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == reqVpn) {
            if (resultCode == RESULT_OK) doConnect()
            else toast(getString(R.string.toast_need_vpn_permission))
        }
    }

    private fun doConnect() {
        val cfg = prefs.config
        if (cfg.isBlank()) {
            toast(getString(R.string.toast_no_config))
            return
        }
        btnConnect.isEnabled = false
        lifecycleScope.launch {
            // GoBackend.setState 会等 VpnService 启动（最多 2 秒），必须在后台线程等
            val ok = withContext(Dispatchers.IO) { VpnController.connect(this@MainActivity, cfg) }
            btnConnect.isEnabled = true
            if (ok) SpeedService.start(this@MainActivity)
            else toast(VpnController.message.value ?: getString(R.string.toast_connect_failed))
            render()
        }
    }

    /** Android 13+ 发通知要运行时权限 */
    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1002)
        }
    }

    /** 拉公告栏和更新设置；失败静默 */
    private fun fetchNotice() {
        if (noticeLoading) return
        val base = prefs.serverUrl
        if (base.isBlank()) return
        noticeLoading = true
        lifecycleScope.launch {
            val n = withContext(Dispatchers.IO) { Api.notice(base) }
            noticeLoading = false
            if (base != prefs.serverUrl) return@launch
            if (!n.ok) return@launch
            renderAnnouncement(n)
            maybeForceUpdate(n)
        }
    }

    private fun renderAnnouncement(n: Api.Notice) {
        val text = n.announcement.trim()
        if (n.announceEnabled && text.isNotEmpty()) {
            tvAnnounce.text = text
            tvAnnounce.visibility = View.VISIBLE
        } else {
            tvAnnounce.visibility = View.GONE
        }
    }

    /** 服务端开启强制更新且版本号高于当前应用时，弹不可关闭的更新弹窗 */
    private fun maybeForceUpdate(n: Api.Notice) {
        if (!n.updateEnabled || n.versionCode <= BuildConfig.VERSION_CODE) {
            updateDialog?.dismiss()
            updateDialog = null
            return
        }
        if (updateDialog?.isShowing == true) return
        val ver = n.versionName.ifBlank { "v${n.versionCode}" }
        val sb = StringBuilder()
        if (n.updateNote.isNotBlank()) sb.append(n.updateNote.trim()).append("\n\n")
        sb.append(getString(R.string.update_need, ver))

        val builder = AlertDialog.Builder(this)
            .setTitle(R.string.update_title)
            .setMessage(sb.toString())
            .setCancelable(false)

        if (n.updateUrl.isNotBlank()) {
            val url = n.updateUrl.trim()
            builder.setPositiveButton(R.string.update_download) { _, _ ->
                updateDialog = null
                openUrl(url)
            }
        } else {
            builder.setPositiveButton(R.string.update_exit) { _, _ ->
                updateDialog = null
                finishAffinity()
            }
        }

        val dlg = builder.create()
        dlg.setCanceledOnTouchOutside(false)
        dlg.show()
        updateDialog = dlg
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            toast(getString(R.string.toast_no_browser))
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
