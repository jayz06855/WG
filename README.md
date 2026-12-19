[README.md](https://github.com/user-attachments/files/36599797/README.md)
# WG
WG软件框架
# WG 客户端框架

一个可公开的 Android WireGuard 客户端框架。仓库里只有客户端代码，不含服务端、不含任何服务器地址、卡密密钥、WireGuard 密钥或联系方式。

服务端地址由使用者在应用界面里自行填写；只要你的服务端实现下面的 API 约定即可接入。

## 功能

- 在应用内配置服务端地址（支持 `http://` 和 `https://`）
- 卡密联网兑换，服务端校验并绑定设备，下发该设备专属的 WireGuard 配置
- 连接前联网校验卡密状态
- 拉取服务端公告
- 强制更新提示（服务端返回更新地址）
- 使用 WireGuard 官方 Android 隧道库 `com.wireguard.android:tunnel`
- 连接后通知栏每秒显示上传 / 下载速度
- 切换服务端会清除旧服务端的授权和连接配置

## 目录

```
app/src/main/java/com/wgclient/app/
  MainActivity.kt   界面与交互
  Prefs.kt          本地存储、服务端地址校验
  Api.kt            卡密与公告 API 客户端
  WgTunnel.kt       WireGuard 隧道控制
  SpeedService.kt   通知栏速度显示
app/src/main/res/   布局、字符串、图标、主题
.github/workflows/  GitHub Actions 自动出包
```

不包含：`server/`、离线卡密生成脚本、`assets/wg.conf`、测试卡、任何真实 IP 或 QQ。

## 服务端 API 约定

客户端只要求服务端返回 JSON。所有请求都带 `Accept: application/json`。

### POST /api/redeem

请求：

```json
{
  "code": "USER-CARD-CODE",
  "device_id": "ANDROID-ID"
}
```

成功返回：

```json
{
  "ok": true,
  "expires_at": 1798761600,
  "days_left": 30,
  "config": "[Interface]\nPrivateKey = ...\nAddress = 10.0.0.2/32\n...\n[Peer]\nPublicKey = ...\nEndpoint = vpn.example.com:51820\nAllowedIPs = 0.0.0.0/0"
}
```

失败返回：

```json
{ "ok": false, "error": "卡密无效或已过期" }
```

`expires_at` 是 Unix 秒；`config` 是该设备专属的完整 WireGuard 配置文件文本。服务端应负责校验卡密、绑定设备、防止一张卡被多台设备同时使用，并管理对应 Peer 的创建与吊销。

### POST /api/check

请求字段与 `/api/redeem` 相同。成功返回：

```json
{ "ok": true, "expires_at": 1798761600, "days_left": 30 }
```

失败返回：

```json
{ "ok": false, "error": "卡密已过期" }
```

`error` 里包含 `过期`、`吊销` 或 `不存在` 时，客户端会清除本地授权。

### GET /api/notice

返回：

```json
{
  "ok": true,
  "announce_enabled": true,
  "announcement": "今晚 23:00 维护",
  "update_enabled": false,
  "version_code": 1,
  "version_name": "1.0.0",
  "update_note": "修复若干问题",
  "update_url": "https://example.com/app.apk"
}
```

- `announce_enabled` 为 `true` 且 `announcement` 非空时显示公告
- `update_enabled` 为 `true` 且 `version_code` 大于应用当前版本时弹出不可关闭的更新提示
- `update_url` 非空时点“前往下载”打开浏览器；为空时只能点“退出”

## 构建

### GitHub Actions

推送到 `main` 或 `master` 后自动构建，产物在 Actions 的 `wg-client-apk` artifact 里。

### 本地构建

需要 JDK 17 和 Android SDK 34：

```bash
gradle :app:assembleRelease --no-daemon
```

产物：`app/build/outputs/apk/release/app-release.apk`

示例的 release 构建沿用 debug 签名，方便直接安装测试；正式发布请换成自己的 keystore，并修改 `applicationId`。

## 安全提示

- 正式使用时请使用 HTTPS。示例允许明文 HTTP 只是为了方便本地调试，部署前建议把 `AndroidManifest.xml` 里的 `usesCleartextTraffic` 关掉。
- 服务端下发的 `config` 含客户端 WireGuard 私钥，只在设备与本服务端之间传输；服务端应限制接口滥用并校验卡密与设备的绑定关系。
- 不要把自己的生产服务端配置、后台密码、管理员会话密钥、WireGuard 服务端私钥、测试卡或联系方式提交到公开仓库。
- 服务端应实现卡密过期、吊销、设备绑定和速率限制；客户端本地状态只是缓存，不能作为授权依据。
