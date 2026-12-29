# TronAlarm

<p align="center">
  <strong>面向浙江大学课程场景的原生 Android 课堂强提醒与课表守护工具</strong>
</p>

<p align="center">
  <a href="https://github.com/genzju/TronAlarm/releases/latest"><img alt="GitHub Release" src="https://img.shields.io/github/v/release/genzju/TronAlarm?label=Release&color=003F88"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white">
  <a href="https://github.com/genzju/TronAlarm-Harmony"><img alt="HarmonyOS" src="https://img.shields.io/badge/HarmonyOS-TronAlarm--Harmony-0A59F7"></a>
  <a href="LICENSE"><img alt="License" src="https://img.shields.io/github/license/genzju/TronAlarm?label=License&color=1B8A5A"></a>
  <a href="https://github.com/genzju/TronAlarm/actions/workflows/build-apk.yml"><img alt="Build & Release" src="https://github.com/genzju/TronAlarm/actions/workflows/build-apk.yml/badge.svg"></a>
</p>

> **非官方独立开源声明**：本项目为个人独立开发并开源的校园学习辅助工具，与浙江大学官方、「学在浙大」及「智云课堂」无任何隶属、授权或合作关系。请合理合法使用本软件，严格遵守学校教学秩序与课程管理规定。

---

## 下载与安装

前往 **[GitHub Releases](https://github.com/genzju/TronAlarm/releases/latest)** 下载最新版 **`app-release.apk`**（支持 Android 8.0 及以上 64 位设备；如需核对安装包完整性，可对照 Release 说明中的 SHA-256 校验值）。

- 首次打开请按应用内「权限检查」指引开启通知、全屏闹钟及省电白名单，确保锁屏提醒正常触达。
- 应用支持静默检测 GitHub Releases 新版本，也可在「闹钟设置 -> 更多功能 -> 检查更新」手动检查。

---

## 核心功能

- **课堂强提醒闹钟**：支持锁屏全屏弹窗、高音量闹钟与强振动提醒，重要课堂动态及随堂测试不错过。
- **课表同步与时段守护**：同步本学期课表并按课程独立选择守护时段，内置智云课堂快捷直达。
- **扫码与校园定位工具**：原生相机/相册识码（支持微信分享直达）与二维码实时中继浏览，内置紫金港/玉泉教学楼参考坐标及 3D 地图选点。
- **多账号本地安全托管**：支持多账号快捷切换与状态自检，凭据仅加密存于本机。

---

## 安全与隐私

- **零自有服务器、零广告埋点**：账号凭据经硬件级加密仅保存于设备本地，诊断日志自动脱敏。
- **最小化权限**：仅声明网络、后台守护、闹钟通知及按需相机/定位等必要权限，无短信、蓝牙、通讯录、应用列表及外部存储读写权限。
- 详情请参阅 [隐私政策](PRIVACY.md) 与 [第三方组件声明](THIRD_PARTY_NOTICES.md)。

---

## 从源码构建

需准备 **JDK 21** 与 **Android SDK（API 37）**：

1. 复制 [local.properties.example](local.properties.example) 为 `local.properties`，按需填写 SDK 路径、高德地图 Key 与签名配置。
2. 运行构建命令：
   ```bash
   ./gradlew assembleRelease
   ```
   安装包将输出至 `app/build/outputs/apk/release/app-release.apk`。

---

## 多端版本

- **Android 原生版**：本仓库（`genzju/TronAlarm`）
- **HarmonyOS 原生版**：前往 **[TronAlarm-Harmony](https://github.com/genzju/TronAlarm-Harmony)**

---

## 开源协议

基于 **[Apache License 2.0](LICENSE)** 开源发布，详见 [LICENSE](LICENSE) 与 [NOTICE](NOTICE)。
