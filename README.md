<div align="center">

<img src="docs/images/bridge-banner.jpg" alt="Kin Phone Bridge v0.4.0 — Android 120Hz Living Glass 伴侣端与裸 IP 证书锁定中继" width="100%" />

# Kin Phone Bridge · `kin-phone-bridge`

**面向 [Kin 的小脑瓜（KIN-MIND）](https://github.com/mycyg/kin-mind) 的 Android 原生 Living Glass 伴侣端 + 安全加固裸 IP TLS VPS 双 MCP 中继**

<p>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GNU%20AGPL%20v3.0-c83e6d?style=for-the-badge&logo=gnu&logoColor=white" alt="License: GNU AGPL v3.0" /></a>
  <a href="#2-构建并安装-android-apk"><img src="https://img.shields.io/badge/Android-10--16%20%7C%20Compose%20%2B%20GLES3-2f7d57?style=for-the-badge&logo=android&logoColor=white" alt="Android Compose + GLES3" /></a>
  <a href="#1-vps-部署裸-ip--随机高位端口--自签-tls"><img src="https://img.shields.io/badge/VPS-FastAPI%20%2B%20TLS%20Pinning-1f6f8b?style=for-the-badge&logo=python&logoColor=white" alt="FastAPI + TLS Pinning" /></a>
  <a href="https://github.com/mycyg/kin-mind"><img src="https://img.shields.io/badge/%E9%85%8D%E5%A5%97%E6%A1%8C%E9%9D%A2%E7%AB%AF-mycyg%2Fkin--mind-5745aa?style=for-the-badge" alt="KIN-MIND" /></a>
</p>

<p>
  <a href="#视觉预览--android-living-glass">视觉预览</a> ·
  <a href="#核心特性">核心特性</a> ·
  <a href="#系统架构">系统架构</a> ·
  <a href="#快速部署">快速部署</a> ·
  <a href="#测试与验证">测试与验证</a> ·
  <a href="#致谢与开源协议">AGPL v3 协议</a>
</p>

</div>

---

> 🌱 **寻找完整的电脑端心智、记忆、四季实景桌面端与多模型蜂群总指挥？**
> 请前往主仓库：**[github.com/mycyg/kin-mind](https://github.com/mycyg/kin-mind)**（两者协同工作，全栈 **GNU AGPL v3.0** 开源）。

**Kin Phone Bridge** 让住在电脑里的 **Kin** 走出书桌、随身同行：

- **原生 Android 活玻璃伴侣端（`android/`）**：从零编写的 Kotlin + Jetpack Compose + **GLES 3.0 / AGSL** 120Hz 客户端，复刻电脑端 Living Glass 四季实景、折射玻璃球、对话与悄悄话、日历册、蜂群远程审批、Glance 桌面小组件与四季毛绒自适应图标；
- **裸 IP 安全加固中继与双 MCP 服务（`server/`）**：无需域名、无需在手机上常开 Tailscale，借助随机高位端口 + 自签 ECDSA P-256 证书 SHA-256 指纹锁定，在手机与电脑端 Kin 之间建立低功耗双向桥梁（支持热首屏 WSS 推送、双档 GPS 定位、手机作息/健康感知与默认隐藏的可选蓝牙陪伴硬件）。

---

## 视觉预览 · Android Living Glass

> 以下为真机与移动端实测界面（100% 离线合成演示数据，内置 SIL OFL 1.1 自托管中文字体 `霞鹜文楷 Lite` / `站酷快乐体`）。

<table align="center">
  <tr>
    <td width="33%" align="center">
      <img src="docs/images/android-presence.jpg" alt="Android Living Glass 此刻页 — GLES3 实时林间光影与折射玻璃球" width="100%" /><br/>
      <sub><b>此刻（Presence）</b><br/>120Hz GLES3/AGSL 四季实景、折射光球、实时天色与倒计时卡</sub>
    </td>
    <td width="33%" align="center">
      <img src="docs/images/android-icons-fonts.jpg" alt="Android 外观、字体与四季毛绒自适应图标切换" width="100%" /><br/>
      <sub><b>外观、字体与四季毛绒图标</b><br/>支持与电脑同步外观、一键切换春/夏/秋/冬桌面图标</sub>
    </td>
    <td width="33%" align="center">
      <img src="docs/images/android-dialogue-preview.jpg" alt="移动端活玻璃对话与记忆溯源" width="100%" /><br/>
      <sub><b>对话抽屉与悄悄话</b><br/>栖息小鸟 <code>kin</code> 字标、流式工具摘要、悄悄话与记忆溯源</sub>
    </td>
  </tr>
</table>

---

## 核心特性

### 1. Android 原生 Living Glass 伴侣端（`android/` · Kotlin + Compose · Android 10–16）

- **120Hz GLES 3.0 / AGSL 四季活玻璃视觉**：
  - 本地内置 6 套四季实景分层素材与折射玻璃球着色器、实时天气粒子与光影；
  - 支持 **此刻 / 日历册 / 工作室 / 设置** 全视图、单实例三档对话抽屉、统一折叠式工具摘要、零落库悄悄话（Shutter）与流式语音播报（支持打断）；
  - 自带 **春 / 夏 / 秋 / 冬四套毛绒小鸟自适应桌面图标** 与原生 **Glance 桌面小组件**（展示 Kin 状态、下一次提醒、新时光信与手作）。
- **离线优先 & 弱网容错**：
  - 基于 Room 数据库持久化热首屏快照、对话尾流与日历缓存，地铁/电梯断网也能秒开浏览；
  - 发信队列自带 6 秒撤销与自动重试、网络切换瞬时重连、相机/相册附件上传与 **CameraX + ZXing 离线扫码一键配对**。
- **双档位置、作息与健康感知（隐私优先、随时可撤）**：
  - **粗定位（仅城市/区）** 与 **精确定位（含街道/POI）** 自由切换，支持一键撤销清空；电脑端 Kin 据此自动驱动和风 35 种实时天气、预警与离线日出日落/月相；
  - 基于 `WorkManager` 定时轻量 HTTPS POST 上报电量、锁屏、勿扰、网络、蓝牙音频，以及 `UsageStatsManager` 还原的亮屏/解锁/深夜使用时长（本地隐私黑名单直接剔除银行/密码管理器，绝不上传）；
  - 可选接入 Android **Health Connect** 每日睡眠/步数摘要（默认关闭，随时可撤）。
- **可选蓝牙陪伴模式（默认隐藏，设置菜单按需开启）**：
  - 仅在用户主动启用且进入游玩时拉起前台服务（支持下拉快捷磁贴与通知栏一键急停），平时零长连、近零耗电；
  - 支持 **FUNF 啵啵贝 / Pro（`SOSEXY` BLE GATT `0xEE01`）** 与 **VIOTEC V217 / 洛蒂（`viotec_v217` 非连接 BLE 广播）**，内置 25 秒断网死人开关、人工永远优先、分通道安全上限与 BLE 探测器；
  - 游玩时可并行订阅智能手表标准 **BLE `0x180D` 心率广播**。

### 2. 安全加固 VPS 中继 & 双 Streamable HTTP MCP 服务端（`server/` · FastAPI + SQLite）

- **纯内存热首屏中继 + WSS 双向通道**：
  - 电脑端 Kin 通过出站 WSS（自动降级长轮询）将 128 KiB 有界热首屏快照与实时事件推至 VPS 内存态中转（不落盘敏感聊天正文），手机端按需下拉同步与发起对话/审批；
  - 气象预警与周期提醒隐私字段按规则脱敏/去重推送。
- **严格隔离的双 MCP 端点**：
  - `POST /mcp/status`（只读）：`phone_status`、`phone_usage`、`phone_location`、`phone_health`；
  - `POST /mcp/control`（控制）：`toy_status`、`toy_set`、`viotec_set`、`toy_pattern`、`toy_stop`（建议仅限主人私聊作用域，离线绝不存单补发，指令带 10 秒 TTL）。
- **裸 IP 无域名纵深防护**：
  - `server/deploy/gen-ip-cert.sh` 一键签发 10 年期裸 IP ECDSA P-256 自签证书并输出 SHA-256 指纹；
  - Android 端与电脑端 Kin 在 TLS 握手层校验叶证书指纹（Pinning），失配即断；
  - 三角色 Token 严格隔离（手机 Token / 主机中继 Token / MCP Token 互不越权）、单次配对码自动过期、默认关闭 `/docs` & `/openapi.json`、零 CORS、单 IP 防爆破限流（`429`）、128 KB 请求体硬上限（`413`）、非 root 只读容器与 `systemd` 沙箱。

---

## 系统架构

```mermaid
flowchart LR
    subgraph Android["Android 手机（Kotlin + Compose + GLES3/AGSL）"]
        UI["Living Glass UI + Glance 桌面小组件<br/>此刻 · 日历册 · 工作室 · 悄悄话 · 四季图标"]
        Sensing["低功耗感知（WorkManager）<br/>双档 GPS · UsageStats · Health Connect · 隐私黑名单"]
        Room[("Room 离线缓存 + 6s 撤销队列")]
        Opt["可选陪伴前台服务（默认隐藏）<br/>BLE 玩具 + 手表 0x180D 心率 + 死人开关"]
        UI <--> Room
        Sensing --> Room
    end

    subgraph VPS["自建 VPS（随机高位端口 + 自签 ECDSA TLS）"]
        Relay["RAM-Only 热首屏 & WSS 实时中继<br/>一次性扫码配对 · 预警/审批推送"]
        API["Phone HTTP API (/api/v1/...)"]
        DB[("SQLite 状态快照 + 诊断环形缓冲")]
        MCP_S["Streamable HTTP MCP (/mcp/status)"]
        MCP_C["Streamable HTTP MCP (/mcp/control)"]
        API <--> DB
        DB <--> MCP_S
        DB <--> MCP_C
    end

    Kin["电脑端 Kin (mycyg/kin-mind)<br/>DSH 0.4.0-rc.2 · Living Glass · 和风 35 天气 · 蜂群"]

    UI <-->|"HTTPS / SSE + SHA-256 证书锁定"| Relay
    Sensing -->|"轻量 HTTPS POST"| API
    Opt <-->|"仅开启时: 20s 长轮询"| API
    Kin <-->|"出站 WSS / 长轮询 + TLS Pinning"| Relay
    Kin <-->|"只读感知 MCP"| MCP_S
    Kin <-->|"仅主人私聊作用域"| MCP_C
```

---

## 快速部署

### 1. VPS 部署（裸 IP + 随机高位端口 + 自签 TLS）

完整安全指南见 [server/deploy/SECURITY.md](server/deploy/SECURITY.md)。

```bash
cd server/deploy
cp .env.example .env

# 生成随机高位端口与严格隔离的 32 字节强 Token
python3 -c "import secrets; print('BRIDGE_PORT=' + str(30000 + secrets.randbelow(31000))); print('BRIDGE_PHONE_TOKEN=' + secrets.token_urlsafe(32)); print('BRIDGE_KIN_TOKEN=' + secrets.token_urlsafe(32)); print('BRIDGE_HOST_TOKEN=' + secrets.token_urlsafe(32))"
# 写入 .env（设 BRIDGE_TRUST_PROXY_HEADERS=0），并执行 chmod 600 .env

# 生成 10 年期裸 IP 自签证书并打印 SHA-256 指纹
./gen-ip-cert.sh <你的VPS_IP> <你的高位端口>

# 启动加固容器（或按 server/deploy/kin-phone-bridge.service 使用 systemd 部署）
docker compose up -d --build
```

### 2. 构建并安装 Android APK

- **云端零环境构建（推荐）**：Fork 或推送到你的 GitHub 仓库后，GitHub Actions（`.github/workflows/build-android.yml`）会自动运行 JVM 单元测试并构建可下载安装的 APK。
- **本地构建**：需 JDK 17 + Android SDK（API 35）：
  ```bash
  cd android
  ./gradlew testDebugUnitTest assembleRelease
  ```
- 安装后有两种连接方式：
  1. **扫码一键配对（推荐）**：在电脑端 Kin「设置 → 手机与外接工具」点击生成一次性配对码，用手机 App 直接扫码；
  2. **剪贴板 JSON 导入**：在手机「设置 → 怎么连上她」点击「从剪贴板带进来」，粘贴：
     ```json
     {"url":"https://<VPS_IP>:<高位端口>","token":"<BRIDGE_PHONE_TOKEN>","pin":"sha256/<你的证书指纹>"}
     ```

### 3. 本地开发与联调

```bash
cd server
uv sync --extra dev
uv run pytest -v

# 用本地模拟手机脚本联调
uv run python scripts/mock_phone.py --server http://127.0.0.1:8780 --token <BRIDGE_PHONE_TOKEN>
```

### 4. 可选：搭配小米手表全量睡眠/心率 MCP

如需同步小米手表的全量睡眠分期、全天心率、血氧与步数，可在运行 Kin 的电脑本机搭配开源项目 [Jenwein/mifit](https://github.com/Jenwein/mifit)（参考 `server/deploy/local.kin.mifit.plist`），凭证仅留本机、不经 VPS。

---

## 测试与验证

- **VPS 服务端全量测试（`125 / 125 PASS`）**：覆盖裸 IP TLS 证书锁定、三角色 Token 隔离、一次配对码轮转、RAM-only 热首屏 128 KiB 有界推送、双档位置/健康撤销、隐私脱敏、双 Streamable HTTP MCP 协议与防爆破限流。
- **Android 端单元测试**：覆盖 Room 数据库真实 SQLite 迁移、离线撤销队列、双档定位与权限状态机、Glance 桌面小组件投影、字体与文案一致性校验（`SameWordsTest` / `SameAsksTest`）。

---

## 致谢与开源协议

### 致谢

- 特别感谢 **Cu 大大** 开源的 **[29-Cu/succhia](https://github.com/29-Cu/succhia)**（CC BY-NC 4.0）：本项目在蓝牙玩具长连接稳定性（10s 保活、3 振僵尸 GATT 击杀、本地 250ms 多通道波形、人工优先 dirty-set 同步与 `/diag` 诊断缓冲）上大量参考了 `succhia` 的宝贵实践，并面向 Android 原生与加固 VPS 独立重写实现。
- 感谢 **兔兔 (tutu-kitty)** 与 **[51enuxu/sosexy-ble-control](https://github.com/51enuxu/sosexy-ble-control)** 公开记录的 `SOSEXY` 12 字节 BLE GATT 控制协议。
- 感谢 **[Jenwein/mifit](https://github.com/Jenwein/mifit)** 提供的本地优先小米运动健康 MCP 方案。
- 内置离线中文字体采用 **LXGW WenKai Lite** 与 **ZCOOL KuaiLe**（SIL Open Font License 1.1），第三方矢量图标与字体许可完整载于 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

### 开源协议 · GNU AGPL v3.0

本项目采用 **[GNU Affero General Public License v3.0（AGPL-3.0-only）](LICENSE)** 协议开源，与主项目 **[mycyg/kin-mind](https://github.com/mycyg/kin-mind)** 保持一致。

- 你可以自由使用、学习、修改和分发本项目代码；
- 任何基于本项目的修改、衍生作品，**或通过网络服务（包括中继服务端）向他人提供修改后的版本**，均须在 **AGPL-3.0** 协议下公开完整对应源代码并保留原始版权与许可声明（第三方字体与图标组件仍按各自上游许可适用，详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)）。
- 涉及第三方蓝牙设备与个人隐私数据时，请务必使用强随机 Token、启用 TLS 证书指纹锁定并遵守相关法律法规与硬件安全规范。
